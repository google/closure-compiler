/*
 * Copyright 2011 The Closure Compiler Authors.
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

import com.google.javascript.jscomp.parsing.parser.FeatureSet;
import com.google.javascript.jscomp.parsing.parser.FeatureSet.Feature;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;

/**
 * A pass that looks for assignments to properties of an object or array
 * immediately following its creation using the abbreviated syntax.
 * <p>
 * E.g. {@code var a = [];a[0] = 0} is optimized to {@code var a = [0]} and
 * similarly for the object constructor.
 */
final class PeepholeCollectPropertyAssignments extends AbstractPeepholeOptimization {

  @Override
  Node optimizeSubtree(Node subtree) {
    if (!subtree.isScript() && !subtree.isBlock()) {
      return subtree;
    }

    boolean codeChanged = false;

    // Look for variable declarations or simple assignments
    // and start processing there.
    for (Node child = subtree.getFirstChild();
         child != null; child = child.getNext()) {
      if (!NodeUtil.isNameDeclaration(child) && !NodeUtil.isExprAssign(child)) {
        continue;
      }
      if (!isPropertyAssignmentToName(child.getNext())) {
        // Quick check to see if there's anything to collapse.
        continue;
      }

      checkState(child.hasOneChild());
      Node name = getName(child);
      if (!name.isName()) {
        // The assignment target is not a simple name.
        continue;
      }
      Node value = getValue(child);
      if (value == null || !isInterestingValue(value)) {
        // No initializer or not an Object or Array literal.
        continue;
      }

      Node propertyCandidate;
      while ((propertyCandidate = child.getNext()) != null) {
        // This does not infinitely loop because collectProperty always
        // removes propertyCandidate from its parent when it returns true.
        if (!collectProperty(propertyCandidate, name.getString(), value)) {
          break;
        }
        codeChanged = true;
      }
    }

    if (codeChanged) {
      reportChangeToEnclosingScope(subtree);
    }
    return subtree;
  }

  private static Node getName(Node n) {
    if (NodeUtil.isNameDeclaration(n)) {
      return n.getFirstChild();
    } else if (NodeUtil.isExprAssign(n)) {
      return n.getFirstFirstChild();
    }
    throw new IllegalStateException();
  }

  private static Node getValue(Node n) {
    if (NodeUtil.isNameDeclaration(n)) {
      return n.getFirstFirstChild();
    } else if (NodeUtil.isExprAssign(n)) {
      return n.getFirstChild().getLastChild();
    }
    throw new IllegalStateException();
  }

  static boolean isInterestingValue(Node n) {
    return n.isObjectLit() || n.isArrayLit();
  }

  private static boolean isPropertyAssignmentToName(Node propertyCandidate) {
    if (propertyCandidate == null) {
      return false;
    }
    // Must be an assignment...
    if (!NodeUtil.isExprAssign(propertyCandidate)) {
      return false;
    }

    Node expr = propertyCandidate.getFirstChild();

    // to a property...
    Node lhs = expr.getFirstChild();
    if (!NodeUtil.isNormalGet(lhs)) {
      return false;
    }

    // of a variable.
    Node obj = lhs.getFirstChild();
    return obj.isName();
  }

  private boolean collectProperty(Node propertyCandidate, String name, Node value) {
    if (!isPropertyAssignmentToName(propertyCandidate)) {
      return false;
    }

    Node lhs = propertyCandidate.getFirstFirstChild();
    // Must be an assignment to the recent variable.
    if (!name.equals(lhs.getFirstChild().getString())) {
      return false;
    }

    Node rhs = lhs.getNext();
    // `rhs` must have no side effects and must not be side-effected. Folding evaluates `rhs`
    // before the target variable is assigned (and before later elements when filling an array
    // hole), so even a side-effect-free `rhs` could still be side-effected if it reads the
    // target variable's old or uninitialized value, or state modified by a later element.
    if (mayHaveSideEffects(rhs) || NodeUtil.canBeSideEffected(rhs)) {
      return false;
    }
    // The value must also not reference the target variable itself: the check above allows
    // constant names (such as normalized `const`), so `const a = {}; a.self = a;` would
    // otherwise fold to `const a = {self: a};` and throw a ReferenceError. Literals,
    // including function literals, are exempt because function bodies run later.
    if (!NodeUtil.isLiteralValue(rhs, true) && mightContainForwardReference(rhs, name)) {
      return false;
    }

    switch (value.getToken()) {
      case ARRAYLIT -> {
        if (!collectArrayProperty(value, propertyCandidate)) {
          return false;
        }
      }
      case OBJECTLIT -> {
        if (!collectObjectProperty(value, propertyCandidate)) {
          return false;
        }
      }
      default -> throw new IllegalStateException();
    }
    return true;
  }


