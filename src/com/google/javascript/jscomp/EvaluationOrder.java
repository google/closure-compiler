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

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.collect.ImmutableMap;
import com.google.javascript.rhino.Node;
import org.jspecify.annotations.Nullable;

/**
 * Syntactic rules for the order in which the children of an expression are evaluated, and which
 * children are only conditionally evaluated.
 *
 * <p>These predicates only describe expression-level evaluation within a single statement. They
 * deliberately know nothing about statement-level control flow (loops, {@code try}, {@code switch},
 * labels, etc.), which is handled by {@link BasicBlock#isBlockBoundary} and the CFG.
 */
final class EvaluationOrder {

  private EvaluationOrder() {}

  /**
   * Returns whether evaluating {@code n}'s parent expression may skip evaluating {@code n}, even
   * when all of the parent's earlier-evaluated children are evaluated.
   *
   * <p>This is true for:
   *
   * <ul>
   *   <li>the right-hand side of {@code &&}, {@code ||}, and {@code ??}
   *   <li>the right-hand side of {@code &&=}, {@code ||=}, and {@code ??=}
   *   <li>both arms of {@code ?:}
   *   <li>every child of an optional chain node other than its receiver
   *   <li>the default value of a {@code DEFAULT_VALUE}
   * </ul>
   *
   * <p>This only looks at {@code n}'s immediate parent. An unconditional child of a conditional
   * child is also conditionally executed.
   */
  @SuppressWarnings("ReferenceEquality")
  static boolean isConditionalChild(Node n) {
    Node parent = n.getParent();
    if (parent == null) {
      return false;
    }
    return switch (parent.getToken()) {
      case AND,
          OR,
          COALESCE,
          ASSIGN_AND,
          ASSIGN_OR,
          ASSIGN_COALESCE,
          HOOK,
          OPTCHAIN_GETPROP,
          OPTCHAIN_GETELEM,
          OPTCHAIN_CALL,
          DEFAULT_VALUE ->
          n != parent.getFirstChild();
      default -> false;
    };
  }

  /**
   * Returns whether {@code parent} evaluates its last child before its other children, rather than
   * in source order.
   *
   * <p>This is true for:
   *
   * <ul>
   *   <li>{@code DESTRUCTURING_LHS} with an initializer: {@code const [a] = rhs}
   *   <li>{@code ASSIGN} with a destructuring pattern target: {@code [a] = rhs}
   *   <li>{@code DEFAULT_VALUE} whose target is a name or a destructuring pattern: {@code [a =
   *       dflt]} or {@code [[a] = dflt]}
   * </ul>
   *
   * <p>A {@code DEFAULT_VALUE} with a property target, such as {@code [o[k] = dflt]}, evaluates the
   * target reference ({@code o} and {@code k}) before the default value, so it uses source order.
   * The property write itself still happens after the default value is evaluated, just like the
   * write in {@code o[k] = rhs}.
   *
   * <p>A {@code DEFAULT_VALUE} with a name target is treated as evaluating the default first
   * because the name is only written, after the default value is evaluated.
   */
  static boolean evaluatesLastChildFirst(Node parent) {
    return switch (parent.getToken()) {
      case DESTRUCTURING_LHS -> parent.hasTwoChildren();
      case ASSIGN -> parent.getFirstChild().isDestructuringPattern();
      case DEFAULT_VALUE -> {
        Node target = parent.getFirstChild();
        // A name target is only written, and the write happens after the default value is
        // evaluated. Visiting the default first is also what lets VariableReferenceCheck report the
        // TDZ error in `function f(x = x) {}`.
        yield target.isName() || target.isDestructuringPattern();
      }
      default -> false;
    };
  }

  /**
   * Returns the child of {@code parent} that is evaluated first, or null if {@code parent} has no
   * children.
   *
   * <p>Use with {@link #getNextEvaluatedSibling} to visit the children of a node in evaluation
   * order.
   */
  static @Nullable Node getFirstEvaluatedChild(Node parent) {
    return evaluatesLastChildFirst(parent) ? parent.getLastChild() : parent.getFirstChild();
  }

