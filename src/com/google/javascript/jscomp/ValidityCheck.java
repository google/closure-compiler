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

import static com.google.common.base.Preconditions.checkState;

import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableSet;
import com.google.javascript.jscomp.AstValidator.TypeInfoValidation;
import com.google.javascript.jscomp.NodeTraversal.AbstractPostOrderCallback;
import com.google.javascript.rhino.JSDocInfo;
import com.google.javascript.rhino.Node;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A compiler pass that verifies the structure of the AST conforms to a number of invariants.
 * Because this can add a lot of overhead, we only run this in development mode.
 */
class ValidityCheck implements CompilerPass {

  static final DiagnosticType EXTERN_PROPERTIES_CHANGED =
      DiagnosticType.error(
          "JSC_EXTERN_PROPERTIES_CHANGED",
          "Internal compiler error. Extern properties modified from:\n{0}\nto:\n{1}");

  private final AbstractCompiler compiler;
  private final ChangeTracker changeTracker;
  private final boolean checkTypeInformation;

  ValidityCheck(AbstractCompiler compiler) {
    this(compiler, /* checkTypeInformation= */ false);
  }

  /**
   * Package-private constructor allowing tests to opt into {@link TypeInfoValidation} checks.
   *
   * <p>{@code checkTypeInformation} defaults to {@code false} until {@code inferTypes} vs. {@code
   * checkTypes} phase tracking is separated and the remaining optimization passes that construct
   * raw {@code IR.*} expression nodes are migrated to {@link AstFactory}.
   */
  @VisibleForTesting
  ValidityCheck(AbstractCompiler compiler, boolean checkTypeInformation) {
    this.compiler = compiler;
    this.changeTracker = compiler.getChangeTracker();
    this.checkTypeInformation = checkTypeInformation;
  }

  @Override
  public void process(Node externs, Node root) {
    checkAst(externs, root);
    checkNormalization(externs, root);
    checkVars(externs, root);
    checkExternProperties(externs);
  }

  /** Check that the AST is structurally accurate and satisfies active phase type/feature checks. */
  private void checkAst(Node externs, Node root) {
    AstValidator astValidator =
        new AstValidator(
            compiler,
            /* validateScriptFeatures= */ !compiler.hasHaltingErrors()
                && !compiler.hasFinishedTranspilation());
    if (checkTypeInformation && !compiler.hasHaltingErrors()) {
      if (compiler.hasOptimizationColors()) {
        astValidator.setTypeValidationMode(TypeInfoValidation.COLOR);
      } else if (compiler.hasTypeCheckingRun() && compiler.hasJsTypeRegistry()) {
        astValidator.setTypeValidationMode(TypeInfoValidation.JSTYPE);
      }
    }
    astValidator.validateCodeRoot(externs);
    astValidator.validateCodeRoot(root);
  }

  private void checkVars(Node externs, Node root) {
    if (compiler.getLifeCycleStage().isNormalized()) {
      // TODO(rishipal): Why is VarCheck only run when AST is normalized?
      (new VarCheck(compiler, true)).process(externs, root);
    }
  }

  /** Verifies that the normalization pass does nothing on an already-normalized tree. */
  private void checkNormalization(Node externs, Node root) {
    // Verify nothing has inappropriately denormalize the AST.
    CodeChangeHandler handler = new ForbiddenChange();
    changeTracker.addChangeHandler(handler);

    // TODO(johnlenz): Change these normalization checks Preconditions and
    // Exceptions into Errors so that it is easier to find the root cause
    // when there are cascading issues.
    if (compiler.getLifeCycleStage().isNormalized()) {
      Normalize.builder(compiler).assertOnChange(true).build().process(externs, root);

      if (compiler.getLifeCycleStage().isNormalizedUnobfuscated()) {
        boolean checkUserDeclarations = true;
        CompilerPass pass = new VerifyConstants(compiler, checkUserDeclarations);
        pass.process(externs, root);
      }
    }

    changeTracker.removeChangeHandler(handler);
  }

