/*
 * Copyright 2011 The Closure Compiler Authors.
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

package com.google.debugging.sourcemap;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.debugging.sourcemap.SourceMapGeneratorV3.ExtensionMergeAction;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.javascript.jscomp.SourceMap;
import com.google.javascript.jscomp.SourceMap.Format;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/**
 * @author johnlenz@google.com (John Lenz)
 */
@RunWith(JUnit4.class)
public final class SourceMapGeneratorV3Test extends SourceMapTestCase {

  @Override
  protected SourceMapConsumer getSourceMapConsumer() {
    return new SourceMapConsumerV3();
  }

  @Override
  protected Format getSourceMapFormat() {
    return Format.V3;
  }

  private static String getEncodedFileName() {
    if (File.separatorChar == '\\') {
      return "c:/myfile.js";
    } else {
      return "c:\\myfile.js";
    }
  }

  @Test
  public void testBasicMapping1() throws Exception {
    compileAndCheck("function __BASIC__() { }");
  }

  @Test
  public void testBasicMappingGoldenOutput() throws Exception {
    // Empty source map test
    checkSourceMap(
        "function __BASIC__() { }",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A,aAAAA,QAASA,UAAS,EAAG;")
            .setSources("testcode")
            .setNames("__BASIC__")
            .build());
  }

  @Test
  public void testBasicMapping2() throws Exception {
    compileAndCheck("function __BASIC__(__PARAM1__) {}");
  }

  @Test
  public void testLiteralMappings() throws Exception {
    compileAndCheck("function __BASIC__(__PARAM1__, __PARAM2__) { var __VAR__ = '__STR__'; }");
  }

  @Test
  public void testLiteralMappingsGoldenOutput() throws Exception {
    // Empty source map test
    checkSourceMap(
        "function __BASIC__(__PARAM1__, __PARAM2__) { var __VAR__ = '__STR__'; }",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A,aAAAA,QAASA,UAAS,CAACC,UAAD,CAAaC,UAAb,CAAyB,CAAE,IAAIC,QAAU,SAAhB;")
            .setSources("testcode")
            .setNames("__BASIC__", "__PARAM1__", "__PARAM2__", "__VAR__")
            .build());
  }

  @Test
  public void testMultilineMapping() throws Exception {
    compileAndCheck(
        """
        function __BASIC__(__PARAM1__, __PARAM2__) {
        var __VAR__ = '__STR__';
        var __ANO__ = "__STR2__";
        }
        """);
  }

  @Test
  public void testMultilineMapping2() throws Exception {
    compileAndCheck(
        """
        function __BASIC__(__PARAM1__, __PARAM2__) {
        var __VAR__ = 1;
        var __ANO__ = 2;
        }
        """);
  }

  @Test
  public void testMultiFunctionMapping() throws Exception {
    compileAndCheck(
        """
        function __BASIC__(__PARAM1__, __PARAM2__) {
        var __VAR__ = '__STR__';
        var __ANO__ = "__STR2__";
        }
        function __BASIC2__(__PARAM3__, __PARAM4__) {
        var __VAR2__ = '__STR2__';
        var __ANO2__ = "__STR3__";
        }
        """);
  }

  @Test
  public void testGoldenOutput0() throws Exception {
    // Empty source map test
    checkSourceMap(
        "",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A;")
            .setSources()
            .setNames()
            .build());
  }

  @Test
  public void testGoldenOutput0a() throws Exception {
    checkSourceMap(
        "a;",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A,aAAAA;")
            .setSources("testcode")
            .setNames("a")
            .build());

    sourceMapIncludeSourcesContent = true;

    checkSourceMap(
        "a;",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A,aAAAA;")
            .setSources("testcode")
            .setSourcesContent("a;")
            .setNames("a")
            .build());
  }

  @Test
  public void testGoldenOutput1() throws Exception {
    detailLevel = SourceMap.DetailLevel.ALL;

    checkSourceMap(
        "function f(foo, bar) { foo = foo + bar + 2; return foo; }",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings(
                """
                A,aAAAA,QAASA,EAAC,CAACC,GAAD,CAAMC,GAAN,\
                CAAW,CAAED,GAAA,CAAMA,GAAN,CAAYC,GAAZ,CAAkB,CAAG,\
                OAAOD,IAA9B;\
                """)
            .setSources("testcode")
            .setNames("f", "foo", "bar")
            .build());

    detailLevel = SourceMap.DetailLevel.SYMBOLS;

    checkSourceMap(
        "function f(foo, bar) { foo = foo + bar + 2; return foo; }",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings(
                """
                A,aAAAA,QAASA,EAATA,CAAWC,GAAXD,CAAgBE,\
                GAAhBF,EAAuBC,GAAvBD,CAA6BC,GAA7BD,CAAmCE,GAAnCF,\
                SAAmDC,IAAnDD;\
                """)
            .setSources("testcode")
            .setNames("f", "foo", "bar")
            .build());

    sourceMapIncludeSourcesContent = true;

    checkSourceMap(
        "function f(foo, bar) { foo = foo + bar + 2; return foo; }",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings(
                """
                A,aAAAA,QAASA,EAATA,CAAWC,GAAXD,CAAgBE,\
                GAAhBF,EAAuBC,GAAvBD,CAA6BC,GAA7BD,CAAmCE,GAAnCF,\
                SAAmDC,IAAnDD;\
                """)
            .setSources("testcode")
            .setSourcesContent("function f(foo, bar) { foo = foo + bar + 2; return foo; }")
            .setNames("f", "foo", "bar")
            .build());
  }

