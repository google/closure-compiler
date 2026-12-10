/*
 * Copyright 2014 The Closure Compiler Authors.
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
import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.ImmutableMap;
import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import com.google.javascript.jscomp.testing.TestExternsBuilder;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.Node;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Test cases for {@link Es6ForOfConverter} */
@RunWith(JUnit4.class)
public final class Es6ForOfConverterTest extends CompilerTestCase {

  private static final String EXTERNS_BASE =
      new TestExternsBuilder().addArguments().addConsole().addJSCompLibraries().build();

  private boolean assumeForOfIteratorCloseIsNotNeeded;

  public Es6ForOfConverterTest() {
    super(EXTERNS_BASE);
  }

  @Before
  public void customSetUp() throws Exception {
    assumeForOfIteratorCloseIsNotNeeded = false;
    enableNormalize();
    setAcceptedLanguage(LanguageMode.ECMASCRIPT_2015);
    setLanguageOut(LanguageMode.ECMASCRIPT3);
    enableTypeCheck();
    enableTypeInfoValidation();
    replaceTypesWithColors();
    enableMultistageCompilation();
    setGenericNameReplacements(
        ImmutableMap.of(
            "KEY", "$jscomp$key$",
            "ITER", "$jscomp$iter$"));
  }

  @Override
  protected CompilerOptions getOptions() {
    CompilerOptions options = super.getOptions();
    options.setAssumeForOfIteratorCloseIsNotNeeded(assumeForOfIteratorCloseIsNotNeeded);
    return options;
  }

  @Override
  protected CompilerPass getProcessor(final Compiler compiler) {
    PhaseOptimizer optimizer = new PhaseOptimizer(compiler, null);
    optimizer.addOneTimePass(
        makePassFactory(
            "injectTranspilationRuntimeLibraries", InjectTranspilationRuntimeLibraries::new));
    optimizer.addOneTimePass(makePassFactory("es6ForOfConverter", Es6ForOfConverter::new));
    return optimizer;
  }

