/*
 * Copyright 2016 The Closure Compiler Authors.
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
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.base.Predicates.alwaysTrue;

import com.google.common.collect.Iterators;
import com.google.common.collect.PeekingIterator;
import com.google.common.collect.Sets;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.Token;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * An optimization pass that finds and removes dead property assignments within functions and
 * classes.
 *
 * <p>This pass does not currently use the control-flow graph. It makes the following assumptions:
 *
 * <ul>
 *   <li>Functions with inner functions or non-static class field initializers are not processed.
 *   <li>All properties are read whenever entering a block node. Dead assignments within a block are
 *       processed.
 *   <li>Conditionally executed expressions (see {@link EvaluationOrder#isConditionalChild}) and
 *       optional chains are not processed (it's assumed they read everything)
 *   <li>Switch blocks are not processed (it's assumed they read everything)
 *   <li>Any reference to a property getter/setter is treated like a call that escapes all props.
 *   <li>If there's an Object.definePropert{y,ies} call where the object or property name is aliased
 *       then the optimization does not run at all.
 *   <li>Properties names defined in externs will not be pruned.
 * </ul>
 */
public class DeadPropertyAssignmentElimination implements CompilerPass {

  private final AbstractCompiler compiler;

  DeadPropertyAssignmentElimination(AbstractCompiler compiler) {
    this.compiler = compiler;
  }

  @Override
  public void process(Node externs, Node root) {
    checkState(compiler.getLifeCycleStage().isNormalized());
    checkNotNull(
        compiler.getExternProperties(),
        "GatherExternProperties must run before DeadPropertyAssignmentElimination");
    checkNotNull(
        compiler.getAccessorSummary(),
        "GatherGettersAndSetters must run before DeadPropertyAssignmentElimination");

    Set<String> skiplistedPropNames =
        Sets.union(
            compiler.getAccessorSummary().getAccessors().keySet(), compiler.getExternProperties());

    NodeTraversal.traverse(
        compiler, compiler.getJsRoot(), new FunctionVisitor(skiplistedPropNames));
  }

  private static class FunctionVisitor extends NodeTraversal.AbstractChangedScopeCallback {

    /** A set of properties names that are potentially unsafe to remove duplicate writes to. */
    private final Set<String> skiplistedPropNames;

    FunctionVisitor(Set<String> skiplistedPropNames) {
      this.skiplistedPropNames = skiplistedPropNames;
    }

    @Override
    public void enterChangedScopeRoot(AbstractCompiler compiler, Node root) {
      if (!root.isFunction()) {
        return;
      }

      Node body = NodeUtil.getFunctionBody(root);
      if (!body.hasChildren()
          || NodeUtil.has(
              body, NodeUtil::isFunctionOrNonStaticClassFieldInitializer, alwaysTrue())) {
        return;
      }

      FindCandidateAssignmentTraversal traversal =
          new FindCandidateAssignmentTraversal(skiplistedPropNames);
      // Writes must be recorded in evaluation order, e.g. the RHS of a destructuring assignment is
      // evaluated before the pattern.
      NodeTraversal.builder()
          .setCompiler(compiler)
          .setCallback(traversal)
          .setObeyDestructuringAndDefaultValueExecutionOrder(true)
          .traverse(body);

      // Any candidate property assignment can have a write removed if that write is never read
      // and it's written to at least one more time.
      for (Property property : traversal.propertyMap.values()) {
        if (property.writes.size() <= 1) {
          continue;
        }
        PeekingIterator<PropertyWrite> iter = Iterators.peekingIterator(property.writes.iterator());
        while (iter.hasNext()) {
          PropertyWrite propertyWrite = iter.next();
          if (iter.hasNext() && propertyWrite.isSafeToRemove(iter.peek())) {
            Node lhs = propertyWrite.assignedAt;
            Node rhs = lhs.getNext();
            Node assignNode = lhs.getParent();
            if (assignNode.isAssign()) {
              // replace "a.b.c = <expr>" with "<expr>"
              rhs.detach();
              assignNode.replaceWith(rhs);
              compiler.reportChangeToEnclosingScope(rhs);
            } else {
              checkState(NodeUtil.isAssignmentOp(assignNode));
              // replace "a.b.c += <expr>" with "a.b.c + expr"
              Token opType = NodeUtil.getOpFromAssignmentOp(assignNode);
              assignNode.setToken(opType);
              compiler.reportChangeToEnclosingScope(assignNode);
            }
          }
        }
      }
    }
  }

  private static class Property {

    private final String name;