  @Test
  public void testGoldenOutput2() throws Exception {
    checkSourceMap(
        "function f(foo, bar) {\r\n\n\n\nfoo = foo + bar + foo;" + "\nreturn foo;\n}",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings(
                """
                A,aAAAA,QAASA,EAAC,CAACC,GAAD,CAAMC,GAAN,\
                CAAW,CAIrBD,GAAA,CAAMA,GAAN,CAAYC,GAAZ,CAAkBD,\
                GAClB,OAAOA,IALc;\
                """)
            .setSources("testcode")
            .setNames("f", "foo", "bar")
            .build());
  }

  @Test
  public void testGoldenOutput3() throws Exception {
    checkSourceMap(
        "c:\\myfile.js",
        "foo;",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A,aAAAA;")
            .setSources(getEncodedFileName())
            .setNames("foo")
            .build());
  }

  @Test
  public void testGoldenOutput4() throws Exception {
    checkSourceMap(
        "c:\\myfile.js",
        "foo;   boo;   goo;",
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(1)
            .setMappings("A,aAAAA,GAAOC,IAAOC;")
            .setSources(getEncodedFileName())
            .setNames("foo", "boo", "goo")
            .build());
  }

  @Test
  public void testGoldenOutput5() throws Exception {
    detailLevel = SourceMap.DetailLevel.ALL;

    checkSourceMap(
        "c:\\myfile.js",
        """
        /** @preserve
         * this is a test.
         */
        console.log(a + 'this is a really long line that will force the\
         mapping to span multiple lines 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
        ' + c + d + e);\
        """,
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(6)
            .setMappings(
                "A;;;;aAGAA,OAAQC,IAAR,CAAYC,CAAZ,CAAgB,mxCAAhB;AAAsyCC,CAAtyC,CAA0yCC,CAA1yC,CAA8yCC,CAA9yC;")
            .setSources(getEncodedFileName())
            .setNames("console", "log", "a", "c", "d", "e")
            .build());

    detailLevel = SourceMap.DetailLevel.SYMBOLS;

    checkSourceMap(
        "c:\\myfile.js",
        """
        /** @preserve
         * this is a test.
         */
        console.log(a + 'this is a really long line that will force the\
         mapping to span multiple lines 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
         123456789 123456789 123456789 123456789 123456789\
        ' + c + d + e);\
        """,
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(6)
            .setMappings(
                "A;;;;aAGAA,OAAQC,IAAR,CAAYC,CAAZ;AAAsyCC,CAAtyC,CAA0yCC,CAA1yC,CAA8yCC,CAA9yC;")
            .setSources(getEncodedFileName())
            .setNames("console", "log", "a", "c", "d", "e")
            .build());
  }

  @Test
  public void testGoldenOutput_semanticLineBreaks() throws Exception {
    // Mapping code segments that contained newlines caused b/121282798. It appears to be related to
    // template literals because they can contain newlines which are meaningful within a single
    // expression, and are thus preserved.
    checkSourceMap(
        "c:\\myfile.js",
        """
        var myMultilineTemplate = `Item ${a}
        Item ${b}
        Item ${c}`;
        """,
        TestJsonBuilder.create()
            .setVersion(3)
            .setFile("testcode")
            .setLineCount(3)
            .setMappings("A,aAAA,IAAIA,oBAAuB,QAAOC,CAAP;OACpBC,CADoB;OAEpBC,CAFoB;")
            .setSources(getEncodedFileName())
            .setNames("myMultilineTemplate", "a", "b", "c")
            .build());
  }

  @Test
  public void testBasicDeterminism() throws Exception {
    RunResult result1 = compile("file1", "foo;", "file2", "bar;");
    RunResult result2 = compile("file2", "foo;", "file1", "bar;");

    String map1 = getSourceMap(result1);
    String map2 = getSourceMap(result2);

    // Assert that the files section of the maps are the same. The actual
    // entries will differ, so we cannot do a simple full comparison.

    // Line 5 has the file information.
    String files1 = map1.split("\n")[4];
    String files2 = map2.split("\n")[4];

    assertThat(files2).isEqualTo(files1);
  }

  @Test
  public void testWriteMetaMap() throws IOException {
    StringWriter out = new StringWriter();
    String name = "./app.js";
    ImmutableList<SourceMapSection> appSections =
        ImmutableList.of(
            SourceMapSection.forURL("src1", 0, 0),
            SourceMapSection.forURL("src2", 100, 10),
            SourceMapSection.forURL("src3", 150, 5));

    SourceMapGeneratorV3 generator = new SourceMapGeneratorV3();
    generator.appendIndexMapTo(out, name, appSections);

    assertThat(out.toString())
        .isEqualTo(
            """
            {
            "version":3,
            "file":"./app.js",
            "sections":[
            {
            "offset":{
            "line":0,
            "column":0
            },
            "url":"src1"
            },
            {
            "offset":{
            "line":100,
            "column":10
            },
            "url":"src2"
            },
            {
            "offset":{
            "line":150,
            "column":5
            },
            "url":"src3"
            }
            ]
            }
            """);
  }

