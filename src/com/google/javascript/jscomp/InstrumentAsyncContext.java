/*
 * Copyright 2015 The Closure Compiler Authors.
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

import static com.google.common.base.Preconditions.checkState;

import com.google.javascript.jscomp.ThisAndArgumentsReferenceUpdater.ThisAndArgumentsContext;
import com.google.javascript.jscomp.js.RuntimeJsLibManager.JsLibField;
import com.google.javascript.jscomp.parsing.parser.FeatureSet.Feature;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.Token;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Instruments {@code await} and {@code yield} for the {@code AsyncContext} polyfill. */
public class InstrumentAsyncContext implements CompilerPass, NodeTraversal.Callback {

  private final JsLibField start;

  // NOTE: we prefix all internal symbols with a characteristic "ᵃᶜ" (U+1D43, U+1D9C) to
  // significantly reduce the chance of conflicts with existing names in the code.  This isn't
  // perfect, but it results in much more readable transpiled code compared to always generating a
  // longer name, keeps tests simple and deterministic compared to using an ID generator, and is
  // more performant than scanning for conflicting symbols to only disambiguate when necessary.
  private static final String FACTORY = "ᵃᶜfactory";
  private static final String SUSPEND = "ᵃᶜsuspend";
  private static final String RESUME = "ᵃᶜresume";
  private static final String FOR_AWAIT_VALUE = "$jscomp$forAwait$";

  private final AbstractCompiler compiler;
  private final AstFactory astFactory;
  private final UniqueIdSupplier uniqueIdSupplier;

  // Whether `await`s in ordinary async functions should be instrumented.  When we're transpiling
  // async functions away, we can skip instrumenting them completely (relying on `Promise.then`
  // patching instead); async generators still instrument `await` and `for await` because
  // `instrumentGeneratorFunction` runs `ᵃᶜresume()` on entry and `RewriteAsyncIteration` lowers
  // them to `yield`s on the backing generator.
  private final boolean shouldInstrumentAwait;

  // TODO(sdh): Investigate whether async generator instrumentation can be skipped in ES2017
  // output.  They are transpiled to ordinary generators with Promise.then, so we may be able
  // to rely on runtime patching in that case as well.  If so, we'll add an additional boolean
  // constructor parameter for shouldInstrumentAsyncGenerators (and figure out whether that means
  // that both yield _and_ await can be skipped, or just await).

  private final Deque<Node> tryFunctionStack = new ArrayDeque<>();
  private final Map<Node, FunctionContext> needsInstrumentation = new LinkedHashMap<>();
  private final Set<Node> alreadyInstrumented = new LinkedHashSet<>();
  private final Set<Node> hasSuper = new LinkedHashSet<>();
  // Catch and finally blocks that need a resume() call prepended.
  private final Set<Node> blocksNeedingResume = new LinkedHashSet<>();
  // `return await` nodes outside of any try, keyed by enclosing function. These only need to be
  // instrumented if the function is instrumented for some other reason.
  private final Map<Node, List<Node>> deferredReturnAwaits = new LinkedHashMap<>();

  public InstrumentAsyncContext(AbstractCompiler compiler, boolean shouldInstrumentAwait) {
    this.compiler = compiler;
    this.astFactory = compiler.createAstFactory();
    this.uniqueIdSupplier = compiler.getUniqueIdSupplier();
    this.shouldInstrumentAwait = shouldInstrumentAwait;
    this.start = compiler.getRuntimeJsLibManager().getJsLibField("$jscomp.asyncContextStart");
  }

  @Override
  public void process(Node externs, Node root) {
    checkState(compiler.getLifeCycleStage().isNormalized(), compiler.getLifeCycleStage());
    // Scan through code and find uses of AsyncContext. Look specifically for Variable.run.
    NodeTraversal.traverse(compiler, root, this);
  }

  @Override
  public boolean shouldTraverse(NodeTraversal t, Node n, Node parent) {
    // The top of tryFunctionStack should always point to the innermost try or function block.
    // This is a minor optimization to avoid recursing up the ancestor chain to determine if a
    // reentrance is within a try block, in which case a "resume" call needs to be added to the
    // subsequent catch or finally.  We add functions to the stack as well because functions have
    // their own separate scope, so any try block surrounding the function body should _not_ be
    // instrumented.
    if (n.isTry() || n.isFunction()) {
      tryFunctionStack.push(n);
    }
    return true;
  }