    // This pass doesn't use a control-flow graph; this field contains a rough approximation
    // of the control flow. For writes in the same block, they appear in this list in
    // program-execution order.
    // All writes in a list are to the same property name, but the full qualified names may
    // differ, eg, a.b.c and e.d.c can be in the list. Consecutive writes to the same qname
    // may mean that the first write can be removed (see isSafeToRemove).
    private final Deque<PropertyWrite> writes = new ArrayDeque<>();

    private final Set<Property> children = new LinkedHashSet<>();

    Property(String name) {
      this.name = name;
    }

    void markLastWriteRead() {
      if (!writes.isEmpty()) {
        writes.getLast().markRead();
      }
    }

    /** Marks all children of this property as read. */
    void markChildrenRead() {
      // If a property is in propertiesSet, it has been added to the queue and processed,
      // it will not be added to the queue again.
      Set<Property> propertiesSet = new LinkedHashSet<>(children);
      Queue<Property> propertyQueue = new ArrayDeque<>(propertiesSet);

      // Ensure we don't process ourselves.
      propertiesSet.add(this);

      while (!propertyQueue.isEmpty()) {
        Property childProperty = propertyQueue.remove();
        childProperty.markLastWriteRead();
        for (Property grandchildProperty : childProperty.children) {
          if (propertiesSet.add(grandchildProperty)) {
            propertyQueue.add(grandchildProperty);
          }
        }
      }
    }

    void addWrite(Node lhs) {
      checkArgument(lhs.isQualifiedName());
      writes.addLast(new PropertyWrite(lhs));
    }

    @Override
    public String toString() {
      return "Property " + name;
    }
  }

  private static class PropertyWrite {
    private final Node assignedAt;
    private boolean isRead = false;
    private final String qualifiedName;

    PropertyWrite(Node assignedAt) {
      checkArgument(assignedAt.isQualifiedName());
      this.assignedAt = assignedAt;
      this.qualifiedName = assignedAt.getQualifiedName();
    }

    boolean isSafeToRemove(@Nullable PropertyWrite nextWrite) {
      return !isRead && nextWrite != null && Objects.equals(qualifiedName, nextWrite.qualifiedName);
    }

    void markRead() {
      isRead = true;
    }
  }

  /**
   * A NodeTraversal that operates within a function block and collects candidate properties
   * assignments.
   */
  private static class FindCandidateAssignmentTraversal implements NodeTraversal.Callback {

    /**
     * A map of property names to their nodes.
     *
     * <p>Note: the references {@code a.b} and {@code c.b} will assume that it's the same b, because
     * a and c may be aliased, and we don't track aliasing.
     */
    final Map<String, Property> propertyMap = new LinkedHashMap<>();

    /** A set of properties names that are potentially unsafe to remove duplicate writes to. */
    private final Set<String> skiplistedPropNames;

    FindCandidateAssignmentTraversal(Set<String> skiplistedPropNames) {
      this.skiplistedPropNames = skiplistedPropNames;
    }

    /**
     * Gets a {@link Property} given the node that references it; the {@link Property} is created if
     * it does not already exist.
     *
     * @return A {@link Property}, or null if the provided node is not a qualified name.
     */
    private @Nullable Property getOrCreateProperty(Node propNode) {
      if (!propNode.isQualifiedName()) {
        return null;
      }

      String propName = propNode.isGetProp() ? propNode.getString() : propNode.getQualifiedName();

      Property property = propertyMap.computeIfAbsent(propName, Property::new);

      /* Using the GETPROP chain, build out the tree of children properties.

         For example, from a.b.c and a.c we can build:
                 a
                / \
               b   c
              /
             c

        Note: c is the same Property in this tree.
      */
      if (propNode.isGetProp()) {
        Property parentProperty = getOrCreateProperty(propNode.getFirstChild());
        if (parentProperty != null) {
          parentProperty.children.add(property);
        }
      }

      return property;
    }

    @Override
    public boolean shouldTraverse(NodeTraversal nodeTraversal, Node n, Node parent) {
      return visitNode(n, parent);
    }

    @Override
    public void visit(NodeTraversal t, Node n, Node parent) {
      // Visit the LHS of an assignment in post-order
      if (NodeUtil.isAssignmentOp(n)) {
        visitAssignmentLhs(n.getFirstChild());
      }

      // Assume that all properties may be read when control flow leaves the function
      if (NodeUtil.isInvocation(n) || n.isYield() || n.isAwait()) {
        markAllPropsRead();
      }

      // Mark all properties as read when leaving a block since we haven't proven that the block
      // will execute.
      if (n.isBlock()) {
        visitBlock(n);
      }
    }

