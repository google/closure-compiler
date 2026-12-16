/*
 * Copyright 2021 The Closure Compiler Authors.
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

import com.google.javascript.jscomp.NodeTraversal.AbstractPostOrderCallback;
import com.google.javascript.rhino.Node;

/** Normalizes CAST nodes and TRAILING_COMMA properties out of the AST. */
public final class RemoveCastNodesAndTrailingCommas implements CompilerPass {
  private final AbstractCompiler compiler;
  private final boolean removeCasts;
  private final boolean removeTrailingCommas;

  public RemoveCastNodesAndTrailingCommas(AbstractCompiler compiler) {
    this(compiler, /* removeCasts= */ true, /* removeTrailingCommas= */ true);
  }

  public RemoveCastNodesAndTrailingCommas(
      AbstractCompiler compiler, boolean removeCasts, boolean removeTrailingCommas) {
    checkArgument(
        removeCasts || removeTrailingCommas,
        "At least one of removeCasts or removeTrailingCommas must be true");
    this.compiler = compiler;
    this.removeCasts = removeCasts;
    this.removeTrailingCommas = removeTrailingCommas;
  }

  @Override
  public void process(Node externs, Node root) {
    NodeTraversal.traverseRoots(
        compiler, new RemoveCastsAndTrailingCommasCallback(), externs, root);
  }

  private final class RemoveCastsAndTrailingCommasCallback extends AbstractPostOrderCallback {
    @Override
    public void visit(NodeTraversal t, Node n, Node parent) {
      switch (n.getToken()) {
        case CAST -> {
          if (removeCasts) {
            compiler.reportChangeToEnclosingScope(n);
            n.replaceWith(n.removeFirstChild());
          }
        }
        case ARRAYLIT, CALL, PARAM_LIST, NEW, OBJECTLIT, OPTCHAIN_CALL -> {
          if (removeTrailingCommas) {
            n.setTrailingComma(false);
          }
        }
        default -> {}
      }
    }
  }
}