  private boolean isReentrance(NodeTraversal t, Node n) {
    if (n.isYield()) {
      return true;
    } else if (!n.isAwait() && !n.isForAwaitOf()) {
      return false;
    } else if (shouldInstrumentAwait) {
      return true;
    }
    Node enclosingFunction = t.getEnclosingFunction();
    return enclosingFunction != null && enclosingFunction.isAsyncGeneratorFunction();
  }

  @Override
  public void visit(NodeTraversal t, Node n, @Nullable Node parent) {
    if (n.isName() && n.getString().startsWith(FACTORY)) {
      alreadyInstrumented.add(t.getEnclosingFunction());
    } else if (n.isSuper()) {
      Node superFunction = findSuperBindingFunction(n);
      if (superFunction != null) {
        hasSuper.add(superFunction);
      }
    } else if (isReentrance(t, n)) {
      instrumentReentrance(t, n, parent);
    } else if (n.equals(tryFunctionStack.peek())) {
      tryFunctionStack.pop();
      if (alreadyInstrumented.contains(n)) {
        return;
      }
      var context =
          n.isGeneratorFunction()
              ? needsInstrumentation.computeIfAbsent(
                  n, (unused) -> createNewFunctionContext(t.getInput()))
              : needsInstrumentation.get(n);
      List<Node> returnAwaits = deferredReturnAwaits.remove(n);
      if (context == null) {
        return;
      }
      if (returnAwaits != null) {
        for (Node returnAwait : returnAwaits) {
          wrapReentrance(returnAwait, context);
        }
      }
      if (n.isTry()) {
        instrumentTry(n, context);
      } else if (n.isGeneratorFunction()) {
        instrumentGeneratorFunction(t, n, context);
      } else {
        checkState(n.isAsyncFunction());
        instrumentAsyncFunction(n, t.getInput(), context);
      }
    }
  }

  /**
   * Returns the non-arrow function whose {@code super} binding the given {@code super} node uses,
   * or {@code null} if it is bound by a class field initializer instead.
   */
  private static @Nullable Node findSuperBindingFunction(Node superNode) {
    for (Node child = superNode, parent = superNode.getParent();
        parent != null;
        child = parent, parent = parent.getParent()) {
      // Es6NormalizeClasses always transpiles away class static blocks before this pass runs.
      checkState(!NodeUtil.isClassStaticBlock(parent), parent);
      if (parent.isFunction() && !parent.isArrowFunction()) {
        return parent;
      } else if (parent.isMemberFieldDef()
          || (parent.isComputedFieldDef() && child == parent.getSecondChild())) {
        return null;
      }
    }
    throw new IllegalStateException("Unexpected super node: " + superNode);
  }

  // When we see a reentrance node, we need to do several things:
  //  1. replace `await EXPR` with `ᵃᶜresume(await ᵃᶜsuspend(EXPR))` (or `await ᵃᶜsuspend(EXPR)`
  //     when directly under `return`)
  //  2. ensure the enclosing function has been instrumented with `$jscomp.asyncContextStart` and a
  //     `try`-`finally`
  //  3. look for enclosing `try` blocks and instrument their `catch`/`finally` with `ᵃᶜresume`
  private void instrumentReentrance(NodeTraversal t, Node n, Node parent) {
    Node enclosingTry = tryFunctionStack.peek();
    if (enclosingTry != null && !enclosingTry.isTry()) {
      enclosingTry = null; // not a try
    }
    Node enclosingFunction = t.getEnclosingFunction();
    if (enclosingFunction == null) {
      // NOTE: This is a top-level await, which is currently not supported.  If it becomes supported
      // then we should consider instrumenting the module body as if it were a function.
      // See https://github.com/google/closure-compiler/issues/3835.
      return;
    } else if (alreadyInstrumented.contains(enclosingFunction)) {
      // This function is already instrumented, so don't do any further instrumentation.
      return;
    } else if (parent.isFunction()) {
      // `async (...) => await ...` - no reentrance, so no instrumentation needed.
      return;
    } else if (parent.isReturn() && n.isAwait() && enclosingTry == null) {
      // `return await ...` - no code in this function runs after it settles unless we're inside a
      // `try`, so an otherwise-uninstrumented async function needs no instrumentation at all (its
      // operand runs synchronously before the first suspension).  If the function is instrumented
      // for another reason, the await must still suspend the function's context so it doesn't leak
      // while the promise is pending.  Defer until the whole function has been visited.
      // (`return yield ...` cannot be skipped even if it is the only yield: calling a generator
      // returns a suspended iterator without running its body, so the generator is always
      // instrumented to restore its creation context on the first `.next()`, and `return yield`
      // must suspend back to the caller's context before pausing.)
      deferredReturnAwaits.computeIfAbsent(enclosingFunction, unused -> new ArrayList<>()).add(n);
      return;
    }

    // At this point, instrumentation is required, both for the immediate node, as well as for any
    // enclosing function or try block.
    FunctionContext functionContext =
        needsInstrumentation.computeIfAbsent(
            enclosingFunction, (unused) -> createNewFunctionContext(t.getInput()));
    markBlocksToResume(n, functionContext);

    if (n.isForAwaitOf()) {
      instrumentForAwaitOf(t, n, parent, functionContext);
      return;
    }
    wrapReentrance(n, functionContext);
  }