  private static boolean collectArrayProperty(Node arrayLiteral, Node propertyCandidate) {
    Node assignment = propertyCandidate.getFirstChild();
    final int sizeOfArrayAtStart = arrayLiteral.getChildCount();
    int maxIndexAssigned = sizeOfArrayAtStart - 1;

    Node lhs = assignment.getFirstChild();
    Node rhs = lhs.getNext();
    if (!lhs.isGetElem()) {
      return false;
    }
    Node obj = lhs.getFirstChild();
    Node property = obj.getNext();
    // The left hand side must have a numeric index
    if (!property.isNumber()) {
      return false;
    }
    // that is a valid array index
    double dindex = property.getDouble();
    if (!(dindex >= 0)  // Handles NaN and negatives.
        || Double.isInfinite(dindex) || dindex > 0x7fffffffL) {
      return false;
    }
    int index = (int) dindex;
    if (dindex != index) {
      return false;
    }
    // that would not make the array so sparse that they take more space
    // when rendered than x[9]=1.
    if (maxIndexAssigned + 4 < index) {
      return false;
    }
    // If the array literal contains a spread element, its runtime length and element
    // offsets are unknown, so subsequent indexed property assignments cannot safely
    // be appended to or folded into the literal.
    if (arrayLiteralHasSpread(arrayLiteral)) {
      return false;
    }
    if (index > maxIndexAssigned) {
      while (maxIndexAssigned < index - 1) {
        // Pad the array if it is sparse.
        // So if array is [0] and integer 3 is assigned at index is 2, then
        // we want to produce [0,,2].
        Node emptyNode = IR.empty().srcref(arrayLiteral);
        arrayLiteral.addChildToBack(emptyNode);
        ++maxIndexAssigned;
      }
      arrayLiteral.addChildToBack(rhs.detach());
    } else {
      // An out of order assignment.  Allow it if it's a hole.
      Node currentValue = arrayLiteral.getChildAtIndex(index);
      if (!currentValue.isEmpty()) {
        // We've already collected a value for this index.
        return false;
      }
      currentValue.replaceWith(rhs.detach());
    }

    propertyCandidate.detach();
    return true;
  }

  private static boolean arrayLiteralHasSpread(Node arrayLiteral) {
    Node script = NodeUtil.getEnclosingScript(arrayLiteral);
    FeatureSet scriptFeatures = script != null ? NodeUtil.getFeatureSetOfScript(script) : null;
    if (scriptFeatures != null && !scriptFeatures.has(Feature.SPREAD_EXPRESSIONS)) {
      return false;
    }
    for (Node child = arrayLiteral.getFirstChild(); child != null; child = child.getNext()) {
      if (child.isSpread()) {
        return true;
      }
    }
    return false;
  }

  private static boolean objectLiteralHasProtoKey(Node objectLiteral) {
    for (Node child = objectLiteral.getFirstChild(); child != null; child = child.getNext()) {
      if (child.isStringKey() && child.getString().equals("__proto__")) {
        return true;
      }
    }
    return false;
  }

