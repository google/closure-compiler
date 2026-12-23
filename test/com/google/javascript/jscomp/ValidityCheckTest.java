/*
 * Copyright 2009 The Closure Compiler Authors.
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
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assert.assertThrows;

import com.google.javascript.jscomp.AbstractCompiler.LifeCycleStage;
import com.google.javascript.jscomp.parsing.parser.FeatureSet;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.JSTypeExpression;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.Token;
import org.jspecify.annotations.Nullable;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * @author nicksantos@google.com (Nick Santos)
 */
@RunWith(JUnit4.class)
public final class ValidityCheckTest extends CompilerTestCase {

  private @Nullable CompilerPass otherPass = null;
  private boolean checkTypeInformation = false;

  @Before
  @Override
  public void setUp() throws Exception {
    super.setUp();
    disableAstValidation();
    otherPass = null;
    checkTypeInformation = false;
  }

  @Override
  protected CompilerPass getProcessor(final Compiler compiler) {
    return new CompilerPass() {
      @Override
      public void process(Node externs, Node root) {
        otherPass.process(externs, root);
        (new ValidityCheck(compiler, checkTypeInformation)).process(externs, root);
      }
    };
  }

  @Test
  public void testUnnormalizeNodeTypes() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            final Node ifNode = new Node(Token.IF, new Node(Token.TRUE), new Node(Token.EMPTY));
            ifNode.srcrefTree(script);
            root.getFirstChild().addChildToBack(ifNode);
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    try {
      test("var x = 3;", "var x=3;0;0");
      assertWithMessage("Expected IllegalStateException").fail();
    } catch (IllegalStateException e) {
      assertThat(e).hasMessageThat().contains("Expected BLOCK but was EMPTY");
    }
  }

  @Test
  public void testUnnormalized() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            getLastCompiler().setLifeCycleStage(LifeCycleStage.NORMALIZED);
          }
        };

    try {
      testSame("while(1){}");
      assertWithMessage("Expected RuntimeException").fail();
    } catch (RuntimeException e) {
      assertThat(e).hasMessageThat().contains("Normalize constraints violated:\nWHILE node");
    }
  }

  @Test
  public void testConstantAnnotationMismatch() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            Node name = Node.newString(Token.NAME, "x");
            name.putBooleanProp(Node.IS_CONSTANT_NAME, true);
            final Node exprResult = new Node(Token.EXPR_RESULT, name).srcrefTree(script);
            script.addChildToBack(exprResult);
            compiler.reportChangeToEnclosingScope(script);
            compiler.setLifeCycleStage(LifeCycleStage.NORMALIZED);
          }
        };

    try {
      test("var x;", "var x; x;");
      assertWithMessage("Expected RuntimeException").fail();
    } catch (RuntimeException e) {
      assertThat(e)
          .hasMessageThat()
          .contains("The name x is not consistently annotated as constant.");
    }
  }

  @Test
  public void testSourceInfoCheck() {
    Compiler compiler = new Compiler();
    Node script = compiler.parseTestCode("var x = 3;");
    Node n = new Node(Token.EXPR_RESULT, Node.newString("foo")); // Child missing source info
    n.srcref(script.getFirstChild());
    script.addChildToBack(n);

    SourceInfoCheck check = new SourceInfoCheck(compiler);
    check.process(null, new Node(Token.ROOT, script));

    assertThat(compiler.getErrors()).hasSize(1);
    assertThat(compiler.getErrors().get(0).description())
        .contains("No source location information associated with");
  }

  @Test
  public void testSourceInfoCheckMissingJsTypeExpressionSourceNameFormat() {
    Compiler compiler = new Compiler();
    Node script = compiler.parseTestCode("var x = 3;");
    Node varNode = script.getFirstChild();
    Node typeRoot = Node.newString("number").srcref(varNode);
    JSDocInfo.Builder jsdoc = JSDocInfo.builder();
    jsdoc.recordType(new JSTypeExpression(typeRoot, /* sourceName= */ null));
    varNode.setJSDocInfo(jsdoc.build());

    new SourceInfoCheck(compiler).process(null, new Node(Token.ROOT, script));

    assertThat(compiler.getErrors()).hasSize(1);
    assertThat(compiler.getErrors().get(0).type().key).isEqualTo("JSC_MISSING_SOURCE_NAME");
    assertThat(compiler.getErrors().get(0).description())
        .contains("JSTypeExpression type: STRINGLIT number");
  }

  @Test
  public void testErrorPass() {
    Compiler compiler = new Compiler();
    DiagnosticType testError = DiagnosticType.error("TEST_ERROR", "Test error description");
    ErrorPass pass = new ErrorPass(compiler, testError);
    Node script = compiler.parseTestCode("var x = 1;");
    pass.process(null, script);
    assertThat(compiler.getErrors()).hasSize(1);
    assertThat(compiler.getErrors().get(0).type()).isEqualTo(testError);
  }

  @Test
  public void testMissingColorFailsWhenOptimizationColorsActive() {
    checkTypeInformation = true;
    enableTypeCheck();
    replaceTypesWithColors();
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            Node untypedExpr = IR.exprResult(IR.number(42)).srcrefTree(script);
            script.addChildToBack(untypedExpr);
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> testSame("var x = 1;"));
    assertThat(e).hasMessageThat().contains("Color information missing");
  }

  @Test
  public void testMissingJSTypeFailsBeforeColors() {
    checkTypeInformation = true;
    enableTypeCheck();
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            Node untypedExpr = IR.exprResult(IR.number(42)).srcrefTree(script);
            script.addChildToBack(untypedExpr);
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> testSame("var x = 1;"));
    assertThat(e).hasMessageThat().contains("Type information missing");
  }

  @Test
  public void testUnallowableScriptFeatureFails() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            NodeUtil.addFeatureToScript(script, FeatureSet.Feature.LET_DECLARATIONS, compiler);
            compiler.setAllowableFeatures(FeatureSet.ES5);
          }
        };

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> testSame("var x = 1;"));
    assertThat(e).hasMessageThat().contains("SCRIPT node contains these unallowable features");
  }

  @Test
  public void testMissingScriptFeatureForAstNodeFails() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            Node letDecl = IR.let(IR.name("y"), IR.number(2)).srcrefTree(script);
            script.addChildToBack(letDecl);
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> testSame("var x = 1;"));
    assertThat(e)
        .hasMessageThat()
        .contains("SCRIPT node should be marked as containing feature let declaration");
  }

  @Test
  public void testPostTranspilationSkipsScriptFeatureValidation() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            compiler.markTranspilationFinished();
            Node script = root.getFirstChild();
            Node letDecl = IR.let(IR.name("y"), IR.number(2)).srcrefTree(script);
            script.addChildToBack(letDecl);
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    test("var x = 1;", "var x = 1; let y = 2;");
  }

  @Test
  public void testPostTranspilationStillChecksCompilerAllowableFeatures() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            compiler.setAllowableFeatures(FeatureSet.ES5);
            compiler.markTranspilationFinished();
            Node script = root.getFirstChild();
            Node letDecl = IR.let(IR.name("y"), IR.number(2)).srcrefTree(script);
            script.addChildToBack(letDecl);
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> testSame("var x = 1;"));
    assertThat(e).hasMessageThat().contains("AST should not contain let declaration");
  }

  @Test
  public void testHaltingErrorSkipsTypeAndFeatureValidation() {
    checkTypeInformation = true;
    enableTypeCheck();
    replaceTypesWithColors();
    DiagnosticType haltingError = DiagnosticType.error("JSC_TEST_HALTING", "Halting test error");
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            AbstractCompiler compiler = getLastCompiler();
            Node script = root.getFirstChild();
            script.addChildToBack(IR.exprResult(IR.number(42)).srcrefTree(script));
            NodeUtil.addFeatureToScript(script, FeatureSet.Feature.LET_DECLARATIONS, compiler);
            compiler.setAllowableFeatures(FeatureSet.ES5);
            compiler.report(JSError.make(script, haltingError));
            compiler.reportChangeToEnclosingScope(script);
          }
        };

    testError("var x = 1;", haltingError);
  }

  @Test
  public void testSkipNonTranspilationPassesAllowsUndeclaredJscompInVarCheck() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            Compiler compiler = getLastCompiler();
            compiler.getOptions().setSkipNonTranspilationPasses(true);
            compiler.setLifeCycleStage(LifeCycleStage.NORMALIZED);
          }
        };
    testSame("$jscomp;");

    RuntimeException e = assertThrows(RuntimeException.class, () -> testSame("undeclaredVar;"));
    assertThat(e).hasMessageThat().contains("Unexpected variable undeclaredVar");
  }

  @Test
  public void testSkipNonTranspilationPassesAllowsMixedJscompConstness() {
    otherPass =
        new CompilerPass() {
          @Override
          public void process(Node externs, Node root) {
            Compiler compiler = getLastCompiler();
            compiler.getOptions().setSkipNonTranspilationPasses(true);
            Node script = root.getFirstChild();
            Node constJscomp = IR.name("$jscomp");
            constJscomp.putBooleanProp(Node.IS_CONSTANT_NAME, true);
            script.addChildToBack(IR.exprResult(constJscomp).srcrefTree(script));
            compiler.reportChangeToEnclosingScope(script);
            compiler.setLifeCycleStage(LifeCycleStage.NORMALIZED);
          }
        };

    test("$jscomp;", "$jscomp; $jscomp;");
  }
}