  /**
   * Replaces {@code await EXPR} with {@code ᵃᶜresume(await ᵃᶜsuspend(EXPR))} (and likewise for
   * {@code yield}), omitting the outer {@code ᵃᶜresume(...)} when directly under {@code return}
   * since nothing in the function runs after it settles except enclosing {@code catch}/{@code
   * finally} blocks (which resume themselves) and the function-level {@code finally} block's {@code
   * ᵃᶜsuspend()} call (a no-op when already suspended).
   */
  private static void wrapReentrance(Node n, FunctionContext functionContext) {
    // Wrap yielded/awaited expression with a ᵃᶜsuspend(...) call
    Node placeholder = IR.empty();
    Node arg = n.getFirstChild();
    if (arg == null) {
      n.addChildToBack(functionContext.suspend().srcrefTreeIfMissing(n));
    } else {
      arg.replaceWith(placeholder);
      placeholder.replaceWith(functionContext.suspend(arg).srcrefTreeIfMissing(arg));
    }

    if (!n.getParent().isReturn()) {
      // Wrap the entire yield/await with a ᵃᶜresume(...) call
      n.replaceWith(placeholder);
      placeholder.replaceWith(functionContext.resume(n).srcrefTreeIfMissing(n));
    }
  }

  void instrumentForAwaitOf(NodeTraversal t, Node n, Node parent, FunctionContext functionContext) {
    // for await (const x of expr()) {
    //   use(x);
    // }
    //     becomes
    // for await (const x of suspend(expr())) {
    //   resume();
    //   try {
    //     use(x);
    //   } finally {
    //     suspend();
    //   }
    // }
    // resume();
    //
    // Any loop head other than a plain name is moved into the body, after the resume() call, since
    // destructuring defaults and assignment targets would otherwise be evaluated while the
    // function's context is suspended:
    // for await (const {a = f()} of expr()) { use(a); }
    //     becomes
    // for await (const $jscomp$forAwait$0 of suspend(expr())) {
    //   resume();
    //   try {
    //     const {a = f()} = $jscomp$forAwait$0;
    //     use(a);
    //   } finally { ... }
    // }
    Node headStatement = moveForAwaitHeadIntoStatement(t, n);

    // First wrap the iterator argument
    Node placeholder = IR.empty();
    Node arg = n.getSecondChild();
    arg.replaceWith(placeholder);
    placeholder.replaceWith(functionContext.suspend(arg).srcrefTreeIfMissing(arg));

    Node body = n.getLastChild();
    checkState(body.isBlock()); // NOTE: IRFactory normalizes non-block `for` bodies
    body.replaceWith(placeholder);
    placeholder.replaceWith(
        IR.block(
            IR.exprResult(functionContext.resume().srcrefTreeIfMissing(arg)),
            IR.tryFinally(
                // Keep the original body nested, since it may shadow names declared in the head.
                headStatement != null ? IR.block(headStatement, body).srcref(body) : body,
                IR.block(IR.exprResult(functionContext.suspend().srcrefTreeIfMissing(arg))))));

    // Add resume call after for-await-of, including any labels: the labels must stay directly
    // attached to the loop, and `break label;` must still reach the resume call.
    while (parent.isLabel()) {
      n = parent;
      parent = n.getParent();
    }
    checkState(parent.isBlock(), parent);
    IR.exprResult(functionContext.resume().srcrefTreeIfMissing(arg)).insertAfter(n);
  }