  @Test
  public void testForOfLoop() {
    // With array literal and declaring new bound variable.
    test(
        "for (var i of [1,2,3]) { console.log(i); }",
        """
        var i;
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3]);
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
             i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);

    // With simple assign instead of var declaration in bound variable.
    test(
        "for (i of [1,2,3]) { console.log(i); }",
        """
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3])
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
            i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);

    // With name instead of array literal.
    test(
        "for (var i of arr) { console.log(i); }",
        """
        var i;
        var ITER$0 = (0, $jscomp.makeIterator)(arr)
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
             i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);

    // for of with const initializer
    test(
        "for (const i of [1,2,3]) { console.log(i); }",
        """
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3]);
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
            const i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);

    // multiple for-of loops with the const initializer name
    test(
        "for (const i of [1,2,3]) { console.log(i); } for (const i of [4,5,6]) { console.log(i); }",
        """
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3]);
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
            const i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        var ITER$2 = (0, $jscomp.makeIterator)([4, 5, 6]);
        var KEY$3$i$jscomp$1 = ITER$2.next();
        try {
          for (;
              !KEY$3$i$jscomp$1.done; KEY$3$i$jscomp$1 = ITER$2.next()) {
            const i$jscomp$1 = KEY$3$i$jscomp$1.value;
            {
              console.log(i$jscomp$1);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$2, KEY$3$i$jscomp$1);
        }
        """);

    // With empty loop body.
    test(
        "for (var i of [1,2,3]);",
        """
        var i;
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3])
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
             i = KEY$1$i.value;
            {}
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);

    // With no block in for loop body.
    test(
        "for (var i of [1,2,3]) console.log(i);",
        """
        var i;
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3]);
        var KEY$1$i = ITER$0.next();
        try {
          for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
             i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);

    // Iteration var shadows an outer var ()
    test(
        "var i = 'outer'; for (let i of [1, 2, 3]) { alert(i); } alert(i);",
        """
        var i = 'outer';
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3])
        var KEY$1$i$jscomp$1 = ITER$0.next();
        try {
          for (;
              !KEY$1$i$jscomp$1.done; KEY$1$i$jscomp$1 = ITER$0.next()) {
            let i$jscomp$1 = KEY$1$i$jscomp$1.value;
            {
              alert(i$jscomp$1);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i$jscomp$1);
        }
        alert(i);
        """);
  }

  @Test
  public void testConstnessPreservedInNewDeclarations() {
    test(
        "for (let CID of [1, 2, 3]) { alert(CID); }",
"""
var ITER$0 = (0, $jscomp.makeIterator)([1,2,3])
var KEY$1$CID = ITER$0.next();
try {
  for (;
      !KEY$1$CID.done; KEY$1$CID = ITER$0.next()) {
    let CID = KEY$1$CID.value;
    {
      alert(CID);
    }
  }
} finally {
  $jscomp.iteratorClose(ITER$0, KEY$1$CID);
}
""");
    Node script = getLastCompiler().getJsRoot().getOnlyChild();
    checkState(script.isScript(), script.getToken());
    Node tryFinally = script.getLastChild();
    checkState(tryFinally.isTry(), tryFinally.getToken());
    Node tryBlock = tryFinally.getFirstChild();
    checkState(tryBlock.isBlock(), tryBlock.getToken());
    Node forLoop = tryBlock.getFirstChild();
    checkState(forLoop.isVanillaFor(), forLoop.getToken());
    Node forBody = forLoop.getLastChild();
    checkState(forBody.isBlock());
    Node declaration = forBody.getFirstChild();
    checkState(declaration.isLet());
    Node name = declaration.getFirstChild();
    checkState(name.getString().equals("CID"));
    checkState(name.getBooleanProp(Node.IS_CONSTANT_NAME));
  }

  @Test
  public void testForOfRedeclaredVar() {
    test(
        """
        for (let x of []) {
          let x = 0;
        }
        """,
        """
        var ITER$0=(0, $jscomp.makeIterator)([]);
        var KEY$1$x=ITER$0.next();
        try {
          for(;
              !KEY$1$x.done; KEY$1$x=ITER$0.next()) {
            let x = KEY$1$x.value;
            {
              let x$jscomp$1 = 0;
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
  }

  @Test
  public void testForOfJSDoc() {
    test(
        "for (/** @type {string} */ let x of []) {}",
        """
        var ITER$0=(0, $jscomp.makeIterator)([]);
        var KEY$1$x=ITER$0.next();
        try {
          for(;
              !KEY$1$x.done;KEY$1$x=ITER$0.next()) {
            let x = KEY$1$x.value;
            {}
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
    test(
        "for (/** @type {string} */ x of []) {}",
        """
        var ITER$0=(0, $jscomp.makeIterator)([]);
        var KEY$1$x=ITER$0.next();
        try {
          for(;
              !KEY$1$x.done;KEY$1$x=ITER$0.next()) {
            x = KEY$1$x.value;
            {}
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
  }

  @Test
  public void testForOfOnNonIterable() {
    testWarning(
        """
        var arrayLike = {
          0: 'x',
          1: 'y',
          length: 2,
        };
        for (var x of arrayLike) {}
        """,
        TypeValidator.TYPE_MISMATCH_WARNING);
  }

  @Test
  public void testLabelForOf() {
    // Tests if iterator variables come before a single label
    test(
        "a: for(var i of [1,2]){console.log(i)}",
        """
        var i;
        var ITER$0 = (0, $jscomp.makeIterator)([1,2]);
        var KEY$1$i = ITER$0.next();
        try {
          a: for (;
              !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
             i = KEY$1$i.value;
            {
              console.log(i);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$i);
        }
        """);
    // Test if the iterator variables come before two labels
    test(
        "a: b: for(var x of [1,2]){console.log(x)}",
        """
        var x;
        var ITER$0 = (0, $jscomp.makeIterator)([1,2]);
        var KEY$1$x = ITER$0.next();
        try {
          a: b: for(;
              !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
             x = KEY$1$x.value;
            {
              console.log(x);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
    test(
        "a: b: for (var x of [1, 2]) { if (x) continue a; break b; }",
        """
        var x;
        var ITER$0 = (0, $jscomp.makeIterator)([1, 2]);
        var KEY$1$x = ITER$0.next();
        try {
          a: b: for (; !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
            x = KEY$1$x.value;
            {
              if (x) {
                continue a;
              }
              break b;
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
  }

  @Test
  public void testForOfLoop_assumeIteratorCloseIsNotNeeded() {
    assumeForOfIteratorCloseIsNotNeeded = true;
    test(
        "for (var i of arr) { if (i) break; console.log(i); }",
        """
        var i;
        var ITER$0 = (0, $jscomp.makeIterator)(arr);
        var KEY$1$i = ITER$0.next();
        for (; !KEY$1$i.done; KEY$1$i = ITER$0.next()) {
          i = KEY$1$i.value;
          {
            if (i) break;
            console.log(i);
          }
        }
        """);
  }

  @Test
  public void testLabelForOf_assumeIteratorCloseIsNotNeeded() {
    assumeForOfIteratorCloseIsNotNeeded = true;
    test(
        "a: b: for(var x of [1,2]){console.log(x)}",
        """
        var x;
        var ITER$0 = (0, $jscomp.makeIterator)([1,2]);
        var KEY$1$x = ITER$0.next();
        a: b: for (; !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
          x = KEY$1$x.value;
          {
            console.log(x);
          }
        }
        """);
    test(
        "a: b: for (var x of [1, 2]) { if (x) continue a; break b; }",
        """
        var x;
        var ITER$0 = (0, $jscomp.makeIterator)([1, 2]);
        var KEY$1$x = ITER$0.next();
        a: b: for (; !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
          x = KEY$1$x.value;
          {
            if (x) {
              continue a;
            }
            break b;
          }
        }
        """);
  }

  @Test
  public void testForOfWithQualifiedNameInitializer() {
    test(
        "var obj = {a: 0}; for (obj.a of [1,2,3]) { console.log(obj.a); }",
        """
        var obj = {a: 0};
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3])
        var KEY$1$a = ITER$0.next();
        try {
          for (;
              !KEY$1$a.done; KEY$1$a = ITER$0.next()) {
            obj.a = KEY$1$a.value;
            {
              console.log(obj.a);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$a);
        }
        """);
  }

  @Test
  public void testForOfWithComplexInitializer() {
    test(
        "function f() { return {}; } for (f()['x' + 1] of [1,2,3]) {}",
        """
        function f() { return {}; }
        var ITER$0 = (0, $jscomp.makeIterator)([1,2,3]);
        var KEY$1$a = ITER$0.next();
        try {
          for (;
              !KEY$1$a.done; KEY$1$a = ITER$0.next()) {
            f()['x' + 1] = KEY$1$a.value;
            {}
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$a);
        }
        """);
  }

  @Test
  public void testForLetOfWithoutExterns() {
    test(
        // add only minimal runtime library stubs to prevent AstFactory crash
        externs(
            """
            /** @const */
            var $jscomp = {};
            /**
              * @param {?} iterable
              * @return {!Iterator<T>}
              * @template T
              */
            $jscomp.makeIterator = function(iterable) {};
            /**
              * @param {?} iterator
              * @param {?} iterResult
              * @return {void}
              */
            $jscomp.iteratorClose = function(iterator, iterResult) {};
            """),
        srcs("for (let x of [1, 2, 3]) {}"),
        expected(
            """
            var ITER$0 = (0, $jscomp.makeIterator)([1,2,3]);
            var KEY$1$x = ITER$0.next();
            try {
              for (;
                  !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
                let x = KEY$1$x.value;
                {}
              }
            } finally {
              $jscomp.iteratorClose(ITER$0, KEY$1$x);
            }
            """));
  }

  @Test
  public void testForOfBreak() {
    test(
        "for (var x of [1, 2, 3]) { if (x === 2) break; }",
        """
        var x;
        var ITER$0 = (0, $jscomp.makeIterator)([1, 2, 3]);
        var KEY$1$x = ITER$0.next();
        try {
          for (;
              !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
            x = KEY$1$x.value;
            {
              if (x === 2) {
                break;
              }
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
  }

  @Test
  public void testForOfReturn() {
    test(
        "function f() { for (var x of [1, 2, 3]) { if (x === 2) return x; } }",
        """
        function f() {
          var x;
          var ITER$0 = (0, $jscomp.makeIterator)([1, 2, 3]);
          var KEY$1$x = ITER$0.next();
          try {
            for (;
                !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
              x = KEY$1$x.value;
              {
                if (x === 2) {
                  return x;
                }
              }
            }
          } finally {
            $jscomp.iteratorClose(ITER$0, KEY$1$x);
          }
        }
        """);
  }

  @Test
  public void testForOfThrow() {
    test(
        "for (var x of [1, 2, 3]) { if (x === 2) throw new Error(); }",
        """
        var x;
        var ITER$0 = (0, $jscomp.makeIterator)([1, 2, 3]);
        var KEY$1$x = ITER$0.next();
        try {
          for (;
              !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
            x = KEY$1$x.value;
            {
              if (x === 2) {
                throw new Error();
              }
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
  }

  private CompilerTestCase createUntypedForOfTest() throws Exception {
    CompilerTestCase untypedTest =
        new CompilerTestCase(EXTERNS_BASE) {
          @Override
          protected CompilerPass getProcessor(Compiler compiler) {
            return Es6ForOfConverterTest.this.getProcessor(compiler);
          }
        };
    untypedTest.setUp();
    untypedTest.enableNormalize();
    untypedTest.disableMultistageCompilation();
    untypedTest.setAcceptedLanguage(LanguageMode.ECMASCRIPT_2015);
    untypedTest.setLanguageOut(LanguageMode.ECMASCRIPT3);
    untypedTest.enableParseTypeInfo();
    untypedTest.disableTypeCheck();
    untypedTest.disableTypeInfoValidation();
    untypedTest.setGenericNameReplacements(
        ImmutableMap.of(
            "KEY", "$jscomp$key$",
            "ITER", "$jscomp$iter$"));
    return untypedTest;
  }

  @Test
  public void testForOfInlineJsdocPreservedOnLoweredDeclaration() throws Exception {
    CompilerTestCase untypedTest = createUntypedForOfTest();
    untypedTest.test(
        """
        for (/** @type {string} */ const x of ['a']) {
          alert(x);
        }
        """,
        """
        var ITER$0 = (0, $jscomp.makeIterator)(['a']);
        var KEY$1$x = ITER$0.next();
        try {
          for (;
              !KEY$1$x.done; KEY$1$x = ITER$0.next()) {
            /** @type {string} */
            const x = KEY$1$x.value;
            {
              alert(x);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$x);
        }
        """);
    Node script = untypedTest.getLastCompiler().getJsRoot().getOnlyChild();
    Node tryFinally = script.getLastChild();
    Node tryBlock = tryFinally.getFirstChild();
    Node forLoop = tryBlock.getFirstChild();
    Node forBody = forLoop.getLastChild();
    Node declaration = forBody.getFirstChild();
    assertThat(declaration.isConst()).isTrue();
    JSDocInfo jsdoc = declaration.getJSDocInfo();
    assertThat(jsdoc).isNotNull();
    assertThat(jsdoc.hasType()).isTrue();
    Node name = declaration.getFirstChild();
    assertThat(name.getBooleanProp(Node.IS_CONSTANT_NAME)).isTrue();
  }

  @Test
  public void testForOfInlineJsdocPreservedOnLoweredAssign() throws Exception {
    CompilerTestCase untypedTest = createUntypedForOfTest();
    untypedTest.test(
        """
        let y = '';
        for (/** @type {string} */ y of ['a']) {
          alert(y);
        }
        """,
        """
        let y = '';
        var ITER$0 = (0, $jscomp.makeIterator)(['a']);
        var KEY$1$y = ITER$0.next();
        try {
          for (;
              !KEY$1$y.done; KEY$1$y = ITER$0.next()) {
            /** @type {string} */
            y = KEY$1$y.value;
            {
              alert(y);
            }
          }
        } finally {
          $jscomp.iteratorClose(ITER$0, KEY$1$y);
        }
        """);
    Node script = untypedTest.getLastCompiler().getJsRoot().getOnlyChild();
    Node tryFinally = script.getLastChild();
    Node tryBlock = tryFinally.getFirstChild();
    Node forLoop = tryBlock.getFirstChild();
    Node forBody = forLoop.getLastChild();
    Node exprResult = forBody.getFirstChild();
    assertThat(exprResult.isExprResult()).isTrue();
    Node assign = exprResult.getFirstChild();
    assertThat(assign.isAssign()).isTrue();
    JSDocInfo jsdoc = assign.getJSDocInfo();
    assertThat(jsdoc).isNotNull();
    assertThat(jsdoc.hasType()).isTrue();
  }
}

