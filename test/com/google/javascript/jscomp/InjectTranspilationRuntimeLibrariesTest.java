/*
 * Copyright 2018 The Closure Compiler Authors.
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
import com.google.common.collect.ImmutableSet;
import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import com.google.javascript.jscomp.js.RuntimeJsLibManager;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class InjectTranspilationRuntimeLibrariesTest {

  private Compiler compiler;
  private LanguageMode languageOut;
  private boolean instrumentAsyncContext;
  private boolean assumeForOfIteratorCloseIsNotNeeded;
  private boolean transpileClassFields;

  @Before
  public void setup() {
    compiler = new Compiler();
    languageOut = LanguageMode.ECMASCRIPT5;
    instrumentAsyncContext = false;
    assumeForOfIteratorCloseIsNotNeeded = false;
    transpileClassFields = false;
  }

  /**
   * Parses the given code and runs the {@link InjectTranspilationRuntimeLibraries} pass over the
   * resulting AST
   *
   * @return the set of paths to all the injected libraries
   */
  private ImmutableSet<String> parseAndRunInjectionPass(String js) {
    CompilerOptions options = new CompilerOptions();
    if (languageOut == LanguageMode.UNSUPPORTED) {
      options.setLanguageIn(LanguageMode.UNSUPPORTED);
    }
    options.setLanguageOut(languageOut);
    if (transpileClassFields) {
      options.setTranspileClassFields(true);
    }
    options.setInstrumentAsyncContext(instrumentAsyncContext);
    options.setAssumeForOfIteratorCloseIsNotNeeded(assumeForOfIteratorCloseIsNotNeeded);
    options.setRuntimeLibraryMode(RuntimeJsLibManager.RuntimeLibraryMode.RECORD_ONLY);

    compiler.init(
        ImmutableList.of(SourceFile.fromCode("externs", "")),
        ImmutableList.of(SourceFile.fromCode("testcode", js)),
        options);
    compiler.parse();
    new InjectTranspilationRuntimeLibraries(compiler)
        .process(compiler.getExternsRoot(), compiler.getJsRoot());

    return ImmutableSet.copyOf(compiler.getRuntimeJsLibManager().getInjectedLibraries());
  }

  @Test
  public void testEmptyInjected() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("");

    assertThat(injected).isEmpty();
  }

  @Test
  public void testMakeIteratorAndAssignInjectedForObjectPatternRest() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("const {a, ...rest} = something();");
    assertThat(injected)
        .containsExactly("es6/util/makeiterator", "es6/util/assign", "es6/util/iteratorclose");
  }

  @Test
  public void testMakeIteratorAndAssignInjectedForObjectPatternRest_es6Out_doesNotInjectAssign() {
    languageOut = LanguageMode.ECMASCRIPT_2015;
    ImmutableSet<String> injected = parseAndRunInjectionPass("const {a, ...rest} = something();");
    assertThat(injected).containsExactly("es6/util/makeiterator", "es6/util/iteratorclose");
  }

  @Test
  public void testObjectPatternRest_assumeIteratorCloseIsNotNeeded_doesNotInjectIteratorClose() {
    assumeForOfIteratorCloseIsNotNeeded = true;
    ImmutableSet<String> injected = parseAndRunInjectionPass("const {a, ...rest} = something();");
    assertThat(injected).containsExactly("es6/util/makeiterator", "es6/util/assign");
  }

  @Test
  public void testAssignInjectedForObjectSpread_es5Out() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("const obj = {a, ...rest};");
    assertThat(injected).containsExactly("es6/util/assign");
  }

  @Test
  public void testAssignInjectedForObjectSpread_es6Out_doesNotInjectAssign() {
    languageOut = LanguageMode.ECMASCRIPT_2015;
    ImmutableSet<String> injected = parseAndRunInjectionPass("const obj = {a, ...rest};");
    assertThat(injected).isEmpty();
  }

  @Test
  public void testForOf_injectsMakeIterator() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("for (x of []) {}");

    assertThat(injected).containsExactly("es6/util/makeiterator", "es6/util/iteratorclose");
  }

  @Test
  public void testForOf_assumeIteratorCloseIsNotNeeded_doesNotInjectIteratorClose() {
    assumeForOfIteratorCloseIsNotNeeded = true;
    ImmutableSet<String> injected = parseAndRunInjectionPass("for (x of []) {}");

    assertThat(injected).containsExactly("es6/util/makeiterator");
  }

  @Test
  public void testArrayPattern_injectsMakeIterator() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("var [a] = [];");

    assertThat(injected).containsExactly("es6/util/makeiterator", "es6/util/iteratorclose");
  }

  @Test
  public void testArrayPattern_assumeIteratorCloseIsNotNeeded_doesNotInjectIteratorClose() {
    assumeForOfIteratorCloseIsNotNeeded = true;
    ImmutableSet<String> injected = parseAndRunInjectionPass("var [a] = [];");

    assertThat(injected).containsExactly("es6/util/makeiterator");
  }

  @Test
  public void testObjectPattern_injectsNothing() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("var {a} = {};");

    assertThat(injected).isEmpty();
  }

  @Test
  public void testArrayPatternRest_injectsArrayFromIterator() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("var [...a] = [];");

    assertThat(injected)
        .containsExactly(
            "es6/util/makeiterator", "es6/util/arrayfromiterator", "es6/util/iteratorclose");
  }

  @Test
  public void testInjectsExecuteAsyncFunctionSupport_es5Out_includesGeneratorEngine() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("async function foo() {}");

    assertThat(injected).containsExactly("es6/execute_async_generator", "es6/generator_engine");
  }

  @Test
  public void testInjectsExecuteAsyncFunctionSupport_es6Out_doesNotIncludeGeneratorEngine() {
    languageOut = LanguageMode.ECMASCRIPT_2015;
    ImmutableSet<String> injected = parseAndRunInjectionPass("async function foo() {}");

    assertThat(injected).containsExactly("es6/execute_async_generator");
  }

  @Test
  public void testTaggedTemplateFirstArgCreaterInjected() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("function tag(...a) {}; tag`hello`;");
    assertThat(injected)
        .containsExactly("es6/util/createtemplatetagfirstarg", "es6/util/restarguments");
  }

  @Test
  public void testClassInheritance_injectsInheritsAndConstruct() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("class A {} class B extends A {}");
    assertThat(injected)
        .containsExactly("es6/util/inherits", "es6/util/construct", "es6/util/arrayfromiterable");
  }

  @Test
  public void testClass_noInheritances_doesNotInject() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("class A {}");
    assertThat(injected).isEmpty();
  }

  @Test
  public void testPublicClassFields_protoFieldInjectsGlobal_ordinaryFieldDoesNot() {
    ImmutableSet<String> injectedForProto =
        parseAndRunInjectionPass("class A { __proto__ = 1; }");
    assertThat(injectedForProto).contains("util/global");

    setup();
    ImmutableSet<String> injectedForComputedProto =
        parseAndRunInjectionPass("class A { ['__proto__'] = 1; }");
    assertThat(injectedForComputedProto).contains("util/global");

    setup();
    ImmutableSet<String> injectedForOrdinary = parseAndRunInjectionPass("class A { x = 1; }");
    assertThat(injectedForOrdinary).isEmpty();
  }

  @Test
  public void testComputedProperty_es5Out_injectsCreateDataProperty() {
    ImmutableSet<String> injected = parseAndRunInjectionPass("var obj = {[k]: 1};");
    assertThat(injected).containsExactly("es6/util/createdataproperty");

    setup();
    ImmutableSet<String> injectedForClassMethod = parseAndRunInjectionPass("class A { [k]() {} }");
    assertThat(injectedForClassMethod).containsExactly("es6/util/createdataproperty");
  }

  @Test
  public void testComputedProperty_es6Out_doesNotInjectCreateDataProperty() {
    languageOut = LanguageMode.ECMASCRIPT_2015;
    ImmutableSet<String> injected =
        parseAndRunInjectionPass("var obj = {['__proto__']: 1, [k]: 2};");
    assertThat(injected).isEmpty();
  }

  @Test
  public void testClassGetterSetter_es5Out_injectsCreateDataProperty() {
    ImmutableSet<String> injectedForGetter =
        parseAndRunInjectionPass("class A { get __proto__() { return 1; } }");
    assertThat(injectedForGetter).containsExactly("util/global", "es6/util/createdataproperty");

    setup();
    ImmutableSet<String> injectedForSetter = parseAndRunInjectionPass("class A { set x(v) {} }");
    assertThat(injectedForSetter).containsExactly("util/global", "es6/util/createdataproperty");

    setup();
    languageOut = LanguageMode.ECMASCRIPT_2015;
    ImmutableSet<String> injectedForEs6 =
        parseAndRunInjectionPass("class A { get __proto__() { return 1; } }");
    assertThat(injectedForEs6).isEmpty();
  }

  @Test
  public void testInjectRuntimeLibraries_forceInject() {
    Compiler compiler = new Compiler();
    CompilerOptions options = new CompilerOptions();
    options.setLanguageOut(LanguageMode.ECMASCRIPT5);
    options.setRuntimeLibraryMode(RuntimeJsLibManager.RuntimeLibraryMode.RECORD_ONLY);

    compiler.init(
        ImmutableList.of(SourceFile.fromCode("externs", "")),
        ImmutableList.of(SourceFile.fromCode("testcode", "")),
        options);
    compiler.parse();

    InjectRuntimeLibraries pass =
        new InjectRuntimeLibraries(compiler, ImmutableSet.of("es6/util/makeiterator"));
    pass.process(compiler.getExternsRoot(), compiler.getJsRoot());

    assertThat(compiler.getRuntimeJsLibManager().getInjectedLibraries())
        .contains("es6/util/makeiterator");
  }

  @Test
  public void testPrivateElements_transpileClassFieldsInjectsPrivateMap() {
    languageOut = LanguageMode.UNSUPPORTED;
    transpileClassFields = true;
    ImmutableSet<String> injectedWhenTranspiling = parseAndRunInjectionPass("class C { #b = 1; }");
    assertThat(injectedWhenTranspiling).containsExactly("es6/privatemap");

    setup();
    languageOut = LanguageMode.UNSUPPORTED;
    transpileClassFields = false;
    ImmutableSet<String> injectedWhenNative = parseAndRunInjectionPass("class C { #b = 1; }");
    assertThat(injectedWhenNative).isEmpty();
  }
}
