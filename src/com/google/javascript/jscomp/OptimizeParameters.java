/*
 * Copyright 2009 The Closure Compiler Authors.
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

import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static java.lang.Math.max;
import static java.lang.Math.min;

import com.google.common.base.Preconditions;
import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.ImmutableCollection;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.javascript.jscomp.AbstractCompiler.LifeCycleStage;
import com.google.javascript.jscomp.OptimizeCalls.ReferenceMap;
import com.google.javascript.jscomp.diagnostic.LogFile;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.RhinoStringPool;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * Optimize function calls and function signatures.
 *
 * <ul>
 *   <li>Removes optional parameters if no caller specifies it as argument.
 *   <li>Removes arguments at call site to function that ignores the parameter.
 *   <li>Inline a parameter if the function is always called with that constant.
 *   <li>Removes trailing `undefined` values if the callee doesn't query `arguments` or have a rest
 *       parameter
 * </ul>
 */
class OptimizeParameters implements CompilerPass, OptimizeCalls.CallGraphCompilerPass {
  private static final String ARGUMENTS = RhinoStringPool.addOrGet("arguments");

  private final AbstractCompiler compiler;
  private final AstAnalyzer astAnalyzer;
  private Scope globalScope;

  // Allocated & cleaned up by process()
  private @Nullable LogFile decisionsLog;

  OptimizeParameters(AbstractCompiler compiler) {
    this.compiler = checkNotNull(compiler);
    this.astAnalyzer = compiler.getAstAnalyzer();
  }

  @Override
  public void process(Node externs, Node root) {
    checkState(compiler.getLifeCycleStage() == LifeCycleStage.NORMALIZED);

    OptimizeCalls.builder()
        .setCompiler(compiler)
        .setConsiderExterns(false)
        .addPass(this)
        .build()
        .process(externs, root);
  }

  @Override
  public void process(Node externs, Node root, ReferenceMap refMap) {
    try (LogFile decisionsLog =
        compiler.createOrReopenIndexedLog(this.getClass(), "decisions.log")) {
      // Save the LogFile into a field to avoid bucket-brigade passing it through a bunch of methods
      this.decisionsLog = decisionsLog;
      this.globalScope = refMap.getGlobalScope();

      // Find all function nodes that are possible candidates for parameter removal.
      List<ArrayList<Node>> toOptimize = new ArrayList<>();

      for (Map.Entry<String, ArrayList<Node>> entry : refMap.getNameReferences()) {
        String key = entry.getKey();
        ArrayList<Node> refs = entry.getValue();
        final CandidateAnalysis candidateAnalysis = analyzeCandidateName(key, refs);
        if (candidateAnalysis.shouldConvertTaggedTemplateLiterals()) {
          candidateAnalysis.convertTaggedTemplateLiterals();
        }
        if (candidateAnalysis.isSafeToOptimize()) {
          toOptimize.add(refs);
        }
      }

      for (Map.Entry<String, ArrayList<Node>> entry : refMap.getPropReferences()) {
        String key = entry.getKey();
        ArrayList<Node> refs = entry.getValue();
        final CandidateAnalysis candidateAnalysis = analyzeCandidateProperty(key, refs);
        if (candidateAnalysis.shouldConvertTaggedTemplateLiterals()) {
          candidateAnalysis.convertTaggedTemplateLiterals();
        }
        if (candidateAnalysis.isSafeToOptimize()) {
          toOptimize.add(refs);
        }
      }

      // NOTE: The optimization that are perform must be careful to keep the
      // ReferenceMap in a consistent state. They should be careful to not
      // remove or add global references without update the reference map.
      // While adding references to the map is O(1), removing references
      // O(n) where (n) is the number of references.
      //
      // So the most transformative pass should be last. So:
      //
      // - Removing parameters not provided by any call-site only
      // moves the name and default values from the parameter list to the
      // functions' bodies, so no updates are needed if the same node
      // are reused.
      //
      // - Moving parameters that are provided the same value by every
      // call-site to the function bodies, is currently limited to cases
      // where there are only one function definition, so no updates
      // are needed if the same nodes are reused.
      //
      // - Removing parameters that are unreferenced from call-sites, may
      // remove references, as it is run last.

      for (ArrayList<Node> refs : toOptimize) {
        tryEliminateOptionalArgs(refs);
      }

      for (ArrayList<Node> refs : toOptimize) {
        tryEliminateConstantArgs(refs);
      }

      // tryEliminateUnusedArgs may mutate
      UnusedParameterOptimizer optimizer = new UnusedParameterOptimizer();
      for (ArrayList<Node> refs : toOptimize) {
        optimizer.tryEliminateUnusedArgs(refs);
      }
      optimizer.applyChanges();
    } finally {
      this.decisionsLog = null;
    }
  }

  class UnusedParameterOptimizer {
    final List<Node> toRemove = new ArrayList<>();
    final List<Node> toReplaceWithZero = new ArrayList<>();

