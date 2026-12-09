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

import static com.google.common.truth.Truth.assertThat;
import static com.google.javascript.rhino.testing.NodeSubject.assertNode;

import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.Node;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Generate exports unit test. */
@RunWith(JUnit4.class)
public final class GenerateExportsTest extends CompilerTestCase {

  private static final String EXTERNS =
      """
      /** @const */ var goog = {};
      goog.exportSymbol = function(a, b, c) {};
      goog.exportProperty = function(a, b, c) {};
      """;

  private boolean allowNonGlobalExports = true;
  private @Nullable String exportSymbolFunction;
  private @Nullable String exportPropertyFunction;

  public GenerateExportsTest() {
    super(EXTERNS);
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    return new GenerateExports(
        compiler, allowNonGlobalExports, exportSymbolFunction, exportPropertyFunction);
  }

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    this.allowNonGlobalExports = true;
    this.exportSymbolFunction = "goog.exportSymbol";
    this.exportPropertyFunction = "goog.exportProperty";
    // TODO(b/76025401): since this pass sometimes runs after typechecking, verify it correctly
    // propagates type information.
    // enableTypeCheck();
    // enableTypeInfoValidation();
  }

  @Test
  public void testExportSymbol() {
    test(
        "/** @export */function foo() {}",
        """
        /** @export */ function foo(){}
        goog.exportSymbol("foo",foo)
        """);
  }

  @Test
  public void testExportSymbolAndProperties() {
    test(
        """
        /** @export */function foo() {}
        /** @export */foo.prototype.bar = function() {}
        """,
        """
        /** @export */function foo(){}
        goog.exportSymbol("foo",foo);
        /** @export */foo.prototype.bar=function(){};
        goog.exportProperty(foo.prototype,"bar",foo.prototype.bar)
        """);
  }

  @Test
  public void testExportPrototypeProperty() {
    test(
        """
        function Foo() {}
        /** @export */ Foo.prototype.bar = function() {};
        """,
        """
        function Foo() {}
        /** @export */ Foo.prototype.bar = function(){};
        goog.exportProperty(Foo.prototype, 'bar', Foo.prototype.bar);
        """);
  }

  @Test
  public void testExportSymbolAndConstantProperties() {
    test(
        """
        /** @export */function foo() {}
        /** @export */foo.BAR = 5;
        """,
        """
        /** @export */function foo(){}
        goog.exportSymbol("foo",foo);
        /** @export */foo.BAR=5;
        goog.exportProperty(foo,"BAR",foo.BAR)
        """);
  }

  @Test
  public void testExportVars() {
    test(
        "/** @export */var FOO = 5",
        """
        /** @export */var FOO=5;
        goog.exportSymbol('FOO',FOO)
        """);
  }

  @Test
  public void testExportLet() {
    test(
        "/** @export */let FOO = 5",
        """
        /** @export */let FOO = 5;
        goog.exportSymbol('FOO', FOO)
        """);
  }

  @Test
  public void testExportConst() {
    test(
        "/** @export */const FOO = 5",
        """
        /** @export */const FOO = 5;
        goog.exportSymbol('FOO', FOO)
        """);
  }

  @Test
  public void testExportEs6ArrowFunction() {
    test(
        "/** @export */var fn = ()=>{};",
        """
        /** @export */var fn = ()=>{};
        goog.exportSymbol('fn', fn)
        """);
  }

  @Test
  public void testExportPublicField() {
    allowExternsChanges();
    String code = "class Foo { /** @export */ FIELD; }";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.FIELD"));

    code = "class Bar { /** @export */ MSG = 'str'; }";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.MSG"));
  }

  @Test
  public void testExportAnonymousClassPublicField() {
    allowExternsChanges();
    String code = "foo(class { /** @export */ x = 4; });";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.x"));
  }

  @Test
  public void testExportDeclaredClassPrototypeProperty() {
    test(
        "class Foo {} /** @export */ Foo.prototype.x = 3;",
        """
        class Foo {}
        /** @export */
        Foo.prototype.x = 3;
        goog.exportProperty(Foo.prototype, 'x', Foo.prototype.x);
        """);
  }

  @Test
  public void testExportConstructorProperty() {
    allowExternsChanges();
    String code =
        """
        class Foo {
          constructor() {
            /** @export */
            this.x = 3;
          }
        }
        """;
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.x;"));
  }

  @Test
  public void testNoExport() {
    test("var FOO = 5", "var FOO=5");
  }

  /**
   * Nested assignments are ambiguous and therefore not supported.
   *
   * @see FindExportableNodes
   */
  @Test
  public void testNestedVarAssign() {
    this.allowNonGlobalExports = false;
    testError(
        """
        var BAR;
        /** @export */ var FOO = BAR = 5
        """,
        FindExportableNodes.NON_GLOBAL_ERROR);

    this.allowNonGlobalExports = true;
    testError(
        """
        var BAR;
        /** @export */ var FOO = BAR = 5
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  /**
   * Nested assignments are ambiguous and therefore not supported.
   *
   * @see FindExportableNodes
   */
  @Test
  public void testNestedAssign() {
    this.allowNonGlobalExports = false;
    testError(
        """
        var BAR;var FOO = {};
        /** @export */FOO.test = BAR = 5
        """,
        FindExportableNodes.NON_GLOBAL_ERROR);

    this.allowNonGlobalExports = true;
    testError(
        """
        var BAR;
        var FOO = {};
        /** @export */FOO.test = BAR = 5
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testNonGlobalScopeExport1() {
    this.allowNonGlobalExports = false;
    testError("(function() { /** @export */var FOO = 5 })()", FindExportableNodes.NON_GLOBAL_ERROR);

    this.allowNonGlobalExports = true;
    testError(
        "(function() { /** @export */var FOO = 5 })()",
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testNonGlobalScopeExport2() {
    this.allowNonGlobalExports = false;
    testError("var x = {/** @export */ A:function() {}}", FindExportableNodes.NON_GLOBAL_ERROR);
  }

  @Test
  public void testExportClass() {
    test(
        "/** @export */ function G() {} foo();",
        "/** @export */ function G() {} goog.exportSymbol('G', G); foo();");
  }

  @Test
  public void testExportClassMember() {
    test(
        """
        /** @export */ function F() {}
        /** @export */ F.prototype.method = function() {};
        """,
        """
        /** @export */ function F() {}
        goog.exportSymbol('F', F);
        /** @export */ F.prototype.method = function() {};
        goog.exportProperty(F.prototype, 'method', F.prototype.method);
        """);
  }

  @Test
  public void testExportEs6ClassSymbol() {
    test(
        "/** @export */ class G {} foo();",
        "/** @export */ class G {} goog.exportSymbol('G', G); foo();");

    test(
        "/** @export */ G = class {}; foo();",
        "/** @export */ G = class {}; goog.exportSymbol('G', G); foo();");
  }

  @Test
  public void testExportEs6ClassProperty() {
    test(
        """
        /** @export */ G = class {};
        /** @export */ G.foo = class {};
        """,
        """
        /** @export */ G = class {};
        goog.exportSymbol('G', G);
        /** @export */ G.foo = class {};
        goog.exportProperty(G, 'foo', G.foo)
        """);

    test(
        """
        G = class {};
        /** @export */ G.prototype.foo = class {};
        """,
        """
        G = class {};
        /** @export */ G.prototype.foo = class {};
        goog.exportProperty(G.prototype, 'foo', G.prototype.foo)
        """);
  }

  @Test
  public void testExportEs6ClassMembers() {
    test(
        """
        /** @export */
        class G {
          /** @export */ method() {}
        }
        """,
        """
        /** @export */ class G { /** @export */ method() {} }
        goog.exportSymbol('G', G);
        goog.exportProperty(G.prototype, 'method', G.prototype.method);
        """);

    test(
        """
        /** @export */
        class G {
          /** @export */ static method() {}
        }
        """,
        """
        /** @export */ class G { /** @export */ static method() {} }
        goog.exportSymbol('G', G);
        goog.exportProperty(G, 'method', G.method);
        """);
  }

  @Test
  public void testExportEs6ClassMembersWithSameName() {
    // Regression test for b/113617023, where we were silently dropping exports of different member
    // functions with the same name.
    test(
        """
        /** @export */
        class G {
          /** @export */ method() {}
        }
        /** @export */
        class H {
          /** @export */ method() {}
        }
        """,
        """
        /** @export */
        class G {
          /** @export */ method() {}
        }
        goog.exportSymbol('G', G);
        goog.exportProperty(G.prototype, 'method', G.prototype.method);
        /** @export */
        class H {
          /** @export */ method() {}
        }
        goog.exportSymbol('H', H);
        goog.exportProperty(H.prototype, 'method', H.prototype.method);
        """);
  }

  @Test
  public void testExportEs6ClassMembersOnSameClass() {
    test(
        """
        class G {
          /** @export */ methodA() {}
          /** @export */ methodB() {}
        }
        """,
        """
        class G {
          /** @export */ methodA() {}
          /** @export */ methodB() {}
        }
        goog.exportProperty(G.prototype, 'methodB', G.prototype.methodB);
        goog.exportProperty(G.prototype, 'methodA', G.prototype.methodA);
        """);
  }

  @Test
  public void testExportEs6ClassMemberInObjectLitProperty() {
    test(
        """
        const obj = {
          prop: class G {
            /** @export */ method() {}
          }
        };
        """,
        """
        const obj = {
          prop: class G {
            /** @export */ method() {}
          }
        };
        goog.exportProperty(obj.prop.prototype, 'method', obj.prop.prototype.method);
        """);
  }

  @Test
  public void testCannotExportEs6ClassMemberInClassExpressionAssignedToGetElem() {
    testError(
        """
        const ns = {};
        ns['G'] = class G {
          /** @export */ method() {}
        };
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testCannotExportEs6ClassMemberInClassExpressionWithoutLValue() {
    testError(
        """
        use(class G {
          /** @export */ method() {}
        });
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testCannotExportEs6ClassMemberInClassExpressionInReturnExpression() {
    testError(
        """
        function f() {
          return class {
            /** @export */ method() {}
          }
        };
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testCannotExportEs6StaticBlockInClassExpressionInReturnExpression() {
    testError(
        """
        function f() {
          return class {
            /** @export */ static {}
          }
        };
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testCannotExportStaticBlock() {
    testError(
        """
        class G {
        /** @export */ static {}
        }
        """,
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testCannotExportPrivateClassMembers() {
    // Expected behavior: `@export` on a private member reports the error
    // `JSC_EXPORT_ANNOTATION_NOT_ALLOWED`. A private name is valid only inside the body of its
    // class, so an export call after the class can't refer to it.
    String method =
        """
        class G {
          /** @export */ #m() {}
        }
        """;
    testError(method, FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);

    String staticField =
        """
        class G {
          /** @export */ static #x = 3;
        }
        """;
    testError(staticField, FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testExportPublicStaticField() {
    test(
        """
        class G {
          /** @export */ static x = 3;
        }
        """,
        "class G { /** @export */ static x = 3; } goog.exportSymbol('G.x', G.x);");

    test(
        """
        const G = class {
          /** @export */ static x;
        };
        """,
        "const G = class { /** @export */ static x; }; goog.exportSymbol('G.x', G.x);");

    test(
        """
        const G = class localOnlyName {
          /** @export */ static x;
        };
        """,
        """
        const G = class localOnlyName {
          /** @export */ static x;
        };
        goog.exportSymbol('G.x', G.x);
        """);

    test(
        """
        let ns = {};
        ns = class Bar {
          /** @export */ static x;
        };
        """,
        """
        let ns = {};
        ns = class Bar {
          /** @export */ static x;
        };
        goog.exportSymbol('ns.x', ns.x);
        """);

    test(
        """
        const ns = {};
        ns.G = class {
          /** @export */ static x;
        };
        """,
        """
        const ns = {};
        ns.G = class {
          /** @export */ static x;
        };
        goog.exportSymbol('ns.G.x', ns.G.x);
        """);

    test(
        """
        class G {
          /** @export */ static getRand = Math.random;
        }
        """,
        """
        class G {
          /** @export */
          static getRand = Math.random;
        }
        goog.exportSymbol('G.getRand', G.getRand);
        """);
  }

  @Test
  public void testCannotExportStaticFieldInAnonymousClass() {
    testError(
        "foo(class { /** @export */ static x = 4; });",
        FindExportableNodes.EXPORT_ANNOTATION_NOT_ALLOWED);
  }

  @Test
  public void testOldStyleStaticField() {
    test(
        "class Foo {} /** @export */ Foo.x = 3;",
        "class Foo {} /** @export */ Foo.x = 3; goog.exportSymbol('Foo.x', Foo.x);");
  }

  @Test
  public void testExportClassMemberInStaticBlock() {
    allowExternsChanges();
    String code = "class G { static { /** @export */ this.foo = 1;} }";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.foo;"));
  }

  @Test
  public void testClassMemberExportDoesntConflictInStaticBlock() {
    allowExternsChanges();
    String code =
        """
        /** @export */
        class G {
          static {
        // TODO(b/235871861): Either generate an export for this property or report an error for
        // it.
            /** @export */ this.foo=1;
          }
        }
        """;
    String result =
        """
        /** @export */
        class G {
          static {
            /** @export */ this.foo=1;}
          }
        goog.exportSymbol('G', G);
        """;
    test(code, result);
    testExternChanges(srcs(code), expected("Object.prototype.foo; var goog;"));
  }

  @Test
  public void testGoogScopeFunctionOutput() {
    test(
        "/** @export */ $jscomp.scope.foo = /** @export */ function() {}",
        """
        /** @export */ $jscomp.scope.foo = /** @export */ function() {};
        goog.exportSymbol('$jscomp.scope.foo', $jscomp.scope.foo);
        """);
  }

  @Test
  public void testGoogScopeClassOutput() {
    test(
        "/** @export */ $jscomp.scope.foo = /** @export */ class {}",
        """
        /** @export */ $jscomp.scope.foo = /** @export */ class {};
        goog.exportSymbol('$jscomp.scope.foo', $jscomp.scope.foo);
        """);
  }

  @Test
  public void testExportSubclass() {
    test(
        """
        var goog = {}; function F() {}
        /** @export */ function G() {} goog.inherits(G, F);
        """,
        """
        var goog = {}; function F() {}
        /** @export */ function G() {} goog.inherits(G, F); goog.exportSymbol('G', G);
        """);
  }

  @Test
  public void testExportEnum() {
    // TODO(johnlenz): Issue 310, should the values also be externed?
    test(
        "/** @enum {string}\n @export */ var E = {A:1, B:2};",
        "/** @enum {string}\n @export */ var E = {A:1, B:2}; goog.exportSymbol('E', E);");
  }

  @Test
  public void testExportObjectLit1() {
    allowExternsChanges();
    String code = "var E = {/** @export */ A:1, B:2};";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.A;"));
  }

  @Test
  public void testExportObjectLit2() {
    allowExternsChanges();
    String code = "var E = {/** @export */ get A() { return 1 }, B:2};";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.A;"));
  }

  @Test
  public void testExportObjectLit3() {
    allowExternsChanges();
    String code = "var E = {/** @export */ set A(v) {}, B:2};";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.A;"));
  }

  @Test
  public void testExportObjectLit4() {
    allowExternsChanges();
    String code = "var E = {/** @export */ A:function() {}, B:2};";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.A;"));
  }

  @Test
  public void testExportObjectLit5() {
    allowExternsChanges();
    String code = "var E = {/** @export */ A() {}, B:2};";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.A;"));
  }

  @Test
  public void testExportClassMember1() {
    allowExternsChanges();
    String code = "var E = function() { /** @export */ this.foo = 1; };";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.foo;"));
  }

  @Test
  public void testMemberExportDoesntConflict() {
    allowExternsChanges();
    String code =
        """
        var foo = function() { /** @export */ this.foo = 1; };
        /** @export */ foo.method = function(){};
        """;
    String result =
        """
        var foo = function() { /** @export */ this.foo = 1; };
        /** @export */ foo.method = function(){};
        goog.exportSymbol('foo.method', foo.method);
        """;
    test(code, result);
    disableCompareAsTree();
    testExternChanges(srcs(code), expected("Object.prototype.foo; var goog;"));
  }

  @Test
  public void testExportClassMemberStub() {
    allowExternsChanges();
    String code = "var E = function() { /** @export */ this.foo; };";
    testSame(code);
    testExternChanges(srcs(code), expected("Object.prototype.foo;"));
  }

  @Test
  public void testExportExprResultProperty() {
    allowNonGlobalExports = false;
    testSame(
        """
        /** @record */ function Foo() {}
        /** @export {number} */ Foo.prototype.myprop;
        """);
  }

  @Test
  public void testRequiresExportSymbolDefinition() {
    test(
        externs(""),
        srcs("/** @export */ function Foo() {}"),
        error(GenerateExports.MISSING_GOOG_FOR_EXPORT));
  }

  @Test
  public void testRequiresExportPropertyDefinition() {
    test(
        externs(""),
        srcs("var a = {}; /** @export */ a.b = function() {}"),
        error(GenerateExports.MISSING_GOOG_FOR_EXPORT));
  }

  @Test
  public void testRequiresExportSymbolConvention_ifUsesExport() {
    this.exportSymbolFunction = null;

    test(
        srcs("/** @export */ function Foo() {}"), error(GenerateExports.MISSING_EXPORT_CONVENTION));

    this.exportSymbolFunction = "exportSymbol";
    this.exportPropertyFunction = null;

    test(
        srcs("/** @export */ function Foo() {}"), error(GenerateExports.MISSING_EXPORT_CONVENTION));
  }

  @Test
  public void testDoesNotRequireExportSymbolConvention_ifNoExports() {
    this.exportSymbolFunction = null;

    testSame(srcs("function Foo() {}"));
  }

  @Test
  public void testFindExportableNodes() {
    Compiler compiler = new Compiler();
    Node root = compiler.parseTestCode("/** @export */ function Foo() {}");
    FindExportableNodes pass = new FindExportableNodes(compiler, true);
    NodeTraversal.traverse(compiler, root, pass);
    assertThat(pass.getExports()).isNotEmpty();
  }

  @Test
  public void testFindExportableNodesSkipsScriptWithoutExportTagUnlessSummaryCleared() {
    Compiler compiler = new Compiler();
    Node script = compiler.parseTestCode("function Foo() {}");
    JSDocInfo.Builder doc = JSDocInfo.builder();
    doc.recordExport();
    script.getFirstChild().setJSDocInfo(doc.build());
    assertThat(script.getScriptJsDocTags().hasExport()).isFalse();

    FindExportableNodes skippedPass = new FindExportableNodes(compiler, true);
    NodeTraversal.traverse(compiler, script, skippedPass);
    assertThat(skippedPass.getExports()).isEmpty();

    script.clearScriptJsDocTags();
    FindExportableNodes fullPass = new FindExportableNodes(compiler, true);
    NodeTraversal.traverse(compiler, script, fullPass);
    assertThat(fullPass.getExports()).containsKey("Foo");
  }

  @Test
  public void testExportEs6ClassMethodSetsTypes() {
    enableTypeCheck();
    test(
        srcs(
            """
            class G {
              /** @param {number} x @return {string} @export */
              method(x) { return ''; }
            }
            """),
        expected(
            """
            class G {
              /** @param {number} x @return {string} @export */
              method(x) { return ''; }
            }
            goog.exportProperty(G.prototype, 'method', G.prototype.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("G.prototype");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("G.prototype");
          assertNode(owner.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof G)");

          assertNode(value).matchesQualifiedName("G.prototype.method");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(this:G, number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("G.prototype");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .toStringIsEqualTo("(typeof G)");
        }));
  }

  @Test
  public void testExportEs6StaticMethodSetsTypes() {
    enableTypeCheck();
    test(
        srcs(
            """
            class G {
              /** @param {number} x @return {string} @export */
              static method(x) { return ''; }
            }
            """),
        expected(
            """
            class G {
              /** @param {number} x @return {string} @export */
              static method(x) { return ''; }
            }
            goog.exportProperty(G, 'method', G.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("G");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("(typeof G)");

          assertNode(value).matchesQualifiedName("G.method");
          assertNode(value)
              .hasJSTypeThat()
              .toStringIsEqualTo("function(this:(typeof G), number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof G)");
        }));
  }

  @Test
  public void testExportNamespacedEs6ClassMethodsSetTypes() {
    enableTypeCheck();
    test(
        srcs(
            """
            /** @const */ var ns = {};
            ns.G = class {
              /** @param {number} x @return {string} @export */
              method(x) { return ''; }
            };
            """),
        expected(
            """
            /** @const */ var ns = {};
            ns.G = class {
              /** @param {number} x @return {string} @export */
              method(x) { return ''; }
            };
            goog.exportProperty(ns.G.prototype, 'method', ns.G.prototype.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("ns.G.prototype");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("ns.G.prototype");
          assertNode(owner.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof ns.G)");
          assertNode(owner.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .isObjectTypeWithProperty("G");

          assertNode(value).matchesQualifiedName("ns.G.prototype.method");
          assertNode(value)
              .hasJSTypeThat()
              .toStringIsEqualTo("function(this:ns.G, number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("ns.G.prototype");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .toStringIsEqualTo("(typeof ns.G)");
          assertNode(value.getFirstChild().getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .isObjectTypeWithProperty("G");
        }));

    test(
        srcs(
            """
            /** @const */ var ns = {};
            ns.G = class {
              /** @param {number} x @return {string} @export */
              static method(x) { return ''; }
            };
            """),
        expected(
            """
            /** @const */ var ns = {};
            ns.G = class {
              /** @param {number} x @return {string} @export */
              static method(x) { return ''; }
            };
            goog.exportProperty(ns.G, 'method', ns.G.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("ns.G");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("(typeof ns.G)");
          assertNode(owner.getFirstChild()).hasJSTypeThat().isObjectTypeWithProperty("G");

          assertNode(value).matchesQualifiedName("ns.G.method");
          assertNode(value)
              .hasJSTypeThat()
              .toStringIsEqualTo("function(this:(typeof ns.G), number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof ns.G)");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .isObjectTypeWithProperty("G");
        }));

    test(
        srcs(
            """
            /** @const */ var app = {};
            /** @const */ app.sub = {};
            app.sub.G = class {
              /** @param {number} x @return {string} @export */
              method(x) { return ''; }
            };
            """),
        expected(
            """
            /** @const */ var app = {};
            /** @const */ app.sub = {};
            app.sub.G = class {
              /** @param {number} x @return {string} @export */
              method(x) { return ''; }
            };
            goog.exportProperty(app.sub.G.prototype, 'method', app.sub.G.prototype.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          Node ownerClass = owner.getFirstChild();
          assertNode(ownerClass).hasJSTypeThat().toStringIsEqualTo("(typeof app.sub.G)");
          assertNode(ownerClass.getFirstChild()).hasJSTypeThat().isObjectTypeWithProperty("G");
          assertNode(ownerClass.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .isObjectTypeWithProperty("sub");

          Node valueClass = value.getFirstChild().getFirstChild();
          assertNode(valueClass).hasJSTypeThat().toStringIsEqualTo("(typeof app.sub.G)");
          assertNode(valueClass.getFirstChild()).hasJSTypeThat().isObjectTypeWithProperty("G");
          assertNode(valueClass.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .isObjectTypeWithProperty("sub");
        }));

    // Non-qname lvalue (object literal STRING_KEY) still sets method, prototype, and class types.
    test(
        srcs(
            """
            const obj = {
              prop: class G {
                /** @param {number} x @return {string} @export */
                method(x) { return ''; }
              }
            };
            """),
        expected(
            """
            const obj = {
              prop: class G {
                /** @param {number} x @return {string} @export */
                method(x) { return ''; }
              }
            };
            goog.exportProperty(obj.prop.prototype, 'method', obj.prop.prototype.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("obj.prop.prototype");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("obj.prop.prototype");
          assertNode(owner.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof obj.prop)");

          assertNode(value).matchesQualifiedName("obj.prop.prototype.method");
          assertNode(value)
              .hasJSTypeThat()
              .toStringIsEqualTo("function(this:obj.prop, number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("obj.prop.prototype");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .toStringIsEqualTo("(typeof obj.prop)");
        }));
  }

  @Test
  public void testExportEs6InterfaceAndRecordMethodsSetTypes() {
    enableTypeCheck();
    test(
        srcs(
            """
            /** @interface */
            class I {
              /** @param {number} x @return {string} @export */
              method(x) {}
            }
            """),
        expected(
            """
            /** @interface */
            class I {
              /** @param {number} x @return {string} @export */
              method(x) {}
            }
            goog.exportProperty(I.prototype, 'method', I.prototype.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("I.prototype");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("I.prototype");
          assertNode(owner.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof I)");

          assertNode(value).matchesQualifiedName("I.prototype.method");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(this:I, number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("I.prototype");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .toStringIsEqualTo("(typeof I)");
        }));

    test(
        srcs(
            """
            /** @record */
            class R {
              /** @param {number} x @return {string} @export */
              method(x) {}
            }
            """),
        expected(
            """
            /** @record */
            class R {
              /** @param {number} x @return {string} @export */
              method(x) {}
            }
            goog.exportProperty(R.prototype, 'method', R.prototype.method);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("R.prototype");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("R.prototype");
          assertNode(owner.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof R)");

          assertNode(value).matchesQualifiedName("R.prototype.method");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(this:R, number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("R.prototype");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .toStringIsEqualTo("(typeof R)");
        }));
  }

  @Test
  public void testExportEs5AssignPropertySetsTypes() {
    enableTypeCheck();
    test(
        srcs(
            """
            /** @constructor */
            function Foo() {}
            /** @param {number} x @return {string} @export */
            Foo.prototype.bar = function(x) { return ''; };
            """),
        expected(
            """
            /** @constructor */
            function Foo() {}
            /** @param {number} x @return {string} @export */
            Foo.prototype.bar = function(x) { return ''; };
            goog.exportProperty(Foo.prototype, 'bar', Foo.prototype.bar);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("Foo.prototype");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("Foo.prototype");
          assertNode(owner.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof Foo)");

          assertNode(value).matchesQualifiedName("Foo.prototype.bar");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(this:Foo, number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("Foo.prototype");
          assertNode(value.getFirstChild().getFirstChild())
              .hasJSTypeThat()
              .toStringIsEqualTo("(typeof Foo)");
        }));

    test(
        srcs(
            """
            /** @constructor @export */
            function Foo() {}
            /** @param {number} x @return {string} @export */
            Foo.bar = function(x) { return ''; };
            """),
        expected(
            """
            /** @constructor @export */
            function Foo() {}
            goog.exportSymbol('Foo', Foo);
            /** @param {number} x @return {string} @export */
            Foo.bar = function(x) { return ''; };
            goog.exportProperty(Foo, 'bar', Foo.bar);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportProperty");
          Node owner = call.getSecondChild();
          Node value = call.getLastChild();

          assertNode(owner).matchesQualifiedName("Foo");
          assertNode(owner).hasJSTypeThat().toStringIsEqualTo("(typeof Foo)");

          assertNode(value).matchesQualifiedName("Foo.bar");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof Foo)");
        }));
  }

  @Test
  public void testExportEs5AssignSymbolSetsTypes() {
    enableTypeCheck();
    test(
        srcs(
            """
            /** @constructor */
            function Foo() {}
            /** @param {number} x @return {string} @export */
            Foo.bar = function(x) { return ''; };
            """),
        expected(
            """
            /** @constructor */
            function Foo() {}
            /** @param {number} x @return {string} @export */
            Foo.bar = function(x) { return ''; };
            goog.exportSymbol('Foo.bar', Foo.bar);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportSymbol");
          Node value = call.getLastChild();

          assertNode(value).matchesQualifiedName("Foo.bar");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().toStringIsEqualTo("(typeof Foo)");
        }));

    test(
        srcs(
            """
            /** @const */ var ns = {};
            /** @param {number} x @return {string} @export */
            ns.bar = function(x) { return ''; };
            """),
        expected(
            """
            /** @const */ var ns = {};
            /** @param {number} x @return {string} @export */
            ns.bar = function(x) { return ''; };
            goog.exportSymbol('ns.bar', ns.bar);
            """),
        postcondition(compiler -> {
          Node call = findOnlyExportCall(compiler, "goog.exportSymbol");
          Node value = call.getLastChild();

          assertNode(value).matchesQualifiedName("ns.bar");
          assertNode(value).hasJSTypeThat().toStringIsEqualTo("function(number): string");
          assertNode(value.getFirstChild()).hasJSTypeThat().isObjectTypeWithProperty("bar");
        }));
  }

  private static Node findOnlyExportCall(Compiler compiler, String calleeQName) {
    List<Node> matches = new ArrayList<>();
    NodeUtil.visitPreOrder(
        compiler.getJsRoot(),
        node -> {
          if (node.isCall() && node.getFirstChild().matchesQualifiedName(calleeQName)) {
            matches.add(node);
          }
        });
    assertThat(matches).hasSize(1);
    return matches.get(0);
  }
}