  private boolean collectObjectProperty(Node objectLiteral, Node propertyCandidate) {
    Node assignment = propertyCandidate.getFirstChild();
    Node lhs = assignment.getFirstChild();
    Node rhs = lhs.getNext();
    Node obj = lhs.getFirstChild();
    checkState(lhs.isGetProp() || lhs.isGetElem(), lhs);

    // The property must be statically known.
    final String propertyName;
    if (lhs.isGetElem()) {
      Node property = obj.getNext();
      if (property.isNumber()) {
        propertyName = getSideEffectFreeStringValue(property);
      } else if (property.isStringLit()) {
        propertyName = property.getString();
      } else {
        return false;
      }
    } else if (lhs.isGetProp()) {
      propertyName = lhs.getString();
    } else {
      return false;
    }

    // Avoid folding __proto__ assignments into object literals, since [[Set]] on __proto__ may
    // define or overwrite an own property (e.g. on a null-prototype object or an object with an
    // existing own __proto__ property), whereas a literal __proto__ key invokes
    // [[SetPrototypeOf]] during PropertyDefinitionEvaluation.
    if (propertyName.equals("__proto__")) {
      return false;
    }

    // A non-shorthand __proto__ STRING_KEY sets [[Prototype]] during
    // PropertyDefinitionEvaluation, so a trailing assignment may invoke an inherited setter or fail
    // on a non-writable prototype property instead of defining an own data property.
    // Conservatively skip shorthand `{__proto__}` as well.
    if (objectLiteralHasProtoKey(objectLiteral)) {
      return false;
    }

    // Check if the new property already exists in the object literal
    // Note: Duplicate keys are invalid in strict mode
    Node existingProperty = null;
    for (Node currentProperty = objectLiteral.getFirstChild();
        currentProperty != null;
        currentProperty = currentProperty.getNext()) {
      if (currentProperty.isStringKey() || currentProperty.isMemberFunctionDef()) {
        // Get the name of the current property
        String currentPropertyName = currentProperty.getString();
        // Get the value of the property
        Node currentValue = currentProperty.getFirstChild();
        // Compare the current property name with the new property name
        if (currentPropertyName.equals(propertyName)) {
          existingProperty = currentProperty;
          // The existing property is deleted below, so bail if dropping its old value
          // could lose side effects (e.g., `var o = {bar: g()}; o.bar = 3;`).
          boolean isCurrentValueSideEffect = NodeUtil.canBeSideEffected(currentValue);
          boolean isNewValueSideEffect = NodeUtil.canBeSideEffected(rhs);
          if (isCurrentValueSideEffect || isNewValueSideEffect) {
            return false;
          }
          // Break the loop if the property exists
          break;
        }
      } else if (currentProperty.isGetterDef() || currentProperty.isSetterDef()) {
        String currentPropertyName = currentProperty.getString();
        if (currentPropertyName.equals(propertyName)) {
          return false;
        }
      } else if (currentProperty.isComputedProp()) {
        Node keyNode = currentProperty.getFirstChild();
        // A computed key may equal the assigned property at runtime. If it is an accessor,
        // the assignment calls the setter or fails on a getter-only property instead of
        // defining a data property. Conservatively bail on any non-string-literal or
        // matching key, even for data properties.
        if (!keyNode.isStringLit() || keyNode.getString().equals(propertyName)) {
          return false;
        }
      }
    }

    Node newProperty = IR.stringKey(propertyName).srcrefIfMissing(propertyCandidate);
    // Preserve the quotedness of a property reference
    if (lhs.isGetElem()) {
      newProperty.setQuotedStringKey();
    }
    Node newValue = rhs.detach();
    newProperty.addChildToBack(newValue);

    // Delete and re-append rather than replacing in place: a later `...spread` or duplicate
    // key would otherwise override the new value (`var o = {a: 1, ...b}; o.a = 3;` must
    // become `var o = {...b, a: 3};`). Deleting also reports removed scopes if the old
    // property contains a function. Moving the key changes enumeration order (b/571991517).
    if (existingProperty != null) {
      deleteNode(existingProperty);
    }
    objectLiteral.addChildToBack(newProperty);
    propertyCandidate.detach();
    return true;
  }


  private static boolean mightContainForwardReference(Node node, String varName) {
    if (node.isName()) {
      return varName.equals(node.getString());
    }
    for (Node child = node.getFirstChild(); child != null;
         child = child.getNext()) {
      if (mightContainForwardReference(child, varName)) {
        return true;
      }
    }
    return false;
  }

}