    /**
     * Attempt to eliminate unused parameters by removing them from both the call sites and the
     * function definitions.
     *
     * <p>An unused first parameter: function foo(a, b) {use(b);} foo(1,2); foo(1,3) becomes
     * function foo(b) {use(b);} foo(2); foo(3);
     *
     * @param refs A list of references to the symbol (name or property) as vetted by
     *     #analyzeCandidate.
     */
    void tryEliminateUnusedArgs(ArrayList<Node> refs) {
      // An argument is unused if its position is greater than the number of declared parameters
      // or if it marked as unused.
      ImmutableListMultimap<Node, Node> fns = ReferenceMap.getFunctionNodes(refs);
      Preconditions.checkState(!fns.isEmpty());

      // Examine all function definitions that are ever assigned to the symbol to determine:
      // 1. Which formal parameter positions are used by at least one of the definitions?
      // 2. What is the largest number of formal parameters across all of the functions?
      // 3. The lowest formal parameter position that contains a rest parameter that is used.
      // e.g.
      // foo = function(used0, unused1, ...usedRest) {}
      // foo = function(unused0, ...unusedRest) {}
      // In this case maxFormalsCount = 3, lowestUsedRest = 2, and used = { 0, 2 }
      int maxFormalsCount = 0;
      int lowestUsedRest = Integer.MAX_VALUE;
      BitSet used = new BitSet();
      for (Node fn : fns.values()) {
        Node paramList = NodeUtil.getFunctionParameters(fn);
        int index = -1;
        for (Node c = paramList.getFirstChild(); c != null; c = c.getNext()) {
          index++;
          if (!c.isUnusedParameter()) {
            used.set(index);
            if (c.isRest()) {
              lowestUsedRest = min(lowestUsedRest, index);
              if (lowestUsedRest == 0) {
                // don't bother doing anything more, all the parameters are used.
                return;
              }
            }
          }
        }

        maxFormalsCount = max(maxFormalsCount, index + 1);
      }

      // every argument slot after the earliest rest is used
      if (lowestUsedRest < maxFormalsCount) {
        used.set(lowestUsedRest, maxFormalsCount);
      }

      BitSet unused = ((BitSet) used.clone());
      unused.flip(0, maxFormalsCount);

      // If was a used "rest" declaration, there are no trailing parameters to remove, so
      // bail out now if there are no unused formals.
      if (lowestUsedRest < maxFormalsCount && unused.cardinality() == 0) {
        return;
      }

      // NOTE: RemoveUnusedCode removes any trailing unused formals, so we don't need to
      // do for that case.

      BitSet unremovable = ((BitSet) used.clone());

      // A parameter is removable from a call-site if the parameter value
      // has no side-effects. If all call-sites can be updated, the
      // parameter can be removed from the function definitions.
      // Regardless, the side-effect free values can still be replaced
      // with a simpler expression.

      // 3 values determine the range of removable parameters:
      // the number of formal parameters, the unused parameters bitset,
      // and the position of a used rest parameter (if any).

      // - If the parameter index is higher >= the "rest", it
      // is not a candidate, otherwise if it is in bitset or
      // the greater than the declared formals.

      // To be removed, the candidate must be side-effect free.

      // If not all candidates can be removed, the removable
      // candidates are still removed if there are no following parameters.
      // If there are following parameters the removable candidates are
      // replaced with a literal zero instead.

      // Build a list of parameters to remove
      int lowestSpread = Integer.MAX_VALUE;
      for (Node n : refs) {
        if (ReferenceMap.isNormalOrOptChainCallOrNewTarget(n) && !alreadyRemoved(n)) {
          if (hasSpreadInFirstCallParam(n)) {
            // Bail: with spread in the first argument of .call, we know nothing about any of the
            // parameters, so bail out now.
            return;
          }
          Node param = ReferenceMap.getFirstArgumentForCallOrNewOrDotCall(n);
          int paramIndex = 0;
          while (param != null) {
            if (paramIndex >= maxFormalsCount) {
              break;
            }

            if (param.isSpread()) {
              lowestSpread = min(lowestSpread, paramIndex);
              break;
            }

            if (!unremovable.get(paramIndex) && astAnalyzer.mayHaveSideEffects(param)) {
              unremovable.set(paramIndex);
            }

            param = param.getNext();
            paramIndex++;
          }
        }
      }

      // Although, a spread prevents the removal of it and all following used slots, it doesn't
      // prevent the replacement of unused values from other call sites
      if (lowestSpread < maxFormalsCount) {
        unremovable.set(lowestSpread, maxFormalsCount);
      }

      // Only remove trailing parameters if there isn't a rest arguments in any of the
      // definition sites.
      int removeAllAfterIndex = Integer.MAX_VALUE;
      if (lowestUsedRest == Integer.MAX_VALUE) {
        removeAllAfterIndex = maxFormalsCount - 1;
      }

      for (Node n : refs) {
        if (ReferenceMap.isNormalOrOptChainCallOrNewTarget(n) && !alreadyRemoved(n)) {
          Node arg = ReferenceMap.getFirstArgumentForCallOrNewOrDotCall(n);
          recordRemovalCallArguments(
              lowestUsedRest, removeAllAfterIndex, unused, unremovable, arg, 0);
        }
      }

      for (Node fn : fns.values()) {
        Node paramList = NodeUtil.getFunctionParameters(fn);
        Node param = paramList.getFirstChild();
        removeUnusedFunctionParameters(unremovable, param, 0);
      }
    }

    /**
     * Either firstRestIndex will be MAX_VALUE or removeAllAfterIndex will be MAX_VALUE
     *
     * @param firstRestIndex The lowest index that might match a rest parameter
     * @param removeAllAfterIndex The index of the last known parameter, all arguments with higher
     *     indexes must be unused, but it won't be tracked in unused
     * @param unused All parameter indexes that are known to be unused by the callee
     * @param unremovable All parameter indexes that are used by a callee, or have defaults with
     *     side effects
     * @param arg The current argument being considered for removal
     * @param index The index of arg in the argument list
     * @return {true} if all arguments >= index have been removed.
     */
    boolean recordRemovalCallArguments(
        int firstRestIndex,
        int removeAllAfterIndex,
        BitSet unused,
        BitSet unremovable,
        Node arg,
        int index) {
      if (arg == null) {
        // base case
        return true;
      }

      if (index > removeAllAfterIndex) {
        return removeArgAndFollowing(arg);
      }

      if (arg.isSpread()) {
        // There is no meaningful "index" after a spread.
        return false;
      }

      boolean removedAllTrailing =
          recordRemovalCallArguments(
              firstRestIndex, removeAllAfterIndex, unused, unremovable, arg.getNext(), index + 1);
      if (index < firstRestIndex) {
        // An 'undefined' in trailing position calling a function that doesn't reference
        // `arguments` is removable, since the function will see an `undefined` value there
        // even if we remove it.
        boolean isRemovableTrailingUndefined = NodeUtil.isUndefined(arg) && removedAllTrailing;
        if (isRemovableTrailingUndefined && !astAnalyzer.mayHaveSideEffects(arg)) {
          toRemove.add(arg);
          return true;
        }

        if (unused.get(index)) {
          // If isRemovableTrailingUndefined is true, then we know the arg has side effects
          // otherwise we would have already returned above.
          boolean hasSideEffects =
              isRemovableTrailingUndefined || astAnalyzer.mayHaveSideEffects(arg);
          if (!hasSideEffects) {
            if (unremovable.get(index)) {
              recordReplaceWithZero(arg);
            } else {
              toRemove.add(arg);
              return removedAllTrailing;
            }
          } else {
            // If there is a comma operator with side effects on the first node, the
            // second node can be optimized knowing that the parameter is not used.
            removeFromCommaIfNoSideEffects(arg);
          }
        }
      }
      return false;
    }

