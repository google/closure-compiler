/*
 * Copyright 2008 The Closure Compiler Authors.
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

import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import com.google.javascript.rhino.Node;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link CoalesceVariableNames} */
@RunWith(JUnit4.class)
public final class CoalesceVariableNamesTest extends CompilerTestCase {
  // The spacing in this file is not exactly standard but it greatly helps
  // picking out which variable names are merged.

  private boolean usePseudoName = false;

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    usePseudoName = false;
  }

  @Override
  protected CompilerPass getProcessor(final Compiler compiler) {
    return new CompilerPass() {
      @Override
      public void process(Node externs, Node root) {
        // enableNormalize would require output of CoalesceVariableNames to be normalized,
        // so we just manually normalize the input instead.
        Normalize normalize = Normalize.createNormalizeForOptimizations(compiler);
        normalize.process(externs, root);
        new CoalesceVariableNames(compiler, usePseudoName).process(externs, root);
      }
    };
  }

  @Test
  public void testSimple() {
    inFunction("var x; var y; x=1; x; y=1; y; return y", "var x;        x=1; x; x=1; x; return x");

    inFunction("var x,y; x=1; x; y=1; y", "var x  ; x=1; x; x=1; x");

    inFunction("var x; var y; x=1; y=2; y; x");

    inFunction("y=0; var x, y; y; x=0; x", "y=0; var y   ; y; y=0;y");

    inFunction("var x,y; x=1; y=x; y", "var x  ; x=1; x=x; x");

    inFunction("var x,y; x=1; y=x+1; y", "var x  ; x=1; x=x+1; x");

    inFunction("x=1; x; y=2; y; var x; var y", "x=1; x; x=2; x; var x");

    inFunction("var x=1; var y=x+1; return y", "var x=1;     x=x+1; return x");

    inFunction("var x=1; var y=0; x = x + 1; y");

    inFunction("var x=1; x+=1;     var y=0; y", "var x=1; x = x + 1;     x=0; x");

    inFunction(
        "var x=1; foo(bar(x+=1));     var y=0; y", "var x=1; foo(bar(x = x + 1));    x=0; x");

    inFunction("var y; var x=1; f(x = x + 1, y)");

    inFunction("var x; var y; y = y + 1, y, x = 1; x");
  }

  @Test
  public void testCoaleseLetAndConst() {
    inFunction(
        "let x; const y = 1; x = y + 1; return x",
        // `let` must become `var`, because we might be coalescing
        // variables declared in different blocks.
        // See testLetAndConstDifferentBlock()
        "var x;       x = 1; x = x + 1; return x");
  }

  @Test
  public void testLetAndConstDifferentBlock() {
    inFunction(
        "if(1) { const x = 0; x } else { let y = 0; y }",
        "if(1) {   var x = 0; x } else {     x = 0; x }");
  }

  @Test
  public void testCoalesceLetRequiresInitWithinALoop() {
    inFunction(
        """
        for (let i = 0; i < 3; ++i) {
          let something;
          if (i == 0) {
            const x = 'hi';
            alert(x);
            something = x + ' there';
          }
          alert(something);
        }
        """,
        """
        for (let i = 0; i < 3; ++i) {
        // we must initialize `something` on each loop iteration
          var something = void 0;
          if (i == 0) {
            something = 'hi';
            alert(something); // always alerts 'hi'
            something = something + ' there';
          }
          alert(something);
        }
        """);
  }

  @Test
  public void testCoalesceVariableNames_doesNotWronglyUndeclareOuterName() {
    disableValidateAstChangeMarking();
    test(
        """
        const [{localKey:localKey$jscomp$2} = {localKey:void 0}] =
         entries.filter(a => { var b; [, b] = a; return b === c; });
        alert(localKey$jscomp$2);
        """,
        // The CoalesceVariableNames pass merges the names `a` and `b` in the arrow function, but in
        // doing so does not delete the const keyword which declared the outer name
        // `localKey$jscomp$2`
        """
        const [{localKey:localKey$jscomp$2} = {localKey:void 0}] =
        entries.filter(a => { [, a] = a; return a === c; })
        alert(localKey$jscomp$2);
        """);
  }

  @Test
  public void testCoalesceVariableNames_worksInsideExpressionResults() {
    inFunction(
        """
        a.b = function() {
          const [{localKey:localKey$jscomp$2} = {localKey:void 0}] =
            entries.filter(a => {
              var b;
              [, b] = a;
              return b === c;
            });
          alert(localKey$jscomp$2);
        }
        """,
        """
        a.b = function() {
          const [{localKey:localKey$jscomp$2} = {localKey:void 0}] =
            entries.filter(a => {
              [, a] = a;
              return a === c;
            })
          alert(localKey$jscomp$2);
        }
        """);
  }

  @Test
  public void testMergeThreeVarNames() {
    inFunction("var x,y,z; x=1; x; y=1; y; z=1; z", "var x    ; x=1; x; x=1; x; x=1; x");
  }

  @Test
  public void testDifferentBlock() {
    inFunction(
        "if(1) { var x = 0; x } else { var y = 0; y }",
        "if(1) { var x = 0; x } else {     x = 0; x }");
  }

  @Test
  public void testLoops() {
    inFunction("var x; for ( ; 1; ) { x; x = 1; var y = 1; y }");

    inFunction(
        "var y = 1; y; for ( ; 1; ) { var x = 1; x }",
        "var y = 1; y; for ( ; 1; ) {     y = 1; y }");
  }

  @Test
  public void testEscaped() {
    inFunction("function f() { x } var x = 1; x; var y = 0; y; f()");
  }

  @Test
  public void testFor() {
    inFunction("var x = 1; x; for (;;) var y; y = 1; y", "var x = 1; x; for (;;)      ; x = 1; x");
  }

  @Test
  public void testForIn() {
    // We lose some precision here, unless we have "branched-backward-dataflow".
    inFunction("var x = 1; var k; x; var y; for ( y in k ) y");

    inFunction(
        "var x = 1,     k; x; y = 1; for (var y in k) { y }",
        "var x = 1; var k; x; x = 1; for (    x in k) { x }");

    inFunction("function f(param){ var foo; for([foo] in arr); param }");
  }

  @Test
  public void testForLoopCoalesceWithFollowingCode() {
    inFunction(
        "for (;;) { const a = 3; } const y = 1; y;", //
        "for (;;) { var   a = 3; }       a = 1; a;");
    inFunction(
        "for (let a = 3;;) { a; } const y = 1; y;", //
        "for (var a = 3;;) { a; }       a = 1; a;");
    inFunction(
        "for (const x in k) { x; } const y = 1; y;", //
        "for (var   x in k) { x; }       x = 1; x;");
    inFunction(
        "for (let x in k) { x; } const y = 1; y;", //
        "for (var x in k) { x; }       x = 1; x;");
    inFunction(
        "for (const x of k) { x; } const y = 1; y;", //
        "for (var   x of k) { x; }       x = 1; x;");
    inFunction(
        "for (let x of k) { x; } const y = 1; y;", //
        "for (var x of k) { x; }       x = 1; x;");
  }

  @Test
  public void testForOf() {
    // We lose some precision here, unless we have "branched-backward-dataflow".
    inFunction("var x = 1; var k; x; var y; for ( y of k ) y");

    inFunction(
        "var x = 1,     k; x; y = 1; for (var y of k) { y }",
        "var x = 1; var k; x; x = 1; for (    x of k) { x }");

    inFunction("function f(param){ var foo; for([foo] of arr); param }");
  }

  @Test
  public void testLoopInductionVar() {
    inFunction(
        """
        for(var x = 0; x < 10; x++){}
        for(var y = 0; y < 10; y++){}
        for(var z = 0; z < 10; z++){}
        """,
        """
        var x=0;
        for(;x<10;x++);
        x=0;
        for(;x<10;x++);
        x=0;
        for(;x<10;x++) {}
        """);

    inFunction(
        "for(var x = 0; x < 10; x++){z} for(var y = 0, z = 0; y < 10; y++){z}",
        "var x=0;for(;x<10;x++)z;x=0;var z=0;for(;x<10;x++)z");

    inFunction("var x = 1; x; for (var y; y=1; ) {y}", "var x = 1; x; for ( ; x=1; ) {x}");

    inFunction("var x = 1; x; y = 1; while(y) var y; y", "var x = 1; x; x = 1; for (;x;); x");

    // It's not the job of the coalesce variables pass to remove unused labels
    inFunction("var x = 1; x; f:var y; y=1", "var x = 1; x; f:{} x=1");
  }

  @Test
  public void testSwitchCase() {
    inFunction(
        "var x = 1; switch(x) { case 1: var y; case 2: } y = 1; y",
        "var x = 1; switch(x) { case 1:        case 2: } x = 1; x");
  }

  @Test
  public void testDuplicatedVar() {
    // Is there a shorter version without multiple declarations?
    inFunction(
        "z = 1; var x = 0; x; z; var y = 2,     z = 1; y; z;",
        "z = 1; var x = 0; x; z;     x = 2; var z = 1; x; z;");
  }

  @Test
  public void testTryCatch() {
    inFunction("try {} catch (e) { } var x = 4; x;");
    inFunction("var x = 4; x; try {} catch (e) { }");
    inFunction("try {} catch ({e}) { } var x = 4; x;");
    inFunction("var x = 4; x; try {} catch ({e}) { }");
    inFunction("try {} catch ([e]) { } const x = 4; x;");
    inFunction("const x = 4; x; try {} catch ([e]) { }");
  }

  @Test
  public void testOptionalChainingUnsafeCoalesce() {
    inFunction(
        """
        var x = 1;
        try {
          cb?.();
          x = 2;
        } catch (e) {
          var y = 3;
          use(y);
        }
        use(x);
        """);
  }

  @Test
  public void testDeadAssignment() {
    inFunction("var x = 6; var y; y = 4 ; x");
    inFunction("var y = 3; y = y + 4; x");
    inFunction("var y = 3; y = y + 1; x");
    inFunction("y = 3; var x; var y = 1 ; x");
  }

  @Test
  public void testParameter() {
    test("function FUNC(param) {var x = 0; x}", "function FUNC(param) {param = 0; param}");
  }

  @Test
  public void testParameter2() {
    // Make sure two formal parameter name never merges.
    testSame("function FUNC(x,y) {x = 0; x; y = 0; y}");
    testSame("function FUNC(x,y,z) {x = 0; x; y = 0; z = 0; z}");
  }

  @Test
  public void testParameter3() {
    // Make sure the formal parameter declaration is consider a def.
    testSame("function FUNC(x) {var y; y = 0; x; y}");
  }

  @Test
  public void testParameter4a() {
    // Make sure that we do not merge two-arg functions because of the
    // IE sort bug (see comments in computeEscaped)
    setLanguageOut(LanguageMode.ECMASCRIPT3);
    test(
        "function FUNC(x, y) {var a,b; y; a=0; a; x; b=0; b}",
        "function FUNC(x, y) {var a;   y; a=0; a; x; a=0; a}");
  }

  @Test
  public void testParameter4b() {
    // Go ahead and merge, if language-out is ES5, because that means IE8 does
    // not need to be supported.
    setLanguageOut(LanguageMode.ECMASCRIPT5);
    test(
        "function FUNC(x, y) {var a,b; y; a=0; a; x; b=0; b}",
        "function FUNC(x, y) {         y; y=0; y; x; x=0; x}");
  }

  @Test
  public void testParameter5() {
    // Merge parameters
    test(
        "function FUNC(x, y, z) {var a,b; y; a=0; a; x; b=0; b}",
        "function FUNC(x, y, z) {         y; y=0; y; x; x=0; x}");
  }

  @Test
  public void testLiveRangeChangeWithinCfgNode() {
    inFunction("var x; var y; x = 1, y = 2, y, x");
    inFunction("var x; var y; x = 1,x; y");

    // We lose some precisions within the node itself.
    inFunction("var x; var y; y = 1, y, x = 1; x");

    inFunction("var x; var y; y = 1; y, x = 1; x", "var x; x = 1; x, x = 1; x");

    inFunction("var x; var y; y = 1, x = 1, x, y = y + 1, y");

    inFunction("var x; var y; y = 1, x = 1, x, y = y + 1, y");
  }

  @Test
  public void testUsePseudoName_forWithUninitializedLetInside() {
    usePseudoName = false;
    String src =
        """
        for( var i = 0;i < 10; i++) {
          let x;
          if(true) {x=3} else { x = undefined;}
          i;
        }
        const y = new Set();
        i; y;
        """;
    String expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          var x = void 0;
          if(true) {x=3} else { x = undefined;}
          i;
        }
        x = new Set();
        i; x;
        """;
    inFunction(src, expected);

    // make sure we generate the correct code with `usePseudoName = true`
    usePseudoName = true;
    String expectedPseudoNames =
        """
        var i = 0;
        for(; i < 10; i++) {
          var x_y = void 0; // preserves "reset" before every iteration
          if(true) {x_y=3} else { x_y = undefined;}
          i;
        }
        x_y = new Set();
        i; x_y;
        """;
    inFunction(src, expectedPseudoNames);
  }

  @Test
  public void test_doesNotCoalesceOverlappingLiveRange() {
    usePseudoName = false;
    String src =
        """
        for( var i = 0;i < 10; i++) {
          let x = i;
          let y;
          x;
          y;
        }
        """;
    String expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          let x = i;
          let y;
          x;
          y;
        }
        """;
    inFunction(src, expected);

    src =
        """
        for( var i = 0;i < 10; i++) {
          let x = i;
          let y;
          y;
          x;
        }
        """;
    expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          let x = i;
          let y;
          y;
          x;
        }
        """;
    inFunction(src, expected);

    usePseudoName = true; // same for usePseudoName = true code path
    inFunction(src, expected);
  }

  // We could potentially coaleasce here but we miss.
  @Test
  public void test_doesNotCoalesceNonOverlappingLiveRange() {
    usePseudoName = false;
    String src =
        """
        for( var i = 0;i < 10; i++) {
          let x;
          x;
          let y;
          y;
        }
        """;
    String expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          let x;
          x;
          let y;
          y;
        }
        """;
    inFunction(src, expected);
    usePseudoName = true; // same for usePseudoName = true code path
    inFunction(src, expected);
  }

  @Test
  public void test_doesNotUsePseudoName_coalesces_deletesUninitializedDeclInLoop() {
    usePseudoName = false;
    String src =
        """
        for( var i = 0;i < 10; i++) {
          const x = i;
          let y; // safe to delete when coalesced
          x;
          y = x;
        }
        """;
    String expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          var x = i;
          x;
          x = x;
        }
        """;
    inFunction(src, expected);
  }

  @Test
  public void test_usePseudoName_coalesces_deletesUninitializedDeclInLoop() {
    usePseudoName = true;
    String src =
        """
        for( var i = 0;i < 10; i++) {
          const x = i;
          let y; // safe to delete when coalesced
          x;
          y=x;
        }
        """;
    String expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          var x_y = i;
          x_y;
          x_y = x_y;
        }
        """;
    inFunction(src, expected);
  }

  @Test
  public void test_doesNotUsePseudoName_coalesces_resetsUninitializedDeclInLoopWhenLive() {
    usePseudoName = false;
    String src =
        """
        var y;
        while (someExtern) {
          let x;
          x;
          x = 1;
        }
        y = 2;
        y;
        """;
    String expected =
        """
        var y;
        for (; someExtern;) {
          y = void 0;
          y;
          y = 1;
        }
        y = 2;
        y;
        """;
    inFunction(src, expected);
  }

  @Test
  public void test_usePseudoName_coalesces_resetsUninitializedDeclInLoopWhenLive() {
    usePseudoName = true;
    String src =
        """
        var y;
        while (someExtern) {
          let x;
          x;
          x = 1;
        }
        y = 2;
        y;
        """;
    String expected =
        """
        var x_y;
        for (; someExtern;) {
          x_y = void 0;
          x_y;
          x_y = 1;
        }
        x_y = 2;
        x_y;
        """;
    inFunction(src, expected);
  }

  @Test
  public void test_doesNotUsePseudoName_coalesces_resetsUninitializedDeclInDoWhileWhenLive() {
    usePseudoName = false;
    String src =
        """
        var y;
        do {
          let x;
          x;
          x = 1;
        } while (someExtern);
        y = 2;
        y;
        """;
    String expected =
        """
        var y;
        do {
          y = void 0;
          y;
          y = 1;
        } while (someExtern);
        y = 2;
        y;
        """;
    inFunction(src, expected);
  }

  @Test
  public void testNestedForLoopUninitializedLet_outerLoopReentry() {
    test(
        """
        function f() {
          while (g()) {
            for (let x; h(); ) {
              use(x);
              x = 1;
            }
          }
          let y = k();
          use(y);
        }
        """,
        // TODO(b/595594882): Should reset `x` to `void 0` (`for (var x = void 0; h(); )`) so that
        // re-entering the inner loop on subsequent outer iterations does not observe `x = 1`.
        """
        function f() {
          for (; g(); ) {
            for (var x; h(); ) {
              use(x);
              x = 1;
            }
          }
          x = k();
          use(x);
        }
        """);
  }

  @Test
  public void testNestedForLoopUninitializedLet_coalescedWithEarlierVar() {
    test(
        """
        function f() {
          var y;
          while (g()) {
            for (let x; h(); ) {
              use(x);
              x = 1;
            }
          }
          y = k();
          use(y);
        }
        """,
        // TODO(b/595594882): Should reset `y` to `void 0` (`for (y = void 0; h(); )`) instead of
        // dropping the declaration completely.
        """
        function f() {
          var y;
          for (; g(); ) {
            for (; h(); ) {
              use(y);
              y = 1;
            }
          }
          y = k();
          use(y);
        }
        """);
  }

  @Test
  public void testTopLevelForLoopUninitializedLet_doesNotNeedReset() {
    test(
        """
        function f() {
          for (let x; h(); ) {
            use(x);
            x = 1;
          }
          let y = k();
          use(y);
        }
        """,
        """
        function f() {
          for (var x; h(); ) {
            use(x);
            x = 1;
          }
          x = k();
          use(x);
        }
        """);
  }

  @Test
  public void testNestedEnhancedForLoopLet_doesNotAddVoidZeroInitializer() {
    test(
        """
        function f() {
          while (g()) {
            for (let x in o) {
              use(x);
            }
          }
          let y = k();
          use(y);
        }
        """,
        """
        function f() {
          for (; g(); ) {
            for (var x in o) {
              use(x);
            }
          }
          x = k();
          use(x);
        }
        """);

    test(
        """
        function f() {
          while (g()) {
            for (let x of o) {
              use(x);
            }
          }
          let y = k();
          use(y);
        }
        """,
        """
        function f() {
          for (; g(); ) {
            for (var x of o) {
              use(x);
            }
          }
          x = k();
          use(x);
        }
        """);

    test(
        """
        async function f() {
          while (g()) {
            for await (let x of o) {
              use(x);
            }
          }
          let y = k();
          use(y);
        }
        """,
        """
        async function f() {
          for (; g(); ) {
            for await (var x of o) {
              use(x);
            }
          }
          x = k();
          use(x);
        }
        """);
  }

  @Test
  public void testUsePseudoName_forWithUninitializedLetInside2() {
    usePseudoName = true;
    String src =
        """
        for( var i = 0;i < 10; i++) {
          let x;
          if(someExtern) {x=3}
          i; x;
        }
        const y = new Set();
        i; y;
        """;
    String expected =
        """
        var i = 0;
        for(; i < 10; i++) {
          var x_y = void 0; // preserves "reset" before every iteration
          if(someExtern) {x_y=3}
          i; x_y;
        }
        x_y = new Set();
        i; x_y;
        """;
    inFunction(src, expected);
  }

  @Test
  public void testUsePseudoName_forWithUninitializedLetInside_onlyTwoNodesInLiveness() {
    usePseudoName = false;
    inFunction(
        "for(;;) { let x; x;}  const y = new Set(); y;",
        "for(;;) { var x = void 0; x; } x = new Set(); x;");

    usePseudoName = true;
    inFunction(
        "for(;;) { let x; x;}  const y = new Set(); y;",
        "for(;;) { var x_y = void 0; x_y; } x_y = new Set(); x_y;");
  }

  @Test
  public void testLiveRangeChangeWithinCfgNode2() {
    inFunction("var x; var y; var a; var b; y = 1, a = 1, y, a, x = 1, b = 1; x; b");

    inFunction(
        "var x; var y; var a; var b; y = 1, a = 1, y, a, x = 1; x; b = 1; b",
        "var x; var y; var a;        y = 1, a = 1, y, a, x = 1; x; x = 1; x");

    inFunction(
        "var x; var y; var a; var b; y = 1, a = 1, y, x = 1; a; x; b = 1; b",
        "var x; var y; var a;        y = 1, a = 1, y, x = 1; a; x; x = 1; x");
  }

  @Test
  public void testFunctionNameReuse() {
    inFunction("function x() {}; x(); var y = 1; y");

    inFunction("function x() { } x(); var y = 1; y");

    inFunction("function x() { } x(); var y = 1; y");

    // Can't merge because of possible escape.
    inFunction("function x() {return x}; x(); var y = 1; y");

    inFunction("function x() {} var y = 1; y; x");

    inFunction("function x() { } var y = 1; y; x");

    inFunction("function x() { } var y = 1; y; x = 1; x");

    inFunction("function x() {} var y = 1; y; x = 1; x");
  }

  @Test
  public void testCoalesceVarinStaticBlock() {
    test(
        """
        function foo() {
           var x = 0;
           var y = 2;
           const C = class{
              static{
               print(x);
              }
           }
        }
        """,
        """
        function foo() {
           var x = 0;
           var y = 2;
           y = class{
             static{
              print(x);
             }
           }
        }
        """);

    test(
        """
        function foo() {
           var x = 0;
           var y = 2;
           const C = class {
              function(){
               print(x);
              }
           }
        }
        """,
        """
        function foo() {
           var x = 0;
           var y = 2;
           y = class {
             function(){
              print(x);
             }
          }
        }
        """);
  }

  @Test
  public void testBug65688660() {
    test(
        """
        function f(param) {
          if (true) {
            const b1 = [];
            for (const [key, value] of []) {}
          }
          if (true) {
            const b2 = [];
            for (const kv of []) {
              const key2 = kv.key;
            }
          }
        }
        """,
        """
        function f(param) {
          if (true) {
            param = [];
            for (const [key, value] of []) {}
          }
          if (true) {
            param = [];
            for (const kv of []) {
              param = kv.key;
            }
          }
        }
        """);
  }

  @Test
  public void testBug1401831() {
    // Verify that we don't wrongly merge "opt_a2" and "i" without considering
    // arguments[0] aliasing it.
    String src =
        """
        function f(opt_a2){
          var buffer;
          if(opt_a2){
            var i=0;
            for(;i<arguments.length;i++)
              buffer=buffer+arguments[i];
          }
          return buffer;
        }
        """;
    testSame(src);
  }

  // Code inside a class is automatically in strict mode, so duplicated parameter names are not
  // allowed.
  @Test
  public void testBug64898400() {
    testSame("class C { f(a, b, c) {} }");
    testSame("class C { f(a, b=0, c=0) {} }");
  }

  @Test
  public void testDontCoalesceClassDeclarationsWithConstDeclaration() {
    testSame(
        """
        function f() { // preserve newline
          class A {}
          const b = {};
          return b;
        }
        """);
  }

  @Test
  public void testDontCoalesceClassDeclarationsWithDestructuringDeclaration() {
    // See https://github.com/google/closure-compiler/issues/3019 - this used to cause a syntax
    // error by coalescing `B` and `C` without converting `class B {}` to a non-block-scoped
    // declaration.
    testSame(
        """
        function f(obj) {
          class B {}
          console.log(B);
          const {default: C} = obj;
          return {obj, C};
        }
        """);
  }

  @Test
  public void testObjDestructuringConst() {
    test(
        """
        function f(obj) {
          {
            const {foo: foo} = obj;
            alert(foo);
          }
        }
        """,
        """
        function f(obj) {
          {
            ({foo: obj} = obj);
            alert(obj);
          }
        }
        """);
  }

  @Test
  public void testObjDestructuringConstWithMultipleDeclarations() {
    test(
        """
        function f(obj) {
          {
            const {foo: foo} = obj;
            alert(foo);
          }
          {
            const {bar: bar} = obj;
            alert(bar);
          }
        }
        """,
        """
        function f(obj) {
          {
            const {foo: foo} = obj;
            alert(foo);
          }
          {
            ({bar: obj} = obj);
            alert(obj);
          }
        }
        """);
  }

  @Test
  public void testObjDestructuringConstWithMultipleLvaluesInDecl() {
    testSame(
        """
        function f() {
          const obj = {};
          const {prop1: foo, prop2: bar} = obj;
          alert(foo);
        }
        """);
  }

  @Test
  public void testObjDestructuringVar() {
    testSame(
        """
        function f(param) {
          var bar;
          ({prop1:param, prop2:bar} = param);
          alert(param);
        }
        """);
  }

  @Test
  public void testObjDestructuringVarInAsyncFn() {
    testSame(
        """
        async function f(param) {
          var bar;
          ({prop1:param, prop2:bar} = param);
          alert(param);
        }
        """);
  }

  @Test
  public void testObjDestructuringVarInGeneratorFn() {
    testSame(
        """
        function *f(param) {
          var bar;
          ({prop1:param, prop2:bar} = param);
          alert(param);
        }
        """);
  }

  @Test
  public void testObjDestructuringVarInAsyncGeneratorFn() {
    setAcceptedLanguage(LanguageMode.ECMASCRIPT_NEXT);
    testSame(
        """
        async function *f(param) {
          var bar;
          ({prop1:param, prop2:bar} = param);
          alert(param);
        }
        """);
  }

  @Test
  public void testLetWithSingleLValuesInForLoopCoalesced() {
    test(
        """
        function f(x) {
          for (let y = x + 1;;) {
            alert(y);
          }
        }
        """,
        """
        function f(x) {
          for (x = x + 1;;) {
            alert(x);
          }
        }
        """);
  }

  @Test
  public void testLetWithMultipleLValuesInForLoopNotCoalesced() {
    testSame(
        """
        function f(x) {
          for (let y = x + 1, z = 0;;) {
            alert(y + z);
          }
        }
        """);
  }

  @Test
  public void testConstDestructuringDeclInForOf_dropsConst() {
    test(
        "function f(param) { for (let [y] of []) {} }",
        "function f(param) { for ([param] of []) {} }");
  }

  @Test
  public void testConstDestructuringInForOfCoalescedWithUseInBlock() {
    // TODO(b/121276933): coalesce `x` and `y`
    inFunction("var x = 1; for (let [y] of iter) { y }");
  }

  @Test
  public void testReplaceRhsOfDestructuringDeclaration() {
    inFunction(
        "let unused = 0; let arr = [1, 2, 3]; const [a, b, c] = arr; alert(a + b + c);",
        "var unused = 0; unused = [1, 2, 3]; const [a, b, c] = unused; alert(a + b + c);");
  }

  @Test
  public void testReplaceRhsOfDestructuringDeclaration_withPseudoNames() {
    usePseudoName = true;
    inFunction(
        "let unused = 0; let arr = [1, 2, 3]; const [a, b, c] = arr; alert(a + b + c);",
        """
        var arr_unused = 0;
        arr_unused = [1, 2, 3];
        const [a, b, c] = arr_unused;
        alert(a + b + c);
        """);
  }

  @Test
  public void testDestructuringDefaultValue() {
    testSame("function f(param) {  var a;  [a = param] = {};  param;  }");

    test(
        "function f(param) {  var a;  [a = param] = {};  a;  }",
        "function f(param) {  [param = param] = {};  param;  }");
  }

  @Test
  public void testSpread_ofArray_consideredRead() {
    testSame(
        """
        function f() {
          var a = 9;
          var b = 6;

          ([...a]); // Read `a`.
          return b;
        }
        """);

    test(
        """
        function f() {
          var a = 9;
          read(a);

          var b = 6;
          ([...b]); // Read `b`.
        }
        """,
        """
        function f() {
          var a = 9;
          read(a);

          a = 6;
          ([...a]);
        }
        """);
  }

  @Test
  public void testSpread_ofObject_consideredRead() {
    testSame(
        """
        function f() {
          var a = 9;
          var b = 6;

          ({...a}); // Read `a`.
          return b;
        }
        """);

    test(
        """
        function f() {
          var a = 9;
          read(a);

          var b = 6;
          ({...b}); // Read `b`.
        }
        """,
        """
        function f() {
          var a = 9;
          read(a);

          a = 6;
          ({...a});
        }
        """);
  }

  @Test
  public void testRest_fromArray_consideredWrite() {
    testSame(
        """
        function f() {
          var a = 9;
          var b = 6;

          ([...a] = itr); // Write `a`.
          return b;
        }
        """);

    test(
        """
        function f() {
          var a = 9;
          read(a);

          var b = 6;
          ([...b] = itr); // Write `b`.
        }
        """,
        """
        function f() {
          var a = 9;
          read(a);

          a = 6;
          ([...a] = itr);
        }
        """);
  }

  @Test
  public void testRest_fromObject_consideredWrite() {
    testSame(
        """
        function f() {
          var a = 9;
          var b = 6;

          ({...a} = obj); // Write `a`.
          return b;
        }
        """);

    test(
        """
        function f() {
          var a = 9;
          read(a);

          var b = 6;
          ({...b} = itr); // Write `b`.
        }
        """,
        """
        function f() {
          var a = 9;
          read(a);

          a = 6;
          ({...a} = itr);
        }
        """);
  }

  @Test
  public void testDestructuringEvaluationOrder() {
    // Since the "a = 5" assignment is evaluated before "a = param" (which is
    // conditionally evaluated), we must not coalesce param and a.
    testSame("function f(param) { var a; [a = param] = (a = 5, {});  a; }");
  }

  @Test
  public void testDestructuringDefaultValueWithPropertyTarget_targetEvaluatedBeforeDefault() {
    // In `[o.p = (x = 1)]`, `o` is evaluated before the default value writes `x`, and `o` is dead
    // afterwards, so `o` and `x` can share a name.
    test(
        "function f(o) { var x; [o.p = (x = 1)] = []; x = 2; return x; }",
        "function f(o) { [o.p = (o = 1)] = []; o = 2; return o; }");
  }

  @Test
  public void testDestructuringDefaultValueWithPropertyTarget_targetLiveAfterDefault() {
    // `o` is read again after `x` is written, so they can't share a name.
    testSame("function f(o) { var x; [o.p = (x = 1)] = []; x = 2; return o.p + x; }");
    testSame("function f(o) { var x; [(x = getObj()).p = o] = []; return x; }");
  }

  // We would normally coalesce 'key' with 'collidesWithKey', but in doing so we'd change the 'let'
  // on line 2 to a 'var' which would cause the inner function to capture the wrong value of 'val'.
  @Test
  public void testCaptureLet() {
    testSame(
        """
        function f(param) {
          for (let [key, val] of foo()) {
            param = (x) => { return val(x); };
          }
          let collidesWithKey = 5;
          return param(collidesWithKey);
        }
        """);
  }

  // Compare to the earlier case. Since the two-lvalue declaration `var [key, val]` gets normalized
  // we still coalesce `key` with `collidesWithKey`.
  @Test
  public void testCaptureVar() {
    test(
        """
        function f(param) {
          for (var [key, val] of foo()) {
            param = (x) => { return val(x); };
          }
          let collidesWithKey = 5;
          return param(collidesWithKey);
        }
        """,
        """
        function f(param) {
          var key;
          var val;
          for ([key, val] of foo()) {
            param = (x) => { return val(x); };
          }
          key = 5;
          return param(key);
        }
        """);
  }

  @Test
  public void testDestructuring() {
    testSame(
        """
        function f() {
          const [x, y] = foo(5);
          let z = foo(x);
          return x;
        }
        """);
  }

  @Test
  public void testDeterministic() {
    // Make the variable interference graph a pentagon.
    //         a - b
    //        /     \
    //        e     c
    //         \   /
    //           d
    // The coloring partitioning would be:
    //  a = { a, c }
    //  b = { b, d }
    //  e = { e }
    inFunction(
        """
        var a;
        var b;
        var c;
        var d;
        var e;
        a=1; b=1; a; b;
        b=1; c=1; b; c;
        c=1; d=1; c; d;
        d=1; e=1; d; e;
        e=1; a=1; e; a;
        """,
        """
        var a;
        var b;
        var e;
        a=1; b=1; a; b;
        b=1; a=1; b; a;
        a=1; b=1; a; b;
        b=1; e=1; b; e;
        e=1; a=1; e; a;
        """);

    // If we favor "d" first by declaring "d" earlier,
    // the coloring partitioning would be:
    //  b = { b, e }
    //  d = { d, a }
    //  c = { c }
    inFunction(
        """
        var d,a,b,c,e;
          a=1; b=1; a; b;
          b=1; c=1; b; c;
          c=1; d=1; c; d;
          d=1; e=1; d; e;
          e=1; a=1; e; a;
        """,
        """
        var d;var b;var c;
        d=1;b=1;d;b;
        b=1;c=1;b;c;
        c=1;d=1;c;d;
        d=1;b=1;d;b;
        b=1;d=1;b;d
        """);
  }

  // Sometimes live range can be cross even within a VAR declaration.
  @Test
  public void testVarLiveRangeCross() {
    inFunction("var a={}; var b=a.S(); b", "var a={};     a=a.S(); a");

    inFunction(
        "var a = {}; var b = a.S(),     c = b.SS(); b; c",
        "var a = {};     a = a.S(); var c = a.SS(); a; c");

    inFunction(
        "var a={}; var b=a.S(); var c=a.SS(); var d=a.SSS(); b; c; d",
        "var a={}; var b=a.S(); var c=a.SS();     a=a.SSS(); b; c; a");

    inFunction(
        "var a={}; var b=a.S(); var c=a.SS(); var d=a.SSS(); b; c; d",
        "var a={}; var b=a.S(); var c=a.SS();     a=a.SSS(); b; c; a");

    inFunction("var a={}; d=1; d; var b=a.S(); var c=a.SS(); var d=a.SSS(); b; c; d");
  }

  @Test
  public void testBug1445366() {
    // An assignment might not be complete if the RHS throws an exception.
    inFunction(
        """
        var iframe = getFrame();
        try {
          var win = iframe.contentWindow;
        } catch (e) {
        } finally {
          if (win)
            this.setupWinUtil_();
          else
            this.load();
        }
        """);

    // Verify that we can still coalesce it if there are no handlers.
    inFunction(
        """
        var iframe = getFrame();
        var win = iframe.contentWindow;
        if (win)
          this.setupWinUtil_();
        else
          this.load();
        """,
        """
        var iframe = getFrame();
        iframe = iframe.contentWindow;
        if (iframe)
          this.setupWinUtil_();
        else
          this.load();
        """);
  }

  // Parameter 'e' is never used, but if we coalesce 'command' with 'e' then the 'if (command)'
  // check will produce an incorrect result if none of the 'case' statements is executed.
  @Test
  public void testCannotReuseAnyParamsBug() {
    testSame(
        """
        function handleKeyboardShortcut(e, key, isModifierPressed) {
          if (!isModifierPressed) {
            return false;
          }
          var command;
          switch (key) {
            case 'b': // Ctrl+B
              command = COMMAND.BOLD;
              break;
            case 'i': // Ctrl+I
              command = COMMAND.ITALIC;
              break;
            case 'u': // Ctrl+U
              command = COMMAND.UNDERLINE;
              break;
            case 's': // Ctrl+S
              return true;
          }

          if (command) {
            this.fieldObject.execCommand(command);
            return true;
          }

          return false;
        };
        """);
  }

  @Test
  public void testCannotReuseAnyParamsBugWithDestructuring() {
    testSame(
        """
        function handleKeyboardShortcut({type: type}, key, isModifierPressed) {
          if (!isModifierPressed) {
            return false;
          }
          var command;
          switch (key) {
            case 'b': // Ctrl+B
              command = COMMAND.BOLD;
              break;
            case 'i': // Ctrl+I
              command = COMMAND.ITALIC;
              break;
            case 'u': // Ctrl+U
              command = COMMAND.UNDERLINE;
              break;
            case 's': // Ctrl+S
              return true;
          }

          if (command) {
            this.fieldObject.execCommand(command);
            return true;
          }

          return false;
        };
        """);
  }

  @Test
  public void testForInWithAssignment() {
    inFunction(
        """
        function f(commands) {
          var k, v, ref;
          for (k in ref = commands) {
            v = ref[k];
            alert(k + ':' + v);
          }
        }
        """,
        """
        function f(commands){
        var k;
        var ref;
        for(k in ref = commands) {
          commands=ref[k];
          alert(k+':'+commands)
        }}
        """);
  }

  @Test
  public void testUsePseudoNames() {
    usePseudoName = true;
    inFunction(
        "var x   = 0; print(x  ); var   y = 1; print(  y)",
        "var x_y = 0; print(x_y);     x_y = 1; print(x_y)");

    inFunction(
        "var x_y = 1; var x    = 0; print(x   ); var     y = 1; print(   y); print(x_y);",
        "var x_y = 1; var x_y$ = 0; print(x_y$);      x_y$ = 1; print(x_y$); print(x_y);");

    inFunction(
        """
        var x_y = 1;
        function f() {
          var x    = 0;
          print(x  );
          var y = 1;
          print( y);
          print(x_y);
        }
        """,
        """
        function f(){
          var x_y$=0;
          print(x_y$);
          x_y$=1;
          print(x_y$);
          print(x_y)
        }
        var x_y=1
        """);

    inFunction(
        """
        var x   = 0;
        print(x  );
        var   y = 1;
        print(  y);
        var closure_var;
        function bar() {
          print(closure_var);
        }
        """,
        """
        function bar(){
          print(closure_var)
        }
        var x_y=0;
        print(x_y);
        x_y=1;
        print(x_y);
        var closure_var
        """);
  }

  @Test
  public void testUsePseudoNamesWithLets() {
    usePseudoName = true;
    inFunction(
        """
        var x_y = 1;
        function f() {
          let x    = 0;
          print(x  );
          let y = 1;
          print( y);
          print(x_y);
        }
        """,
        """
        function f(){
          var x_y$=0;
          print(x_y$);
          x_y$ = 1;
          print(x_y$);
          print(x_y)
        }
        var x_y=1
        """);
  }

  @Test
  public void testMaxVars() {
    String code = "";
    for (int i = 0; i < LiveVariablesAnalysis.MAX_VARIABLES_TO_ANALYZE + 1; i++) {
      code += String.format("var x%d = 0; print(x%d);", i, i);
    }
    inFunction(code);
  }

  // Testing Es6 features
  @Test
  public void testCoalesceInInnerBlock() {
    inFunction("{ var x = 1; var y = 2; y }", "{ var x = 1;     x = 2; x }");

    inFunction("var x = 1; var y = 2; y;", "var x = 1;     x = 2; x;");
  }

  @Test
  public void testLetSimple() {
    inFunction("let x = 0; x; let y = 5; y", "var x = 0; x;     x = 5; x");

    inFunction(
        "var x = 1; var y = 2; { let z = 3; y; }", "var x = 1;     x = 2; { let z = 3; x; }");

    // First let in a block - It is unsafe for { let x = 0; x; } let y = 1; to be coalesced as
    // { let x = 0; x; } x = 1; because x will be out of scope outside of the inner scope!
    inFunction("{ let x = 0; x; } let y = 5; y;", "{ var x = 0; x; }     x = 5; x;");

    // The following situation will never happen in practice because at this point, the code has
    // been normalized so no two variables will have the same name
    // --> var x = 1; var y = 2; { let x = 3; y }
  }

  @Test
  public void testLetDifferentBlocks() {
    inFunction(
        "var x = 0; if (1) { let y = 1; x } else { let z = 1; x }",
        "var x = 0; if (1) { var y = 1; x } else {     y = 1; x }");

    inFunction(
        "var x = 0; if (1) { let y = 1; y } else { let z = 1 + x; z }",
        "var x = 0; if (1) {     x = 1; x } else {     x = 1 + x; x }");

    inFunction(
        "var x = 0; if (1) { let y = 1; y } else { let z = 1; z }; x",
        "var x = 0; if (1) { var y = 1; y } else {     y = 1; y }; x");

    inFunction(
        "if (1) { var x = 0; let y = 1; y + x} else { let z = 1; z } y;",
        "if (1) { var x = 0; let y = 1; y + x} else {     x = 1; x } y;");

    inFunction(
        "if(1) { var x = 0; x } else { var y = 0; y }",
        "if(1) { var x = 0; x } else {     x = 0; x }");

    inFunction(
        """
        if (a) {
           return a;
         } else {
           let b = a;
           let c = 1;
           return c;
         }
         return a;
        """,
        """
        if (a) {
            return a;
          } else {
            var b = a;
                b = 1;
            return b;
          }
          return a;
        """);
  }

  @Test
  public void testLetWhileLoops() {
    // Simple
    // It violates the temporal deadzone for let x = 1; while (1) { x = 2; x; let x = 0; x } to
    // be output.
    inFunction("let x = 1; for(;1;) { x; x = 2; let y = 0; y }");

    inFunction("let x = 1; for(;1;) { x = 2; x; let y = 0; y } x;");
  }

  @Test
  public void testLetForLoops() {
    // TODO (simranarora) We should get rid of declaration hoisting from the normalize pass.
    // Right now, because of declaration hoisting, this following test reads the expected code as:
    // var x = 1; for ( ; x < 10; x++) { let y = 2; x + y } x = 3
    inFunction(
        "for (let x = 1; x < 10; x ++) { let y = 2; x + y; } let z = 3;",
        "for(var x=1;x<10;x++){let y=2;x+y}x=3");

    inFunction(
        "var w = 0; for (let x = 1; x < 10; x ++) { let y = 2; x + y; } var z = 3;",
        "var w = 0; for (    w = 1; w < 10; w ++) { let y = 2; w + y; }     w = 3;");

    // Closure capture of the let variable
    // Here z should not be coalesced because variables used in functions are considered escaped
    // and this pass does not touch any escaped variables
    inFunction("let x = 3; for (let z = 1; z < 10; z++) { use(() => {z}); }");

    inFunction("for (let x = 1; x < 10; x++) { use(() => {x}); } let z = 3;");

    // Multiple lets declared in loop head
    inFunction("for (let x = 1, y = 2, z = 3; (x + z) < 10; x ++) { x + z; }");

    // Here the variable y is redeclared because the variable z in the header of the for-loop has
    // not been declared before
    inFunction("let y = 2; for (let x = 1, z = 3; (x + z) < 10; x ++) { x + z; }");
  }

  @Test
  public void testArrowFunctions() {
    inFunction(
        "var x = 1; var y = () => { let z = 0; z }", "var x = 1;     x = () => { let z = 0; z }");

    inFunction(
        "var x = 1; var y = () => { let z = 0; z }; y();",
        "var x = 1;     x = () => { let z = 0; z }; x();");

    inFunction(
        "var x = 1; var y = () => { let z = 0; z }; x;",
        "var x = 1; var y = () => { let z = 0; z }; x;");

    inFunction(
        "var x = () => { let z = 0; let y = 1; y }", "var x = () => { var z = 0;     z = 1; z }");

    inFunction(
        "var x = 1; var y = 2; var f = () => x + 1",
        "var x = 1; var y = 2;     y = () => { return x + 1; }");

    // Coalesce with arrow function parameters
    inFunction("(x) => { var y = 1; y; }", "(x) => {     x = 1; x; }");

    inFunction("(x) => { let y = 1; y; }", "(x) => {     x = 1; x; }");
  }

  @Test
  public void testCodeWithTwoFunctions() {
    // We only want to coalesce within a function, not across functions
    test(
        """
        function FUNC1() {
          var x = 1;
          var y = 2;
                  y;
        }
        function FUNC2() {
          var z = 3;
          var w = 4;
                  w;
        }
        """,
        """
        function FUNC1() {
          var x = 1;
              x = 2;
                  x;
        }
        function FUNC2() {
          var z = 3;
              z = 4;
                  z;
        }
        """);

    // Two arrow functions
    test(
        """
        () => { var x = 1; var y = 2; y; };
        () => { var z = 3; var w = 4; w; };
        """,
        """
        () => { var x = 1;     x = 2; x; };
        () => { var z = 3;     z = 4; z; };
        """);
  }

  @Test
  public void testNestedFunctionCoalescing() {
    test(
        """
        function FUNC1() {
          var x = 1;
          var y = 2;
                  y;
          function FUNC2() {
            var z = 3;
            var w = 4;
                    w;
          }
        }
        """,
        """
        function FUNC1() {
          function FUNC2() {
            var z = 3;
                z = 4;
                    z
          }
          var x = 1;
          x = 2;
          x
        }
        """);
  }

  @Test
  public void testInstanceFieldInitializerCaptureIsNotClobbered() {
    testSame(
        """
        function render(input) {
          let s = sanitize(input);
          class Box { html = s; }
          let t = input;
          log(t, input);
          return new Box();
        }
        """);
  }

  @Test
  public void testControl_innerFunctionCaptureIsNotClobbered() {
    // `s` is escaped (FUNCTION is a CFG root), so it is excluded from the interference graph
    // and `t` cannot be coalesced onto it. Nothing coalesces; `t` stays `t`.
    testSame(
        """
        function render(input) {
          let s = sanitize(input);
          let make = function() { return {html: s}; };
          let t = input;
          log(t, input);
          return make();
        }
        """);
  }

  @Test
  public void testComputedFieldInitializerCaptureIsNotClobbered() {
    testSame(
        """
        function render(input) {
          let s = sanitize(input);
          class Box { ["html"] = s; }
          let t = input;
          log(t, input);
          return new Box();
        }
        """);
  }

  @Test
  public void testCoalesceDeclarationsWithOptimizationColorsAndTypeValidation() {
    enableTypeCheck();
    replaceTypesWithColors();
    enableTypeInfoValidation();
    test(
        externs("/** @type {boolean} */ var cond; function use(...args) {}"),
        srcs(
            """
            function f(/** !{foo: number} */ obj) {
              {
                const {foo: foo} = obj;
                use(foo);
              }
            }
            function g() {
              if (cond) {
                const a = 1;
                use(a);
              } else {
                let b = 2;
                use(b);
              }
            }
            function h() {
              var y;
              do {
                let x;
                use(x);
                x = 1;
              } while (cond);
              y = 2;
              use(y);
            }
            """),
        expected(
            """
            function f(obj) {
              {
                ({foo: obj} = obj);
                use(obj);
              }
            }
            function g() {
              if (cond) {
                var a = 1;
                use(a);
              } else {
                a = 2;
                use(a);
              }
            }
            function h() {
              var y;
              do {
                y = void 0;
                use(y);
                y = 1;
              } while (cond);
              y = 2;
              use(y);
            }
            """));
  }

  private void inFunction(String src) {
    testSame("function FUNC(){" + src + "}");
  }

  private void inFunction(String src, String expected) {
    test("function FUNC(){" + src + "}", "function FUNC(){" + expected + "}");
  }
}