  private static String getEmptyMapFor(String name) throws IOException {
    StringWriter out = new StringWriter();
    SourceMapGeneratorV3 generator = new SourceMapGeneratorV3();
    generator.appendTo(out, name);
    return out.toString();
  }

  @Test
  public void testWriteMetaMap2() throws IOException {
    StringWriter out = new StringWriter();
    String name = "./app.js";
    ImmutableList<SourceMapSection> appSections =
        ImmutableList.of(
            // Map and URLs can be mixed.
            SourceMapSection.forMap(getEmptyMapFor("./part.js"), 0, 0),
            SourceMapSection.forURL("src2", 100, 10));

    SourceMapGeneratorV3 generator = new SourceMapGeneratorV3();
    generator.appendIndexMapTo(out, name, appSections);

    assertThat(out.toString())
        .isEqualTo(
            """
            {
            "version":3,
            "file":"./app.js",
            "sections":[
            {
            "offset":{
            "line":0,
            "column":0
            },
            "map":{
            "version":3,
            "file":"./part.js",
            "lineCount":1,
            "mappings":";",
            "sources":[],
            "names":[]
            }

            },
            {
            "offset":{
            "line":100,
            "column":10
            },
            "url":"src2"
            }
            ]
            }
            """);
  }

  @Test
  public void testParseSourceMetaMap() throws Exception {
    final String INPUT1 = "file1";
    final String INPUT2 = "file2";
    LinkedHashMap<String, String> inputs = new LinkedHashMap<>();
    inputs.put(INPUT1, "var __FOO__ = 1;");
    inputs.put(INPUT2, "var __BAR__ = 2;");
    RunResult result1 = compile(inputs.get(INPUT1), INPUT1);
    RunResult result2 = compile(inputs.get(INPUT2), INPUT2);

    final String MAP1 = "map1";
    final String MAP2 = "map2";
    final LinkedHashMap<String, String> maps = new LinkedHashMap<>();
    maps.put(MAP1, result1.sourceMapFileContent);
    maps.put(MAP2, result2.sourceMapFileContent);

    List<SourceMapSection> sections = new ArrayList<>();

    StringBuilder output = new StringBuilder();
    FilePosition offset = appendAndCount(output, result1.generatedSource);
    sections.add(SourceMapSection.forURL(MAP1, 0, 0));
    output.append(result2.generatedSource);
    sections.add(SourceMapSection.forURL(MAP2, offset.getLine(), offset.getColumn()));

    SourceMapGeneratorV3 generator = new SourceMapGeneratorV3();
    StringBuilder mapContents = new StringBuilder();
    generator.appendIndexMapTo(mapContents, "out.js", sections);

    check(
        inputs,
        output.toString(),
        mapContents.toString(),
        new SourceMapSupplier() {
          @Override
          public String getSourceMap(String url) {
            return maps.get(url);
          }
        });
  }

  @Test
  public void testSourceMapMerging() throws Exception {
    final String INPUT1 = "file1";
    final String INPUT2 = "file2";
    LinkedHashMap<String, String> inputs = new LinkedHashMap<>();
    inputs.put(INPUT1, "var __FOO__ = 1;");
    inputs.put(INPUT2, "var __BAR__ = 2;");
    RunResult result1 = compile(inputs.get(INPUT1), INPUT1);
    RunResult result2 = compile(inputs.get(INPUT2), INPUT2);

    StringBuilder output = new StringBuilder();
    FilePosition offset = appendAndCount(output, result1.generatedSource);
    output.append(result2.generatedSource);

    SourceMapGeneratorV3 generator = new SourceMapGeneratorV3();

    generator.mergeMapSection(0, 0, result1.sourceMapFileContent);
    generator.mergeMapSection(offset.getLine(), offset.getColumn(), result2.sourceMapFileContent);

    StringBuilder mapContents = new StringBuilder();
    generator.appendTo(mapContents, "out.js");

    check(inputs, output.toString(), mapContents.toString());
  }

  @Test
  public void testSourceMerging1() throws SourceMapParseException, IOException {
    // construct first source map
    SourceMapGeneratorV3 sourceMapGeneratorV3 = new SourceMapGeneratorV3();
    sourceMapGeneratorV3.addMapping(
        "sourceName1",
        "symbolName1",
        new FilePosition(1, 1),
        new FilePosition(2, 2),
        new FilePosition(3, 3));
    StringWriter w = new StringWriter();
    sourceMapGeneratorV3.appendTo(w, "foo.js.sourcemap");
    String sourceMap1 = w.toString();

    // construct second source map
    sourceMapGeneratorV3 = new SourceMapGeneratorV3();
    sourceMapGeneratorV3.addMapping(
        "sourceName2",
        "symbolName2",
        new FilePosition(1, 4),
        new FilePosition(2, 5),
        new FilePosition(3, 6));
    w = new StringWriter();
    sourceMapGeneratorV3.appendTo(w, "bar.js.sourcemap");
    String sourceMap2 = w.toString();

    // combine the two
    sourceMapGeneratorV3 = new SourceMapGeneratorV3();
    sourceMapGeneratorV3.mergeMapSection(0, 0, sourceMap1);
    sourceMapGeneratorV3.mergeMapSection(4, 0, sourceMap2);
    sourceMapGeneratorV3.appendTo(w, "foobar.js.sourcemap");
    String combinedMap = w.toString();

    // Construct the same map manually
    sourceMapGeneratorV3 = new SourceMapGeneratorV3();
    sourceMapGeneratorV3.addMapping(
        "sourceName1",
        "symbolName1",
        new FilePosition(1, 1),
        new FilePosition(2, 2),
        new FilePosition(3, 3));
    sourceMapGeneratorV3.addMapping(
        "sourceName2",
        "symbolName2",
        new FilePosition(1, 4),
        new FilePosition(6, 5),
        new FilePosition(7, 6));
    sourceMapGeneratorV3.appendTo(w, "foobar.js.sourcemap");
    String manuallyCombined = w.toString();
    // TODO(b/62591567): these should be equal, but combinedMap is missing the last mapping.
    assertThat(combinedMap).isNotEqualTo(manuallyCombined);
  }

