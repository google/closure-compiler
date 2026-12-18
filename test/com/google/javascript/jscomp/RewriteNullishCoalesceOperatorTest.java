/*
 * Copyright 2020 The Closure Compiler Authors.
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

import com.google.common.collect.ImmutableMap;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Test cases for transpilation pass that replaces the nullish coalesce operator (`??`). */
@RunWith(JUnit4.class)
public final class RewriteNullishCoalesceOperatorTest extends CompilerTestCase {

  @Before
  public void customSetUp() throws Exception {
    enableNormalize();
    setGenericNameReplacements(ImmutableMap.of("NULLISH_TMP", "$jscomp$nullish$tmp"));
    enableTypeCheck();
    enableTypeInfoValidation();
    replaceTypesWithColors();
    enableMultistageCompilation();
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    return new RewriteNullishCoalesceOperator(compiler);
  }

  @Test
  public void simple() {
    test(
        srcs("a ?? b"),
        expected(
            """
            let NULLISH_TMP$0;
            (NULLISH_TMP$0 = a) != null ? NULLISH_TMP$0 : b
            """));
  }

  @Test
  public void withOtherOperators() {
    test(
        srcs("(x + y) ?? (a && b)"),
        expected(
            """
            let NULLISH_TMP$0;
            (NULLISH_TMP$0 = x + y) != null ? NULLISH_TMP$0 : (a && b)
            """));
  }

  @Test
  public void insideArrowFunctionBody() {
    test(
        srcs("() => (x + y) ?? (a && b)"),
        expected(
            """
            () => {
              let NULLISH_TMP$0;
              return (NULLISH_TMP$0 = x + y) != null ? NULLISH_TMP$0 : (a && b)
            }
            """));
  }

  @Test
  public void chain() {
    test(
        srcs("a ?? b ?? c"),
        expected(
"""
let NULLISH_TMP$0; let NULLISH_TMP$1;
(NULLISH_TMP$1 = (NULLISH_TMP$0 = a) != null ? NULLISH_TMP$0 : b) != null
? NULLISH_TMP$1 : c;
"""));
  }

  @Test
  public void classComputedKeyVisitedBeforeMethodBody() {
    test(
        srcs(
            """
            /** @unrestricted */
            class A {
              m(a, b) {
                return a ?? b;
              }
              [c ?? d](x, y) {
                return x ?? y;
              }
            }
            """),
        expected(
            """
            let NULLISH_TMP$0;
            class A {
              m(a, b) {
                let NULLISH_TMP$1;
                return (NULLISH_TMP$1 = a) != null ? NULLISH_TMP$1 : b;
              }
              [(NULLISH_TMP$0 = c) != null ? NULLISH_TMP$0 : d](x, y) {
                let NULLISH_TMP$2;
                return (NULLISH_TMP$2 = x) != null ? NULLISH_TMP$2 : y;
              }
            }
            """));
  }

  @Test
  public void classComputedFieldAndStaticBlockOrdering() {
    test(
        srcs(
            """
            /** @unrestricted */
            class B {
              f = a ?? b;
              static {
                p ?? q;
              }
              [c ?? d] = e ?? g;
              [h ?? i];
            }
            """),
        expected(
            """
            let NULLISH_TMP$0;
            let NULLISH_TMP$1;
            let NULLISH_TMP$2;
            let NULLISH_TMP$4;
            class B {
              f = (NULLISH_TMP$2 = a) != null ? NULLISH_TMP$2 : b;
              static {
                let NULLISH_TMP$3;
                (NULLISH_TMP$3 = p) != null ? NULLISH_TMP$3 : q;
              }
              [(NULLISH_TMP$0 = c) != null ? NULLISH_TMP$0 : d] =
                  (NULLISH_TMP$4 = e) != null ? NULLISH_TMP$4 : g;
              [(NULLISH_TMP$1 = h) != null ? NULLISH_TMP$1 : i];
            }
            """));
  }
}
