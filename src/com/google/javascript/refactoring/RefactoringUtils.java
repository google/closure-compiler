/*
 * Copyright 2018 The Closure Compiler Authors.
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
package com.google.javascript.refactoring;

import com.google.javascript.jscomp.NodeUtil;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.QualifiedName;

/** Utility methods for refactoring JavaScript code. */
public class RefactoringUtils {
  private static final QualifiedName GOOG_MODULE = QualifiedName.of("goog.module");
  private static final QualifiedName GOOG_PROVIDE = QualifiedName.of("goog.provide");
  private static final QualifiedName GOOG_REQUIRE = QualifiedName.of("goog.require");
  private static final QualifiedName GOOG_REQUIRE_TYPE = QualifiedName.of("goog.requireType");
  private static final QualifiedName GOOG_FORWARD_DECLARE = QualifiedName.of("goog.forwardDeclare");

  private RefactoringUtils() {}

  static boolean isGoogModule(Node node) {
    return NodeUtil.isCallTo(node, GOOG_MODULE);
  }

  static boolean isGoogModuleOrProvide(Node node) {
    return NodeUtil.isCallTo(node, GOOG_MODULE) || NodeUtil.isCallTo(node, GOOG_PROVIDE);
  }

  static boolean isGoogRequire(Node node) {
    return NodeUtil.isCallTo(node, GOOG_REQUIRE);
  }

  static boolean isGoogRequirelike(Node node) {
    return NodeUtil.isCallTo(node, GOOG_REQUIRE)
        || NodeUtil.isCallTo(node, GOOG_REQUIRE_TYPE)
        || NodeUtil.isCallTo(node, GOOG_FORWARD_DECLARE);
  }

  static boolean isGoogRequirelike(Node node, String namespace) {
    if (!isGoogRequirelike(node)) {
      return false;
    }
    Node arg = node.getSecondChild();
    return arg != null && arg.isStringLit() && arg.getString().equals(namespace);
  }

  /** Looks for a goog.require(), goog.provide() or goog.module() call in the node's file. */
  public static boolean isInClosurizedFile(Node node, NodeMetadata metadata) {
    Node script = NodeUtil.getEnclosingScript(node);

    if (script == null) {
      return false;
    }

    Node child = script.getFirstChild();
    while (child != null) {
      if (NodeUtil.isExprCall(child)) {
        Node firstChild = child.getFirstChild();
        if (isGoogRequire(firstChild) || isGoogModuleOrProvide(firstChild)) {
          return true;
        }
        // goog.require or goog.module.
      } else if (child.isVar() && child.getBooleanProp(Node.IS_NAMESPACE)) {
        return true;
      }
      child = child.getNext();
    }
    return false;
  }
}