  @Test
  public void testSourceMapExtensions() throws Exception {
    // generating the json
    SourceMapGeneratorV3 mapper = new SourceMapGeneratorV3();
    mapper.addExtension("x_google_foo", new JsonObject());
    mapper.addExtension("x_google_test", parseJsonObject("{\"number\" : 1}"));
    mapper.addExtension("x_google_array", new JsonArray());
    mapper.addExtension("x_google_int", 2);
    mapper.addExtension("x_google_str", "Some text");

    mapper.removeExtension("x_google_foo");
    StringBuilder out = new StringBuilder();
    mapper.appendTo(out, "out.js");

    assertThat(mapper.hasExtension("x_google_test")).isTrue();

    // reading & checking the extension properties
    JsonObject sourceMap = parseJsonObject(out.toString());

    assertThat(sourceMap.has("x_google_foo")).isFalse();
    assertThat(sourceMap.has("google_test")).isFalse();
    assertThat(sourceMap.get("x_google_test").getAsJsonObject().get("number").getAsInt())
        .isEqualTo(1);
    assertThat(sourceMap.get("x_google_array").getAsJsonArray()).isEmpty();
    assertThat(sourceMap.get("x_google_int").getAsInt()).isEqualTo(2);
    assertThat(sourceMap.get("x_google_str").getAsString()).isEqualTo("Some text");
  }

  @Test
  public void testSourceMapMergeExtensions() throws Exception {
    SourceMapGeneratorV3 mapper = new SourceMapGeneratorV3();
    mapper.mergeMapSection(
        0,
        0,
        """
        {
        "version":3,
        "file":"testcode",
        "lineCount":1,
        "mappings":"AAAAA,a,QAASA,UAAS,EAAG;",
        "sources":["testcode"],
        "names":["__BASIC__"],
        "x_company_foo":2
        }
        """);

    assertThat(mapper.hasExtension("x_company_foo")).isFalse();

    mapper.addExtension("x_company_baz", 2);

    mapper.mergeMapSection(
        0,
        0,
        """
        {
        "version":3,
        "file":"testcode2",
        "lineCount":0,
        "mappings":"",
        "sources":["testcode2"],
        "names":[],
        "x_company_baz":3,
        "x_company_bar":false
        }
        """,
        new ExtensionMergeAction() {
          @Override
          public Object merge(String extensionKey, Object currentValue, Object newValue) {
            return (Integer) currentValue + ((JsonPrimitive) newValue).getAsInt();
          }
        });

    assertThat(mapper.getExtension("x_company_baz")).isEqualTo(5);
    assertThat(((JsonPrimitive) mapper.getExtension("x_company_bar")).getAsBoolean()).isFalse();
  }

  @Test
  public void testSourceRoot() throws Exception {
    SourceMapGeneratorV3 mapper = new SourceMapGeneratorV3();

    // checking absence of sourceRoot
    StringBuilder out = new StringBuilder();
    mapper.appendTo(out, "out.js");
    JsonObject mapping = parseJsonObject(out.toString());

    assertThat(mapping.get("version").getAsInt()).isEqualTo(3);
    assertThat(mapping.has("sourceRoot")).isFalse();

    out = new StringBuilder();
    mapper.setSourceRoot("");
    mapper.appendTo(out, "out2.js");
    mapping = parseJsonObject(out.toString());

    assertThat(mapping.has("sourceRoot")).isFalse();

    // checking sourceRoot
    out = new StringBuilder();
    mapper.setSourceRoot("http://url/path");
    mapper.appendTo(out, "out3.js");
    mapping = parseJsonObject(out.toString());

    assertThat(mapping.get("sourceRoot").getAsString()).isEqualTo("http://url/path");
  }

