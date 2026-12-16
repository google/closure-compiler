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

import static com.google.common.truth.Truth.assertThat;

import com.google.javascript.rhino.Node;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class RemoveCastNodesAndTrailingCommasTest extends CompilerTestCase {

  private boolean removeCasts = true;
  private boolean removeTrailingCommas = true;

  @Override
  protected CompilerPass getProcessor(final Compiler compiler) {
    return new RemoveCastNodesAndTrailingCommas(compiler, removeCasts, removeTrailingCommas);
  }

  @Test
  public void removesCastInExpression() {
    test(srcs("/** @type {string} */ (0);"), expected("0"));
  }

  @Test
  public void keepsTypeAnnotations() {
    testSame(srcs("/** @type {string} */ const x = 0;"));
  }

  @Test
  public void stripsTrailingCommasByDefault() {
    testSame(srcs("function f(a,) { return [1,]; } f({x: 1,},);"));
    NodeTraversal.traverse(
        getLastCompiler(),
        getLastCompiler().getJsRoot(),
        new NodeTraversal.AbstractPostOrderCallback() {
          @Override
          public void visit(NodeTraversal t, Node n, Node parent) {
            assertThat(n.hasTrailingComma()).isFalse();
          }
        });
  }

  @Test
  public void preservesCastsWhenRemoveCastsIsFalse() {
    removeCasts = false;
    removeTrailingCommas = true;
    testSame(srcs("/** @type {string} */ (0); const a = [1,];"));
    boolean[] foundCast = {false};
    NodeTraversal.traverse(
        getLastCompiler(),
        getLastCompiler().getJsRoot(),
        new NodeTraversal.AbstractPostOrderCallback() {
          @Override
          public void visit(NodeTraversal t, Node n, Node parent) {
            if (n.isCast()) {
              foundCast[0] = true;
            }
            assertThat(n.hasTrailingComma()).isFalse();
          }
        });
    assertThat(foundCast[0]).isTrue();
  }

  @Test
  public void preservesTrailingCommasWhenRemoveTrailingCommasIsFalse() {
    removeCasts = true;
    removeTrailingCommas = false;
    test(srcs("/** @type {string} */ ([1,]);"), expected("[1]"));
    boolean[] foundTrailingComma = {false};
    NodeTraversal.traverse(
        getLastCompiler(),
        getLastCompiler().getJsRoot(),
        new NodeTraversal.AbstractPostOrderCallback() {
          @Override
          public void visit(NodeTraversal t, Node n, Node parent) {
            assertThat(n.isCast()).isFalse();
            if (n.hasTrailingComma()) {
              foundTrailingComma[0] = true;
            }
          }
        });
    assertThat(foundTrailingComma[0]).isTrue();
  }
}