    private void visitBlock(Node blockNode) {
      checkArgument(blockNode.isBlock());

      // We don't do flow analysis yet so we're going to assume everything written up to this
      // block is read.
      if (blockNode.hasChildren()) {
        markAllPropsRead();
      }
    }

    private void visitAssignmentLhs(Node lhs) {
      Property property = getOrCreateProperty(lhs);

      if (property == null) {
        return;
      }

      if (!lhs.isGetProp()) {
        property.markLastWriteRead();
        property.markChildrenRead();
        return;
      }

      // Reassignment of a qualified name prefix might change what child properties are referenced
      // later on, so consider children properties as read.
      // Ex. a.b.c = 10; a.b = other; a.b.c = 20;
      property.markChildrenRead();
      property.addWrite(lhs);

      // Now we need to go up the prop chain and mark those as read.
      Node child = lhs.getFirstChild();
      while (child != null) {
        Property childProperty = getOrCreateProperty(child);
        if (childProperty == null) {
          break;
        }
        childProperty.markLastWriteRead();
        child = child.getFirstChild();
      }
    }

    private boolean visitNode(Node n, Node parent) {
      if (EvaluationOrder.isConditionalChild(n)) {
        // We don't know whether this subtree executes, so conservatively assume that it reads all
        // properties and skip it so that none of its writes are recorded.
        markAllPropsRead();
        return false;
      }
      return switch (n.getToken()) {
        case GETPROP -> {
          // Handle potential getters/setters.
          if (n.isGetProp() && skiplistedPropNames.contains(n.getString())) {
            // We treat getters/setters as if they were a call, thus we mark all properties as read.
            markAllPropsRead();
            yield true;
          }

          if (NodeUtil.isAssignmentOp(parent) && parent.getFirstChild() == n) {
            // This is a write to the property, so skip the read handling below.
            // We'll handle this write in the visit() method
            // We need to continue traversing, because there could be a function call
            // child.
            if (!parent.isAssign()) {
              // A compound assignment like `a.b += rhs` reads `a.b` before evaluating `rhs`.
              Property property = getOrCreateProperty(n);
              if (property != null) {
                property.markLastWriteRead();
              }
            }
            yield true;
          }
          Property property = getOrCreateProperty(n);
          if (property != null) {
            // Mark all children properties as read.
            property.markLastWriteRead();

            // Only mark children properties as read if we're at the end of the referenced
            // property chain.
            // Ex. A read of "a.b.c" should mark a, a.b, a.b.c, and a.b.c.* as read, but not a.d
            if (!parent.isGetProp()) {
              property.markChildrenRead();
            }
          }
          yield true;
        }
        case THIS, NAME -> {
          Property nameProp = checkNotNull(getOrCreateProperty(n));
          nameProp.markLastWriteRead();
          if (!parent.isGetProp()) {
            nameProp.markChildrenRead();
          }
          yield true;
        }
        case THROW, FOR, FOR_IN, FOR_OF, FOR_AWAIT_OF, ITER_SPREAD, ARRAY_PATTERN, SWITCH -> {
          // Loops and switch statements may execute out of order, and implicit iteration operations
          // (for-of, for-await-of, spread, array destructuring) invoke arbitrary JS iterator
          // methods which can read properties.
          markAllPropsRead();
          yield false;
        }
        case OPTCHAIN_GETPROP, OPTCHAIN_GETELEM, OPTCHAIN_CALL -> {
          // The property reads in an optional chain aren't tracked, so assume that it reads all
          // properties. Its non-receiver children are also conditionally executed.
          markAllPropsRead();
          yield false;
        }
        case OBJECT_PATTERN -> {
          // TODO(b/586571469): Marking reads only in pre-order misses writes inside earlier
          // computed keys/targets that are read by later keys in the same pattern, e.g.
          // `({[(o.p = 2, 'p')]: y} = q); o.p = 4; return y;`.
          for (Node child = n.getFirstChild(); child != null; child = child.getNext()) {
            if (child.isStringKey()) {
              String propName = child.getString();
              Property property = propertyMap.get(propName);
              if (property != null) {
                property.markLastWriteRead();
                property.markChildrenRead();
              }
            } else {
              markAllPropsRead();
              break;
            }
          }
          yield true;
        }
        case BLOCK -> {
          visitBlock(n);
          yield true;
        }
        default -> true;
      };
    }

    private void markAllPropsRead() {
      for (Property property : propertyMap.values()) {
        if (property.writes.isEmpty()) {
          continue;
        }

        property.markLastWriteRead();
      }
    }
  }
}