  /**
   * If the head of the given {@code for await} loop is anything other than a plain name, replaces
   * it with a fresh constant and returns a statement that assigns that constant to the original
   * head. Otherwise returns null.
   */
  private @Nullable Node moveForAwaitHeadIntoStatement(NodeTraversal t, Node forAwait) {
    Node head = forAwait.getFirstChild();
    if (head.isName() || (NodeUtil.isNameDeclaration(head) && head.getFirstChild().isName())) {
      return null;
    }
    Node value =
        astFactory.createNameWithUnknownType(
            FOR_AWAIT_VALUE + uniqueIdSupplier.getUniqueId(t.getInput()));
    value.putBooleanProp(Node.IS_CONSTANT_NAME, true);
    head.replaceWith(IR.declaration(value.cloneNode(), Token.CONST).srcrefTreeIfMissing(head));
    NodeUtil.addFeatureToScript(t.getCurrentScript(), Feature.CONST_DECLARATIONS, compiler);
    Node statement;
    if (NodeUtil.isNameDeclaration(head)) {
      // `const {a = f()} of ...` (the only child is a DESTRUCTURING_LHS without a value)
      Node pattern = head.getOnlyChild().getOnlyChild().detach();
      statement = IR.declaration(pattern, value, head.getToken());
    } else {
      // `o[k()] of ...` or `[a, b] of ...`
      statement = IR.exprResult(astFactory.createAssign(head, value));
    }
    return statement.srcrefTreeIfMissing(head);
  }

  void instrumentTry(Node n, FunctionContext functionContext) {
    // Prepend an empty resume call (ᵃᶜresume()) to each catch or finally block that may be entered
    // after a reentrance (see markBlocksToResume).
    Node catchWrapper = n.getSecondChild();
    if (catchWrapper.hasChildren()) {
      maybeAddResume(catchWrapper.getFirstChild().getSecondChild(), functionContext);
    }
    if (n.hasXChildren(3)) {
      maybeAddResume(n.getLastChild(), functionContext);
    }
  }

  private void maybeAddResume(Node block, FunctionContext functionContext) {
    checkState(block.isBlock(), block);
    if (blocksNeedingResume.remove(block)) {
      block.addChildToFront(IR.exprResult(functionContext.resume().srcrefTreeIfMissing(block)));
    }
  }

  /**
   * Marks every catch or finally block that needs a {@code ᵃᶜresume()} call because it may be
   * entered after the given reentrance suspends without its {@code ᵃᶜresume(...)} wrapper having
   * run.
   *
   * <p>A reentrance in a {@code try} block marks that {@code try}'s {@code catch} block (if no
   * inner handler has already resumed on throw) as well as its {@code finally} block, if any: an
   * abrupt {@code return} or {@code break} completion (such as {@code generator.return()} at a
   * {@code yield}, or returning out of a {@code for await} loop) skips {@code catch} and enters
   * {@code finally} directly. For the same reason, walking continues through all enclosing {@code
   * try} statements up to the function boundary to mark every outer {@code finally} block (and the
   * first unhandled outer {@code catch} block when a reentrance in a {@code catch} or {@code
   * finally} block has no inner handler).
   */
  private void markBlocksToResume(Node n, FunctionContext functionContext) {
    boolean needsCatchResume = true;
    for (Node child = n, parent = n.getParent();
        parent != null && !child.isFunction();
        child = parent, parent = parent.getParent()) {
      if (!parent.isTry()) {
        continue;
      }
      Node catchWrapper = parent.getSecondChild();
      if (child.isFirstChildOf(parent)) {
        if (needsCatchResume && catchWrapper.hasChildren()) {
          markBlockForResume(
              catchWrapper.getFirstChild().getSecondChild(), parent, functionContext);
          needsCatchResume = false;
        }
        if (parent.hasXChildren(3)) {
          markBlockForResume(parent.getLastChild(), parent, functionContext);
          needsCatchResume = false;
        }
      } else if (child == catchWrapper) {
        if (parent.hasXChildren(3)) {
          markBlockForResume(parent.getLastChild(), parent, functionContext);
          needsCatchResume = false;
        }
      }
    }
  }

  private void markBlockForResume(Node block, Node tryNode, FunctionContext functionContext) {
    blocksNeedingResume.add(block);
    needsInstrumentation.put(tryNode, functionContext);
  }

