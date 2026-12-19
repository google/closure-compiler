/*
 * Copyright 2026 The Closure Compiler Authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.javascript.jscomp;

import static com.google.javascript.jscomp.AstFactory.type;

import com.google.javascript.jscomp.colors.StandardColors;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.jstype.JSTypeNative;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Works around a JavaScriptCore bug in Safari 17 and 18 (https://webkit.org/b/292875, fixed in
 * Safari 26) that corrupts the locals of a suspended async function or generator when its bytecode
 * is regenerated while it is suspended.
 *
 * <p>For certain expression nodes, JavaScriptCore's parser records whether a span of source
 * contains an assignment (a "has assignments" flag). If it does, the bytecode generator first
 * copies the already-evaluated callee, left operand or base into a fresh temporary register, in
 * case the assignment changes the variable it came from; otherwise it uses the variable's register
 * directly. This is an internal detail of JavaScriptCore's bytecode generation, not a
 * JavaScript-level concept. The nodes and spans are:
 *
 * <ul>
 *   <li>the arguments of a call whose callee is not a {@code .} property access, and of {@code
 *       new},
 *   <li>the subscript of a computed property access {@code o[S]} that isn't an assignment target,
 *   <li>the right operand of an arithmetic, bitwise, relational or equality binary operator.
 * </ul>
 *
 * <p>When parsing an inner function, the buggy JavaScriptCore parser counts each of its formal
 * parameters as an assignment on a cold parse, but not when the inner function is served from its
 * source-provider cache (as happens when a jettisoned suspended function is re-parsed on resume).
 * So if the span contains an inner function with parameters, the two compilations can disagree on
 * the set of registers that are live across an {@code await} or {@code yield}, so resuming the
 * function restores saved values into the wrong registers (e.g. "'e' is an instance of
 * JSLexicalEnvironment"). Since the generator frame layout is shared by all suspension points, this
 * happens even if the trigger is in a different (or dead) branch than the suspension that resumes.
 *
 * <p>The workaround makes the decision deterministic by putting a real assignment into the span,
 * which forces the "has assignments" flag to be true on both parses without changing the evaluation
 * order:
 *
 * <pre>{@code
 * e(await f(k => {...}))  ->  e((t = 0, await f(k => {...})))
 * x + g(k => {...})       ->  x + (t = 0, g(k => {...}))
 * o[g(k => {...})]        ->  o[(t = 0, g(k => {...}))]
 * }</pre>
 *
 * <p>where {@code t} is a write-only {@code var} declared in the enclosing function.
 *
 * <p>This pass runs at the very end of the optimization pipeline (see {@code DefaultPassConfig}) so
 * that no later optimization can remove the inserted assignments. See {@link
 * CompilerOptions#shouldRunSafariSuspensionReparseWorkaround} for when it runs.
 */
final class SafariSuspensionReparseWorkaround implements CompilerPass {

  private static final String TEMP_NAME_PREFIX = "$jscomp$saf$";

  private final AbstractCompiler compiler;
  private final AstFactory astFactory;
  private final UniqueIdSupplier uniqueIdSupplier;

  /** The write-only temporary declared in each rewritten function. */
  private final Map<Node, String> tempNameByFunction = new LinkedHashMap<>();

  /** Whether each async function or generator contains a suspension point. */
  private final Map<Node, Boolean> functionHasSuspension = new LinkedHashMap<>();

  /** Whether each full expression root contains a suspension point. */
  private final Map<Node, Boolean> fullExpressionHasSuspension = new LinkedHashMap<>();

  /**
   * Memoized {@link #containsFunctionWithParametersInSubtree} results. These can't change during
   * the pass, since it only inserts `t = 0` assignments and never adds or removes functions. (In
   * contrast, {@link #containsAssignment} is not memoized, because insertions change it.)
   */
  private final Map<Node, Boolean> containsFunctionWithParametersCache = new LinkedHashMap<>();

  SafariSuspensionReparseWorkaround(AbstractCompiler compiler) {
    this.compiler = compiler;
    this.astFactory = compiler.createAstFactory();
    this.uniqueIdSupplier = compiler.getUniqueIdSupplier();
  }

  @Override
  public void process(Node externs, Node root) {
    NodeTraversal.traverse(compiler, root, new Rewriter());
    for (Map.Entry<Node, String> entry : tempNameByFunction.entrySet()) {
      declareTemp(entry.getKey(), entry.getValue());
    }
  }