  /**
   * Returns the sibling that is evaluated immediately after {@code n} within a single evaluation of
   * its parent, or null if {@code n} is evaluated last.
   *
   * <p>Like {@link #isEvaluatedBeforeSibling}, this only describes evaluation order. It does not
   * account for conditionally evaluated children, such as the two arms of a {@code HOOK}.
   */
  @SuppressWarnings("ReferenceEquality")
  static @Nullable Node getNextEvaluatedSibling(Node n) {
    Node parent = n.getParent();
    if (evaluatesLastChildFirst(parent)) {
      return n == parent.getLastChild() ? n.getPrevious() : null;
    }
    return n.getNext();
  }

  /**
   * Returns whether, within a single evaluation of their common parent, {@code first} is evaluated
   * before {@code second}.
   *
   * <p>This only describes evaluation order. It does not account for {@code second} being evaluated
   * even if {@code first} is not (e.g. the two arms of a {@code HOOK}, or a {@code CASE} body
   * reached by fallthrough).
   *
   * @throws IllegalArgumentException if the nodes are not siblings
   */
  @SuppressWarnings("ReferenceEquality")
  static boolean isEvaluatedBeforeSibling(Node first, Node second) {
    Node parent = first.getParent();
    checkArgument(
        parent != null && parent == second.getParent(), "not siblings: %s, %s", first, second);
    if (first == second) {
      return false;
    }
    if (evaluatesLastChildFirst(parent)) {
      checkState(parent.hasTwoChildren(), parent);
      return first == parent.getLastChild();
    }
    for (Node sibling = first.getNext(); sibling != null; sibling = sibling.getNext()) {
      if (sibling == second) {
        return true;
      }
    }
    return false;
  }

  /**
   * Precomputed basic-block ancestor state for an initialization node, used to check whether
   * subsequent reference nodes in the same hoist scope are guaranteed to execute after it.
   */
  record ExecutionOrderCheck(Node scopeRoot, ImmutableMap<Node, Node> initAncestorToChild) {
    /**
     * Returns whether every execution of {@code refNode} is preceded by an execution of the
     * initialization node, within the same hoist scope and basic block.
     *
     * <p>This does not require {@code refNode} to be executed at all, e.g. it returns true for
     * {@code ref} in {@code init ? ref : 0}.
     */
    @SuppressWarnings("ReferenceEquality")
    boolean isExecutedAfterInit(Node refNode, AbstractScope<?, ?> refScope) {
      if (refScope.getClosestHoistScope().getRootNode() != scopeRoot) {
        return false;
      }
      Node prev = refNode;
      for (Node curr = refNode.getParent();
          curr != null && prev != scopeRoot;
          prev = curr, curr = curr.getParent()) {
        if (curr.isClassMembers()) {
          // Computed keys in a class body execute before static initializers regardless of
          // source order, and non-static field initializers only execute upon instantiation.
          return false;
        }
        Node initChild = initAncestorToChild.get(curr);
        if (initChild != null) {
          if (curr.isCase()) {
            // In `case init: use(ref);`, an earlier case can fall through into the case body
            // without evaluating the `case` test expression.
            return false;
          }
          // initChild is not a conditional child of curr, because checkExecutionAfter stops at
          // block boundaries. So evaluation order is sufficient.
          return isEvaluatedBeforeSibling(initChild, prev);
        }
      }
      return false;
    }
  }

  /**
   * Returns an {@link ExecutionOrderCheck} that tests whether nodes execute after {@code initNode}
   * within its basic block (bounded by the closest hoist scope of {@code initScope}).
   */
  @SuppressWarnings("ReferenceEquality")
  static ExecutionOrderCheck checkExecutionAfter(Node initNode, AbstractScope<?, ?> initScope) {
    Node scopeRoot = initScope.getClosestHoistScope().getRootNode();
    ImmutableMap.Builder<Node, Node> ancestorToChild = ImmutableMap.builder();
    for (Node prev = initNode, curr = initNode.getParent();
        curr != null
            && !curr.isRoot()
            && prev != scopeRoot
            && !BasicBlock.isBlockBoundary(prev, curr);
        prev = curr, curr = curr.getParent()) {
      ancestorToChild.put(curr, prev);
    }
    return new ExecutionOrderCheck(scopeRoot, ancestorToChild.buildOrThrow());
  }
}
