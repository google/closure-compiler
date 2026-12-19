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

import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.protobuf.TextFormat;
import com.google.protobuf.TextFormat.ParseException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Tests for {@link com.google.javascript.jscomp.ConformancePassConfig} */
@RunWith(JUnit4.class)
public class ConformanceIntegrationTest {

  @Test
  public void allowsValidCode() {
    Compiler compiler = runChecks(createCompilerOptions(), "const x = 0;");

    assertThat(compiler.getWarnings()).isEmpty();
    assertThat(compiler.getErrors()).isEmpty();
  }

  @Test
  public void bansCallsToName() {
    Compiler compiler = runChecks(createCompilerOptions(), "bannedName('3');");

    assertThat(compiler.getErrors()).isEmpty();
    assertThat(compiler.getWarnings()).hasSize(1);
    assertThat(compiler.getWarnings().get(0).type())
        .isEqualTo(CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void bansCallsToName_inEsModule() {
    CompilerOptions options = createCompilerOptions();
    options.setBadRewriteModulesBeforeTypecheckingThatWeWantToGetRidOf(false);

    Compiler compiler = runChecks(options, "let x = 1; bannedName('3'); export {};");

    assertThat(compiler.getErrors()).isEmpty();
    assertThat(compiler.getWarnings()).hasSize(1);
    assertThat(compiler.getWarnings().get(0).type())
        .isEqualTo(CheckConformance.CONFORMANCE_VIOLATION);
  }

  @Test
  public void typeBasedRules_whenCheckTypesDiagnosticGroupIsOff() {
    CompilerOptions options = createCompilerOptionsWithConfig(TYPE_BASED_CONFORMANCE);
    options.setCheckTypes(true);
    options.setWarningLevel(DiagnosticGroups.CHECK_TYPES, CheckLevel.OFF);

    Compiler compiler = runChecks(options, TYPE_BASED_EXTERNS, TYPE_BASED_INPUT);

    assertThat(options.getCheckTypes()).isFalse();
    assertThat(compiler.getErrors()).isEmpty();
    assertThat(compiler.hasTypeCheckingRun()).isFalse();
    assertThat(compiler.hasOptimizationColors()).isFalse();
    // TODO(b/597810086): inferTypes should run when conformance configs are configured, so
    // hasTypeInferenceRun() should be true and all 3 type-based conformance rules should report
    // violations without emitting CHECK_TYPES warnings.
    assertThat(options.getInferTypes()).isFalse();
    assertThat(compiler.hasTypeInferenceRun()).isFalse();
    assertThat(compiler.getWarnings()).isEmpty();
  }

  @Test
  public void typeBasedRules_whenSetCheckTypesIsFalse() {
    CompilerOptions options = createCompilerOptionsWithConfig(TYPE_BASED_CONFORMANCE);
    options.setCheckTypes(false);

    Compiler compiler = runChecks(options, TYPE_BASED_EXTERNS, TYPE_BASED_INPUT);

    assertThat(options.getCheckTypes()).isFalse();
    assertThat(compiler.getErrors()).isEmpty();
    assertThat(compiler.hasTypeCheckingRun()).isFalse();
    assertThat(compiler.hasOptimizationColors()).isFalse();
    // TODO(b/597810086): inferTypes should run when conformance configs are configured, so
    // hasTypeInferenceRun() should be true and all 3 type-based conformance rules should report
    // violations without emitting CHECK_TYPES warnings.
    assertThat(options.getInferTypes()).isFalse();
    assertThat(compiler.hasTypeInferenceRun()).isFalse();
    assertThat(compiler.getWarnings()).isEmpty();
  }

  private static final String DEFAULT_CONFORMANCE =
      """
      requirement: {
        type: BANNED_NAME
        value: 'bannedName'
         error_message: 'bannedName is not allowed'
      }
      """;

  private static final String TYPE_BASED_CONFORMANCE =
      """
      requirement: {
        type: BANNED_PROPERTY
        value: 'Foo.prototype.bad'
        error_message: 'Foo.prototype.bad is not allowed'
      }
      requirement: {
        type: RESTRICTED_NAME_CALL
        value: 'restrictedFn:function(number)'
        error_message: 'restrictedFn requires a number argument'
      }
      requirement: {
        type: CUSTOM
        java_class: 'com.google.javascript.jscomp.ConformanceRules$BanNullDeref'
        error_message: 'null deref is not allowed'
      }
      """;

  private static final String TYPE_BASED_EXTERNS =
      """
      /** @constructor */
      function Foo() {}
      /** @type {number} */
      Foo.prototype.bad;
      /** @type {number} */
      Foo.prototype.ok;
      /** @param {*} x */
      function restrictedFn(x) {}
      """;

  private static final String TYPE_BASED_INPUT =
      """
      /**
       * @param {!Foo} foo
       * @param {?Foo} maybeFoo
       */
      function use(foo, maybeFoo) {
        foo.bad;
        maybeFoo.ok;
        restrictedFn('not a number');
        /** @type {number} */
        const mismatched = 'not a number';
      }
      """;

  private static CompilerOptions createCompilerOptions() {
    return createCompilerOptionsWithConfig(DEFAULT_CONFORMANCE);
  }

  private static CompilerOptions createCompilerOptionsWithConfig(String conformanceConfig) {
    CompilerOptions options = new CompilerOptions();
    options.setClosurePass(true);
    options.setCheckTypes(true);
    ConformanceConfig.Builder builder = ConformanceConfig.newBuilder();
    try {
      TextFormat.merge(conformanceConfig, builder);
    } catch (ParseException e) {
      throw new RuntimeException(e);
    }
    options.setConformanceConfig(builder.build());
    return options;
  }

  private static Compiler runChecks(CompilerOptions options, String input) {
    return runChecks(options, /* externs= */ "", input);
  }

  private static Compiler runChecks(CompilerOptions options, String externs, String input) {
    Compiler compiler = new Compiler();

    compiler.setPassConfig(new ConformancePassConfig(new DefaultPassConfig(options)));
    compiler.init(
        externs.isEmpty()
            ? ImmutableList.of()
            : ImmutableList.of(SourceFile.fromCode("externs.js", externs)),
        ImmutableList.of(SourceFile.fromCode("test.js", input)),
        options);
    compiler.parseForCompilation();
    assertThat(compiler.getWarnings()).isEmpty();
    assertThat(compiler.getErrors()).isEmpty();

    compiler.check();

    return compiler;
  }
}