  private static String buildMergeSampleMappings(boolean mergeIdenticalSegments)
      throws IOException {
    SourceMapGeneratorV3 g = new SourceMapGeneratorV3();
    g.setMergeIdenticalSegments(mergeIdenticalSegments);
    addMapping(g, "a.js", "x", 1, 1, 0, 0, 0, 20);
    addMapping(g, "a.js", "x", 1, 1, 0, 2, 0, 5);
    addMapping(g, "a.js", "x", 1, 1, 0, 5, 0, 8);
    addMapping(g, "a.js", null, 2, 3, 0, 10, 0, 12);
    addMapping(g, "a.js", "y", 1, 1, 0, 14, 0, 16);
    addMapping(g, "b.js", "z", 5, 0, 0, 22, 1, 3);
    addMapping(g, "b.js", "z", 5, 0, 1, 3, 1, 6);
    addMapping(g, "b.js", "z", 5, 0, 1, 6, 1, 9);
    addMapping(g, "b.js", "z", 5, 0, 1, 11, 1, 13);
    addMapping(g, "c.js", "z", 5, 0, 1, 13, 1, 15);
    StringBuilder out = new StringBuilder();
    g.appendTo(out, "out.js");
    return out.toString();
  }

  private static void addMapping(
      SourceMapGeneratorV3 generator,
      String source,
      @Nullable String name,
      int srcLine,
      int srcCol,
      int startLine,
      int startCol,
      int endLine,
      int endCol) {
    generator.addMapping(
        source,
        name,
        new FilePosition(srcLine, srcCol),
        new FilePosition(startLine, startCol),
        new FilePosition(endLine, endCol));
  }

  private static String getMappings(String sourceMap) {
    return parseJsonObject(sourceMap).get("mappings").getAsString();
  }

  private static int countSegments(String sourceMap) {
    int count = 0;
    for (String line : Splitter.on(';').split(getMappings(sourceMap))) {
      if (!line.isEmpty()) {
        count += Splitter.on(',').splitToList(line).size();
      }
    }
    return count;
  }

  private static void assertSameLookups(String expectedMap, String actualMap, int maxColumn)
      throws SourceMapParseException {
    SourceMapConsumerV3 expected = new SourceMapConsumerV3();
    expected.parse(expectedMap);
    SourceMapConsumerV3 actual = new SourceMapConsumerV3();
    actual.parse(actualMap);
    assertThat(actual.getLineCount()).isEqualTo(expected.getLineCount());
    for (int line = 1; line <= expected.getLineCount() + 1; line++) {
      for (int column = 1; column <= maxColumn; column++) {
        assertWithMessage("line %s, column %s", line, column)
            .that(actual.getMappingForLine(line, column))
            .isEqualTo(expected.getMappingForLine(line, column));
      }
    }
  }

  @Test
  public void testMergeIdenticalSegments_disabledKeepsEverySegment() throws Exception {
    String expectedMappings =
        "AACCA,EAAAA,GAAAA,GAAAA,EACE,EADFA,EAAAC,EAAAD,I,ECIDE;GAAAA,GAAAA,G,EAAAA,ECAAA;";
    assertThat(getMappings(buildMergeSampleMappings(false))).isEqualTo(expectedMappings);
  }

  @Test
  public void testMergeIdenticalSegments_enabledByDefault() throws Exception {
    SourceMapGeneratorV3 generator = new SourceMapGeneratorV3();
    addMapping(generator, "a.js", "x", 1, 1, 0, 0, 0, 20);
    addMapping(generator, "a.js", "x", 1, 1, 0, 2, 0, 5);
    StringBuilder out = new StringBuilder();
    generator.appendTo(out, "out.js");
    assertThat(countSegments(out.toString())).isEqualTo(1);
  }

  @Test
  public void testMergeIdenticalSegments() throws Exception {
    String unmerged = buildMergeSampleMappings(false);
    String merged = buildMergeSampleMappings(true);
    assertThat(getMappings(merged))
        .isEqualTo("AACCA,UACE,EADFA,EAAAC,EAAAD,I,ECIDE;GAAAA,M,EAAAA,ECAAA;");
    assertSameLookups(unmerged, merged, 30);

    // Distinct original line/col and line starts are never merged.
    SourceMapGeneratorV3 g = new SourceMapGeneratorV3();
    g.setMergeIdenticalSegments(true);
    addMapping(g, "a.js", "x", 1, 1, 0, 0, 0, 2);
    addMapping(g, "a.js", "x", 2, 1, 0, 2, 0, 4);
    addMapping(g, "a.js", "x", 2, 2, 0, 4, 0, 6);
    addMapping(g, "a.js", "x", 2, 2, 1, 0, 1, 4);
    StringBuilder out = new StringBuilder();
    g.appendTo(out, "out.js");
    // 3 distinct segments on line 0 + 1 unmapped segment from col 6 to line end + 1 on line 1.
    assertThat(countSegments(out.toString())).isEqualTo(5);

    String js =
        """
        goog.asserts.assert(__A__.__B__.__C__);
        var __X__ = `line ${__D__.__E__}
        line ${__F__.__G__.__H__}`;
        __I__.__J__.__K__(1, __L__.__M__);
        """;
    sourceMapMergeIdenticalSegments = false;
    RunResult unmergedRun = compile(js, "testcode");
    sourceMapMergeIdenticalSegments = true;
    RunResult mergedRun = compile(js, "testcode");
    assertThat(countSegments(mergedRun.sourceMapFileContent))
        .isLessThan(countSegments(unmergedRun.sourceMapFileContent));
    assertSameLookups(unmergedRun.sourceMapFileContent, mergedRun.sourceMapFileContent, 80);
    check("testcode", js, mergedRun.generatedSource, mergedRun.sourceMapFileContent);
  }

