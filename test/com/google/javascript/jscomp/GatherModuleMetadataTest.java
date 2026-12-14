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

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.truth.Truth.assertThat;
import static com.google.javascript.jscomp.GatherModuleMetadata.INVALID_NAMESPACE_OR_MODULE_ID;

import com.google.common.collect.ImmutableList;
import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import com.google.javascript.jscomp.deps.ModuleLoader.ResolutionMode;
import com.google.javascript.jscomp.modules.ModuleMetadataMap;
import com.google.javascript.jscomp.modules.ModuleMetadataMap.ModuleMetadata;
import com.google.javascript.jscomp.modules.ModuleMetadataMap.ModuleType;
import com.google.javascript.jscomp.modules.ModuleMetadataMap.TsExportType;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class GatherModuleMetadataTest extends CompilerTestCase {

  private boolean rewriteScriptsToModules;
  private boolean sortOnly;
  private ImmutableList<ModuleIdentifier> entryPoints;

  @Override
  public void setUp() throws Exception {
    super.setUp();
    entryPoints = ImmutableList.of();
    rewriteScriptsToModules = false;
    sortOnly = false;
    setLanguageOut(LanguageMode.ECMASCRIPT5);
  }

  @Override
  protected CompilerOptions getOptions() {
    CompilerOptions options = super.getOptions();
    if (!entryPoints.isEmpty()) {
      checkState(!sortOnly, "sortOnly must be false if entry points are provided.");
      options.setDependencyOptions(DependencyOptions.pruneForEntryPoints(entryPoints));
    } else if (sortOnly) {
      options.setDependencyOptions(DependencyOptions.sortOnly());
    }
    return options;
  }

  @Override
  protected CompilerPass getProcessor(Compiler compiler) {
    return (externs, root) -> {
      if (rewriteScriptsToModules) {
        new Es6RewriteScriptsToModules(compiler).process(externs, root);
      }
      new GatherModuleMetadata(compiler, /* processCommonJsModules= */ true, ResolutionMode.BROWSER)
          .process(externs, root);
    };
  }

  private ModuleMetadataMap metadataMap() {
    return getLastCompiler().getModuleMetadataMap();
  }

  @Test
  public void testGoogProvide() {
    testSame("goog.provide('my.provide');");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.provide");
    assertThat(metadataMap().getModulesByPath()).containsKey("testcode");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.provide");
    assertThat(m.googNamespaces()).containsExactly("my.provide");
    assertThat(m.isGoogProvide()).isTrue();
  }

  @Test
  public void testGoogProvideWithGoogDeclaredInOtherFile() {
    // Closure's base.js declare the global goog. It should be ignored when scanning the provide'd
    // file. Only local variables named goog should cause the pass to back off.
    testSame(srcs("var goog;", "goog.provide('my.provide');"));
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.provide");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.provide");
    assertThat(m.googNamespaces()).containsExactly("my.provide");
    assertThat(m.isGoogProvide()).isTrue();
  }

  @Test
  public void testLocalGoogIsIgnored() {
    testSame("function bar(goog) { goog.provide('my.provide'); }");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).isEmpty();
    assertThat(metadataMap().getModulesByPath().get("testcode").usesClosure()).isFalse();
  }

  @Test
  public void testMultipleGoogProvide() {
    testSame("goog.provide('my.first.provide'); goog.provide('my.second.provide');");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet())
        .containsExactly("my.first.provide", "my.second.provide");
    assertThat(metadataMap().getModulesByPath()).containsKey("testcode");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.first.provide");
    assertThat(m.googNamespaces()).containsExactly("my.first.provide", "my.second.provide");
    assertThat(m.isGoogProvide()).isTrue();

    m = metadataMap().getModulesByGoogNamespace().get("my.second.provide");
    assertThat(m.googNamespaces()).containsExactly("my.first.provide", "my.second.provide");
    assertThat(m.isGoogProvide()).isTrue();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).containsExactly("my.first.provide", "my.second.provide");
    assertThat(m.isGoogProvide()).isTrue();
  }

  @Test
  public void testProvideNamespaceValidation() {
    test(srcs("goog.provide('');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.provide(' ');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.provide('a..b');"), error(INVALID_NAMESPACE_OR_MODULE_ID));

    test(srcs("goog.provide('ā');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    testSame(srcs("goog.provide('a');"));

    testSame(srcs("goog.provide('a.class');"));
    test(srcs("goog.provide('class.a');"), error(INVALID_NAMESPACE_OR_MODULE_ID));

    setAcceptedLanguage(LanguageMode.ECMASCRIPT3);
    testError(srcs("goog.provide('a.class');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    testError(srcs("goog.provide('class.a');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
  }

  @Test
  public void testGoogModule() {
    testSame("goog.module('my.module');");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isGoogProvide()).isFalse();
    assertThat(m.isGoogModule()).isTrue();
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.isLegacyGoogModule()).isFalse();
  }

  @Test
  public void testModuleIdValidation() {
    test(srcs("goog.module();"), error(ClosureRewriteModule.INVALID_MODULE_ID_ARG));
    test(srcs("goog.module('');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.module(' ');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.module('a..b');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.module('a. .b');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.module('a.-.b');"), error(INVALID_NAMESPACE_OR_MODULE_ID));

    test(srcs("goog.module('0');"), error(INVALID_NAMESPACE_OR_MODULE_ID));
    test(srcs("goog.module('ā');"), error(INVALID_NAMESPACE_OR_MODULE_ID));

    testSame(srcs("goog.module('a');"));
    testSame(srcs("goog.module('a0');"));
    testSame(srcs("goog.module('$');"));
  }

  @Test
  public void testGoogModuleWithDefaultExport() {
    // exports = 0; on its own is CommonJS!
    testSame("goog.module('my.module'); exports = 0;");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isGoogProvide()).isFalse();
    assertThat(m.isGoogModule()).isTrue();
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.isLegacyGoogModule()).isFalse();
  }

  @Test
  public void testLegacyGoogModule() {
    testSame("goog.module('my.module'); goog.module.declareLegacyNamespace();");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isGoogProvide()).isFalse();
    assertThat(m.isGoogModule()).isTrue();
    assertThat(m.isNonLegacyGoogModule()).isFalse();
    assertThat(m.isLegacyGoogModule()).isTrue();
  }

  @Test
  public void testLoadModule() {
    testSame(
        """
        goog.loadModule(function(exports) {
          goog.module('my.module');
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).isEmpty();
    assertThat(m.isNonProvideScript()).isTrue();
  }

  @Test
  public void testLoadModuleLegacyNamespace() {
    testSame(
        """
        goog.loadModule(function(exports) {
          goog.module('my.module');
          goog.module.declareLegacyNamespace();
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).isEmpty();
    assertThat(m.isNonProvideScript()).isTrue();
  }

  @Test
  public void testLoadModuleUseStrict() {
    testSame(
        """
        goog.loadModule(function(exports) {
          'use strict';
          goog.module('with.strict');
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("with.strict");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("with.strict");
    assertThat(m.googNamespaces()).containsExactly("with.strict");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).isEmpty();
    assertThat(m.isNonProvideScript()).isTrue();
  }

  @Test
  public void testMultipleGoogModuleCallsInLoadModule() {
    testSame(
        """
        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c0');
          goog.module('multiple.calls.c1');
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet())
        .containsExactly("multiple.calls.c0", "multiple.calls.c1");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c0");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c0", "multiple.calls.c1");
    assertThat(metadataMap().getModulesByGoogNamespace().get("multiple.calls.c1"))
        .isSameInstanceAs(m);
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).isEmpty();
    assertThat(m.isNonProvideScript()).isTrue();
  }

  @Test
  public void testMultipleGoogLoadModules() {
    testSame(
        """
        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c0');
          return exports;
        });

        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c1');
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet())
        .containsExactly("multiple.calls.c0", "multiple.calls.c1");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c0");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c0");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();

    m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c1");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c1");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).isEmpty();
    assertThat(m.isNonProvideScript()).isTrue();
  }

  @Test
  public void testBundleGoogLoadModuleAndProvides() {
    testSame(
        """
        goog.provide('some.provide');

        goog.provide('some.other.provide');

        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c0');
          return exports;
        });

        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c1');
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet())
        .containsExactly(
            "some.provide", "some.other.provide", "multiple.calls.c0", "multiple.calls.c1");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c0");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c0");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();
    assertThat(m.usesClosure()).isTrue();

    m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c1");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c1");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();
    assertThat(m.usesClosure()).isTrue();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).containsExactly("some.provide", "some.other.provide");
    assertThat(m.isGoogProvide()).isTrue();
    assertThat(m.usesClosure()).isTrue();
  }

  @Test
  public void testBundleGoogLoadModuleAndProvidesWithGoogDefined() {
    testSame(
        """
        /** @provideGoog */
        var goog = {};

        goog.provide('some.provide');

        goog.provide('some.other.provide');

        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c0');
          return exports;
        });

        goog.loadModule(function(exports) {
          goog.module('multiple.calls.c1');
          return exports;
        });
        """);

    assertThat(metadataMap().getModulesByGoogNamespace().keySet())
        .containsExactly(
            "some.provide", "some.other.provide", "multiple.calls.c0", "multiple.calls.c1");

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c0");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c0");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();
    assertThat(m.usesClosure()).isFalse();

    m = metadataMap().getModulesByGoogNamespace().get("multiple.calls.c1");
    assertThat(m.googNamespaces()).containsExactly("multiple.calls.c1");
    assertThat(m.isNonLegacyGoogModule()).isTrue();
    assertThat(m.path()).isNull();
    assertThat(m.usesClosure()).isFalse();

    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).containsExactly("some.provide", "some.other.provide");
    assertThat(m.isGoogProvide()).isTrue();
    assertThat(m.usesClosure()).isFalse();
  }

  @Test
  public void testEs6Module() {
    testSame("export var x;");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).isEmpty();
    assertThat(metadataMap().getModulesByPath()).containsKey("testcode");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.googNamespaces()).isEmpty();
    assertThat(m.isEs6Module()).isTrue();
  }

  @Test
  public void testEs6ModuleDeclareModuleId() {
    testSame("export var x; goog.declareModuleId('my.module');");
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isEs6Module()).isTrue();
    assertThat(m.isGoogModule()).isFalse();
  }

  @Test
  public void testEs6ModuleDeclareModuleIdImportedGoog() {
    testSame(
        srcs(
            SourceFile.fromCode("goog.js", ""),
            SourceFile.fromCode(
                "testcode",
                """
                import * as goog from './goog.js';
                export var x;
                goog.declareModuleId('my.module');
                """)));
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isEs6Module()).isTrue();
    assertThat(m.isGoogModule()).isFalse();
  }

  @Test
  public void testCommonJsModule() {
    testSame("exports = 0;");
    assertThat(metadataMap().getModulesByGoogNamespace()).isEmpty();
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isCommonJs()).isTrue();
  }

  @Test
  public void testCommonJsModuleWithExportsDeclaredInOtherFile() {
    testSame(
        srcs(
            SourceFile.fromCode("a.js", "var exports = {}; exports.a = 1;"),
            SourceFile.fromCode("b.js", "exports.b = 2;")));
    assertThat(metadataMap().getModulesByPath().get("a.js").isNonProvideScript()).isTrue();
    assertThat(metadataMap().getModulesByPath().get("b.js").isCommonJs()).isTrue();
  }

  @Test
  public void testMultipleFilesWithDeclaredExportsAreNotCommonJs() {
    testSame(
        srcs(
            SourceFile.fromCode("a.js", "var exports = {}; exports.a = 1;"),
            SourceFile.fromCode("b.js", "var exports = {}; exports.b = 2;")));
    assertThat(metadataMap().getModulesByPath().get("a.js").isNonProvideScript()).isTrue();
    assertThat(metadataMap().getModulesByPath().get("b.js").isNonProvideScript()).isTrue();
  }

  @Test
  public void testGoogProvideWithDeclaredExportsInMultipleFiles() {
    testSame(
        srcs(
            SourceFile.fromCode("a.js", "var exports = {}; exports.a = 1;"),
            SourceFile.fromCode("b.js", "var exports = {}; goog.provide('b');")));
    assertThat(metadataMap().getModulesByPath().get("a.js").isNonProvideScript()).isTrue();
    assertThat(metadataMap().getModulesByPath().get("b.js").isGoogProvide()).isTrue();
  }

  @Test
  public void testUmdExportsAndDeclaredExportsAcrossFiles() {
    testSame(
        srcs(
            SourceFile.fromCode("a.js", "var exports = {}; exports.a = 1;"),
            SourceFile.fromCode("b.js", "var exports = exports; exports.b = 2;")));
    assertThat(metadataMap().getModulesByPath().get("a.js").isNonProvideScript()).isTrue();
    assertThat(metadataMap().getModulesByPath().get("b.js").isCommonJs()).isTrue();

    testSame(
        srcs(
            SourceFile.fromCode("a.js", "var exports = exports; exports.a = 1;"),
            SourceFile.fromCode("b.js", "var exports = {}; exports.b = 2;")));
    assertThat(metadataMap().getModulesByPath().get("a.js").isCommonJs()).isTrue();
    assertThat(metadataMap().getModulesByPath().get("b.js").isNonProvideScript()).isTrue();
  }

  @Test
  public void testDuplicateProvides() {
    testError(
        srcs("goog.provide('duplciated');", "goog.provide('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_NAMESPACE);
  }

  @Test
  public void testDuplicateProvidesInSameFile() {
    testError(
        "goog.provide('duplciated');\ngoog.provide('duplciated');",
        ClosurePrimitiveErrors.DUPLICATE_NAMESPACE);
  }

  @Test
  public void testDuplicateProvideAndGoogModule() {
    testError(
        srcs("goog.provide('duplciated');", "goog.module('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_NAMESPACE_AND_MODULE);
    testError(
        srcs("goog.module('duplciated');", "goog.provide('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_NAMESPACE_AND_MODULE);
  }

  @Test
  public void testDuplicateProvideAndEs6Module() {
    testError(
        srcs("goog.provide('duplciated');", "export {}; goog.declareModuleId('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_NAMESPACE_AND_MODULE);
    testError(
        srcs("export {}; goog.declareModuleId('duplciated');", "goog.provide('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_NAMESPACE_AND_MODULE);
  }

  @Test
  public void testMixedProvideAndEs6Module_isEs6Module() {
    testError("goog.provide('a.b'); export const x = 1;", GatherModuleMetadata.MIXED_MODULE_TYPE);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isEs6Module()).isTrue();
    assertThat(m.googNamespaces()).containsExactly("a.b");

    testError("goog.provide('a.b'); import './dep.js';", GatherModuleMetadata.MIXED_MODULE_TYPE);
    m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isEs6Module()).isTrue();
    assertThat(m.googNamespaces()).containsExactly("a.b");
  }

  @Test
  public void testMixedGoogModuleAndEs6Module_isGoogModule() {
    testError("goog.module('m'); export const x = 1;", GatherModuleMetadata.MIXED_MODULE_TYPE);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isGoogModule()).isTrue();
    assertThat(m.googNamespaces()).containsExactly("m");
  }

  @Test
  public void testDuplicateGoogModules() {
    testError(
        srcs("goog.module('duplciated');", "goog.module('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_MODULE);
  }

  @Test
  public void testDuplicateGoogAndEs6Module() {
    testError(
        srcs("goog.module('duplciated');", "export {}; goog.declareModuleId('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_MODULE);
    testError(
        srcs("export {}; goog.declareModuleId('duplciated');", "goog.module('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_MODULE);
  }

  @Test
  public void testDuplicatEs6Modules() {
    testError(
        srcs(
            "export {}; goog.declareModuleId('duplciated');",
            "export {}; goog.declareModuleId('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_MODULE);
    testError(
        srcs(
            "export {}; goog.declareModuleId('duplciated');",
            "export {}; goog.declareModuleId('duplciated');"),
        ClosurePrimitiveErrors.DUPLICATE_MODULE);
  }

  @Test
  public void testDuplicateModuleWarningsIncludeFileName() {
    // duplicates in the same file
    test(
        srcs("goog.provide('duplicated'); goog.provide('duplicated')"),
        error(ClosurePrimitiveErrors.DUPLICATE_NAMESPACE).withMessageContaining("testcode"));
    // duplicate of provide in earlier file
    test(
        srcs("goog.provide('duplicated');", "goog.module('duplicated')"),
        error(ClosurePrimitiveErrors.DUPLICATE_NAMESPACE_AND_MODULE)
            .withMessageContaining("testcode0"));
    // duplicate of module in earlier file
    test(
        srcs("goog.module('duplicated');", "goog.module('duplicated')"),
        error(ClosurePrimitiveErrors.DUPLICATE_MODULE).withMessageContaining("testcode0"));
  }

  @Test
  public void testUsesGlobalClosure() {
    testSame("goog.isArray(foo);");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.usesClosure()).isTrue();
  }

  @Test
  public void testUsesGlobalClosureNoFunctionCall() {
    testSame("var b = goog.isArray;");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.usesClosure()).isTrue();
  }

  @Test
  public void testLocalGoogIsNotClosure() {
    testSame("function bar() { var goog; goog.isArray(foo); }");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.usesClosure()).isFalse();
  }

  @Test
  public void testGoogInSameScriptGoogIsNotClosure() {
    testSame("/** @provideGoog */ var goog = {}; goog.isArray(foo);");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.usesClosure()).isFalse();
  }

  @Test
  public void testGoogInOtherScriptGoogIsClosure() {
    testSame(srcs("/** @provideGoog */ var goog = {};", "goog.isArray(foo);"));
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode1");
    assertThat(m.usesClosure()).isTrue();
  }

  @Test
  public void testImportedGoogIsClosure() {
    testSame("import * as goog from '/goog.js'; goog.isArray(foo);");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.usesClosure()).isTrue();
  }

  @Test
  public void testRequireType() {
    testSame("goog.requireType('my.Type');");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.weaklyRequiredGoogNamespaces()).containsExactly("my.Type");
  }

  @Test
  public void testRequireDynamic() {
    testSame("async function test() {await goog.requireDynamic('my.Type');}");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.dynamicallyRequiredGoogNamespaces()).containsExactly("my.Type");
  }

  @Test
  public void testRequireDynamicWithIllegalArg() {
    testError(
        "async function test() {await goog.requireDynamic('my.Type','extra.Type');}",
        GatherModuleMetadata.INVALID_REQUIRE_DYNAMIC);
    testError(
        "async function test() {await goog.requireDynamic(42);}",
        GatherModuleMetadata.INVALID_REQUIRE_DYNAMIC);
  }

  @Test
  public void testMaybeRequire() {
    testSame("goog.maybeRequireFrameworkInternalOnlyDoNotCallOrElse('my.Type')");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.maybeRequiredGoogNamespaces()).containsExactly("my.Type");
  }

  @Test
  public void testMaybeRequireWithIllegalArg() {
    testError(
        "goog.maybeRequireFrameworkInternalOnlyDoNotCallOrElse('my.Type','extra.Type');",
        GatherModuleMetadata.INVALID_MAYBE_REQUIRE);
    testError(
        "goog.maybeRequireFrameworkInternalOnlyDoNotCallOrElse(42);",
        GatherModuleMetadata.INVALID_MAYBE_REQUIRE);
  }

  @Test
  public void testRequiredClosureNamespaces() {
    testSame("goog.require('my.Type');");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.stronglyRequiredGoogNamespaces()).containsExactly("my.Type");
  }

  @Test
  public void testImport() {
    testSame("import '@spec!';");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.es6ImportSpecifiers()).containsExactly("@spec!");
  }

  @Test
  public void testExport() {
    testSame("export { name } from '@spec!';");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.es6ImportSpecifiers()).containsExactly("@spec!");
  }

  @Test
  public void testImportOrder() {
    testSame("import 'first'; export { name } from 'second'; import 'third';");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.es6ImportSpecifiers()).containsExactly("first", "second", "third");
  }

  @Test
  public void testSetTestOnly() {
    testSame("goog.setTestOnly();");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isTestOnly()).isTrue();
  }

  @Test
  public void testSetTestOnlyWithStringArg() {
    testSame("goog.setTestOnly('string');");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isTestOnly()).isTrue();
  }

  @Test
  public void testSetTestOnlyWithExtraArg() {
    testError("goog.setTestOnly('string', 'string');", GatherModuleMetadata.INVALID_SET_TEST_ONLY);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isTestOnly()).isFalse();
  }

  @Test
  public void testSetTestOnlyWithInvalidArg() {
    testError("goog.setTestOnly(0);", GatherModuleMetadata.INVALID_SET_TEST_ONLY);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.isTestOnly()).isFalse();
  }

  @Test
  public void testGatherFromExterns() {
    // js_lib will put data in externs for .i.js files.
    test(externs("export var x; goog.declareModuleId('my.module');"), srcs(""));
    assertThat(metadataMap().getModulesByGoogNamespace().keySet()).containsExactly("my.module");
    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("my.module");
    assertThat(m.googNamespaces()).containsExactly("my.module");
    assertThat(m.isEs6Module()).isTrue();
    assertThat(m.isGoogModule()).isFalse();
  }

  @Test
  public void testImportedScript() {
    test(
        srcs(
            SourceFile.fromCode("imported.js", "console.log('lol');"),
            SourceFile.fromCode("notimported.js", "console.log('lol');"),
            SourceFile.fromCode("module.js", "import './imported.js';")));

    assertThat(metadataMap().getModulesByPath().get("imported.js").moduleType())
        .isEqualTo(ModuleType.SCRIPT);
    assertThat(metadataMap().getModulesByPath().get("notimported.js").moduleType())
        .isEqualTo(ModuleType.SCRIPT);
  }

  @Test
  public void testImportedScriptWithScriptsToModules() {
    // Default dependency options should still mark imported files as ES modules.
    rewriteScriptsToModules = true;

    test(
        srcs(
            SourceFile.fromCode("imported.js", "console.log('lol');"),
            SourceFile.fromCode("notimported.js", "console.log('lol');"),
            SourceFile.fromCode("module.js", "import './imported.js';")));

    assertThat(metadataMap().getModulesByPath().get("imported.js").moduleType())
        .isEqualTo(ModuleType.ES6_MODULE);
    assertThat(metadataMap().getModulesByPath().get("notimported.js").moduleType())
        .isEqualTo(ModuleType.SCRIPT);
  }

  @Test
  public void testImportedScriptWithEntryPoint() {
    rewriteScriptsToModules = true;
    entryPoints = ImmutableList.of(ModuleIdentifier.forFile("module.js"));

    test(
        srcs(
            SourceFile.fromCode("imported.js", "console.log('lol');"),
            SourceFile.fromCode("notimported.js", "console.log('lol');"),
            SourceFile.fromCode("module.js", "import './imported.js';")));

    assertThat(metadataMap().getModulesByPath().get("imported.js").moduleType())
        .isEqualTo(ModuleType.ES6_MODULE);
    // Pruned
    assertThat(metadataMap().getModulesByPath()).doesNotContainKey("notimported.js");
  }

  @Test
  public void testImportedScriptWithSortOnly() {
    rewriteScriptsToModules = true;
    sortOnly = true;

    test(
        srcs(
            SourceFile.fromCode("imported.js", "console.log('lol');"),
            SourceFile.fromCode("notimported.js", "console.log('lol');"),
            SourceFile.fromCode("module.js", "import './imported.js';")));

    assertThat(metadataMap().getModulesByPath().get("imported.js").moduleType())
        .isEqualTo(ModuleType.ES6_MODULE);
    assertThat(metadataMap().getModulesByPath().get("notimported.js").moduleType())
        .isEqualTo(ModuleType.SCRIPT);
  }

  @Test
  public void testDynamicImport() {
    test(
        srcs(
            SourceFile.fromCode("imported.js", "export default function() {};"),
            SourceFile.fromCode("script.js", "import('./imported.js')")));

    ModuleMetadata m = metadataMap().getModulesByPath().get("script.js");
    assertThat(m.isNonProvideScript()).isTrue();
    assertThat(m.es6ImportSpecifiers()).containsExactly("./imported.js");
  }

  @Test
  public void testReadToggle() {
    test(
        srcs(
            SourceFile.fromCode(
                "foo$2etoggles.js",
                """
                goog.module('foo$2etoggles');
                exports.TOGGLE_foo = goog.readToggleInternalDoNotCallDirectly('foo');
                exports.TOGGLE_bar = goog.readToggleInternalDoNotCallDirectly('bar');
                exports.TOGGLE_b_a_z = goog.readToggleInternalDoNotCallDirectly('b_a_z');
                """)));
    ModuleMetadata m = metadataMap().getModulesByPath().get("foo$2etoggles.js");
    assertThat(m.readToggles()).isEmpty();
  }

  @Test
  public void testToggleModuleImportDestructured() {
    testSame("const {TOGGLE_foo, TOGGLE_b_a_z} = goog.require('foo$2etoggles');");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.readToggles()).containsExactly("foo", "b_a_z");
  }

  @Test
  public void testToggleModuleImportDestructuredAliased() {
    testSame("const {TOGGLE_bar: baz} = goog.require('foo$2etoggles');");
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.readToggles()).containsExactly("bar");
  }

  @Test
  public void testToggleModuleImportAsModule() {
    testSame(
        """
        const toggles = goog.require('foo$2etoggles');
        function foo() {
          console.log(toggles.TOGGLE_foo);
          console.log(toggles.TOGGLE_b_a_z);
        }
        """);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.readToggles()).containsExactly("foo", "b_a_z");
  }

  @Test
  public void testToggleModuleGoogModuleGet() {
    testSame(
        """
        goog.provide('foo.soy.gencode');
        goog.require('foo$2etoggles');
        function foo() {
          console.log(goog.module.get('foo$2etoggles').TOGGLE_foo);
          console.log(goog.module.get('bar').TOGGLE_bar);
        }
        """);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.readToggles()).containsExactly("foo");
  }

  @Test
  public void testToggleModulegoogModuleGetInvalidUsage() {
    test(
        srcs(
            """
            goog.provide('foo.soy.gencode');
            goog.require('foo$2etoggles');
            const toggles = goog.module.get('foo$2etoggles');
            """),
        error(GatherModuleMetadata.INVALID_TOGGLE_USAGE));
  }

  @Test
  public void testToggleModuleImportAsSideEffect() {
    test(
        srcs("goog.require('foo$2etoggles');"), //
        error(GatherModuleMetadata.INVALID_TOGGLE_USAGE));
  }

  @Test
  public void testToggleModuleImportDestructuredWithInvalidName() {
    test(
        srcs("const {foo} = goog.require('foo$2etoggles');"),
        error(GatherModuleMetadata.INVALID_TOGGLE_USAGE));
  }

  @Test
  public void testToggleModuleImportAsModuleWithInvalidPropertyName() {
    test(
        srcs(
            """
            const foo = goog.require('foo$2etoggles');
            console.log(foo.bar);
            """),
        error(GatherModuleMetadata.INVALID_TOGGLE_USAGE));
  }

  @Test
  public void testToggleModuleInvalidModuleUsage() {
    test(
        srcs(
            """
            const foo = goog.require('foo$2etoggles');
            console.log(foo);
            """),
        error(GatherModuleMetadata.INVALID_TOGGLE_USAGE));
  }

  @Test
  public void testToggleModuleIgnoreShadowedUsage() {
    testSame(
        """
        const toggles = goog.require('foo$2etoggles');
        function foo() {
          const toggles = {};
          console.log(toggles.foo)
          console.log(toggles.TOGGLE_bar)
        }
        """);
    ModuleMetadata m = metadataMap().getModulesByPath().get("testcode");
    assertThat(m.readToggles()).isEmpty();
  }

  @Test
  public void testClassifyTsExportTypes_enabled() {
    testSame(
        srcs(
            "goog.module('named.module'); exports = {a: 1};",
            "goog.module('def.module'); exports = class {};",
            "goog.module('nodts.module'); /** @nodts */ class C {} exports = C;",
            "goog.provide('named.provide'); named.provide.a = 1;",
            "goog.provide('def.provide'); def.provide = class {};",
            "goog.provide('nodts.provide'); /** @nodts */ nodts.provide = class {};",
            """
            goog.loadModule(function(exports) {
              goog.module('loaded.module');
              exports = {a: 1};
              return exports;
            });
            goog.loadModule(function(exports) {
              goog.module('loaded.legacy');
              goog.module.declareLegacyNamespace();
              exports = class {};
              return exports;
            });
            """));

    assertThat(metadataMap().getModulesByGoogNamespace().get("named.module").tsExportTypes())
        .containsExactly("named.module", TsExportType.NAMED);
    assertThat(metadataMap().getModulesByGoogNamespace().get("def.module").tsExportTypes())
        .containsExactly("def.module", TsExportType.DEFAULT);
    assertThat(metadataMap().getModulesByGoogNamespace().get("nodts.module").tsExportTypes())
        .containsExactly("nodts.module", TsExportType.NO_DTS);
    assertThat(metadataMap().getModulesByGoogNamespace().get("named.provide").tsExportTypes())
        .containsExactly("named.provide", TsExportType.NAMED);
    assertThat(metadataMap().getModulesByGoogNamespace().get("def.provide").tsExportTypes())
        .containsExactly("def.provide", TsExportType.DEFAULT);
    assertThat(metadataMap().getModulesByGoogNamespace().get("nodts.provide").tsExportTypes())
        .containsExactly("nodts.provide", TsExportType.NO_DTS);
    // goog.modules inside goog.loadModule calls aren't classified, and are always @nodts.
    assertThat(metadataMap().getModulesByGoogNamespace().get("loaded.module").tsExportTypes())
        .containsExactly("loaded.module", TsExportType.NO_DTS);
    assertThat(metadataMap().getModulesByGoogNamespace().get("loaded.legacy").tsExportTypes())
        .containsExactly("loaded.legacy", TsExportType.NO_DTS);

    assertThat(metadataMap().getTsExportType("named.module")).isEqualTo(TsExportType.NAMED);
    assertThat(metadataMap().getTsExportType("def.module")).isEqualTo(TsExportType.DEFAULT);
    assertThat(metadataMap().getTsExportType("nodts.module")).isEqualTo(TsExportType.NO_DTS);
    assertThat(metadataMap().getTsExportType("named.provide")).isEqualTo(TsExportType.NAMED);
    assertThat(metadataMap().getTsExportType("def.provide")).isEqualTo(TsExportType.DEFAULT);
    assertThat(metadataMap().getTsExportType("nodts.provide")).isEqualTo(TsExportType.NO_DTS);
    assertThat(metadataMap().getTsExportType("loaded.module")).isEqualTo(TsExportType.NO_DTS);
    assertThat(metadataMap().getTsExportType("loaded.legacy")).isEqualTo(TsExportType.NO_DTS);
    assertThat(metadataMap().getTsExportType("unknown")).isEqualTo(TsExportType.DEFAULT);
  }

  @Test
  public void testClassifyTsExportTypes_esModuleDoesNotCrashAndReturnsNothing() {
    testSame(
        srcs(
            SourceFile.fromCode(
                "with_id.js", "goog.declareModuleId('my.es6'); export const a = 1;"),
            SourceFile.fromCode("without_id.js", "export const b = 2;")));

    assertThat(metadataMap().getModulesByGoogNamespace().get("my.es6").tsExportTypes()).isEmpty();
    assertThat(metadataMap().getModulesByPath().get("without_id.js").tsExportTypes()).isEmpty();
    assertThat(metadataMap().getTsExportType("my.es6")).isEqualTo(TsExportType.DEFAULT);
  }

  @Test
  public void testClassifyTsExportTypes_mixedProvideAndEsModuleReportsErrorWithoutCrash() {
    testError(
        srcs("goog.provide('a.b'); export const x = 1;"), GatherModuleMetadata.MIXED_MODULE_TYPE);
    assertThat(metadataMap().getModulesByGoogNamespace().get("a.b").isEs6Module()).isTrue();
    assertThat(metadataMap().getModulesByGoogNamespace().get("a.b").tsExportTypes()).isEmpty();

    testError(
        srcs("goog.provide('c.d'); import './other.js';"), GatherModuleMetadata.MIXED_MODULE_TYPE);
    assertThat(metadataMap().getModulesByGoogNamespace().get("c.d").isEs6Module()).isTrue();
    assertThat(metadataMap().getModulesByGoogNamespace().get("c.d").tsExportTypes()).isEmpty();
  }

  @Test
  public void testClassifyTsExportTypes_esModuleImportingProvideScriptPreservesProvide() {
    rewriteScriptsToModules = true;

    testSame(
        srcs(
            SourceFile.fromCode("p.js", "goog.provide('a.b'); a.b.x = 1;"),
            SourceFile.fromCode("m.js", "import './p.js';")));

    ModuleMetadata m = metadataMap().getModulesByGoogNamespace().get("a.b");
    assertThat(m.isGoogProvide()).isTrue();
    assertThat(m.tsExportTypes()).containsExactly("a.b", TsExportType.NAMED);
  }

  @Test
  public void
      testClassifyTsExportTypes_malformedProvideOrModuleWithLegacyNamedTsExportReportsErrorWithoutCrash() {
    testError(
        srcs("goog.provide('a.b'); /** @legacyNamedTsExport */ goog.provide();"),
        ClosureRewriteModule.INVALID_PROVIDE_NAMESPACE);
    assertThat(metadataMap().getTsExportType("a.b")).isEqualTo(TsExportType.DEFAULT);

    testError(
        srcs("goog.provide('a.b'); /** @legacyNamedTsExport */ goog.provide(123);"),
        ClosureRewriteModule.INVALID_PROVIDE_NAMESPACE);
    assertThat(metadataMap().getTsExportType("a.b")).isEqualTo(TsExportType.DEFAULT);

    testError(
        srcs("goog.provide('a.b'); /** @legacyNamedTsExport */ goog.provide(`c.d`);"),
        ClosureRewriteModule.INVALID_PROVIDE_NAMESPACE);
    assertThat(metadataMap().getTsExportType("a.b")).isEqualTo(TsExportType.DEFAULT);

    testError(
        srcs("goog.module('m'); /** @legacyNamedTsExport */ goog.module();"),
        ClosureRewriteModule.INVALID_MODULE_ID_ARG);
    assertThat(metadataMap().getTsExportType("m")).isEqualTo(TsExportType.DEFAULT);
  }
}
