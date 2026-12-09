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

package com.google.javascript.jscomp.lint;

import static com.google.common.truth.Truth.assertThat;

import com.google.javascript.jscomp.CheckLevel;
import com.google.javascript.jscomp.Compiler;
import com.google.javascript.jscomp.CompilerOptions;
import com.google.javascript.jscomp.CompilerPass;
import com.google.javascript.jscomp.CompilerTestCase;
import com.google.javascript.jscomp.DiagnosticGroups;
import com.google.javascript.jscomp.SourceFile;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.Node;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Test case for {@link CheckInterfaces}. */
@RunWith(JUnit4.class)
public final class CheckInterfacesTest extends CompilerTestCase {
  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    return new CheckInterfaces(compiler);
  }

  @Override
  protected CompilerOptions getOptions() {
    CompilerOptions options = super.getOptions();
    options.setWarningLevel(DiagnosticGroups.LINT_CHECKS, CheckLevel.WARNING);
    return options;
  }

  @Test
  public void testInterfaceArgs() {
    testSame(
        "/** @interface */ function A(x) {}",
        CheckInterfaces.INTERFACE_CONSTRUCTOR_SHOULD_NOT_TAKE_ARGS);

    testSame(
        "/** @interface */ class C { constructor(x) {} }",
        CheckInterfaces.INTERFACE_CONSTRUCTOR_SHOULD_NOT_TAKE_ARGS);

    testSame(
        """
        var ns = {};

        /** @interface */

        ns.SomeInterface = function(x) {};
        """,
        CheckInterfaces.INTERFACE_CONSTRUCTOR_SHOULD_NOT_TAKE_ARGS);

    testSame(
        """
        var ns = {};

        /** @interface */

        ns.SomeInterface = class { constructor(x) {}};
        """,
        CheckInterfaces.INTERFACE_CONSTRUCTOR_SHOULD_NOT_TAKE_ARGS);
  }

  @Test
  public void testInterfaceArgs_withES6Modules() {
    testSame(
        "export /** @interface */ function A(x) {}",
        CheckInterfaces.INTERFACE_CONSTRUCTOR_SHOULD_NOT_TAKE_ARGS);

    testSame(
        "export /** @interface */ class C { constructor(x) {} }",
        CheckInterfaces.INTERFACE_CONSTRUCTOR_SHOULD_NOT_TAKE_ARGS);
  }

  @Test
  public void testInterfaceConstructorWithFieldDeclarations_noWarning() {
    testSame("/** @interface */ function A() { /** @type {string} */ this.foo; }");

    testSame("/** @interface */ class C { constructor() { /** @type {string} */ this.foo; }}");

    testSame(
        """
        var ns = {};
        /** @interface */
        ns.SomeInterface = function() { /** @type {string} */ this.foo; };
        """);

    testSame(
        """
        var ns = {};
        /** @interface */
        ns.SomeInterface = class { constructor() { /** @type {string} */ this.foo; }; }
        """);
  }

  @Test
  public void testInterfaceMethodNotEmpty() {
    testSame(
        """
        /** @interface */
        class C {
          constructor() {}
          A() { this.foo; }
        }
        """,
        CheckInterfaces.INTERFACE_CLASS_NONSTATIC_METHOD_NOT_EMPTY);
  }

  @Test
  public void testInterfaceWithFieldDeclarations_withES6Modules() {
    testSame("export /** @interface */ function A() { /** @type {string} */ this.foo; }");
    testSame(
        "export /** @interface */ class C { constructor() { /** @type {string} */ this.foo; } }");
  }

  @Test
  public void testInterfaceClass_callToSuperInConstructorNotAllowed() {
    disableAstValidation(); // silences ASTValidator for `super()` used without `extends`
    testWarning(
        "class D {} /** @interface \n @extends {D} */ class C { constructor() { super(); } }",
        CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE);
    testWarning(
        "class D {} /** @interface \n @extends {D} */ class C { constructor() { super(x); } }",
        CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE);
    testWarning(
        "class D {} /** @record \n @extends {D} */ class C { constructor() { super(); } }",
        CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE);
    testWarning(
        "class D {} /** @record \n @extends {D} */ class C { constructor() { super(x); } }",
        CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE);
  }

  @Test
  public void testInterfaceClass_extendsKeywordNotAllowed() {
    test(
        srcs("class D {} /** @interface */ class C extends D { constructor() { super(); } }"),
        warning(CheckInterfaces.INTERFACE_DEFINED_WITH_EXTENDS),
        warning(CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE));
    test(
        srcs("class D {} /** @interface */ class C extends D { constructor() { super(x); } }"),
        warning(CheckInterfaces.INTERFACE_DEFINED_WITH_EXTENDS),
        warning(CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE));

    test(
        srcs("class D {} /** @record */ class C extends D { constructor() { super(); } }"),
        warning(CheckInterfaces.INTERFACE_DEFINED_WITH_EXTENDS),
        warning(CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE));
    test(
        srcs("class D {} /** @record */ class C extends D { constructor() { super(x); } }"),
        warning(CheckInterfaces.INTERFACE_DEFINED_WITH_EXTENDS),
        warning(CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE));
  }

  @Test
  public void testInterfaceComputedProperties() {
    testSame(
        "/** @interface */  class C { ['f']() { return 1; }}",
        CheckInterfaces.INTERFACE_CLASS_NONSTATIC_METHOD_NOT_EMPTY);
  }

  @Test
  public void testInterfaceGetters() {
    testSame(
        "/** @interface */  class C { get One() { return 1; }}",
        CheckInterfaces.INTERFACE_CLASS_NONSTATIC_METHOD_NOT_EMPTY);
  }

  @Test
  public void testInterfaceSetters() {
    testSame(
        """
        /** @interface */
        class C {
          set One(x) {
           this.one = x;
          }
        }
        """,
        CheckInterfaces.INTERFACE_CLASS_NONSTATIC_METHOD_NOT_EMPTY);
  }

  @Test
  public void testInterfaceEs6ClassDeclaration_havingStaticMethod() {
    testSame(
        srcs(
            """
            /** @interface */
            class I {
              constructor() {}
              static foo() {}
            }
            I.foo();
            """),
        warning(CheckInterfaces.STATIC_MEMBER_FUNCTION_IN_INTERFACE_CLASS)
            .withMessageContaining(
                "Consider pulling out the static method into a flat name as I_foo"));
  }

  @Test
  public void testInterfaceEs6ClassAssignment_havingStaticMethod() {
    testSame(
        srcs(
            """
            /** @interface */
            let I = class {
              constructor() {}
              static foo() {}
            }
            I.foo();
            """),
        warning(CheckInterfaces.STATIC_MEMBER_FUNCTION_IN_INTERFACE_CLASS)
            .withMessageContaining(
                "Consider pulling out the static method into a flat name as I_foo"));
  }

  @Test
  public void testInterfaceEs6ClassAssignment_havingStaticMethod2() {
    testSame(
        srcs(
            """
            let C;
            /** @interface */
            C.I = class {
              constructor() {}
              static foo() {}
            }
            C.I.foo();
            """),
        warning(CheckInterfaces.STATIC_MEMBER_FUNCTION_IN_INTERFACE_CLASS)
            .withMessageContaining(
                "Consider pulling out the static method into a flat name as C.I_foo"));
  }

  @Test
  public void testInterfaceWithFieldDeclarations_missingJDoc() {
    testSame(
        "/** @interface */ function A() { this.foo; }",
        CheckInterfaces.MISSING_JSDOC_IN_DECLARATION_STATEMENT);

    testSame(
        "/** @interface */ class C { constructor() { this.foo; }}",
        CheckInterfaces.MISSING_JSDOC_IN_DECLARATION_STATEMENT);

    // in ES6 modules
    testSame(
        "export /** @interface */ function A() {this.foo; }",
        CheckInterfaces.MISSING_JSDOC_IN_DECLARATION_STATEMENT);
  }

  @Test
  public void testRecordWithFieldDeclarations() {
    testSame(
        """
        /** @record */
        function R() {
          /** @type {string} */
          this.foo;

          /** @type {number} */
          this.bar;
        }
        """);
  }

  @Test
  public void testRecordWithFieldDeclarationsMissingJSDoc() {
    testSame(
        """
        /** @record */
        function R() {
          // This should have a JSDoc.
          this.noJSDoc;

        }
        """,
        CheckInterfaces.MISSING_JSDOC_IN_DECLARATION_STATEMENT);
  }

  @Test
  public void testRecordWithOtherContents() {
    testSame(
        """
        /** @record */
        function R() {
          /** @type {string} */
          let foo = '';
        }
        """,
        CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE);
  }

  @Test
  public void testInterfaceWithOtherContents() {
    testSame(
        """
        /** @interface */
        function R() {
          /** @type {string} */
          let foo = '';
        }
        """,
        CheckInterfaces.NON_DECLARATION_STATEMENT_IN_INTERFACE);
  }

  @Test
  public void testSkipsScriptWithoutInterfaceOrRecordTagUnlessSummaryCleared() {
    Compiler compiler = new Compiler();
    CompilerOptions options = new CompilerOptions();
    options.setWarningLevel(DiagnosticGroups.LINT_CHECKS, CheckLevel.WARNING);
    compiler.initOptions(options);

    Node script = compiler.parse(SourceFile.fromCode("test.js", "function A(x) {}"));
    JSDocInfo.Builder doc = JSDocInfo.builder();
    doc.recordInterface();
    script.getFirstChild().setJSDocInfo(doc.build());
    assertThat(script.getScriptJsDocTags().hasInterface()).isFalse();

    Node root = IR.root(script);
    new CheckInterfaces(compiler).process(IR.root(), root);
    assertThat(compiler.getWarnings()).isEmpty();

    script.clearScriptJsDocTags();
    new CheckInterfaces(compiler).process(IR.root(), root);
    assertThat(compiler.getWarnings()).hasSize(1);
  }
}