  private static String buildSeparatorMap(@Nullable String generatedCode) throws IOException {
    SourceMapGeneratorV3 g = new SourceMapGeneratorV3();
    g.setGeneratedCodeForSeparatorPruning(generatedCode);
    addMapping(g, "src.js", "onlyOnCallSeparators", 10, 4, 0, 0, 0, 16);
    addMapping(g, "src.js", "goog.asserts.assert", 10, 12, 0, 0, 0, 4);
    addMapping(g, "src.js", "goog.asserts.assert", 10, 12, 0, 0, 0, 1);
    addMapping(g, "src.js", "goog.asserts.assert", 10, 12, 0, 2, 0, 4);
    addMapping(g, "src.js", "module", 11, 8, 0, 5, 0, 13);
    addMapping(g, "src.js", "v", 11, 6, 0, 5, 0, 6);
    addMapping(g, "src.js", "module", 11, 8, 0, 7, 0, 13);
    addMapping(g, "src.js", "service", 12, 6, 0, 14, 0, 15);
    addMapping(g, "src.js", "result", 20, 2, 0, 17, 0, 18);
    addMapping(g, "src.js", "value", 20, 13, 0, 19, 0, 22);
    addMapping(g, "src.js", "holder", 20, 11, 0, 19, 0, 20);
    addMapping(g, "src.js", "value", 20, 13, 0, 21, 0, 22);
    StringBuilder out = new StringBuilder();
    g.appendTo(out, "out.js");
    return out.toString();
  }

  private static void assertNonSeparatorLookups(String expectedMap, String actualMap, String code)
      throws SourceMapParseException {
    SourceMapConsumerV3 expected = new SourceMapConsumerV3();
    expected.parse(expectedMap);
    SourceMapConsumerV3 actual = new SourceMapConsumerV3();
    actual.parse(actualMap);
    String[] lines = code.split("\n", -1);
    for (int line = 0; line < lines.length; line++) {
      for (int col = 0; col < lines[line].length(); col++) {
        char c = lines[line].charAt(col);
        if (",);: \t\r\n".indexOf(c) >= 0) {
          continue;
        }
        assertWithMessage("line %s col %s ('%s')", line, col, c)
            .that(actual.getMappingForLine(line + 1, col + 1))
            .isEqualTo(expected.getMappingForLine(line + 1, col + 1));
      }
    }
  }

