/*
 * Copyright 2019 The Closure Compiler Authors.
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

package com.google.javascript.jscomp.deps;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.fail;

import com.google.javascript.jscomp.deps.JsFileFullParser.FileInfo;
import com.google.javascript.jscomp.deps.JsFileFullParser.Reporter;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * Unit tests for {@link JsFileFullParser}.
 *
 * <p>TODO(tjgq): Add more tests.
 */
@RunWith(JUnit4.class)
public final class JsFileFullParserTest {

  @Test
  public void testModuleType_script() {
    FileInfo info = parse("alert(42);");
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.UNKNOWN);
  }

  @Test
  public void testModuleType_cjs() {
    FileInfo info = parse("const fs = require('fs');");
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.UNKNOWN);
  }

  @Test
  public void testModuleType_googProvide() {
    FileInfo info = parse("goog.provide('foo');");
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.GOOG_PROVIDE);
  }

  @Test
  public void testModuleType_googModule() {
    FileInfo info = parse("goog.module('foo');");
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.GOOG_MODULE);
  }

  @Test
  public void testTsExportTypes_googModule() {
    assertThat(parse("goog.module('a'); exports = {x: 1};").namedExportNamespaces)
        .containsExactly("a");
    assertThat(parse("goog.module('a'); exports = class {};").namedExportNamespaces).isEmpty();
    assertThat(parse("goog.module('a'); /** @nodts */ class C {} exports = C;").noDtsNamespaces)
        .containsExactly("a");
  }

  @Test
  public void testTsExportTypes_googProvide() {
    FileInfo info =
        parse(
            """
            goog.provide('a');
            goog.provide('b');
            goog.provide('c');
            b.x = 1;
            /** @nodts */ c = class {};
            """);
    assertThat(info.namedExportNamespaces).containsExactly("b");
    assertThat(info.noDtsNamespaces).containsExactly("c");
  }

  @Test
  public void testTsExportTypes_loadModuleNotClassified() {
    FileInfo info =
        parse(
            "goog.loadModule(function(exports) { goog.module('a'); exports = {x: 1}; return"
                + " exports; });");
    assertThat(info.namedExportNamespaces).isEmpty();
    // TODO(b/577110224): should contain "a".
    assertThat(info.noDtsNamespaces).isEmpty();
  }

  @Test
  public void testTsExportTypes_bundleWithoutExternalClosure() {
    FileInfo info =
        parse(
            """
            var goog = {};
            goog.provide('a');
            goog.provide('b');
            a.x = 1;
            /** @nodts */ b = class {};
            """);
    assertThat(info.namedExportNamespaces).isEmpty();
    assertThat(info.noDtsNamespaces).isEmpty();
  }

  @Test
  public void testModuleType_legacyGoogModule() {
    FileInfo info =
        parse(
            """
            goog.module('foo');
            goog.module.declareLegacyNamespace();
            """);
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.GOOG_MODULE);
  }

  @Test
  public void testModuleType_esModule_export() {
    FileInfo info = parse("export function f() {};");
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.ES_MODULE);
  }

  @Test
  public void testModuleType_esModule_import() {
    FileInfo info = parse("import * as x from './bar';");
    assertThat(info.moduleType).isEqualTo(FileInfo.ModuleType.ES_MODULE);
  }

  @Test
  public void testProvidesRequires() {
    FileInfo info =
        parse(
            """
            goog.provide('providedSymbol');
            goog.require('stronglyRequiredSymbol');
            goog.requireType('weaklyRequiredSymbol');
            async function test() {await goog.requireDynamic('dynamicallyRequiredSymbol');}
            """);

    assertThat(info.provides).containsExactly("providedSymbol");
    assertThat(info.requires).containsExactly("stronglyRequiredSymbol");
    assertThat(info.typeRequires).containsExactly("weaklyRequiredSymbol");
    assertThat(info.dynamicRequires).containsExactly("dynamicallyRequiredSymbol");
  }

  @Test
  public void testProvidesRequires_syntaxError() {
    String src =
        """
        goog.provide('providedSymbol');
        goog.require('stronglyRequiredSymbol');
        goog.requireType('weaklyRequiredSymbol');

        syntax error;
        """;

    class ErrorCollector implements Reporter {
      private String lastErrorMessage;

      @Override
      public void report(
          boolean fatal, String message, String sourceName, int line, int lineOffset) {
        this.lastErrorMessage = message;
      }
    }

    ErrorCollector errorCollector = new ErrorCollector();
    FileInfo info = JsFileFullParser.parse(src, "file.js", errorCollector);

    assertThat(info.provides).isEmpty();
    assertThat(info.requires).isEmpty();
    assertThat(info.typeRequires).isEmpty();
    assertThat(errorCollector.lastErrorMessage).isEqualTo("Semi-colon expected");
  }

  @Test
  public void testGoogLoadModule() {
    FileInfo info =
        parse(
            """
            goog.loadModule((exports) => {
              goog.module('inner');
              const i = goog.require('inner_require');
              exports = {inner: 1};
              return exports;
            });
            goog.loadModule((exports) => {
              goog.module('inner2');
              // intentional self-edge
              const i = goog.require('inner');
              exports = {inner2: 1};
              return exports;
            });
            """);

    assertThat(info.provides).containsExactly("inner", "inner2");
    assertThat(info.requires).containsExactly("inner", "inner_require");
  }

  @Test
  public void testGoogLoadModule_inModule() {
    FileInfo info =
        parse(
            """
            goog.module('outer');
            const i = goog.require('outer_require');
            goog.loadModule((exports) => {
              goog.module('inner');
              const i = goog.require('inner_require');
              // intentional self-edge
              const i2 = goog.require('outer');
              exports = {inner: 1};
              return exports;
            });
            goog.loadModule((exports) => {
              goog.module('inner2');
              // intentional self-edge
              const i = goog.require('inner');
              exports = {inner2: 1};
              return exports;
            });
            exports = {outer: 1};
            """);

    assertThat(info.provides).containsExactly("outer", "inner", "inner2");
    assertThat(info.requires).containsExactly("inner", "inner_require", "outer", "outer_require");
  }

  @Test
  public void testGoogLoadModule_doubleNested() {
    // NB: we cannot use assertThrows: the bazel CI setup doe not have JUnit 5.
    try {
      var ignored =
          parse(
              """
              goog.module('outer');
              const i = goog.require('outer_require');
              goog.loadModule((exports) => {
                goog.module('inner');
                goog.loadModule((exports) => {
                  goog.module('inner.inner');
                  exports = {inner2: 1};
                  return exports;
                });
                const i = goog.require('inner_require');
                // intentional self-edge
                const i2 = goog.require('outer');
                exports = {inner: 1};
                return exports;
              });
              exports = {outer: 1};
              """);
      throw new RuntimeException("expected an AssertionError");
    } catch (AssertionError e) {
      assertThat(e).hasMessageThat().contains("goog.loadModule cannot be nested");
    }
  }

  @Test
  public void testReadToggle() {
    FileInfo info = parse("const {TOGGLE_foo_bar} = goog.require('foo$2etoggles');");
    assertThat(info.readToggles).containsExactly("foo_bar");
  }

  private static FileInfo parse(String content) {
    return JsFileFullParser.parse(
        content,
        "file.js",
        (boolean fatal, String message, String sourceName, int line, int lineOffset) ->
            fail(String.format("%s:%d:%d: %s", sourceName, line, lineOffset, message)));
  }
}
