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

import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.ImmutableMap;
import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class SafariSuspensionReparseWorkaroundTest extends CompilerTestCase {

  /**
   * The temporaries are named with a unique ID; {@code TMP$0} in expected code stands for the first
   * one in the test input.
   */
  private static final ImmutableMap<String, String> SPECIAL_VARIABLES_MAP =
      ImmutableMap.of("TMP", "$jscomp$saf$");

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    setGenericNameReplacements(SPECIAL_VARIABLES_MAP);
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    return new SafariSuspensionReparseWorkaround(compiler);
  }

  // Calls whose callee is not a property access.

  @Test
  public void testLocalCalleeWithAwaitInArguments() {
    // The shape of the original crash.
    test(
        """
        async function f(a, e) {
          e(await a.forEach(k => { g(k); }));
        }
        """,
        """
        async function f(a, e) {
          var TMP$0;
          e((TMP$0 = 0, await a.forEach(k => { g(k); })));
        }
        """);
  }

  @Test
  public void testAsyncContextInstrumentationShape() {
    // The innermost trigger gets the assignment, which also makes the enclosing ones deterministic.
    test(
        """
        async function f(a) {
          var ᵃᶜsuspend = ᵃᶜfactory(), ᵃᶜresume = ᵃᶜfactory(1);
          ᵃᶜresume(await ᵃᶜsuspend(g(a.forEach(k => { h(k); }))));
        }
        """,
        """
        async function f(a) {
          var TMP$0;
          var ᵃᶜsuspend = ᵃᶜfactory(), ᵃᶜresume = ᵃᶜfactory(1);
          ᵃᶜresume(await ᵃᶜsuspend(g((TMP$0 = 0, a.forEach(k => { h(k); })))));
        }
        """);
  }

  @Test
  public void testCalleeIsNotLocal() {
    // Any callee that's not a property access is rewritten, even globals and reassigned locals.
    test(
        """
        async function f() {
          let e = x;
          e = y;
          e(await a(), k => {});
          globalFn(await a(), k => {});
        }
        """,
        """
        async function f() {
          var TMP$0;
          let e = x;
          e = y;
          e((TMP$0 = 0, await a()), k => {});
          globalFn((TMP$0 = 0, await a()), k => {});
        }
        """);
  }

  @Test
  public void testValueCallees() {
    test(
        """
        async function f() {
          (0, o.m)(k => {}, await x);
          (c ? a : b)(k => {}, await x);
          g()(k => {}, await x);
          (function(a) {})(k => {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          (0, o.m)((TMP$0 = 0, k => {}), await x);
          (c ? a : b)((TMP$0 = 0, k => {}), await x);
          g()((TMP$0 = 0, k => {}), await x);
          (function(a) {})((TMP$0 = 0, k => {}), await x);
        }
        """);
  }

  @Test
  public void testFreeCallWithPropertyAccessCallee() {
    // The parser turns `(0, o.m)(...)` into a FREE_CALL of `o.m`, which is printed back as
    // `(0, o.m)(...)` and which JavaScriptCore treats as a value call.
    test(
        """
        async function f() {
          (0, o.m)(k => {}, await x);
          (0, o[k])(k => {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          (0, o.m)((TMP$0 = 0, k => {}), await x);
          (0, o[k])((TMP$0 = 0, k => {}), await x);
        }
        """);
  }

  @Test
  public void testOptionalFreeCallWithPropertyAccessCallee() {
    // The parser turns `(0, o.m)?.(...)` into an optional FREE_CALL of `o.m`, which is printed
    // back as `(0, o.m)?.(...)` and which JavaScriptCore treats as a value call.
    test(
        """
        async function f() {
          (0, o.m)?.(k => {}, await x);
          (0, o[k])?.(k => {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          (0, o.m)?.((TMP$0 = 0, k => {}), await x);
          (0, o[k])?.((TMP$0 = 0, k => {}), await x);
        }
        """);
  }

  @Test
  public void testFreeCallsWithPropertyAccessCalleesArePrintedAsValueCalls() {
    // The free call handling relies on how these are parsed and printed.
    Node parsed = parseExpectedJs("(0, o.m)(x); (0, o.m)?.(x);");
    Node parsedCall = parsed.getFirstChild().getFirstChild().getOnlyChild();
    Node parsedOptChainCall = parsed.getFirstChild().getSecondChild().getOnlyChild();
    for (Node c : new Node[] {parsedCall, parsedOptChainCall}) {
      assertThat(c.getFirstChild().isGetProp()).isTrue();
      assertThat(c.getBooleanProp(Node.FREE_CALL)).isTrue();
    }
    assertThat(parsedOptChainCall.isOptChainCall()).isTrue();

    Node call = IR.call(IR.getprop(IR.name("o"), "m"), IR.name("x"));
    call.putBooleanProp(Node.FREE_CALL, true);
    assertThat(new CodePrinter.Builder(call).build()).isEqualTo("(0,o.m)(x)");

    Node optChainCall = IR.startOptChainCall(IR.getprop(IR.name("o"), "m"), IR.name("x"));
    optChainCall.putBooleanProp(Node.FREE_CALL, true);
    assertThat(new CodePrinter.Builder(optChainCall).build()).isEqualTo("(0,o.m)?.(x)");
  }

  @Test
  public void testOptionalCall() {
    test(
        "async function f() { e?.(await x, k => {}); }",
        "async function f() { var TMP$0; e?.((TMP$0 = 0, await x), k => {}); }");
  }

  @Test
  public void testIndirectEval() {
    test(
        "async function f() { (0, eval)(k => {}, await x); }",
        "async function f() { var TMP$0; (0, eval)((TMP$0 = 0, k => {}), await x); }");
  }

  @Test
  public void testSpreadArgument() {
    test(
        "async function f() { e(...xs.map(k => {}), await y); }",
        "async function f() { var TMP$0; e(...(TMP$0 = 0, xs.map(k => {})), await y); }");
  }

  // `new`

  @Test
  public void testNew() {
    test(
        "async function f() { new C(k => {}, await x); }",
        "async function f() { var TMP$0; new C((TMP$0 = 0, k => {}), await x); }");
  }

  @Test
  public void testNewWithPropertyAccessCallee() {
    // Unlike calls, `new` uses the flag for any callee.
    test(
        "async function f() { new a.C(k => {}, await x); }",
        "async function f() { var TMP$0; new a.C((TMP$0 = 0, k => {}), await x); }");
  }

  // Computed property accesses

  @Test
  public void testComputedPropertyRead() {
    test(
        "async function f() { use.it(o[a.find(k => {})], await x); }",
        "async function f() { var TMP$0; use.it(o[(TMP$0 = 0, a.find(k => {}))], await x); }");
  }

  @Test
  public void testComputedPropertyCall() {
    // Only the subscript matters for `o[S](...)`, not the arguments.
    test(
        """
        async function f() {
          o[a.find(k => {})](await x);
          o[s](k => {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          o[(TMP$0 = 0, a.find(k => {}))](await x);
          o[s](k => {}, await x);
        }
        """);
  }

  @Test
  public void testOptionalComputedProperty() {
    test(
        "async function f() { o?.[a.find(k => {})](await x); }",
        "async function f() { var TMP$0; o?.[(TMP$0 = 0, a.find(k => {}))](await x); }");
  }

  @Test
  public void testComputedPropertyIncrementAndDecrement() {
    test(
        """
        async function f() {
          ++o[a.find(k => {})], await x;
          o[a.find(k => {})]--, await x;
        }
        """,
        """
        async function f() {
          var TMP$0;
          ++o[(TMP$0 = 0, a.find(k => {}))], await x;
          o[(TMP$0 = 0, a.find(k => {}))]--, await x;
        }
        """);
  }

  @Test
  public void testComputedPropertyInVanillaForInitializer() {
    // The initializer of a vanilla `for` is an expression (e.g. after Denormalize), not a target.
    test(
        "async function f() { for (o[await a.find(k => {})]; c; ) {} }",
        "async function f() { var TMP$0; for (o[(TMP$0 = 0, await a.find(k => {}))]; c; ) {} }");
  }

  @Test
  public void testComputedPropertyForInAndForOfTargets() {
    testSame(
        """
        async function f() {
          for (o[a.find(k => {})] in await x) {}
          for (o[a.find(k => {})] of await x) {}
          for await (o[a.find(k => {})] of x) {}
        }
        """);
  }

  @Test
  public void testComputedPropertyAssignmentTargetsAndDelete() {
    testSame(
        """
        async function f() {
          o[a.find(k => {})] = await x;
          o[a.find(k => {})] += await x;
          [o[a.find(k => {})]] = await x;
          delete o[a.find(k => {})], await x;
        }
        """);
  }

  // Binary operators

  @Test
  public void testBinaryOperatorRightOperand() {
    test(
        "async function f() { const z = x * a.find(k => {}) + await y; }",
        "async function f() { var TMP$0; const z = x * (TMP$0 = 0, a.find(k => {})) + await y; }");
  }

  @Test
  public void testAllAffectedBinaryOperators() {
    for (String op :
        new String[] {
          "+",
          "-",
          "*",
          "/",
          "%",
          "**",
          "<<",
          ">>",
          ">>>",
          "&",
          "|",
          "^",
          "==",
          "!=",
          "===",
          "!==",
          "<",
          ">",
          "<=",
          ">=",
          "instanceof",
          "in"
        }) {
      test(
          "async function f() { use.it(x " + op + " a.find(k => {}), await y); }",
          "async function f() { var TMP$0; use.it(x "
              + op
              + " (TMP$0 = 0, a.find(k => {})), await y); }");
    }
  }

  @Test
  public void testBinaryOperatorLeftOperandIsNotAffected() {
    testSame("async function f() { use.it(a.find(k => {}) + x, await y); }");
  }

  @Test
  public void testUnaffectedOperators() {
    testSame(
        """
        async function f() {
          use.it(x && a.find(k => {}), await y);
          use.it(x || a.find(k => {}), await y);
          use.it(x ?? a.find(k => {}), await y);
          use.it(x ? z : a.find(k => {}), await y);
          use.it((x, a.find(k => {})), await y);
          use.it(!a.find(k => {}), await y);
          use.it(typeof a.find(k => {}), await y);
          x += a.find(k => {}), await y;
          x = a.find(k => {}), await y;
        }
        """);
  }

  // Unaffected shapes

  @Test
  public void testPropertyAccessCalls() {
    testSame(
        """
        async function f() {
          o.m(k => {}, await x);
          o.m?.(k => {}, await x);
          o?.m(k => {}, await x);
          g.call(null, k => {}, await x);
          g.apply(null, [k => {}, await x]);
        }
        """);
  }

  @Test
  public void testTaggedTemplate() {
    testSame("async function f() { tag`${k => {}}${await x}`; }");
  }

  @Test
  public void testDirectEval() {
    testSame("async function f() { eval(k => {}, await x); }");
  }

  @Test
  public void testFunctionsWithoutParametersDontTrigger() {
    testSame(
        """
        async function f() {
          e(() => {}, await x);
          e(function() {}, await x);
          e({m() {}, get g() { return 1; }}, await x);
          e(class { m() {} }, await x);
        }
        """);
  }

  @Test
  public void testFunctionsWithParametersTrigger() {
    test(
        """
        async function f() {
          e(function(a) {}, await x);
          e((...rest) => {}, await x);
          e(({a}) => {}, await x);
          e((a = 1) => {}, await x);
          e({m(a) {}}, await x);
          e({set s(v) {}}, await x);
          e(class { constructor(a) {} }, await x);
          e(class { m(a) {} }, await x);
          e(async a => {}, await x);
          e(function*(a) {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          e((TMP$0 = 0, function(a) {}), await x);
          e((TMP$0 = 0, (...rest) => {}), await x);
          e((TMP$0 = 0, ({a}) => {}), await x);
          e((TMP$0 = 0, (a = 1) => {}), await x);
          e((TMP$0 = 0, {m(a) {}}), await x);
          e((TMP$0 = 0, {set s(v) {}}), await x);
          e((TMP$0 = 0, class { constructor(a) {} }), await x);
          e((TMP$0 = 0, class { m(a) {} }), await x);
          e((TMP$0 = 0, async a => {}), await x);
          e((TMP$0 = 0, function*(a) {}), await x);
        }
        """);
  }

  @Test
  public void testFunctionsInsideOtherFunctionsDontTrigger() {
    testSame(
        """
        async function f() {
          e(() => { return k => {}; }, await x);
          e(function() { g(k => {}); }, await x);
        }
        """);
  }

  @Test
  public void testExistingAssignmentInSpan() {
    testSame(
        """
        async function f() {
          e(z = 1, k => {}, await x);
          e(z += 1, k => {}, await x);
          e(z++, k => {}, await x);
          e(--z, k => {}, await x);
          e([a, b] = c, k => {}, await x);
        }
        """);
  }

  @Test
  public void testAssignmentsThatDontCount() {
    // Assignments inside nested functions, including their parameter defaults, aren't counted on a
    // cache hit, so they don't make the flag deterministic.
    test(
        """
        async function f() {
          e(k => { z = 1; }, await x);
          e((k = z = 1) => {}, await x);
          e(z ||= 1, k => {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          e((TMP$0 = 0, k => { z = 1; }), await x);
          e((TMP$0 = 0, (k = z = 1) => {}), await x);
          e((TMP$0 = 0, z ||= 1), k => {}, await x);
        }
        """);
  }

  // Where the suspension is

  @Test
  public void testSuspensionAfterTriggerInSameExpression() {
    // The result of `e(...)` is pending across the `await`.
    test(
        "async function f() { use(e(k => {}) + await y); }",
        "async function f() { var TMP$0; use(e((TMP$0 = 0, k => {})) + await y); }");
  }

  @Test
  public void testSuspensionOfTriggerResult() {
    test(
        "async function f() { await e(k => {}); }",
        "async function f() { var TMP$0; await e((TMP$0 = 0, k => {})); }");
  }

  @Test
  public void testSuspensionInOtherStatement() {
    testSame(
        """
        async function f() {
          e(k => {});
          await x;
          if (e(k => {})) {
            await x;
          }
        }
        """);
  }

  @Test
  public void testFullExpressionKinds() {
    test(
        """
        async function f() {
          const a = e(k => {}, await x);
          if (e(k => {}, await x)) {}
          for (let i = e(k => {}, await x); i < e(k => {}, await x); i = e(k => {}, await x)) {}
          for (const v of e(k => {}, await x)) {}
          switch (e(k => {}, await x)) { case e(k => {}, await x): }
          throw e(k => {}, await x);
          return e(k => {}, await x);
        }
        """,
        """
        async function f() {
          var TMP$0;
          const a = e((TMP$0 = 0, k => {}), await x);
          if (e((TMP$0 = 0, k => {}), await x)) {}
          for (let i = e((TMP$0 = 0, k => {}), await x);
              i < e((TMP$0 = 0, k => {}), await x);
              i = e((TMP$0 = 0, k => {}), await x)) {}
          for (const v of e((TMP$0 = 0, k => {}), await x)) {}
          switch (e((TMP$0 = 0, k => {}), await x)) { case e((TMP$0 = 0, k => {}), await x): }
          throw e((TMP$0 = 0, k => {}), await x);
          return e((TMP$0 = 0, k => {}), await x);
        }
        """);
  }

  @Test
  public void testFullExpressionKinds_moreStatements() {
    test(
        """
        async function f() {
          label: e(k => {}, await x);
          try {} catch ({a = e(k => {}, await x)}) {}
          do {} while (e(k => {}, await x));
          for (const p in e(k => {}, await x)) {}
        }
        """,
        """
        async function f() {
          var TMP$0;
          label: e((TMP$0 = 0, k => {}), await x);
          try {} catch ({a = e((TMP$0 = 0, k => {}), await x)}) {}
          do {} while (e((TMP$0 = 0, k => {}), await x));
          for (const p in e((TMP$0 = 0, k => {}), await x)) {}
        }
        """);
  }

  @Test
  public void testEachDeclaratorIsSeparateFullExpression() {
    testSame(
        """
        async function f() {
          var a = e(k => {}), b = await x;
          for (let c = e(k => {}), d = await x; ; ) {}
        }
        """);
  }

  @Test
  public void testClassDeclarationIsOneFullExpression() {
    test(
        """
        async function f() {
          class C extends (await x) {
            [e(k => {})]() {}
          }
        }
        """,
        """
        async function f() {
          var TMP$0;
          class C extends (await x) {
            [e((TMP$0 = 0, k => {}))]() {}
          }
        }
        """);
  }

  @Test
  public void testForAwaitHeader() {
    test(
        "async function f() { for await (const v of e(k => {})) {} }",
        "async function f() { var TMP$0; for await (const v of e((TMP$0 = 0, k => {}))) {} }");
  }

  @Test
  public void testDeadBranch() {
    // WebKit's regression test for the bug: the trigger is in a dead branch, but the generator
    // frame layout is shared by all suspension points.
    test(
        """
        async function f() {
          if (false) {
            log(await foo(bar => ({bar})));
          } else {
            await x();
            log();
          }
        }
        """,
        """
        async function f() {
          var TMP$0;
          if (false) {
            log(await foo((TMP$0 = 0, bar => ({bar}))));
          } else {
            await x();
            log();
          }
        }
        """);
  }

  // Kinds of functions

  @Test
  public void testNonSuspendingFunctions() {
    testSame(
        """
        function f() { e(k => {}, x); }
        async function g() { e(k => {}, x); }
        function* h() { e(k => {}, x); }
        e(k => {}, x);
        """);
  }

  @Test
  public void testAwaitInNestedFunctionDoesntCount() {
    testSame("async function f() { e(k => {}, async () => { await x; }); }");
  }

  @Test
  public void testGenerator() {
    test(
        "function* f() { e(yield x, k => {}); }",
        "function* f() { var TMP$0; e((TMP$0 = 0, yield x), k => {}); }");
  }

  @Test
  public void testYieldStar() {
    test(
        "function* f() { e(yield* x, k => {}); }",
        "function* f() { var TMP$0; e((TMP$0 = 0, yield* x), k => {}); }");
  }

  @Test
  public void testAsyncGenerator() {
    test(
        "async function* f() { e(await x, k => {}); e(yield, k => {}); }",
        """
        async function* f() {
          var TMP$0;
          e((TMP$0 = 0, await x), k => {});
          e((TMP$0 = 0, yield), k => {});
        }
        """);
  }

  @Test
  public void testAsyncMethods() {
    test(
        """
        class C {
          async m() { e(await x, k => {}); }
          *g() { e(yield x, k => {}); }
        }
        const o = {async m() { e(await x, k => {}); }};
        """,
        """
        class C {
          async m() { var TMP$0; e((TMP$0 = 0, await x), k => {}); }
          *g() { var TMP$1; e((TMP$1 = 0, yield x), k => {}); }
        }
        const o = {async m() { var TMP$2; e((TMP$2 = 0, await x), k => {}); }};
        """);
  }

  @Test
  public void testAsyncArrowWithBlockBody() {
    test(
        "const f = async () => { e(await x, k => {}); };",
        "const f = async () => { var TMP$0; e((TMP$0 = 0, await x), k => {}); };");
  }

  @Test
  public void testAsyncArrowWithConciseBody() {
    test(
        "const f = async () => e(await x, k => {});",
        "const f = async () => { var TMP$0; return e((TMP$0 = 0, await x), k => {}); };");
  }

  @Test
  public void testOneTemporaryPerFunction() {
    test(
        """
        async function f() {
          e(await x, k => {});
          async function g() {
            e(await x, k => {});
          }
          e(await x, k => {});
        }
        """,
        """
        async function f() {
          var TMP$0;
          e((TMP$0 = 0, await x), k => {});
          async function g() {
            var TMP$1;
            e((TMP$1 = 0, await x), k => {});
          }
          e((TMP$0 = 0, await x), k => {});
        }
        """);
  }

  @Test
  public void testNestedTriggersInSameSpan() {
    // Once the inner call has an assignment in its arguments, the outer call has one too.
    test(
        "async function f() { a(b(c(k => {})), await x); }",
        "async function f() { var TMP$0; a(b(c((TMP$0 = 0, k => {}))), await x); }");
  }

  @Test
  public void testDeeplyNestedTriggers() {
    // Every level is a trigger, so this would be slow if each level re-walked its whole span to
    // look for functions. (The depth is limited by the parser.)
    int depth = 100;
    String binary = "x + (".repeat(depth) + "g(k => {})" + ")".repeat(depth);
    String binaryRewritten = "x + (".repeat(depth) + "g((TMP$0 = 0, k => {}))" + ")".repeat(depth);
    String calls = "h(".repeat(depth) + "k => {}" + ")".repeat(depth);
    String callsRewritten = "h(".repeat(depth) + "(TMP$0 = 0, k => {})" + ")".repeat(depth);
    test(
        "async function f() { use(" + binary + ", " + calls + ", await y); }",
        "async function f() { var TMP$0; use("
            + binaryRewritten
            + ", "
            + callsRewritten
            + ", await y); }");
  }

  @Test
  public void testClassFieldInitializersAndStaticBlocksAreSeparateCode() {
    testSame(
        """
        async function f() {
          class C {
            x = e(k => {});
            static { e(k => {}); }
            [await y]() {}
          }
        }
        """);
  }

  // Gating

  @Test
  public void testShouldRun_defaultOptions() {
    CompilerOptions options = new CompilerOptions();
    options.setLanguageOut(LanguageMode.ECMASCRIPT_2017);
    assertThat(options.getSafariSuspensionReparseWorkaround()).isTrue();
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
  }

  @Test
  public void testShouldRun_disabledByOption() {
    CompilerOptions options = new CompilerOptions();
    options.setLanguageOut(LanguageMode.ECMASCRIPT_2017);
    options.setSafariSuspensionReparseWorkaround(false);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isFalse();
  }

  @Test
  public void testShouldRun_outputLanguage() {
    CompilerOptions options = new CompilerOptions();
    options.setLanguageOut(LanguageMode.ECMASCRIPT_NEXT);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
    // Generators are still native.
    options.setLanguageOut(LanguageMode.ECMASCRIPT_2015);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
    options.setLanguageOut(LanguageMode.ECMASCRIPT5);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isFalse();
  }

  @Test
  public void testShouldRun_browserFeaturesetYear() {
    CompilerOptions options = new CompilerOptions();
    options.setBrowserFeaturesetYear(2012);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isFalse();
    options.setBrowserFeaturesetYear(2018);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
    options.setBrowserFeaturesetYear(2024);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
    options.setBrowserFeaturesetYear(2025);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
    // Safari 17/18 holdouts are still in use for 2026 targets, so the workaround stays on.
    options.setBrowserFeaturesetYear(2026);
    assertThat(options.shouldRunSafariSuspensionReparseWorkaround()).isTrue();
  }
}