  void instrumentGeneratorFunction(NodeTraversal t, Node f, FunctionContext functionContext) {
    // If a function is completely empty then there's no need to instrument it
    // because there's nothing within that can observe the state of any variables.
    if (!f.getLastChild().hasChildren()) {
      return;
    }
    // NOTE: if `f` is a generator _method_ then we need to be more careful.
    // Because generators are not allowed to be arrow functions, we need to
    // use the ThisAndArgumentsReferenceUpdater to extract any references to
    // those symbols within the vanilla IIFE generator.  But this doesn't help
    // with any references to `super`.  Instead, for methods we have a clear
    // method body and can move the generator body into a newly synthesized
    // method that we can directly.  If "arguments" is used, then we need to
    // call it with .apply and forward the arguments.  This is dangerous for
    // certain methods that might be collapsed (e.g. static methods), so we
    // only do when necessary (i.e. `super` is used), which corresponds to a
    // known-safe case (since `super` can't be collapsed).
    if (hasSuper.contains(f)) {
      instrumentGeneratorMethod(t, f, functionContext);
      return;
    }

    // Turn the generator into an ordinary function with an IIFE generator
    f.setIsGeneratorFunction(false);
    Node generatorBody = f.getLastChild().detach();
    Node inner = astFactory.createEmptyGeneratorFunction(AstFactory.type(f));

    if (f.isAsyncFunction()) {
      f.setIsAsyncFunction(false);
      inner.setIsAsyncFunction(true);
    }
    inner.getLastChild().replaceWith(generatorBody);

    generatorBody = addFinallySuspend(generatorBody, functionContext);
    generatorBody.addChildToFront(IR.exprResult(functionContext.resume()));
    Node newOuterBody =
        IR.block(
            createFactorySuspendCall(functionContext.factoryName()),
            IR.returnNode(astFactory.createCallWithUnknownType(inner)));
    addSuspendResumeVarsAfter(newOuterBody.getFirstChild(), functionContext);
    f.addChildToBack(newOuterBody.srcrefTreeIfMissing(generatorBody));

    // NOTE: if the IIFE generator refers to `this` or `arguments` then we need to extract these
    // references into local variables.
    ThisAndArgumentsContext thisContext =
        new ThisAndArgumentsContext(
            newOuterBody, false, uniqueIdSupplier.getUniqueId(t.getInput()));
    ThisAndArgumentsReferenceUpdater updater =
        new ThisAndArgumentsReferenceUpdater(compiler, thisContext, astFactory);
    NodeTraversal.traverse(compiler, generatorBody, updater);
    // Check the context to see if we found this or arguments.
    thisContext.addVarDeclarations(compiler, astFactory, t.getCurrentScript());

    compiler.reportChangeToChangeScope(f);
    compiler.reportChangeToChangeScope(inner);
    // Instrumentation may move functions into a new nested scope.
    NodeUtil.addFeatureToScript(
        t.getCurrentScript(), Feature.BLOCK_SCOPED_FUNCTION_DECLARATION, compiler);
  }

