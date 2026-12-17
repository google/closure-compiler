/*
 * Copyright 2007 The Closure Compiler Authors.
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

import com.google.javascript.jscomp.parsing.parser.FeatureSet;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.Token;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * @author nicksantos@google.com (Nick Santos)
 */
@RunWith(JUnit4.class)
public final class ProcessDefinesTest extends CompilerTestCase {

  public ProcessDefinesTest() {
    super(DEFAULT_EXTERNS + "var externMethod;");
  }

  private final Map<String, Node> overrides = new HashMap<>();
  private GlobalNamespace namespace;
  private ProcessDefines.Mode mode;
  private boolean recognizeClosureDefines = true;

  private boolean enableJ2clPasses = false;
  private boolean enableDefineWithoutGoogDefineCheck = false;

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    overrides.clear();
    mode = ProcessDefines.Mode.CHECK_AND_OPTIMIZE;
    enableDefineWithoutGoogDefineCheck = false;

    // ProcessDefines emits warnings if the user tries to re-define a constant,
    // but the constant is not defined anywhere in the binary.
    allowSourcelessWarnings();
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    if (enableJ2clPasses) {
      J2clSourceFileChecker.markToRunJ2clPasses(compiler);
    }
    return new ProcessDefinesWithInjectedNamespace(compiler);
  }

  private FeatureSet outputFeatureSet = FeatureSet.ES2017;

  private static final Pattern ZONE_INPUT_PATTERN = Pattern.compile(".*/packages/zone.js/.*\\.js");

  @Override
  protected CompilerOptions getOptions() {
    CompilerOptions options = super.getOptions();

    options.setOutputFeatureSet(outputFeatureSet);
    options.setEnableZonesDefineName("javascript.angular2.ENABLE_ZONES");
    options.setZoneInputPattern(ZONE_INPUT_PATTERN);
    if (enableDefineWithoutGoogDefineCheck) {
      options.setWarningLevel(DiagnosticGroups.DEFINE_WITHOUT_GOOG_DEFINE, CheckLevel.ERROR);
    }
    return options;
  }

  /**
   * Helper for tests that expects definitions to remain unchanged, such that {@code definitions+js}
   * is converted to {@code definitions+expected}.
   */
  private void testWithPrefix(String definitions, String js, String expected) {
    test(definitions + js, definitions + expected);
  }

  @Test
  public void testBasicDefine1() {
    test("/** @define {boolean} */ var DEF = true", "/** @define {boolean} */ var DEF=true");
  }

  @Test
  public void testBasicDefine2() {
    test("/** @define {string} */ var DEF = 'a'", "/** @define {string} */ var DEF=\"a\"");
  }

  @Test
  public void testBasicDefine3() {
    test("/** @define {number} */ var DEF = 0", "/** @define {number} */ var DEF=0");
  }

  @Test
  public void testDefineBadType() {
    test(
        srcs("/** @define {Object} */ var DEF = {}"),
        error(ProcessDefines.INVALID_DEFINE_TYPE),
        error(ProcessDefines.INVALID_DEFINE_VALUE));
  }

  @Test
  public void testDefineBadType_nullishCoalesce() {
    test(srcs("/** @define {string} */ var DEF = 'a' ?? 'b'"));
    testError("/** @define {string} */ var DEF = 'a' ?? null", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testChecksOnlyProducesErrors() {
    mode = ProcessDefines.Mode.CHECK;
    test(
        srcs("/** @define {Object} */ var DEF = {}"),
        error(ProcessDefines.INVALID_DEFINE_TYPE),
        error(ProcessDefines.INVALID_DEFINE_VALUE));
  }

  @Test
  public void testUnknownDefineWarning() {
    mode = ProcessDefines.Mode.OPTIMIZE;
    overrides.put("a.B", new Node(Token.TRUE));
    test("var a = {};", "var a = {};", warning(ProcessDefines.UNKNOWN_DEFINE_WARNING));
  }

  @Test
  public void testDefineWithBadValue1() {
    testError(
        "/** @define {boolean} */ var DEF = new Boolean(true);",
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineWithBadValue2() {
    testError("/** @define {string} */ var DEF = 'x' + y;", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineWithBadValue3() {
    // alias is not const
    testError(
        "let x = 'x'; /** @define {string} */ var DEF = x;", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineWithBadValue4() {
    testError("/** @define {string} */ var DEF = null;", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineWithBadValue5() {
    testError("/** @define {string} */ var DEF = undefined;", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineWithBadValue6() {
    testError("/** @define {string} */ var DEF = NaN;", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testGoogDefineWithBadValue() {
    testError(
        "/** @define {boolean} */ var DEF = goog.define('DEF_XYZ', new Boolean(true));",
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineWithLet() {
    testError(
        "/** @define {boolean} */ let DEF = new Boolean(true);",
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineInExterns() {
    testSame(externs(DEFAULT_EXTERNS + "/** @define {boolean} */ var EXTERN_DEF;"), srcs(""));
  }

  @Test
  public void testDefineInExternsPlusUsage() {
    testSame(
        externs(DEFAULT_EXTERNS + "/** @define {boolean} */ var EXTERN_DEF;"),
        srcs("/** @define {boolean} */ var DEF = EXTERN_DEF"));
  }

  @Test
  public void testNonDefineInExternsPlusUsage() {
    testError(
        externs(DEFAULT_EXTERNS + "/** @const {boolean} */ var EXTERN_NON_DEF;"),
        srcs("/** @define {boolean} */ var DEF = EXTERN_NON_DEF"),
        error(ProcessDefines.INVALID_DEFINE_VALUE));
  }

  @Test
  public void testDefineCompiledInExterns() {
    testSame(externs(DEFAULT_EXTERNS + "/** @define {boolean} */ var COMPILED;"), srcs(""));
  }

  @Test
  public void testDefineWithDependentValue() {
    test(
        """
        /** @define {boolean} */ var BASE = false;
        /** @define {boolean} */ var DEF = !BASE;
        """,
        """
        /** @define {boolean} */ var BASE = false;
        /** @define {boolean} */ var DEF = !BASE
        """);
    test(
        """
        var a = {};
        /** @define {boolean} */ a.BASE = false;
        /** @define {boolean} */ a.DEF = !a.BASE;
        """,
        """
        var a={};
        /** @define {boolean} */ a.BASE = false;
        /** @define {boolean} */ a.DEF = !a.BASE
        """);
  }

  @Test
  public void testDefineWithInvalidDependentValue() {
    testError(
        """
        var BASE = false;
        /** @define {boolean} */ var DEF = !BASE;
        """,
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testOverriding1() {
    overrides.put("DEF_OVERRIDE_TO_TRUE", new Node(Token.TRUE));
    overrides.put("DEF_OVERRIDE_TO_FALSE", new Node(Token.FALSE));
    test(
        """
        /** @define {boolean} */ var DEF_OVERRIDE_TO_TRUE = false;
        /** @define {boolean} */ var DEF_OVERRIDE_TO_FALSE = true
        """,
        """
        /** @define {boolean} */ var DEF_OVERRIDE_TO_TRUE = true;
        /** @define {boolean} */var DEF_OVERRIDE_TO_FALSE=false
        """);
  }

  @Test
  public void testOverriding2() {
    overrides.put("DEF_OVERRIDE_TO_TRUE", new Node(Token.TRUE));
    String normalConst = "var DEF_OVERRIDE_TO_FALSE=true;";
    testWithPrefix(
        normalConst,
        "/** @define {boolean} */ var DEF_OVERRIDE_TO_TRUE = false",
        "/** @define {boolean} */ var DEF_OVERRIDE_TO_TRUE = true");
  }

  @Test
  public void testOverriding3() {
    overrides.put("DEF_OVERRIDE_TO_TRUE", new Node(Token.TRUE));
    test(
        "/** @define {boolean} */ var DEF_OVERRIDE_TO_TRUE = true;",
        "/** @define {boolean} */ var DEF_OVERRIDE_TO_TRUE = true");
  }

  @Test
  public void testOverridingString0() {
    test(
        "/** @define {string} */ var DEF_OVERRIDE_STRING = 'x';",
        "/** @define {string} */ var DEF_OVERRIDE_STRING=\"x\"");
  }

  @Test
  public void testOverridingString1() {
    test(
        "/** @define {string} */ var DEF_OVERRIDE_STRING = 'x' + 'y';",
        "/** @define {string} */ var DEF_OVERRIDE_STRING=\"x\" + \"y\"");
  }

  @Test
  public void testOverridingString2() {
    overrides.put("DEF_OVERRIDE_STRING", Node.newString("foo"));
    test(
        "/** @define {string} */ var DEF_OVERRIDE_STRING = 'x';",
        "/** @define {string} */ var DEF_OVERRIDE_STRING=\"foo\"");
  }

  @Test
  public void testOverridingString3() {
    overrides.put("DEF_OVERRIDE_STRING", Node.newString("foo"));
    test(
        "/** @define {string} */ var DEF_OVERRIDE_STRING = 'x' + 'y';",
        "/** @define {string} */ var DEF_OVERRIDE_STRING=\"foo\"");
  }

  @Test
  public void testMisspelledOverride() {
    overrides.put("DEF_BAD_OVERIDE", new Node(Token.TRUE)); // NOTYPO: Intentional misspelling.
    test(
        "/** @define {boolean} */ var DEF_BAD_OVERRIDE = true",
        "/** @define {boolean} */ var DEF_BAD_OVERRIDE = true",
        warning(ProcessDefines.UNKNOWN_DEFINE_WARNING));
  }

  @Test
  public void testCompiledIsKnownDefine() {
    overrides.put("COMPILED", new Node(Token.TRUE));
    testSame("");
  }

  @Test
  public void testDisallowTestOnlyCodeIsKnownDefine() {
    overrides.put("goog.DISALLOW_TEST_ONLY_CODE", new Node(Token.FALSE));
    testSame("");
  }

  @Test
  public void testSimpleReassign1() {
    test(
        srcs(
            """
            /** @define {boolean} */ var DEF = false;
            DEF = true;
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testSimpleReassign2() {
    test(
        srcs(
            """
            /** @define {number|boolean} */ var DEF=false;
            DEF=true;
            DEF=3
            """),
        error(ProcessDefines.NON_CONST_DEFINE),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testSimpleReassign3() {
    test(
        srcs(
            """
            /** @define {boolean} */ var DEF = false;
            var x;
            x = DEF = true;
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testDefineAssignedToSimpleAlias() {
    testSame(
        """
        const x = true;
        const ALIAS = x;
        /** @define {boolean} */ const DEF2 = ALIAS;
        """);
  }

  @Test
  public void testDefineAssignedToNonConstAlias() {
    testError(
        """
        let X = true;
        X = false;
        /** @define {boolean} */ const DEF2 = X;
        """,
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineAssignedToEnumAlias() {
    testError(
        """
        /** @enum {string} */ const E = {A: 'a'};
        /** @define {string} */ const DEF2 = E.A;
        """,
        // TODO(sdh): It would be nice if this worked, but doesn't seem worth implementing.
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineAssignedToDefineAlias() {
    overrides.put("DEF2", new Node(Token.TRUE));
    test(
        """
        /** @define {boolean} */ const DEF1 = false;
        const ALIAS = DEF1;
        /** @define {boolean} */ const DEF2 = ALIAS;
        """,
        """
        /** @define {boolean} */ const DEF1 = false;
        const ALIAS = DEF1;
        /** @define {boolean} */ const DEF2 = true;
        """);
  }

  @Test
  public void testDefineAssignedToQualifiedNameAlias() {
    overrides.put("DEF1", new Node(Token.TRUE));
    test(
        """
        const ns = {};
        /** @define {boolean} */ const DEF1 = false;
        /** @const */ ns.ALIAS = DEF1;
        /** @define {boolean} */ const DEF2 = ns.ALIAS;
        """,
        """
        const ns = {};
        /** @define {boolean} */ const DEF1 = true;
        /** @const */ ns.ALIAS = DEF1;
        /** @define {boolean} */ const DEF2 = ns.ALIAS;
        """);
  }

  @Test
  public void testDefineAssignedToNonconstDefineAlias() {
    testError(
        """
        /** @define {boolean} */ const DEF1 = false;
        var ALIAS = DEF1;
        /** @define {boolean} */ const DEF2 = ALIAS;
        """,
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testDefineAssignedToNonconstQualifiedNameAlias() {
    testError(
        """
        const ns = {};
        /** @define {boolean} */ const DEF1 = false;
        ns.ALIAS = DEF1;
        /** @define {boolean} */ const DEF2 = ns.ALIAS;
        """,
        ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testAssignBeforeDeclaration_var() {
    test(
        srcs("DEF=false;var b=false,/** @define {boolean} */DEF=true,c=false"),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testAssignBeforeDeclaration_const() {
    test(
        srcs("DEF=false;const b=false,/** @define {boolean} */DEF=true,c=false"),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testAssignBeforeDeclaration_var_withOverride() {
    overrides.put("DEF_OVERRIDE_TO_TRUE", new Node(Token.TRUE));
    test(
        srcs(
            """
            DEF_OVERRIDE_TO_TRUE = 3;
            /** @define {boolean|number} */ var DEF_OVERRIDE_TO_TRUE = false;
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testEmptyDeclaration() {
    testError("/** @define {boolean} */ var DEF;", ProcessDefines.INVALID_DEFINE_VALUE);
  }

  @Test
  public void testReassignAfterCall() {
    testError(
        "/** @define {boolean} */var DEF=true;externMethod();DEF=false",
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testReassignAfterRef() {
    testError(
        "/** @define {boolean} */var DEF=true;var x = DEF;DEF=false",
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testReassignWithExpr() {
    test(
        srcs("/** @define {boolean} */var DEF=true;var x;DEF=x=false"),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testReassignAfterRefInConditional() {
    testError(
        "/** @define {boolean} */var DEF=true; if (false) {var x=DEF} DEF=false;",
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testAssignInFunctionScope() {
    testError(
        "/** @define {boolean} */var DEF=true;function foo() {DEF=false};",
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testDeclareInFunctionScope() {
    testError(
        "function foo() {/** @define {boolean} */var DEF=true;};",
        ProcessDefines.INVALID_DEFINE_LOCATION);
  }

  @Test
  public void testDeclareInFunctionScope_withOtherSet() {
    test(
        srcs(
            """
            var DEF = 0;
            function foo() {
              /** @define {boolean} */ DEF=true;
            };
            """),
        error(ProcessDefines.INVALID_DEFINE_LOCATION));
  }

  @Test
  public void testDeclareInBlockScope() {
    testError(
        "{ /** @define {boolean} */ const DEF=true; };", //
        ProcessDefines.INVALID_DEFINE_LOCATION);
  }

  @Test
  public void testDeclareInClassStaticBlock() {
    testError(
        "class C {static {/** @define {boolean} */ const DEF=true;}}",
        ProcessDefines.INVALID_DEFINE_LOCATION);
  }

  @Test
  public void testDefineAssignmentInLoop() {
    testError(
        "/** @define {boolean} */var DEF=true;var x=0;while (x) {DEF=false;}",
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testWithNoDefines() {
    testSame("var DEF=true;var x={};x.foo={}");
  }

  @Test
  public void testNamespacedDefine1() {
    test(
        srcs("var a = {}; /** @define {boolean} */ a.B = false; a.B = true;"),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testNamespacedDefine2a() {
    overrides.put("a.B", new Node(Token.TRUE));
    test(
        "var a = {}; /** @define {boolean} */ a.B = false;",
        "var a = {}; /** @define {boolean} */ a.B = true;");
  }

  @Test
  public void testNamespacedDefine2b() {
    overrides.put("a.B", new Node(Token.TRUE));
    testError(
        "var a = { /** @define {boolean} */ B : false };", //
        ProcessDefines.INVALID_DEFINE_LOCATION);
  }

  @Test
  public void testNamespacedDefine2c() {
    overrides.put("a.B", new Node(Token.TRUE));
    testError(
        "var a = { /** @define {boolean} */ get B() { return false } };",
        ProcessDefines.INVALID_DEFINE_LOCATION);
  }

  @Test
  public void testNamespacedDefine3() {
    overrides.put("a.B", new Node(Token.TRUE));
    test("var a = {};", "var a = {};", warning(ProcessDefines.UNKNOWN_DEFINE_WARNING));
  }

  @Test
  public void testNamespacedDefine4() {
    overrides.put("a.B", new Node(Token.TRUE));
    test(
        "var a = {}; /** @define {boolean} */ a.B = false;",
        "var a = {}; /** @define {boolean} */ a.B = true;");
  }

  @Test
  public void testGoogDefine_notOverridden() {
    test(
        "/** @define {boolean} */ const B = goog.define('a.B', false);",
        "/** @define {boolean} */ const B = false;");
  }

  @Test
  public void testGoogDefine_overridden() {
    overrides.put("a.B", new Node(Token.TRUE));
    test(
        "/** @define {boolean} */ const B = goog.define('a.B', false);",
        "/** @define {boolean} */ const B = true;");
  }

  @Test
  public void testGoogDefineAllowedFormats_notOverridden() {
    String jsdoc = "/** @define {number} */\n";
    test(jsdoc + "var name = goog.define('name', 1);", jsdoc + "var name = 1");
    test(jsdoc + "var name = goog.define('otherName', 1);", jsdoc + "var name = 1");
    test(jsdoc + "const name = goog.define('name', 1);", jsdoc + "const name = 1");
    test(
        "const ns = {};\n" + jsdoc + "ns.name = goog.define('ns.name', 1);",
        "const ns = {};\n" + jsdoc + "ns.name = 1;");
  }

  @Test
  public void testGoogDefine_invalidCallFormats() {
    mode = ProcessDefines.Mode.CHECK;

    String jsdoc = "/** @define {number} */\n";
    testError("const name = goog.define('name', 1);", ProcessDefines.MISSING_DEFINE_ANNOTATION);
    testError(
        "const name = {};\n" + jsdoc + "name.two = goog.define('name.2', 1);",
        ProcessDefines.INVALID_DEFINE_NAME_ERROR);
    testError(jsdoc + "const x = goog.define();", ClosurePrimitiveErrors.NULL_ARGUMENT_ERROR);
    testError(
        jsdoc + "const value = goog.define('value');", ClosurePrimitiveErrors.NULL_ARGUMENT_ERROR);
    testError(
        jsdoc + "const five = goog.define(5);", ClosurePrimitiveErrors.INVALID_ARGUMENT_ERROR);
    testError(
        jsdoc + "const five = goog.define('FOO', 5, 6);",
        ClosurePrimitiveErrors.TOO_MANY_ARGUMENTS_ERROR);

    testError(
        jsdoc + "const templateName = goog.define(`templateName`, 1);",
        ClosurePrimitiveErrors.INVALID_ARGUMENT_ERROR);
    testError(
        jsdoc + "const templateName = goog.define(`${template}Name`, 1);",
        ClosurePrimitiveErrors.INVALID_ARGUMENT_ERROR);
  }

  @Test
  public void testDefineWithoutGoogDefine_disabledByDefault() {
    mode = ProcessDefines.Mode.CHECK;
    testSame("/** @define {boolean} */ const MY_FLAG = true;");
  }

  @Test
  public void testDefineWithoutGoogDefine() {
    mode = ProcessDefines.Mode.CHECK;
    enableDefineWithoutGoogDefineCheck = true;
    testError(
        "/** @define {boolean} */ const MY_FLAG = true;",
        ProcessDefines.DEFINE_WITHOUT_GOOG_DEFINE);
  }

  @Test
  public void testDefineWithoutGoogDefine_compiledInBaseJs() {
    mode = ProcessDefines.Mode.CHECK;
    enableDefineWithoutGoogDefineCheck = true;
    testSame(
        srcs(SourceFile.fromCode("base.js", "/** @define {boolean} */ var COMPILED = false;")));
  }

  @Test
  public void testDefineWithoutGoogDefine_jscompOptOut() {
    mode = ProcessDefines.Mode.CHECK;
    enableDefineWithoutGoogDefineCheck = true;
    testSame("var $jscomp = {}; /** @define {boolean} */ $jscomp.FOO = true;");
  }

  @Test
  public void testDefineWithoutGoogDefine_suppressed() {
    mode = ProcessDefines.Mode.CHECK;
    enableDefineWithoutGoogDefineCheck = true;
    testSame(
        "/** @fileoverview @suppress {defineWithoutGoogDefine} */ /** @define {boolean} */ const"
            + " MY_FLAG = true;");
    testSame("/** @suppress {defineWithoutGoogDefine} @define {boolean} */ const MY_FLAG = true;");
  }

  @Test
  public void testGoogDefine_invalidCallLocation() {
    mode = ProcessDefines.Mode.CHECK;

    test(srcs("goog.define('name', 1);"), error(ProcessDefines.DEFINE_CALL_WITHOUT_ASSIGNMENT));
    test(
        srcs("/** @define {number} */ goog.define('name', 1);"),
        error(ProcessDefines.DEFINE_CALL_WITHOUT_ASSIGNMENT),
        error(ProcessDefines.INVALID_DEFINE_LOCATION));
    testError(
        "var x = x || goog.define('goog.DEBUG', true);",
        ProcessDefines.DEFINE_CALL_WITHOUT_ASSIGNMENT);
    testError(
        "function f() { const debug = goog.define('goog.DEBUG', true); }",
        ClosurePrimitiveErrors.INVALID_CLOSURE_CALL_SCOPE_ERROR);
  }

  @Test
  public void testGoogDefine_enabledByRecognizeClosureDefines() {
    mode = ProcessDefines.Mode.CHECK;
    test(srcs("goog.define('name', 1);"), error(ProcessDefines.DEFINE_CALL_WITHOUT_ASSIGNMENT));

    this.recognizeClosureDefines = false;
    testSame("goog.define('name', 1);");
  }

  @Test
  public void testOverrideAfterAlias() {
    testError(
        "var x; /** @define {boolean} */var DEF=true; x=DEF; DEF=false;",
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testBasicConstDeclaration() {
    test("/** @define {boolean} */ const DEF = true", "/** @define {boolean} */ const DEF=true");
    test("/** @define {string} */ const DEF = 'a'", "/** @define {string} */ const DEF=\"a\"");
    test("/** @define {number} */ const DEF = 0", "/** @define {number} */ const DEF=0");
  }

  @Test
  public void testConstOverriding1() {
    overrides.put("DEF_OVERRIDE_TO_TRUE", new Node(Token.TRUE));
    test(
        "/** @define {boolean} */ const DEF_OVERRIDE_TO_TRUE = false;",
        "/** @define {boolean} */ const DEF_OVERRIDE_TO_TRUE = true;");
  }

  @Test
  public void testConstOverriding2() {
    test(
        "/** @define {string} */ const DEF_OVERRIDE_STRING = 'x';",
        "/** @define {string} */ const DEF_OVERRIDE_STRING=\"x\"");
  }

  @Test
  public void testConstProducesUnknownDefineWarning() {
    mode = ProcessDefines.Mode.OPTIMIZE;
    overrides.put("a.B", new Node(Token.TRUE));
    test("const a = {};", "const a = {};", warning(ProcessDefines.UNKNOWN_DEFINE_WARNING));
  }

  @Test
  public void testSimpleConstReassign() {
    testError(
        """
        /** @define {boolean} */ const DEF = false;
        DEF = true;
        """,
        ProcessDefines.NON_CONST_DEFINE);
  }

  @Test
  public void testRedeclaration_twoGoogDefine_differentLocalNames() {
    test(
        srcs(
            """
            /** @define {boolean} */
            const A = goog.define('a.B', false);

            /** @define {boolean} */
            const B = goog.define('a.B', false);
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testRedeclaration_oneGoogDefine_varWithGoogDefineName() {
    test(
        srcs(
            """
            /** @define {boolean} */
            const A = goog.define('B', false);

            const B = false;
            """),
        expected(
            """
            /** @define {boolean} */
            const A = false;

            const B = false;
            """));
  }

  @Test
  public void testRedeclaration_oneGoogDefine_varWithSameLocalName() {
    test(
        srcs(
            """
            /** @define {boolean} */
            var A = goog.define('B', false);

            var A = false;
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testRedeclaration_oneGoogDefine_oneAtDefine() {
    test(
        srcs(
            """
            /** @define {boolean} */
            const A = goog.define('B', false);

            /** @define {boolean} */
            const B = false;
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testRedeclaration_oneAtDefine_varWithSameName() {
    test(
        srcs(
            """
            /** @define {boolean} */
            var A = false;

            var A = false;
            """),
        error(ProcessDefines.NON_CONST_DEFINE));
  }

  @Test
  public void testClosureDefineValues_replacements() {
    mode = ProcessDefines.Mode.CHECK_AND_OPTIMIZE;
    test(
        """
        var CLOSURE_DEFINES = {'FOO': 'closureDefault'};
        /** @define {string} */ const FOO = 'original';
        """,
        """
        var CLOSURE_DEFINES = {'FOO': 'closureDefault'};
        /** @define {string} */ const FOO = 'closureDefault';
        """);

    test(
        """
        var CLOSURE_DEFINES = CLOSURE_DEFINES || {};
        CLOSURE_DEFINES['FOO'] = 'closureDefault';
        /** @define {string} */ const FOO = 'original';
        """,
        """
        var CLOSURE_DEFINES = CLOSURE_DEFINES || {};
        CLOSURE_DEFINES['FOO'] = 'closureDefault';
        /** @define {string} */ const FOO = 'closureDefault';
        """);

    test(
        """
        var CLOSURE_DEFINES = {'FOO': true};
        /** @define {boolean} */ const FOO = false;
        """,
        """
        var CLOSURE_DEFINES = {'FOO': true};
        /** @define {boolean} */ const FOO = true;
        """);

    test(
        """
        var CLOSURE_DEFINES = {'FOO': false};
        /** @define {boolean} */ const FOO = false;
        """,
        """
        var CLOSURE_DEFINES = {'FOO': false};
        /** @define {boolean} */ const FOO = false;
        """);

    test(
        """
        var CLOSURE_DEFINES = {'FOO': 1};
        /** @define {number} */ const FOO = 2;
        """,
        """
        var CLOSURE_DEFINES = {'FOO': 1};
        /** @define {number} */ const FOO = 1;
        """);

    test(
        """
        var CLOSURE_DEFINES = {'FOO': 0xABCD};
        /** @define {number} */ const FOO = 2;
        """,
        """
        var CLOSURE_DEFINES = {'FOO': 0xABCD};
        /** @define {number} */ const FOO = 0xABCD;
        """);
  }

  @Test
  public void testClosureDefineValues_duplicateKey() {
    mode = ProcessDefines.Mode.CHECK_AND_OPTIMIZE;
    test(
        srcs(
            """
            var CLOSURE_DEFINES = CLOSURE_DEFINES || {};
            CLOSURE_DEFINES['FOO'] = 'firstVersionIgnored';
            CLOSURE_DEFINES['FOO'] = 'closureDefault';
            /** @define {string} */ const FOO = 'original';
            """),
        error(ProcessDefines.CLOSURE_DEFINES_MULTIPLE));

    test(
        srcs(
            """
            var CLOSURE_DEFINES = {'FOO': 'firstVersionIgnored'};
            CLOSURE_DEFINES['FOO'] = 'closureDefault';
            /** @define {string} */ const FOO = 'original';
            """),
        error(ProcessDefines.CLOSURE_DEFINES_MULTIPLE));
  }

  @Test
  public void testClosureDefineValues_namespacedReplacement() {
    test(
        """
        var CLOSURE_DEFINES = {'a.b': 'closureDefault'};
        const a = {};
        /** @define {string} */ a.b = 'original';
        """,
        """
        var CLOSURE_DEFINES = {'a.b': 'closureDefault'};
        const a = {};
        /** @define {string} */ a.b = 'closureDefault';
        """);
  }

  @Test
  public void testClosureDefineValues_replacementWithGoogDefine() {
    mode = ProcessDefines.Mode.CHECK_AND_OPTIMIZE;
    test(
        """
        var CLOSURE_DEFINES = {'FOO': 'closureDefault'};
        /** @define {string} */ const f = goog.define('FOO', 'original');
        """,
        """
        var CLOSURE_DEFINES = {'FOO': 'closureDefault'};
        /** @define {string} */ const f = 'closureDefault';
        """);
  }

  @Test
  public void testClosureDefineValues_replacementWithOverriddenDefine() {
    // Command-line flag takes precedence over CLOSURE_DEFINES.
    mode = ProcessDefines.Mode.CHECK_AND_OPTIMIZE;
    overrides.put("FOO", IR.string("override"));
    test(
        """
        var CLOSURE_DEFINES = {'FOO': 'closureDefault'};
        /** @define {string} */ const f = goog.define('FOO', 'original');
        """,
        """
        var CLOSURE_DEFINES = {'FOO': 'closureDefault'};
        /** @define {string} */ const f = 'override';
        """);
  }

  @Test
  public void testClosureDefineValues_checkOnlyDoesntModifyAst() {
    mode = ProcessDefines.Mode.CHECK;
    testSame(
        """
        var CLOSURE_DEFINES = {'FOO': 'string'};
        /** @define {string} */ const f = goog.define('FOO', 'tmp');
        """);
  }

  @Test
  public void testClosureDefines_unknownDefineErrors() {
    mode = ProcessDefines.Mode.OPTIMIZE;
    test(srcs("var CLOSURE_DEFINES = {'FOO': 0};"), warning(ProcessDefines.UNKNOWN_DEFINE_WARNING));
    test(srcs("CLOSURE_DEFINES['FOO'] = 0;"), warning(ProcessDefines.UNKNOWN_DEFINE_WARNING));
  }

  @Test
  public void testClosureDefines_mustBeGlobal() {
    mode = ProcessDefines.Mode.CHECK;
    test(
        srcs(
            """
            (function() { var CLOSURE_DEFINES = {'FOO': 0}; })();
            /** @define {number} */ const FOO = 1;
            """),
        error(ProcessDefines.NON_GLOBAL_CLOSURE_DEFINES_ERROR));

    test(
        srcs(
            """
            if (cond) {
              var CLOSURE_DEFINES = {'FOO': 0};
            }
            /** @define {number} */ const FOO = 1;
            """),
        error(ProcessDefines.NON_GLOBAL_CLOSURE_DEFINES_ERROR));

    test(
        srcs(
            """
            if (cond) {
              CLOSURE_DEFINES['FOO'] = 0;
            }
            /** @define {number} */ const FOO = 1;
            """),
        error(ProcessDefines.NON_GLOBAL_CLOSURE_DEFINES_ERROR));
  }

  @Test
  public void testClosureDefines_valuesErrors() {
    mode = ProcessDefines.Mode.CHECK;
    testError("var CLOSURE_DEFINES = {'FOO': a};", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError("var CLOSURE_DEFINES = {'FOO': 0+1};", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError(
        "var CLOSURE_DEFINES = {'FOO': 'value' + 'value'};", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError("var CLOSURE_DEFINES = {'FOO': !true};", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError("var CLOSURE_DEFINES = {'FOO': -true};", ProcessDefines.CLOSURE_DEFINES_ERROR);

    testError("var CLOSURE_DEFINES = {SHORTHAND};", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError(
        "var CLOSURE_DEFINES = {'TEMPLATE': `template`};", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError(
        "var CLOSURE_DEFINES = {'TEMPLATE': `${template}Sub`};",
        ProcessDefines.CLOSURE_DEFINES_ERROR);

    testError("CLOSURE_DEFINES[notStringLiteral] = 42;", ProcessDefines.CLOSURE_DEFINES_ERROR);
    testError("CLOSURE_DEFINES['FOO'] = a;", ProcessDefines.CLOSURE_DEFINES_ERROR);
  }

  @Test
  public void testClosureDefinesErrors_enabledByRecognizeClosureDefines() {
    mode = ProcessDefines.Mode.CHECK;

    testError("var CLOSURE_DEFINES = {'FOO': a};", ProcessDefines.CLOSURE_DEFINES_ERROR);

    this.recognizeClosureDefines = false;
    testSame("var CLOSURE_DEFINES = {'FOO': a};");
  }

  @Test
  public void testGenerateGlobalAliases() {
    enableJ2clPasses = true;

    test(
        """
        var a = {};
        /** @define {number} */ a.b = goog.define('a.b', 1);
        """,
        """
        var a = {};
        /** @define {number} */ a.b = 1;
        var jscomp$defines$a$b = a.b;
        """);
    test(
        """
        var a = {};
        /** @define {number} */ a.b = goog.define('c.d', 1);
        """,
        """
        var a = {};
        /** @define {number} */ a.b = 1;
        var jscomp$defines$c$d = a.b;
        """);
    test(
        "/** @define {number} */ var a = goog.define('c.d', 1);",
        """
        /** @define {number} */ var a = 1;
        var jscomp$defines$c$d = a;
        """);
    test(
        """
        /** @define {number} */ var a = goog.define('a', 1);
        /** @define {number} */ var b = goog.define('b', a);
        """,
        """
        /** @define {number} */ var a = 1;
        var jscomp$defines$a = a;
        /** @define {number} */ var b = a;
        var jscomp$defines$b = b;
        """);
  }

  @Test
  public void testEs2017OrGreaterFailsWhenCompilingZone() {
    outputFeatureSet = FeatureSet.ES2017;

    testError(
        srcs(
            SourceFile.fromCode(
                "third_party/javascript/angular2/rc/packages/zone.js/lib/zone.closure.js",
                """
                /** @define {boolean} */
                const ENABLE_ZONES = goog.define('javascript.angular2.ENABLE_ZONES', true)
                """)),
        ProcessDefines.ZONE_NOT_SUPPORTED_WITH_NATIVE_ASYNC_AWAIT);
  }

  @Test
  public void testEs2017OrGreaterAllowedWhenCompilingZoneWithItDisabled() {
    outputFeatureSet = FeatureSet.ES2017;

    test(
        srcs(
            SourceFile.fromCode(
                "defines.js", "var CLOSURE_DEFINES = {'javascript.angular2.ENABLE_ZONES': false};"),
            SourceFile.fromCode(
                "third_party/javascript/angular2/rc/packages/zone.js/lib/zone.closure.js",
                """
                /** @define {boolean} */
                const ENABLE_ZONES = goog.define('javascript.angular2.ENABLE_ZONES', true)
                """)));
  }

  @Test
  public void testEs2017OrGreaterFailsWhenCompilingZoneWithItExplicitlyEnabled() {
    outputFeatureSet = FeatureSet.ES2017;

    testError(
        srcs(
            SourceFile.fromCode(
                "defines.js", "var CLOSURE_DEFINES = {'javascript.angular2.ENABLE_ZONES': true};"),
            SourceFile.fromCode(
                "third_party/javascript/angular2/rc/packages/zone.js/lib/zone.closure.js",
                """
                /** @define {boolean} */
                const ENABLE_ZONES = goog.define('javascript.angular2.ENABLE_ZONES', true)
                """)),
        ProcessDefines.ZONE_NOT_SUPPORTED_WITH_NATIVE_ASYNC_AWAIT);
  }

  @Test
  public void testZoneAllowedWhenCompilingLessThanEs2017() {
    outputFeatureSet = FeatureSet.ES2016;

    test(
        srcs(
            SourceFile.fromCode(
                "third_party/javascript/angular2/rc/packages/zone.js/lib/zone.closure.js", "")));
  }

  private class ProcessDefinesWithInjectedNamespace implements CompilerPass {
    private final Compiler compiler;

    ProcessDefinesWithInjectedNamespace(Compiler compiler) {
      this.compiler = compiler;
    }

    @Override
    public void process(Node externs, Node js) {
      namespace = new GlobalNamespace(compiler, externs, js);
      new ProcessDefines.Builder(compiler)
          .putReplacements(overrides)
          .setMode(mode)
          .injectNamespace(() -> namespace)
          .setRecognizeClosureDefines(recognizeClosureDefines)
          .setEnableZonesDefineName(compiler.getOptions().getEnableZonesDefineName())
          .setZoneInputPattern(compiler.getOptions().getZoneInputPattern())
          .build()
          .process(externs, js);
    }
  }
}