    /** Replaces a no side-effect value in a comma operator recursively. */
    void removeFromCommaIfNoSideEffects(Node arg) {
      if (arg.isComma()) {
        Node secondChild = arg.getSecondChild();
        if (!astAnalyzer.mayHaveSideEffects(secondChild)) {
          recordReplaceWithZero(secondChild);
        } else {
          removeFromCommaIfNoSideEffects(secondChild);
        }
      }
    }

    /** Records node to be replaced with zero. */
    private void recordReplaceWithZero(Node arg) {
      if (!arg.isNumber() || arg.getDouble() != 0) {
        toReplaceWithZero.add(arg);
      }
    }

    /**
     * @return true if all following args were removed
     */
    boolean removeArgAndFollowing(Node arg) {
      if (arg != null) {
        boolean removedAll = removeArgAndFollowing(arg.getNext());
        if (!astAnalyzer.mayHaveSideEffects(arg)) {
          toRemove.add(arg);
          return removedAll;
        }
        return false;
      }
      return true;
    }

    void removeUnusedFunctionParameters(BitSet unremovable, Node param, int index) {
      if (param != null) {
        removeUnusedFunctionParameters(unremovable, param.getNext(), index + 1);
        if (!unremovable.get(index)) {
          checkState(param.isName()); // update for ES6
          // params are not otherwise referenceable.
          compiler.reportChangeToEnclosingScope(param);
          param.detach();
        }
      }
    }

    /** Applies optimizations to all previously marked nodes. */
    public void applyChanges() {
      for (Node n : toRemove) {
        // Don't remove any nodes twice since doing so would violate change reporting constraints.
        if (alreadyRemoved(n)) {
          continue;
        }
        compiler.reportChangeToEnclosingScope(n);
        n.detach();
        NodeUtil.markFunctionsDeleted(n, compiler);
      }
      for (Node n : toReplaceWithZero) {
        Preconditions.checkState(!n.isNumber() || n.getDouble() != 0.0);
        // Don't remove any nodes twice since doing so would violate change reporting constraints.
        if (alreadyRemoved(n)) {
          continue;
        }
        compiler.reportChangeToEnclosingScope(n);
        n.replaceWith(IR.number(0).srcref(n));
        NodeUtil.markFunctionsDeleted(n, compiler);
      }
    }
  }

  private static boolean alreadyRemoved(Node n) {
    Node parent = n.getParent();
    while (parent != null) {
      n = parent;
      parent = n.getParent();
    }
    return !n.isRoot();
  }

  private CandidateAnalysis analyzeCandidateName(String key, ArrayList<Node> refs) {
    return analyzeCandidate("name", key, refs);
  }

  private CandidateAnalysis analyzeCandidateProperty(String key, ArrayList<Node> refs) {
    return analyzeCandidate("property", key, refs);
  }

  /**
   * A function is a candidate for parameter optimization if:
   *
   * <ul>
   *   <li>if all call sites are known (no aliasing)
   *   <li>if all definition sites are known (the possible values are known functions)
   *   <li>there is at least one definition
   *   <li>none of the calls are tagged template literals, OR the special first argument is unused
   * </ul>
   */
  private CandidateAnalysis analyzeCandidate(String refKind, String key, ArrayList<Node> refs) {
    CandidateAnalysisBuilder analysisBuilder = new CandidateAnalysisBuilder();
    if (!OptimizeCalls.mayBeOptimizableName(compiler, key)) {
      decisionsLog.log("%s\t%s\tnot an optimizable name", refKind, key);
      return analysisBuilder.setIsSafeToOptimize(false).build();
    }
    final ArrayList<Node> definitions = new ArrayList<>();
    boolean seenCandidateUse = false;
    for (Node n : refs) {
      // TODO(johnlenz): Determine what to do about ".constructor" references.
      // Currently classes that are super classes or have superclasses aren't optimized
      //
      // if (parent.isCall() && n != parent.getFirstChild() && isClassDefiningCall(parent)) {
      //   continue;
      // } else

      if (ReferenceMap.isNormalOrOptChainCallOrNewTarget(n)) {
        // TODO(johnlenz): filter .apply when we support it
        seenCandidateUse = true;
      } else if (n.getParent().isTaggedTemplateLit()) {
        analysisBuilder.addTaggedTemplateLiteral(n.getParent());
      } else if (isCandidateDefinition(n)) {
        definitions.add(n);
      } else if (!OptimizeCalls.isAllowedReference(n)) {
        if (decisionsLog.isLogging()) { // avoid build location string when not logging
          decisionsLog.log("%s\t%s\tnot an allowed reference: %s", refKind, key, n.getLocation());
        }
        // TODO(johnlenz): allow extends clauses.
        return analysisBuilder.setIsSafeToOptimize(false).build();
      }
    }
    if (definitions.isEmpty()) {
      decisionsLog.log("%s\t%s\tno definition found", refKind, key);
      return analysisBuilder.setIsSafeToOptimize(false).build();
    }
    if (!analysisBuilder.taggedTemplateLiterals.isEmpty()) {
      final ImmutableCollection<Node> functionNodes =
          ReferenceMap.getFunctionNodes(definitions).values();

      for (Node functionNode : functionNodes) {
        final Node firstParam = NodeUtil.getFunctionParameters(functionNode).getFirstChild();
        if (firstParam != null && !firstParam.isUnusedParameter()) {
          decisionsLog.log(
              "%s\t%s\twill not optimize parameters for tagged template literals", refKind, key);
          return analysisBuilder.setIsSafeToOptimize(false).build();
        }
      }
      decisionsLog.log(
          "%s\t%s\t%s",
          refKind,
          key,
          "first param is unused, so we will convert tagged template literals to normal calls");
      seenCandidateUse = true;
    }

    if (!seenCandidateUse) {
      decisionsLog.log("%s\t%s\tno usage found", refKind, key);
      return analysisBuilder.setIsSafeToOptimize(false).build();
    }
    return analysisBuilder.setIsSafeToOptimize(true).build();
  }

  /** Results of analyzing a candidate function's definition and references. */
  class CandidateAnalysis {
    private final ArrayList<Node> taggedTemplateLiterals;
    private final boolean isSafeToOptimize;