  void instrumentGeneratorMethod(NodeTraversal t, Node f, FunctionContext functionContext) {
    // This requires special handling compared to ordinary generator functions because
    // it may reference `super`, which would break in a vanilla IIFE.  Instead, copy the
    // body to a new method with the same parameters, plus one or two more for the
    // context and possibly `arguments`.

    // Specifically:
    //     *m(a, {b: c=1}, d=2, ...e) { ... }
    // would become
    //     *m$jscomp$123(ᵃᶜfactory, a, {b: c=1}, d=2, ...e) {
    //       var ᵃᶜsuspend = ᵃᶜfactory();
    //       var ᵃᶜresume = ᵃᶜfactory(1);
    //       try { ... } finally { ᵃᶜsuspend(); }
    //     }
    //     m(a, $jscomp$0, d, ...e) {
    //       const ᵃᶜfactory = $jscomp.asyncContextStart();
    //       return this.m$jscomp$123(ᵃᶜfactory, a, $jscomp$0, d, ...e);
    //     }
    // If the function refers to `arguments`, then an additional
    // `ᵃᶜarguments` parameter is added to the synthesized method after
    // the context argument.

    String innerMethodName =
        (f.getParent().isMemberFunctionDef() ? f.getParent().getString() : "")
            + "$jscomp$"
            + uniqueIdSupplier.getUniqueId(t.getInput());
    Node outerParams = f.getSecondChild();
    Node innerParams = outerParams.cloneTree();

    // Add the ᵃᶜfactory parameter to the front of the inner parameter list
    Node innerFactoryName = functionContext.factoryName();
    Node outerFactoryName =
        astFactory.createNameWithUnknownType(FACTORY + uniqueIdSupplier.getUniqueId(t.getInput()));
    innerParams.addChildToFront(innerFactoryName);
    AstFactory.Type unknownType = AstFactory.type(innerFactoryName);

    // Add a finally-suspend wrapper and an initial resume call around the original generator body
    // (which has already had its yields/awaits instrumented).
    Node generatorBody = addFinallySuspend(f.getLastChild(), functionContext);
    generatorBody.addChildToFront(IR.exprResult(functionContext.resume()));

    // Look for references to `arguments`.  If found, add an extra parameter to the inner method.
    // We need to save a reference to the parameter in order to replace it in the function call
    // arguments.
    Node argumentsParam = null;
    Node argumentsReference = null;
    // Default parameter initializers stay on the inner method, so they need renaming as well.
    ArgumentsRenamer renamer = new ArgumentsRenamer(t.getInput());
    NodeTraversal.traverse(compiler, innerParams, renamer);
    NodeTraversal.traverse(compiler, generatorBody, renamer);
    if (renamer.argumentsName != null) {
      argumentsReference = astFactory.createArgumentsReference();
      argumentsParam =
          astFactory.createName(renamer.argumentsName, AstFactory.type(argumentsReference));
      argumentsParam.insertAfter(innerFactoryName);
    }

    // Detach the generator body and replace it with a new empty block.  We'll fill the empty block
    // later, and will insert the instrumented generator body into the new inner method.
    Node outerBody = IR.block();
    generatorBody.replaceWith(outerBody);

    // Build the call to the inner method.  Iterate over innerParams to build up the arguments list,
    // replacing any non-simple arguments with simple names.
    Node innerCall =
        astFactory.createCallWithUnknownType(
            astFactory.createGetProp(
                astFactory.createThis(unknownType), innerMethodName, AstFactory.type(f)));
    // Copy the context parameter.
    Node innerParam = innerParams.getFirstChild();
    innerCall.addChildToBack(outerFactoryName.cloneTree());
    innerParam = innerParam.getNext();
    // Copy the arguments parameter if it's there.
    if (innerParam != null && innerParam == argumentsParam) {
      innerCall.addChildToBack(argumentsReference);
    }
    // Copy the remaining parameters.
    for (Node outerParam = outerParams.getFirstChild();
        outerParam != null;
        outerParam = outerParam.getNext()) {
      ArgParamPair argParamPair = simplifyParameter(outerParam.cloneTree(), t);
      outerParam.replaceWith(outerParam = argParamPair.parameter);
      innerCall.addChildToBack(argParamPair.argument);
    }

    // Make a new inner method with the instrumented generator body, and insert it after the
    // original method.
    Node newInnerMethod =
        astFactory.createFunction("", innerParams, generatorBody, AstFactory.type(f));
    IR.memberFunctionDef(innerMethodName, newInnerMethod).insertAfter(f.getParent());
    newInnerMethod.getFirstChild().makeNonIndexable();

    // Move the async/generator flags from the original method to the new one.
    newInnerMethod.setIsAsyncFunction(f.isAsyncFunction());
    newInnerMethod.setIsGeneratorFunction(true);
    f.setIsGeneratorFunction(false);
    f.setIsAsyncFunction(false);

    // Copy static and/or @nocollapse from the parent (member_function_def) node.
    Node fp = f.getParent();
    Node np = newInnerMethod.getParent();
    np.setStaticMember(fp.isStaticMember());
    JSDocInfo jsdoc = fp.getJSDocInfo();
    if (jsdoc != null) {
      var builder = JSDocInfo.builder();
      if (jsdoc.isNoCollapse()) {
        builder.recordNoCollapse();
      }
      if (jsdoc.isNoInline()) {
        builder.recordNoInline();
      }
      np.setJSDocInfo(builder.build());
    }

    // Populate the outer (non-generator) method body with an start() and call to the inner method.
    outerBody.addChildToBack(createFactorySuspendCall(outerFactoryName));
    addSuspendResumeVarsAtStartOf(generatorBody, innerFactoryName, functionContext);
    outerBody.addChildToBack(IR.returnNode(innerCall));

    // Various cleanups
    f.srcrefTreeIfMissing(f);
    newInnerMethod.getParent().srcrefTreeIfMissing(f);
    NodeUtil.addFeatureToScript(t.getCurrentScript(), Feature.MEMBER_DECLARATIONS, compiler);
    compiler.reportChangeToChangeScope(f);
    compiler.reportChangeToChangeScope(newInnerMethod);
    compiler.reportChangeToEnclosingScope(f.getParent());
    // Instrumentation may move functions into a new nested scope.
    NodeUtil.addFeatureToScript(
        t.getCurrentScript(), Feature.BLOCK_SCOPED_FUNCTION_DECLARATION, compiler);
  }