  private void checkExternProperties(Node externs) {
    ImmutableSet<String> externProperties = compiler.getExternProperties();
    if (externProperties == null) {
      // GatherExternProperties hasn't run yet. Don't report a violation.
      return;
    }
    new GatherExternProperties(compiler, GatherExternProperties.Mode.CHECK).process(externs, null);
    if (!compiler.getExternProperties().equals(externProperties)) {
      compiler.report(
          JSError.make(
              EXTERN_PROPERTIES_CHANGED,
              externProperties.toString(),
              compiler.getExternProperties().toString()));
      // Throw an exception, so that the infrastructure will tell us which pass violated the check.
      throw new IllegalStateException(
          "Validity Check failed: Extern properties changed from:\n"
              + externProperties
              + "\nto:\n"
              + compiler.getExternProperties());
    }
  }

  /** Walk the AST tree and verify that constant names are used consistently. */
  static final class VerifyConstants extends AbstractPostOrderCallback implements CompilerPass {

    private final AbstractCompiler compiler;
    private final boolean checkUserDeclarations;

    @VisibleForTesting
    VerifyConstants(AbstractCompiler compiler, boolean checkUserDeclarations) {
      this.compiler = compiler;
      this.checkUserDeclarations = checkUserDeclarations;
    }

    @Override
    public void process(Node externs, Node root) {
      Node externsAndJs = root.getParent();
      checkState(externsAndJs != null);
      checkState(externsAndJs.hasChild(externs));
      NodeTraversal.traverseRoots(compiler, this, externs, root);
    }

    private final Map<String, Boolean> constantMap = new LinkedHashMap<>();

    @Override
    public void visit(NodeTraversal t, Node n, Node parent) {
      if (n.isName()) {
        String name = n.getString();
        if (name.isEmpty() || NodeUtil.isNonlocalModuleExportName(n)) {
          return;
        }
        // In transpile-only mode, Compiler.initOptions forces RuntimeLibraryMode.NO_OP so
        // `/** @const */ var $jscomp` from js/base.js is not injected. Pre-normalization passes
        // (e.g. Es6RewriteModulesToCommonJsModules) emit `$jscomp` with IS_CONSTANT_NAME == false
        // while post-normalization AstFactory.createJscomp() sets IS_CONSTANT_NAME == true.
        if (name.equals("$jscomp") && compiler.getOptions().getSkipNonTranspilationPasses()) {
          return;
        }

        boolean isConst = n.getBooleanProp(Node.IS_CONSTANT_NAME);
        if (checkUserDeclarations) {
          boolean expectedConst = false;
          CodingConvention convention = compiler.getCodingConvention();
          if (NodeUtil.isConstantName(n) || NodeUtil.isConstantByConvention(convention, n)) {
            expectedConst = true;
          } else {
            expectedConst = false;

            JSDocInfo info = null;
            Var var = t.getScope().getVar(n.getString());
            if (var != null) {
              info = var.getJSDocInfo();
            }

            if (info != null && info.isConstant()) {
              expectedConst = true;
            } else {
              expectedConst = false;
            }
          }

          if (expectedConst) {
            checkState(expectedConst == isConst, "The name %s is not annotated as constant.", name);
          } else {
            checkState(
                expectedConst == isConst, "The name %s should not be annotated as constant.", name);
          }
        }

        Boolean value = constantMap.get(name);
        if (value == null) {
          constantMap.put(name, isConst);
        } else if (value.booleanValue() != isConst) {
          throw new IllegalStateException(
              "The name "
                  + name
                  + " is not consistently annotated as constant. Current constness: "
                  + isConst
                  + ", previous constness: "
                  + value.booleanValue()
                  + "\n\nAt node: "
                  + n);
        }
      }
    }
  }
}