    CandidateAnalysis(CandidateAnalysisBuilder builder) {
      this.taggedTemplateLiterals = builder.taggedTemplateLiterals;
      this.isSafeToOptimize = builder.isSafeToOptimize;
    }

    boolean shouldConvertTaggedTemplateLiterals() {
      return !taggedTemplateLiterals.isEmpty() && isSafeToOptimize;
    }

    void convertTaggedTemplateLiterals() {
      for (Node taggedTemplateLiteral : taggedTemplateLiterals) {
        convertTaggedTemplateLiteralToNormalCall(taggedTemplateLiteral);
      }
      taggedTemplateLiterals.clear();
    }

    boolean isSafeToOptimize() {
      return isSafeToOptimize && taggedTemplateLiterals.isEmpty();
    }
  }

  /** Builder class for CandidateAnalysis. */
  class CandidateAnalysisBuilder {
    final ArrayList<Node> taggedTemplateLiterals = new ArrayList<>();
    boolean isSafeToOptimize = false;

    @CanIgnoreReturnValue
    CandidateAnalysisBuilder setIsSafeToOptimize(boolean isSafeToOptimize) {
      this.isSafeToOptimize = isSafeToOptimize;
      return this;
    }

    @CanIgnoreReturnValue
    CandidateAnalysisBuilder addTaggedTemplateLiteral(Node ttlNode) {
      taggedTemplateLiterals.add(ttlNode);
      return this;
    }

    CandidateAnalysis build() {
      return new CandidateAnalysis(this);
    }
  }

  /** Converts "tagFunction`template ${1} literal ${2}`" to `tagFunction([], 1, 2)`. */
  private void convertTaggedTemplateLiteralToNormalCall(Node ttlNode) {
    final Node callee = checkNotNull(ttlNode.getFirstChild());
    final Node templateLiteral = callee.getNext();
    final Node firstArg = IR.arraylit().srcref(templateLiteral);
    callee.detach();
    final Node callNode = IR.call(callee, firstArg).srcref(ttlNode);
    callNode.putBooleanProp(
        Node.FREE_CALL,
        ttlNode.getBooleanProp(Node.FREE_CALL) || !NodeUtil.isNormalOrOptChainGet(callee));
    for (Node tlChild = templateLiteral.getFirstChild();
        tlChild != null;
        tlChild = tlChild.getNext()) {
      if (tlChild.isTemplateLitSub()) {
        final Node arg = tlChild.getOnlyChild();
        arg.detach();
        callNode.addChildToBack(arg);
      }
    }
    ttlNode.replaceWith(callNode);
    compiler.reportChangeToEnclosingScope(callNode);
  }

  private boolean isCandidateDefinition(Node n) {
    Node parent = n.getParent();

    final Node functionExpr;
    if (parent.isFunction() && NodeUtil.isFunctionDeclaration(parent)) {
      functionExpr = parent;
    } else if (ReferenceMap.isSimpleAssignmentTarget(n)) {
      functionExpr = parent.getLastChild();
    } else if (n.isName() && n.hasChildren()) {
      functionExpr = n.getFirstChild();
    } else if (isClassMemberDefinition(n)) {
      functionExpr = n.getFirstChild();
    } else if (parent.isClass() && n.isFirstChildOf(parent)) {
      // allDefinitionsAreCandidateFunctions() understands classes and will check for
      // candidacy correctly.
      functionExpr = parent;
    } else {
      return false; // Couldn't find a function.
    }

    return allDefinitionsAreCandidateFunctions(functionExpr);
  }

  private boolean isClassMemberDefinition(Node n) {
    return n.isMemberFunctionDef() && n.getParent().isClassMembers();
  }

  /**
   * When class fields are set to RHS with side effects, the order of execution may be moved into
   * incorrect order if optimized in this pass. Example:
   *
   * <p>class C { field2 = alert(2);", constructor(a) {", use(a); } } var c = new C(alert(1));
   *
   * <p>would optimize to
   *
   * <p>class C { field2 = alert(2);", constructor(a) {", var a = alert(1) use(a); } } var c = new
   * C(alert(1));
   *
   * <p>which would mean alert(2) gets executed before alert(1) - this behavior is incorrect.
   *
   * <p>So, if there are any RHS side effects, we skip the optimization.
   */
  private boolean classContainsClassFieldWithRHSSideEffects(Node classNode) {
    Node classMembersNode = NodeUtil.getClassMembers(classNode);
    for (Node member = classMembersNode.getFirstChild();
        member != null;
        member = member.getNext()) {
      Node initializer = member.getLastChild();
      if (initializer != null
          && NodeUtil.isNonStaticClassFieldInitializer(initializer)
          && astAnalyzer.mayHaveSideEffects(initializer)) {
        return true;
      }
    }
    return false;
  }