  private ArgParamPair simplifyParameter(Node param, NodeTraversal t) {
    if (param.isRest()) {
      // Replace REST with SPREAD.  For arguments, we know it has to be ITER_REST and ITER_SPREAD.
      NodeUtil.addFeatureToScript(t.getCurrentScript(), Feature.SPREAD_EXPRESSIONS, compiler);
      Node paramElement = param.removeFirstChild();
      ArgParamPair simplified = simplifyParameter(paramElement, t);
      return new ArgParamPair(
          IR.iterSpread(simplified.argument).srcrefTreeIfMissing(param),
          IR.iterRest(simplified.parameter).srcrefTreeIfMissing(param));
    } else if (param.isDefaultValue()) {
      // Ignore any initializers; replace with just the name.
      return simplifyParameter(param.removeFirstChild(), t);
    } else if (param.isArrayPattern() || param.isObjectPattern()) {
      // Replace destructuring patterns with a synthesized name.
      Node newParam =
          astFactory
              .createName(
                  "$jscomp$param$" + uniqueIdSupplier.getUniqueId(t.getInput()),
                  AstFactory.type(param))
              .srcrefTreeIfMissing(param);
      return new ArgParamPair(newParam.cloneTree(), newParam);
    } else if (param.isName()) {
      // Replace destructuring patterns with a synthesized name.
      Node newParam =
          astFactory
              .createName(
                  param.getString() + "$jscomp$param$" + uniqueIdSupplier.getUniqueId(t.getInput()),
                  AstFactory.type(param))
              .srcrefTreeIfMissing(param);
      return new ArgParamPair(newParam.cloneTree(), newParam);
    }
    throw new IllegalStateException("Unexpected parameter: " + param);
  }

  private static class ArgParamPair {
    final Node argument;
    final Node parameter;

    ArgParamPair(Node argument, Node parameter) {
      this.argument = argument;
      this.parameter = parameter;
    }
  }

  // Renames all instances of `arguments` with a new unique name.
  private class ArgumentsRenamer implements NodeTraversal.Callback {
    // NOTE: innerParams is detached when traversed, so the input can't come from the traversal.
    private final CompilerInput input;
    String argumentsName = null;

    ArgumentsRenamer(CompilerInput input) {
      this.input = input;
    }

    @Override
    public boolean shouldTraverse(NodeTraversal t, Node n, @Nullable Node parent) {
      return !n.isFunction() || n.isArrowFunction();
    }

    @Override
    public void visit(NodeTraversal t, Node n, @Nullable Node parent) {
      if (n.isName() && n.getString().equals("arguments")) {
        if (argumentsName == null) {
          argumentsName = "$jscomp$arguments$" + uniqueIdSupplier.getUniqueId(input);
        }
        n.setString(argumentsName);
        if (compiler.getOptions().preservesDetailedSourceInfo()) {
          n.setOriginalName("arguments");
        }
        n.makeNonIndexable();
        n.putBooleanProp(Node.IS_CONSTANT_NAME, true);
      }
    }
  }

  /**
   * Given an async function node, instrument it by wrapping the body in a try-finally and adding an
   * "start" call to the front.
   */
  void instrumentAsyncFunction(Node f, CompilerInput input, FunctionContext functionContext) {
    // Add a variable to the front of the body
    Node block = f.getLastChild();
    Node newBlock = addFinallySuspend(block, functionContext);
    newBlock.addChildToFront(
        createFactoryCall(functionContext.factoryName).srcrefTreeIfMissing(newBlock));
    addSuspendResumeVarsAfter(newBlock.getFirstChild(), functionContext);
    compiler.reportChangeToChangeScope(f);

    // TODO(sdh): Need to instrument async functions for unhandled rejections.
    // Ideally this would happen after devirtualization and then we can extract a
    // helper function to call rather than making a new closure.  Would also be nice
    // to not even bother with it if we're not worrying about that case.
  }