  @Test
  public void testSeparatorPruning_omitsSeparatorSpansAndUnreferencedNames() throws Exception {
    String code = "_.Gm(c.module,d);e=f.g";
    String unpruned = buildSeparatorMap(null);
    String pruned = buildSeparatorMap(code);

    assertThat(countSegments(pruned)).isLessThan(countSegments(unpruned));
    assertNonSeparatorLookups(unpruned, pruned, code);
    // `onlyOnCallSeparators` is left only on `(`, `,`, and `);`: `(` is NOT a separator, so keep
    // testing a name used purely on `,` below.
    SourceMapConsumerV3 consumer = new SourceMapConsumerV3();
    consumer.parse(pruned);
    assertThat(consumer.getMappingForLine(1, 14).getIdentifier()).isEqualTo("module");

    SourceMapGeneratorV3 g = new SourceMapGeneratorV3();
    g.setGeneratedCodeForSeparatorPruning("f(a,b)");
    addMapping(g, "s.js", "callee", 1, 0, 0, 0, 0, 1);
    addMapping(g, "s.js", "onlyOnComma", 2, 0, 0, 3, 0, 4);
    addMapping(g, "s.js", "arg", 3, 0, 0, 4, 0, 5);
    StringBuilder out = new StringBuilder();
    g.appendTo(out, "out.js");
    assertThat(parseJsonObject(out.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"callee\",\"arg\"]");

    // reset() clears the generated code for separator pruning.
    g.reset();
    addMapping(g, "s.js", "callee", 1, 0, 0, 0, 0, 1);
    addMapping(g, "s.js", "onlyOnComma", 2, 0, 0, 3, 0, 4);
    addMapping(g, "s.js", "arg", 3, 0, 0, 4, 0, 5);
    out = new StringBuilder();
    g.appendTo(out, "out.js");
    assertThat(parseJsonObject(out.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"callee\",\"onlyOnComma\",\"arg\"]");
  }

  @Test
  public void testSeparatorPruning_preservesBracesBracketsAndMultilineEdgeCases() throws Exception {
    // Closing `}` and `]` are preserved even when followed by another mapping on the same line;
    // CRLF, empty lines, and code shorter than map are safe.
    for (String code : new String[] {"{f(a)}x", "[f(a)]x"}) {
      SourceMapGeneratorV3 unprunedGen = new SourceMapGeneratorV3();
      SourceMapGeneratorV3 prunedGen = new SourceMapGeneratorV3();
      prunedGen.setGeneratedCodeForSeparatorPruning(code);
      for (SourceMapGeneratorV3 g : new SourceMapGeneratorV3[] {unprunedGen, prunedGen}) {
        addMapping(g, "s.js", "outer", 30, 0, 0, 0, 0, 6);
        addMapping(g, "s.js", "callee", 31, 2, 0, 1, 0, 2);
        addMapping(g, "s.js", "arg", 31, 9, 0, 3, 0, 4);
        addMapping(g, "s.js", "closing", 32, 0, 0, 5, 0, 6);
        addMapping(g, "s.js", "after", 33, 0, 0, 6, 0, 7);
      }
      StringBuilder u = new StringBuilder();
      StringBuilder p = new StringBuilder();
      unprunedGen.appendTo(u, "out.js");
      prunedGen.appendTo(p, "out.js");
      assertNonSeparatorLookups(u.toString(), p.toString(), code);
      assertThat(parseJsonObject(p.toString()).getAsJsonArray("names").toString())
          .isEqualTo("[\"outer\",\"callee\",\"arg\",\"closing\",\"after\"]");
    }

    String multiCode = "f(a),\r\n\nx;g,b\n";
    SourceMapGeneratorV3 uGen = new SourceMapGeneratorV3();
    SourceMapGeneratorV3 truncatedGen = new SourceMapGeneratorV3();
    SourceMapGeneratorV3 fullGen = new SourceMapGeneratorV3();
    truncatedGen.setGeneratedCodeForSeparatorPruning("f(a),\r\n"); // shorter than 3-line map
    fullGen.setGeneratedCodeForSeparatorPruning(multiCode);
    for (SourceMapGeneratorV3 g : new SourceMapGeneratorV3[] {uGen, truncatedGen, fullGen}) {
      addMapping(g, "s.js", "call", 1, 0, 0, 0, 0, 5);
      addMapping(g, "s.js", "f", 1, 2, 0, 0, 0, 1);
      addMapping(g, "s.js", "a", 1, 4, 0, 2, 0, 3);
      addMapping(g, "s.js", "g", 5, 0, 2, 2, 2, 3);
      addMapping(g, "s.js", "comma", 5, 1, 2, 3, 2, 4);
      addMapping(g, "s.js", "b", 5, 2, 2, 4, 2, 5);
    }
    StringBuilder u = new StringBuilder();
    StringBuilder truncated = new StringBuilder();
    StringBuilder full = new StringBuilder();
    uGen.appendTo(u, "out.js");
    truncatedGen.appendTo(truncated, "out.js");
    fullGen.appendTo(full, "out.js");
    assertNonSeparatorLookups(u.toString(), truncated.toString(), multiCode);
    assertNonSeparatorLookups(u.toString(), full.toString(), multiCode);
    // Missing line 2 in truncated code keeps `comma` on line 2 intact.
    assertThat(parseJsonObject(truncated.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"f\",\"call\",\"a\",\"g\",\"comma\",\"b\"]");
    // Full code advances across CRLF and the empty line, pruning `comma` on line 2.
    assertThat(parseJsonObject(full.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"f\",\"call\",\"a\",\"g\",\"b\"]");
    assertThat(countSegments(full.toString())).isLessThan(countSegments(u.toString()));

    // Mid-line truncation must preserve segments whose endCol extends past the line end.
    SourceMapGeneratorV3 midLineTruncatedGen = new SourceMapGeneratorV3();
    midLineTruncatedGen.setGeneratedCodeForSeparatorPruning("f(a,");
    addMapping(midLineTruncatedGen, "s.js", "callee", 1, 0, 0, 0, 0, 1);
    addMapping(midLineTruncatedGen, "s.js", "truncatedSpan", 2, 0, 0, 3, 0, 5);
    addMapping(midLineTruncatedGen, "s.js", "after", 3, 0, 0, 5, 0, 6);
    StringBuilder midLineTruncated = new StringBuilder();
    midLineTruncatedGen.appendTo(midLineTruncated, "out.js");
    assertThat(parseJsonObject(midLineTruncated.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"callee\",\"truncatedSpan\",\"after\"]");

    // Prefix text shifted by setWrapperPrefix must be included in generatedCode.
    SourceMapGeneratorV3 wrappedGen = new SourceMapGeneratorV3();
    wrappedGen.setWrapperPrefix("/*p*/");
    wrappedGen.setGeneratedCodeForSeparatorPruning("/*p*/f(a,b)");
    addMapping(wrappedGen, "s.js", "callee", 1, 0, 0, 0, 0, 1);
    addMapping(wrappedGen, "s.js", "onlyOnComma", 2, 0, 0, 3, 0, 4);
    addMapping(wrappedGen, "s.js", "arg", 3, 0, 0, 4, 0, 5);
    StringBuilder wrapped = new StringBuilder();
    wrappedGen.appendTo(wrapped, "out.js");
    assertThat(parseJsonObject(wrapped.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"callee\",\"arg\"]");

    // Final separator-only segments at EOF and separator-only lines are pruned without lookahead.
    SourceMapGeneratorV3 trailingGen = new SourceMapGeneratorV3();
    trailingGen.setGeneratedCodeForSeparatorPruning("f(a);");
    addMapping(trailingGen, "s.js", "callee", 1, 0, 0, 0, 0, 1);
    addMapping(trailingGen, "s.js", "arg", 2, 0, 0, 2, 0, 3);
    addMapping(trailingGen, "s.js", "onlyOnTrailingSemi", 3, 0, 0, 4, 0, 5);
    StringBuilder trailing = new StringBuilder();
    trailingGen.appendTo(trailing, "out.js");
    assertThat(parseJsonObject(trailing.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"callee\",\"arg\"]");

    SourceMapGeneratorV3 separatorOnlyLineGen = new SourceMapGeneratorV3();
    separatorOnlyLineGen.setGeneratedCodeForSeparatorPruning(";\nx");
    addMapping(separatorOnlyLineGen, "s.js", "onlySemi", 1, 0, 0, 0, 0, 1);
    addMapping(separatorOnlyLineGen, "s.js", "after", 2, 0, 1, 0, 1, 1);
    StringBuilder separatorOnlyLine = new StringBuilder();
    separatorOnlyLineGen.appendTo(separatorOnlyLine, "out.js");
    assertThat(parseJsonObject(separatorOnlyLine.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"after\"]");
    assertThat(getMappings(separatorOnlyLine.toString())).isEqualTo("C;AAEAA;");
    SourceMapConsumerV3 sepLineConsumer = new SourceMapConsumerV3();
    sepLineConsumer.parse(separatorOnlyLine.toString());
    assertThat(sepLineConsumer.getMappingForLine(1, 1)).isNull();
    assertThat(sepLineConsumer.getMappingForLine(2, 1).getIdentifier()).isEqualTo("after");

    // Unmapped (`null`) separator gaps stay intact so preceding mappings do not bleed across them.
    SourceMapGeneratorV3 unmappedGapGen = new SourceMapGeneratorV3();
    unmappedGapGen.setGeneratedCodeForSeparatorPruning("a,b");
    addMapping(unmappedGapGen, "s.js", "a", 1, 0, 0, 0, 0, 1);
    addMapping(unmappedGapGen, "s.js", "b", 2, 0, 0, 2, 0, 3);
    StringBuilder unmappedGap = new StringBuilder();
    unmappedGapGen.appendTo(unmappedGap, "out.js");
    SourceMapConsumerV3 unmappedGapConsumer = new SourceMapConsumerV3();
    unmappedGapConsumer.parse(unmappedGap.toString());
    assertThat(unmappedGapConsumer.getMappingForLine(1, 2)).isNull();
    assertThat(unmappedGapConsumer.getMappingForLine(1, 3).getIdentifier()).isEqualTo("b");

    // Multiline (nextLine > line) separator spans are preserved.
    SourceMapGeneratorV3 multilineSpanGen = new SourceMapGeneratorV3();
    multilineSpanGen.setGeneratedCodeForSeparatorPruning(",\nx");
    addMapping(multilineSpanGen, "s.js", "commaNewline", 1, 0, 0, 0, 1, 0);
    addMapping(multilineSpanGen, "s.js", "x", 2, 0, 1, 0, 1, 1);
    StringBuilder multilineSpan = new StringBuilder();
    multilineSpanGen.appendTo(multilineSpan, "out.js");
    assertThat(parseJsonObject(multilineSpan.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"commaNewline\",\"x\"]");

    // Pruning the leading segment of a new line still resets previousColumn from prior lines,
    // and identical adjacent segments still merge across a pruned separator.
    SourceMapGeneratorV3 crossLineAndMergeGen = new SourceMapGeneratorV3();
    crossLineAndMergeGen.setGeneratedCodeForSeparatorPruning("f(a)\n,a,a");
    addMapping(crossLineAndMergeGen, "s.js", "f", 1, 0, 0, 0, 0, 1);
    addMapping(crossLineAndMergeGen, "s.js", "a", 1, 2, 0, 2, 0, 3);
    addMapping(crossLineAndMergeGen, "s.js", "leadComma", 2, 0, 1, 0, 1, 1);
    addMapping(crossLineAndMergeGen, "s.js", "dup", 2, 1, 1, 1, 1, 2);
    addMapping(crossLineAndMergeGen, "s.js", "midComma", 2, 2, 1, 2, 1, 3);
    addMapping(crossLineAndMergeGen, "s.js", "dup", 2, 1, 1, 3, 1, 4);
    StringBuilder crossLineAndMerge = new StringBuilder();
    crossLineAndMergeGen.appendTo(crossLineAndMerge, "out.js");
    assertThat(parseJsonObject(crossLineAndMerge.toString()).getAsJsonArray("names").toString())
        .isEqualTo("[\"f\",\"a\",\"dup\"]");
    SourceMapConsumerV3 crossConsumer = new SourceMapConsumerV3();
    crossConsumer.parse(crossLineAndMerge.toString());
    assertThat(crossConsumer.getMappingForLine(2, 2).getIdentifier()).isEqualTo("dup");
    assertThat(crossConsumer.getMappingForLine(2, 4).getIdentifier()).isEqualTo("dup");
  }

  FilePosition count(String js) {
    int line = 0;
    int column = 0;
    for (int i = 0; i < js.length(); i++) {
      if (js.charAt(i) == '\n') {
        line++;
        column = 0;
      } else {
        column++;
      }
    }
    return new FilePosition(line, column);
  }

  FilePosition appendAndCount(Appendable out, String js) throws IOException {
    out.append(js);
    return count(js);
  }

  private static JsonObject parseJsonObject(String json) {
    return new Gson().fromJson(json, JsonObject.class);
  }
}