  private final class Rewriter extends NodeTraversal.AbstractPostOrderCallback {
    @Override
    public void visit(NodeTraversal t, Node n, Node parent) {
      // NOTE: this is a post-order traversal, so nested triggers are rewritten first. The inserted
      // assignment then usually makes enclosing triggers safe as well, since their spans contain
      // it.
      Node span = getSpan(n);
      if (span == null) {
        return;
      }
      Node function = t.getEnclosingFunction();
      if (function == null
          || !(function.isAsyncFunction() || function.isGeneratorFunction())
          || !functionHasSuspension.computeIfAbsent(
              function, fn -> containsSuspension(fn.getLastChild()))) {
        return;
      }
      // Check the cheap, memoized conditions first so that most nodes skip the span walks.
      Node fullExpression = getFullExpressionRoot(n);
      if (fullExpression == null
          || !fullExpressionHasSuspension.computeIfAbsent(
              fullExpression,
              expr -> containsSuspension(expr) || expr.getParent().isForAwaitOf())) {
        return;
      }
      if (!containsFunctionWithParameters(span) || containsAssignment(span)) {
        return;
      }
      insertAssignment(function, getInsertionPoint(span));
    }
  }

  /**
   * Returns the first node of the span of source over which JavaScriptCore computes the "has
   * assignments" flag for {@code n}, or null if it doesn't use such a flag for {@code n}.
   * Subsequent siblings are also part of the span (for arguments).
   *
   * <p>To cover additional shapes, extend this method.
   */
  private static @Nullable Node getSpan(Node n) {
    switch (n.getToken()) {
      case CALL, OPTCHAIN_CALL -> {
        return callArgumentsUseFlag(n) ? n.getSecondChild() : null;
      }
      case NEW -> {
        return n.getSecondChild();
      }
      case GETELEM, OPTCHAIN_GETELEM -> {
        Node parent = n.getParent();
        if (parent.isDelProp()) {
          return null;
        }
        // Assignment targets (`o[S] = v`, `o[S] += v`, destructuring and for-in/of targets) always
        // have the flag set. NodeUtil.isLValue also covers `++`/`--` operands and the initializer
        // of a vanilla `for` (an expression, not a target), which use the flag.
        if (NodeUtil.isLValue(n) && !parent.isInc() && !parent.isDec() && !parent.isVanillaFor()) {
          return null;
        }
        return n.getSecondChild();
      }
      case ADD,
          SUB,
          MUL,
          DIV,
          MOD,
          EXPONENT,
          LSH,
          RSH,
          URSH,
          BITAND,
          BITOR,
          BITXOR,
          EQ,
          NE,
          SHEQ,
          SHNE,
          LT,
          GT,
          LE,
          GE,
          INSTANCEOF,
          IN -> {
        return n.getSecondChild();
      }
      default -> {
        return null;
      }
    }
  }

  /**
   * Whether JavaScriptCore uses the "has assignments" flag of the arguments of the given call, i.e.
   * whether it copies the evaluated callee into a temporary before evaluating the arguments if they
   * contain an assignment. This is the case when the call prints as a call whose callee is not a
   * property access ({@code o.m()} or {@code o[k]()}) or a direct {@code eval}.
   */
  private static boolean callArgumentsUseFlag(Node call) {
    Node callee = call.getFirstChild();
    while (callee.isCast()) {
      callee = callee.getFirstChild();
    }
    if (callee.isSuper()) {
      return false;
    }
    if (callee.matchesName("eval")) {
      // A direct eval has its own code generation; an indirect one is printed as `(0,eval)(...)`.
      return !callee.getBooleanProp(Node.DIRECT_EVAL);
    }
    if (NodeUtil.isNormalOrOptChainGet(callee)) {
      // Free calls are printed as `(0, o.m)(...)` or `(0, o.m)?.(...)`, and non-optional calls of
      // an optional chain as `(o?.m)(...)`.
      return call.getBooleanProp(Node.FREE_CALL)
          || (call.isCall() && NodeUtil.isOptChainNode(callee));
    }
    return true;
  }

  /** Returns where to insert the assignment for the given span. */
  private static Node getInsertionPoint(Node span) {
    // For a spread argument, insert into its operand: `f(...(t = 0, xs))`.
    return span.isSpread() ? span.getOnlyChild() : span;
  }

  /**
   * Returns the root of the full expression (e.g. statement expression, initializer, condition,
   * return value) containing {@code n}, or null if {@code n} is not evaluated in the code of its
   * enclosing function (e.g. it is in a class field initializer or static block).
   */
  private static @Nullable Node getFullExpressionRoot(Node n) {
    Node current = n;
    while (true) {
      Node parent = current.getParent();
      if (parent.isMemberFieldDef()
          || (parent.isComputedFieldDef() && current == parent.getSecondChild())) {
        // Class field initializers are separate code.
        return null;
      }
      if (isFullExpressionParent(parent)) {
        return NodeUtil.isClassStaticBlock(parent) ? null : current;
      }
      current = parent;
    }
  }

  /** Whether the children of {@code n} are full expressions (or statements) rather than parts. */
  private static boolean isFullExpressionParent(Node n) {
    return n.isFunction() // a concise arrow function body, or parameters
        || NodeUtil.isStatementBlock(n)
        || NodeUtil.isControlStructure(n)
        // Each declarator in `var a = x, b = y` is a separate full expression (also in `for`).
        || NodeUtil.isNameDeclaration(n)
        // Expression statements, `return` and `throw`. A class declaration is evaluated as a whole,
        // including its computed keys and `extends` clause.
        || (NodeUtil.isStatement(n) && !n.isClass());
  }