  /**
   * Replace a function body with a new body containing only try (original body) finally (suspend).
   */
  Node addFinallySuspend(Node block, FunctionContext functionContext) {
    Node placeholder = IR.empty();
    block.replaceWith(placeholder);
    Node finallyBlock = IR.block(IR.exprResult(functionContext.suspend()));
    Node newBlock = IR.block(IR.tryFinally(block, finallyBlock)).srcrefTreeIfMissing(block);
    placeholder.replaceWith(newBlock);
    return newBlock;
  }

  private void addSuspendResumeVarsAfter(Node node, FunctionContext functionContext) {
    // var ᵃᶜsuspend = ᵃᶜfactory();
    // var ᵃᶜresume = ᵃᶜfactory(1);
    Node resumeCall =
        astFactory.createCallWithUnknownType(
            functionContext.factoryName.cloneNode(), astFactory.createNumber(1));
    IR.var(functionContext.resumeName, resumeCall).srcrefTreeIfMissing(node).insertAfter(node);
    Node suspendCall =
        astFactory.createCallWithUnknownType(functionContext.factoryName.cloneNode());
    IR.var(functionContext.suspendName, suspendCall).srcrefTreeIfMissing(node).insertAfter(node);
  }

  private void addSuspendResumeVarsAtStartOf(
      Node node, Node factoryName, FunctionContext functionContext) {
    // var ᵃᶜsuspend = ᵃᶜfactory();
    // var ᵃᶜresume = ᵃᶜfactory(1);
    Node resumeCall =
        astFactory.createCallWithUnknownType(factoryName.cloneNode(), astFactory.createNumber(1));
    node.addChildToFront(IR.var(functionContext.resumeName, resumeCall).srcrefTreeIfMissing(node));
    Node suspendCall = astFactory.createCallWithUnknownType(factoryName.cloneNode());
    node.addChildToFront(
        IR.var(functionContext.suspendName, suspendCall).srcrefTreeIfMissing(node));
  }

  private static Node createVar(Node name, Node value) {
    return IR.var(name, value);
  }

  /** Creates a statement {@code const ᵃᶜfactory = $jscomp$asyncContextStart();}. */
  private Node createFactoryCall(Node factoryName, Node... arg) {
    Node call =
        astFactory.createCallWithUnknownType(astFactory.createQNameWithUnknownType(start), arg);
    return createVar(factoryName, call);
  }

  /** Creates a statement {@code const ᵃᶜfactory = $jscomp$asyncContextStart(1);}. */
  private Node createFactorySuspendCall(Node factoryName) {
    return createFactoryCall(factoryName, astFactory.createNumber(1));
  }

  private record FunctionContext(
      String uniqueSuffix,
      Node suspendName,
      Node resumeName,
      Node factoryName,
      AstFactory astFactory) {

    /** Creates an empty suspend call: {@code ᵃᶜsuspend()}. */
    Node suspend() {
      return astFactory.createCall(suspendName.cloneNode(), AstFactory.type(suspendName));
    }

    /** Wraps the given node in a suspend call: {@code ᵃᶜsuspend(NODE)}. */
    Node suspend(Node inner) {
      return astFactory.createCall(suspendName.cloneNode(), AstFactory.type(inner), inner);
    }

    /** Creates an empty resume call: {@code ᵃᶜresume()}. */
    Node resume() {
      return astFactory.createCall(resumeName.cloneNode(), AstFactory.type(resumeName));
    }

    /** Wraps the given node in a resume call: {@code ᵃᶜresume(NODE)}. */
    Node resume(Node inner) {
      return astFactory.createCall(resumeName.cloneNode(), AstFactory.type(inner), inner);
    }
  }

  private FunctionContext createNewFunctionContext(CompilerInput input) {
    String uniqueSuffix = uniqueIdSupplier.getUniqueId(input);
    // Creates a unique name, prefixed with `ᵃᶜsuspend`
    Node suspendNode = astFactory.createNameWithUnknownType(SUSPEND + uniqueSuffix);

    // Creates a unique name, prefixed with `ᵃᶜresume`
    Node resumeNode = astFactory.createNameWithUnknownType(RESUME + uniqueSuffix);

    // Creates a unique name, prefixed with `ᵃᶜfactory`
    Node factoryName = astFactory.createNameWithUnknownType(FACTORY + uniqueSuffix);

    return new FunctionContext(uniqueSuffix, suspendNode, resumeNode, factoryName, astFactory);
  }
}