  private boolean allDefinitionsAreCandidateFunctions(Node n) {
    switch (n.getToken()) {
      case CLASS -> {
        if (NodeUtil.isNamedClassExpression(n)) {
          // name creates an alias, making it hard to be sure we've seen all calls
          return false;
        } else {
          // `class NameNode {`
          // find the constructor
          Node constructorMemberFunctionDef = NodeUtil.getEs6ClassConstructorMemberFunctionDef(n);
          if (constructorMemberFunctionDef == null) {
            // unable to find the constructor
            // TODO(bradfordcsmith): Ideally we should find the parent class constructor.
            return false;
          } else if (classContainsClassFieldWithRHSSideEffects(n)) {
            return false;
          } else {
            Node functionNode = constructorMemberFunctionDef.getOnlyChild();
            // "arguments" can refer to all parameters or their count.
            return !NodeUtil.doesFunctionReferenceOwnArgumentsObject(functionNode)
                // In `function f(a, b = a) { ... }` it's very difficult to determine if `a` is
                // movable.
                && !mayReferenceParamBeforeBody(functionNode)
                // `/** @usedViaDotConstructor */ function f(a) {...}` means back off.
                && !isUsedViaDotConstructor(functionNode);
          }
        }
      }
      case FUNCTION -> {
        // Named function expression can refer to themselves,
        return !NodeUtil.isNamedFunctionExpression(n)
            // "arguments" can refer to all parameters or their count.
            && !NodeUtil.doesFunctionReferenceOwnArgumentsObject(n)
            // In `function f(a, b = a) { ... }` it's very difficult to determine if `a` is movable.
            && !mayReferenceParamBeforeBody(n)
            // Calling a generator evaluates default and destructuring parameters synchronously at
            // call time, while its body doesn't run until `.next()`.
            && !(n.isGeneratorFunction() && hasDefaultOrDestructuringParam(n))
            // `/** @usedViaDotConstructor */ function f(a) {...}` means back off.
            && !isUsedViaDotConstructor(n);
      }
      case CAST, COMMA -> {
        return allDefinitionsAreCandidateFunctions(n.getLastChild());
      }
      case HOOK -> {
        return allDefinitionsAreCandidateFunctions(n.getSecondChild())
            && allDefinitionsAreCandidateFunctions(n.getLastChild());
      }
      case OR, AND, COALESCE -> {
        return allDefinitionsAreCandidateFunctions(n.getFirstChild())
            && allDefinitionsAreCandidateFunctions(n.getLastChild());
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns true if the function is annotated with @usedViaDotConstructor
   *
   * <p>In this case we just back off on all parameter optimizations since we cannot detect which
   * parameters are used via calls through {@code .constructor}.
   */
  private static boolean isUsedViaDotConstructor(Node function) {
    var docInfo = NodeUtil.getBestJSDocInfo(function);
    return docInfo != null && docInfo.isUsedViaDotConstructor();
  }

  /**
   * Does the function use one of its parameters in code before the body?
   *
   * <p>Having that property is risky for inlining. Example `function f(a, b = a) { ... }`. We can't
   * trivially inline `a` in this case because the inlined var can't precede `b = a`.
   *
   * <p>This case is very rare so for now we just back-off completely. If it becomes more common, we
   * can tighten the detection of problematic cases, or back-off only for the dangerous params.
   */
  private static boolean mayReferenceParamBeforeBody(Node function) {
    Node paramList = function.getSecondChild();
    if (!paramList.hasChildren()) {
      return false; // Fast path; there can't possibly be back-refs.
    }

    ArrayListMultimap<String, Node> namesByNames = ArrayListMultimap.create();
    NodeUtil.visitPostOrder(
        paramList,
        (n) -> {
          if (n.isName()) {
            namesByNames.put(n.getString(), n);
          }
        });

    for (Collection<Node> names : namesByNames.asMap().values()) {
      if (names.size() == 1) {
        continue; // There can't be back-refs if there's only one ref.
      }

      for (Node name : names) {
        if (NodeUtil.isLValue(name)) {
          return true; // One ref is a definition, so the rest of might be back-refs.
        }
      }
    }

    return false;
  }

  /**
   * Returns whether the function declares any default or destructuring formal parameter (including
   * a destructuring rest parameter), whose evaluation may have side effects or throw.
   */
  private static boolean hasDefaultOrDestructuringParam(Node function) {
    Node paramList = NodeUtil.getFunctionParameters(function);
    for (Node param = paramList.getFirstChild(); param != null; param = param.getNext()) {
      if (param.isDefaultValue()) {
        return true;
      }
      Node target = param.isRest() ? param.getFirstChild() : param;
      if (target.isDestructuringPattern()) {
        return true;
      }
    }
    return false;
  }

  /** Removes any optional parameters if no callers specifies it as an argument. */
  private void tryEliminateOptionalArgs(ArrayList<Node> refs) {
    // Count the maximum number of arguments passed into this function all
    // all points of the program.
    int maxArgs = -1;

    for (Node n : refs) {
      if (ReferenceMap.isNormalOrOptChainCallOrNewTarget(n)) {
        if (hasSpreadInFirstCallParam(n)) {
          // Bail: with spread we must assume all parameters are used, don't waste
          // any more time.
          return;
        }
        int numArgs = 0;
        Node firstArg = ReferenceMap.getFirstArgumentForCallOrNewOrDotCall(n);
        for (Node c = firstArg; c != null; c = c.getNext()) {
          numArgs++;
          if (c.isSpread()) {
            // Bail: with spread we must assume all parameters are used, don't waste
            // any more time.
            return;
          }
        }

        if (numArgs > maxArgs) {
          maxArgs = numArgs;
        }
      }
    }

    for (Node fn : ReferenceMap.getFunctionNodes(refs).values()) {
      eliminateParamsAfter(fn, maxArgs);
    }
  }

  /**
   * Eliminate parameters if they are always constant.
   *
   * <p>function foo(a, b) {...} foo(1,2); foo(1,3) becomes function foo(b) { var a = 1 ... }
   * foo(2); foo(3);
   *
   * @param refs A list of references to the symbol (name or property) as vetted by
   *     #analyzeCandidate.
   */
  private void tryEliminateConstantArgs(ArrayList<Node> refs) {
    List<Parameter> parameters = findFixedArguments(refs);
    if (parameters == null) {
      return;
    }

    ImmutableListMultimap<Node, Node> fns = ReferenceMap.getFunctionNodes(refs);
    if (fns.size() > 1) {
      // TODO(johnlenz): support moving simple constants.
      // This requires cloning the tree and avoiding adding additional calls/definitions that will
      // invalidate the reference map
      return;
    }

    // Only one definition is currently supported.
    Node fn = Iterables.getOnlyElement(fns.values());

    boolean continueLooking = adjustForConstraints(fn, parameters);
    if (!continueLooking) {
      return;
    }

    // Found something to do, move the values from the call sites to the function definitions.
    for (Node n : refs) {
      if (ReferenceMap.isNormalOrOptChainCallOrNewTarget(n) && !alreadyRemoved(n)) {
        optimizeCallSite(parameters, n);
      }
    }

    optimizeFunctionDefinition(parameters, fn);
  }

  /**
   * @param refs A list of references to the symbol (name or property) as vetted by
   *     #analyzeCandidate.
   * @return A list of Parameter objects, in the declaration order, which represent potentially
   *     movable values fixed values from all call sites or null if there are no candidate values.
   */
  private @Nullable List<Parameter> findFixedArguments(ArrayList<Node> refs) {
    List<Parameter> parameters = new ArrayList<>();
    boolean firstCall = true;

    // Build a list of parameters to remove
    boolean continueLooking = false;
    for (Node n : refs) {
      if (ReferenceMap.isNormalOrOptChainCallOrNewTarget(n) && !alreadyRemoved(n)) {
        // Normally, we ignore the first parameter to a .call expression (the 'this' value)
        // but if it is a spread, we know nothing about any of the parameters, so bail out now.
        if (hasSpreadInFirstCallParam(n)) {
          continueLooking = false;
          break;
        }
        Node cur = ReferenceMap.getFirstArgumentForCallOrNewOrDotCall(n);
        if (firstCall) {
          // Use the first call to construct a list of parameter values of the
          // function.
          continueLooking = buildInitialParameterList(parameters, cur);
          firstCall = false;
        } else {
          // All the rest must match
          continueLooking = findFixedParameters(parameters, cur);
        }
        if (!continueLooking) {
          break;
        }
      }
    }

    return continueLooking ? parameters : null;
  }

  /**
   * Returns whether the target call is a {@code .call} expression whose first argument (the {@code
   * this} argument) is a spread element (e.g., {@code foo.call(...arr)}).
   *
   * <p>{@link ReferenceMap#getFirstArgumentForCallOrNewOrDotCall} skips the first argument to
   * {@code .call} (treating it as the {@code this} value) and callers inspect all subsequent
   * arguments, which correctly handles spread arguments in normal calls like {@code foo(p1,
   * ...args)} and {@code .call} invocations with an explicit this argument like {@code
   * foo.call(thisArg, p1, ...args)}. However, if the first argument to {@code .call} itself is a
   * spread (e.g., {@code foo.call(...arr)}), it spreads across both the {@code this} value and
   * subsequent formal parameter positions, so we cannot safely optimize any parameters.
   */
  private static boolean hasSpreadInFirstCallParam(Node n) {
    Node call = ReferenceMap.getCallOrNewNodeForTarget(n);
    if (NodeUtil.isFunctionObjectCall(call)) {
      Node firstDotCallParam = call.getSecondChild();
      return firstDotCallParam != null && firstDotCallParam.isSpread();
    }
    return false;
  }

  /**
   * Adjust the provided Parameter objects value created by #findFixedArguments for "rest" value and
   * side-effects which might prevent the motion of the parameters from the call sites to the
   * function body.
   *
   * @param parameters A list of Parameter objects summarizing all the call-sites and whether any of
   *     the parameters are fixed.
   * @return Whether there are any movable parameters.
   */
  private static boolean adjustForConstraints(Node fn, List<Parameter> parameters) {
    JSDocInfo info = NodeUtil.getBestJSDocInfo(fn);
    if (info != null && info.isNoInline()) {
      return false;
    }

    Node paramList = NodeUtil.getFunctionParameters(fn);
    Node lastFormal = paramList.getLastChild();
    int restIndex = Integer.MAX_VALUE;
    int lastNonRestFormal = paramList.getChildCount() - 1;
    Node formal = lastFormal;
    if (lastFormal != null && lastFormal.isRest()) {
      restIndex = lastNonRestFormal;
      lastNonRestFormal--;
      formal = formal.getPrevious();
    }

    // A parameter with side-effects can move if there are no following parameters
    // that can be affected.

    // A parameter can be moved if it can't be side-effected (a literal),
    // or there are no following side-effects, that aren't moved.

    boolean anyMovable = false;
    boolean seenUnmovableSideEffects = false;
    boolean seenUnmoveableSideEffected = false;
    boolean allRestValueRemovable = true;
    // Calling a generator evaluates its arguments immediately but doesn't run its body until the
    // first `.next()`, so only side-effect-free arguments that cannot be side-effected can move
    // into the body without changing when they are evaluated.
    boolean isGenerator = fn.isGeneratorFunction();
    for (int i = parameters.size() - 1; i >= 0; i--) {
      Parameter current = parameters.get(i);

      if (isGenerator && (current.hasSideEffects() || current.canBeSideEffected())) {
        current.shouldRemove = false;
      }

      // back-off for default values whose default value maybe needed.
      // TODO(johnlenz): handle used default
      if (i <= lastNonRestFormal) {
        if (formal.isDefaultValue() && current.mayBeUndefined) {
          current.shouldRemove = false;
        }
        formal = formal.getPrevious();
      }

      // Preserve side-effect ordering, don't move this parameter if:
      // * the current parameter has side-effects and a following
      // parameters that will not be move can be effected.
      // * the current parameter can be effected and a following
      // parameter that will not be moved has side-effects

      if (current.shouldRemove
          && ((seenUnmovableSideEffects && current.canBeSideEffected())
              || (seenUnmoveableSideEffected && current.hasSideEffects()))) {
        current.shouldRemove = false;
      }

      // If any values that are part of the rest cannot be moved to the function body,
      // then all the rest values must remain at the callsite.
      if (i >= restIndex) {
        if (allRestValueRemovable) {
          if (!current.shouldRemove) {
            anyMovable = false;
            allRestValueRemovable = false;
            // revisit the trailing params and remark them now that we know they are unremovable.
            for (int j = i + 1; j < parameters.size(); j++) {
              Parameter p = parameters.get(j);
              p.shouldRemove = false;
              if (p.canBeSideEffected) {
                seenUnmoveableSideEffected = true;
              }
              if (p.hasSideEffects) {
                seenUnmovableSideEffects = true;
              }
            }
          }
        } else {
          current.shouldRemove = false;
        }
      }

      if (current.shouldRemove) {
        anyMovable = true;
      } else {
        if (current.canBeSideEffected) {
          seenUnmoveableSideEffected = true;
        }

        if (current.hasSideEffects) {
          seenUnmovableSideEffects = true;
        }
      }
    }
    return anyMovable;
  }

  /**
   * Determine which parameters use the same expression.
   *
   * @return Whether any parameter was found that can be updated.
   */
  private boolean findFixedParameters(List<Parameter> parameters, Node cur) {
    boolean anyMovable = false;
    int index = 0;
    while (cur != null) {
      Parameter p;
      if (index >= parameters.size()) {
        p = new Parameter(cur, false);
        parameters.add(p);
        setParameterSideEffectInfo(p, cur);
      } else {
        p = parameters.get(index);
        if (p.shouldRemove()) {
          Node value = p.getArg();
          if (!cur.isEquivalentTo(value)) {
            p.setShouldRemove(false);
          } else {
            anyMovable = true;
          }
        }
        p.setHasSideEffects(p.hasSideEffects() || astAnalyzer.mayHaveSideEffects(cur));
        p.setCanBeSideEffected(p.canBeSideEffected() || NodeUtil.canBeSideEffected(cur));
      }
      // Back off optimizing arguments following spread
      if (cur.isSpread()) {
        break;
      }
      cur = cur.getNext();
      index++;
    }

    for (; index < parameters.size(); index++) {
      parameters.get(index).setShouldRemove(false);
    }

    return anyMovable;
  }

  /** @return Whether any parameter was movable. */
  private boolean buildInitialParameterList(List<Parameter> parameters, Node cur) {
    boolean anyMovable = false;
    while (cur != null) {
      boolean movable = isMovableValue(cur, globalScope);
      Parameter p = new Parameter(cur, movable);
      setParameterSideEffectInfo(p, cur);
      parameters.add(p);
      if (movable) {
        anyMovable = true;
      }
      // Back off optimizing arguments following spread
      if (cur.isSpread()) {
        break;
      }
      cur = cur.getNext();
    }
    return anyMovable;
  }

  private void setParameterSideEffectInfo(Parameter p, Node value) {
    p.setHasSideEffects(astAnalyzer.mayHaveSideEffects(value));
    p.setCanBeSideEffected(NodeUtil.canBeSideEffected(value));
    if (!value.isSpread()) {
      p.setMayBeUndefined(NodeUtil.mayBeUndefined(value));
    }
  }

  /** @return Whether the expression can be safely moved to another function in another scope. */
  private static boolean isMovableValue(Node n, Scope globalScope) {
    // Things that can change value or are inaccessible can't be moved, these
    // are "this", "arguments", local names, private names, and functions that
    // capture local values.
    switch (n.getToken()) {
      case AWAIT, YIELD, THIS, SUPER, ITER_SPREAD, OBJECT_SPREAD, NEW_TARGET, IMPORT_META -> {
        return false;
      }
      case FUNCTION -> {
        // Don't move function closures.
        // TODO(johnlenz): Closure that only contain global reference can be
        // moved.
        return false;
      }
      case GETPROP,
          OPTCHAIN_GETPROP,
          MEMBER_FUNCTION_DEF,
          MEMBER_FIELD_DEF,
          GETTER_DEF,
          SETTER_DEF -> {
        // A private name is valid only inside the body of the class that declares it.
        if (n.isPrivateIdentifier()) {
          return false;
        }
      }
      case NAME -> {
        // A private name (in `#x in obj`) is valid only inside the declaring class body.
        if (RhinoStringPool.uncheckedEquals(n.getString(), ARGUMENTS) || n.isPrivateIdentifier()) {
          return false;
        } else {
          // If it isn't in global scope, then it is in local scope.  This logic depends on
          // "Normalize" creating distinct local names.
          Var v = globalScope.getVar(n.getString());
          if (v == null) {
            return false;
          }
        }
      }
      default -> {}
    }

    for (Node c = n.getFirstChild(); c != null; c = c.getNext()) {
      if (!isMovableValue(c, globalScope)) {
        return false;
      }
    }
    return true;
  }

  private void optimizeFunctionDefinition(List<Parameter> parameters, Node fn) {
    Node paramList = NodeUtil.getFunctionParameters(fn);
    Node maybeRest = paramList.getLastChild();
    int lastParameter = parameters.size() - 1;
    if (maybeRest != null && maybeRest.isRest()) {
      int restIndex = paramList.getChildCount() - 1;
      // If the rest parameter is removable they all are.
      if (parameters.size() < restIndex
          || (restIndex < parameters.size() && parameters.get(restIndex).shouldRemove())) {
        Node value = IR.arraylit().srcref(maybeRest);
        for (int i = restIndex; i < parameters.size(); i++) {
          Parameter parameter = parameters.get(i);

          checkState(parameter.shouldRemove());
          value.addChildToBack(parameters.get(i).getArg());
        }
        maybeRest.detach();
        Node lhs = maybeRest.removeFirstChild();
        addRestVariableToFunction(fn, lhs, value);
      }

      // process the rest.
      lastParameter = min(parameters.size() - 1, restIndex - 1);
    }

    for (int i = lastParameter; i >= 0; i--) {
      Parameter parameter = parameters.get(i);
      if (parameter.shouldRemove()) {
        Node formalParam = NodeUtil.getArgumentForFunction(fn, i);
        if (formalParam != null) {
          formalParam.detach();
          if (formalParam.isDefaultValue()) {
            // Drop the default value as we should only get here if the default value isn't going
            // to be used.
            checkState(!parameter.mayBeUndefined);
            formalParam = formalParam.removeFirstChild();
          }
        }

        Node value = parameters.get(i).getArg();

        if (formalParam != null) {
          addVariableDeclarationToFunction(fn, formalParam, value);
        } else {
          // no formal param, just add the value to the function body. This is the case when the
          // parameter is unused in the function body; we can skip declaring it and simply adding
          // the argument value to the function body.
          addExpressionToFunction(fn, value);
        }
      }
    }
  }

  private void optimizeCallSite(List<Parameter> parameters, Node target) {
    Node call = ReferenceMap.getCallOrNewNodeForTarget(target);
    boolean callMayMutateArgs = call.mayMutateArguments();
    boolean callMayMutateGlobalsOrThrow = call.mayMutateGlobalStateOrThrow();

    for (int index = parameters.size() - 1; index >= 0; index--) {
      Parameter p = parameters.get(index);
      if (p.shouldRemove()) {
        eliminateCallTargetArgAt(target, index);

        // Inlining parameters into a function may cause the function call to newly mutate global
        // state if either
        //  1) the parameter itself mutates global state
        //  2) the function may mutate its arguments, and the argument being inlined is mutable.
        //     We're deliberately conservative here - possibly the argument being inlined is
        //     not global state or not mutated in practice - because it's difficult to test all
        //     the edge cases.
        if (!callMayMutateGlobalsOrThrow
            && (p.hasSideEffects() // case (1)
                || (callMayMutateArgs && !NodeUtil.isImmutableValue(p.getArg())))) { // case (2)
          callMayMutateGlobalsOrThrow = true;
          call.setSideEffectFlags(
              new Node.SideEffectFlags(call.getSideEffectFlags()).setMutatesGlobalState());
        }
      }
    }
  }

  /** Simple container class that keeps tracks of a parameter and whether it should be removed. */
  private static class Parameter {
    private final Node arg;
    private boolean shouldRemove;
    private boolean hasSideEffects;
    private boolean canBeSideEffected;
    private boolean mayBeUndefined;

    Parameter(Node arg, boolean shouldRemove) {
      this.shouldRemove = shouldRemove;
      this.arg = arg;
    }

    Node getArg() {
      return arg;
    }

    boolean shouldRemove() {
      return shouldRemove;
    }

    void setShouldRemove(boolean value) {
      shouldRemove = value;
    }

    void setHasSideEffects(boolean hasSideEffects) {
      this.hasSideEffects = hasSideEffects;
    }

    boolean hasSideEffects() {
      return hasSideEffects;
    }

    void setCanBeSideEffected(boolean canBeSideEffected) {
      this.canBeSideEffected = canBeSideEffected;
    }

    boolean canBeSideEffected() {
      return canBeSideEffected;
    }

    void setMayBeUndefined(boolean mayBeUndefined) {
      this.mayBeUndefined = mayBeUndefined;
    }

  }

  private void addRestVariableToFunction(Node function, Node lhs, Node value) {
    checkState(lhs.getParent() == null);
    addVariableDeclarationToFunction(function, lhs, value);
  }

  /**
   * Adds a variable to the function block after all hoisted functions.
   *
   * @param function A function node.
   * @param lhs The lhs expression.
   * @param value The initial value of the variable.
   */
  private void addVariableDeclarationToFunction(Node function, Node lhs, Node value) {
    checkState(value.getParent() == null, "Value must be detached");
    checkState(lhs != null, "formal parameter being declared must not be null");
    checkState(lhs.getParent() == null, "formal parameter being declared must be detached");
    List<Node> stmts = new ArrayList<>();
    if (lhs.isDestructuringPattern()) {
      rewriteDestructuringPattern(lhs, value, stmts);
    } else {
      stmts.add(NodeUtil.newVarNode(lhs, value));
    }
    insertStatements(function, stmts);
  }

  /** Adds an expression to the function block after all hoisted functions. */
  private void addExpressionToFunction(Node function, Node value) {
    List<Node> stmts = new ArrayList<>();
    stmts.add(IR.exprResult(value).srcref(value));
    insertStatements(function, stmts);
  }

  /**
   * Insert the statements at the beginning of the function body, but after any hoisted function
   * declarations so that the AST stays normalized.
   */
  private void insertStatements(Node function, List<Node> stmts) {
    if (stmts.isEmpty()) {
      return;
    }
    Node block = NodeUtil.getFunctionBody(function);
    Node insertionPoint = NodeUtil.getInsertionPointAfterAllInnerFunctionDeclarations(block);
    if (insertionPoint == null) {
      addStatementsToBack(block, stmts);
    } else {
      addStatementsBefore(insertionPoint, stmts);
    }
    compiler.reportChangeToEnclosingScope(stmts.get(0));
  }

  private void addStatementsToBack(Node block, List<Node> stmts) {
    for (Node stmt : stmts) {
      block.addChildToBack(stmt);
    }
  }

  private void addStatementsBefore(Node insertionPoint, List<Node> stmts) {
    for (Node item : Lists.reverse(stmts)) {
      item.insertBefore(insertionPoint);
    }
  }

  /** Removes all formal parameters starting at argIndex. */
  private void eliminateParamsAfter(Node fnNode, int argIndex) {
    Node formalArgPtr = NodeUtil.getFunctionParameters(fnNode).getFirstChild();
    while (argIndex != 0 && formalArgPtr != null) {
      formalArgPtr = formalArgPtr.getNext();
      argIndex--;
    }
    eliminateParamsAfter(fnNode, formalArgPtr);
  }

  private void eliminateParamsAfter(Node fnNode, Node formal) {
    if (formal != null) {
      // Keep the args in the same order, do the last first.
      eliminateParamsAfter(fnNode, formal.getNext());
      List<Node> stmts = new ArrayList<>();
      formal.detach();
      if (formal.isRest()) {
        checkState(formal.getNext() == null);
        Node lhs = formal.removeFirstChild();
        Node value = IR.arraylit().srcref(formal);
        addVariableDeclarationToFunction(fnNode, lhs, value);
      } else if (formal.isDefaultValue()) {
        Node lhs = formal.removeFirstChild();
        Node value = formal.getLastChild().detach();
        addVariableDeclarationToFunction(fnNode, lhs, value);
      } else if (formal.isDestructuringPattern()) {
        // Destructuring declarations must have an rhs.
        // NOTE: assigning undefined will cause an exception at runtime if this code is evaluated,
        // which matches the behavior of the input code. It's also possible this method will never
        // be evaluated at runtime. This pass jointly optimizes all methods with the same name.
        Node value = NodeUtil.newUndefinedNode(formal);
        rewriteDestructuringPattern(formal, value, stmts);
        insertStatements(fnNode, stmts);
      } else {
        stmts.add(IR.var(formal).srcrefIfMissing(formal));
        insertStatements(fnNode, stmts);
      }
    }
  }

  private void rewriteDestructuringPattern(
      Node destructuringPattern, Node value, List<Node> stmts) {
    checkState(destructuringPattern.isDestructuringPattern());
    checkState(
        !destructuringPattern.hasParent(), "Formal parameter must be detached for rewriting");

    NodeUtil.visitLhsNodesInDestructuringPattern(
        destructuringPattern,
        (name) -> {
          // Add a declaration outside the array pattern for the given name.
          checkState(
              name.isName(),
              // TODO(rishipal): Is this always true? What about var [{a}] = [{a:4}]; ?
              "lhs in destructuring declaration should be a simple name. (%s)",
              name);
          Node newName = IR.name(name.getString()).srcref(name);
          Node newVar = IR.var(newName).srcref(name);
          stmts.add(newVar);
        });
    Node expr =
        IR.exprResult(IR.assign(destructuringPattern, value).srcref(destructuringPattern))
            .srcref(destructuringPattern);
    stmts.add(expr);
  }

  /** Eliminates the parameter from a function call. */
  private void eliminateCallTargetArgAt(Node ref, int argIndex) {
    Node callArgNode = ReferenceMap.getArgumentForCallOrNewOrDotCall(ref, argIndex);
    if (callArgNode != null) {
      NodeUtil.deleteNode(callArgNode, compiler);
    }
  }
}