  /**
   * Whether {@code n} contains an {@code await}, {@code yield} or {@code for await} of the function
   * containing it (i.e. not inside a nested function).
   */
  private static boolean containsSuspension(Node n) {
    if (n.isAwait() || n.isYield() || n.isForAwaitOf()) {
      return true;
    }
    if (n.isFunction()) {
      return false;
    }
    for (Node child = n.getFirstChild(); child != null; child = child.getNext()) {
      if (containsSuspension(child)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Whether the span starting at {@code start} contains a function literal (arrow, function
   * expression, method, getter, setter or class member) with at least one parameter whose
   * parameters JavaScriptCore parses as part of the span.
   *
   * <p>This is conservative: only functions large enough for JavaScriptCore's source-provider cache
   * trigger the bug, which we can't judge reliably before variable renaming and printing.
   */
  private boolean containsFunctionWithParameters(Node start) {
    for (Node n = start; n != null; n = n.getNext()) {
      if (containsFunctionWithParametersInSubtree(n)) {
        return true;
      }
    }
    return false;
  }

  private boolean containsFunctionWithParametersInSubtree(Node n) {
    if (n.isFunction()) {
      // Functions inside the body or parameter defaults of another function don't matter: they're
      // parsed after the outer function saves the parser state (or not at all on a cache hit).
      return NodeUtil.getFunctionParameters(n).hasChildren();
    }
    Boolean cached = containsFunctionWithParametersCache.get(n);
    if (cached != null) {
      return cached;
    }
    boolean result = false;
    for (Node child = n.getFirstChild(); child != null; child = child.getNext()) {
      if (containsFunctionWithParametersInSubtree(child)) {
        result = true;
        break;
      }
    }
    containsFunctionWithParametersCache.put(n, result);
    return result;
  }

  /**
   * Whether the span starting at {@code start} contains a real assignment that JavaScriptCore
   * counts on every parse, in which case the flag is already deterministic.
   */
  private static boolean containsAssignment(Node start) {
    for (Node n = start; n != null; n = n.getNext()) {
      if (containsAssignmentInSubtree(n)) {
        return true;
      }
    }
    return false;
  }

  private static boolean containsAssignmentInSubtree(Node n) {
    // Logical assignments (`||=`, `&&=`, `??=`) are conservatively not trusted.
    if ((NodeUtil.isAssignmentOp(n) && !NodeUtil.isLogicalAssignmentOp(n))
        || n.isInc()
        || n.isDec()) {
      return true;
    }
    if (n.isFunction() || n.isClass()) {
      // Assignments in parameter defaults are not counted on a cache hit, and those in function
      // bodies and class field initializers are never counted. Be conservative and ignore
      // everything inside functions and classes.
      return false;
    }
    for (Node child = n.getFirstChild(); child != null; child = child.getNext()) {
      if (containsAssignmentInSubtree(child)) {
        return true;
      }
    }
    return false;
  }

  /** Replaces {@code target} with {@code (t = 0, target)}. */
  private void insertAssignment(Node function, Node target) {
    String tempName =
        tempNameByFunction.computeIfAbsent(
            function,
            fn ->
                TEMP_NAME_PREFIX
                    + uniqueIdSupplier.getUniqueId(compiler.getInput(NodeUtil.getInputId(fn))));
    Node placeholder = IR.empty();
    target.replaceWith(placeholder);
    Node assignment = astFactory.createAssign(createTempName(tempName), astFactory.createNumber(0));
    placeholder.replaceWith(astFactory.createComma(assignment, target).srcrefTreeIfMissing(target));
    compiler.reportChangeToEnclosingScope(assignment);
  }

  /** Declares {@code var t;} at the start of the function body. */
  private void declareTemp(Node function, String tempName) {
    Node body = function.getLastChild();
    if (!body.isBlock()) {
      // Concise arrow function body: `async () => expr` -> `async () => { var t; return expr; }`
      body.detach();
      body = IR.block(astFactory.createReturn(body).srcref(body)).srcref(body);
      function.addChildToBack(body);
    }
    Node var = IR.var(createTempName(tempName));
    body.addChildToFront(var.srcrefTree(body));
    compiler.reportChangeToEnclosingScope(var);
  }

  private Node createTempName(String tempName) {
    Node name =
        astFactory.createName(tempName, type(JSTypeNative.NUMBER_TYPE, StandardColors.NUMBER));
    // In property-renaming-only mode this runs on a normalized AST, where AstFactory marks
    // `$jscomp`-prefixed names as constant. The temporary is assigned many times.
    name.putBooleanProp(Node.IS_CONSTANT_NAME, false);
    return name;
  }
}
