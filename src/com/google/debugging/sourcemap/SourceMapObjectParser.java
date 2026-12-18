/*
 * Copyright 2016 The Closure Compiler Authors.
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

import com.google.common.collect.ImmutableList;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Java implementation of the source map parser. */
public class SourceMapObjectParser {
  // Gson objects are safe to share across threads and are somewhat expensive to construct. Use a
  // single instance.  This is Safe per gson docs:
  // https://google.github.io/gson/apidocs/com/google/gson/Gson.html
  private static final Gson gson = new Gson();

  public static SourceMapObject parse(String contents) throws SourceMapParseException {

    SourceMapObject.Builder builder = SourceMapObject.builder();

    try {
      JsonObject sourceMapRoot = gson.fromJson(contents, JsonObject.class);
      builder.setVersion(sourceMapRoot.get("version").getAsInt());
      builder.setFile(getStringOrNull(sourceMapRoot, "file"));
      builder.setLineCount(
          sourceMapRoot.has("lineCount") ? sourceMapRoot.get("lineCount").getAsInt() : -1);
      builder.setMappings(getStringOrNull(sourceMapRoot, "mappings"));
      builder.setSourceRoot(getStringOrNull(sourceMapRoot, "sourceRoot"));

      if (sourceMapRoot.has("sections")) {
        ImmutableList.Builder<SourceMapSection> listBuilder = ImmutableList.builder();
        for (JsonElement each : sourceMapRoot.get("sections").getAsJsonArray()) {
          listBuilder.add(buildSection(each.getAsJsonObject()));
        }
        builder.setSections(listBuilder.build());
      }

      builder.setSources(getJavaStringArray(sourceMapRoot.get("sources")));
      builder.setSourcesContent(getJavaStringArray(sourceMapRoot.get("sourcesContent")));
      builder.setNames(getJavaStringArray(sourceMapRoot.get("names")));

      Map<String, Object> extensions = new LinkedHashMap<>();
      for (Map.Entry<String, JsonElement> entry : sourceMapRoot.entrySet()) {
        if (entry.getKey().startsWith("x_")) {
          extensions.put(entry.getKey(), entry.getValue());
        }
      }
      builder.setExtensions(Collections.unmodifiableMap(extensions));

    } catch (JsonParseException ex) {
      throw new SourceMapParseException("JSON parse exception: " + ex);
    }

    return builder.build();
  }

  // TODO: fenghaolw - Migrate everyone to use this method and rename it to parse.
  public static SourceMapObject parseFast(String contents) throws SourceMapParseException {
    SourceMapObject.Builder builder = SourceMapObject.builder();
    builder.setLineCount(-1);

    try {
      SourceMapJsonLexer lexer = new SourceMapJsonLexer(contents);
      lexer.skipXssiPrefix();
      lexer.beginObject();
      Map<String, Object> extensions = new LinkedHashMap<>();

      while (lexer.hasNext()) {
        String name = lexer.nextName();
        switch (name) {
          case "version" -> builder.setVersion(lexer.nextInt());
          case "file" -> builder.setFile(lexer.nextStringOrNull());
          case "lineCount" -> builder.setLineCount(lexer.nextInt());
          case "mappings" -> builder.setMappings(lexer.nextStringOrNull());
          case "sourceRoot" -> builder.setSourceRoot(lexer.nextStringOrNull());
          case "sections" -> {
            String rawSections = lexer.nextRawValue();
            JsonArray sectionsArray;
            try (JsonReader sectionsReader = new JsonReader(new StringReader(rawSections))) {
              sectionsArray = gson.getAdapter(JsonArray.class).read(sectionsReader);
            }
            ImmutableList.Builder<SourceMapSection> listBuilder = ImmutableList.builder();
            for (JsonElement each : sectionsArray) {
              if (!each.isJsonObject()) {
                throw new SourceMapParseException(
                    "Invalid map format: section entry must be an object");
              }
              listBuilder.add(buildSection(each.getAsJsonObject()));
            }
            builder.setSections(listBuilder.build());
          }
          case "sources" -> builder.setSources(readStringArray(lexer));
          case "sourcesContent" -> builder.setSourcesContent(readStringArray(lexer));
          case "names" -> builder.setNames(readStringArray(lexer));
          default -> {
            if (name.startsWith("x_")) {
              extensions.put(name, gson.fromJson(lexer.nextRawValue(), JsonElement.class));
            } else {
              lexer.skipValue();
            }
          }
        }
        lexer.checkComma();
      }
      lexer.endObject();
      lexer.skipWhitespace();
      if (lexer.pos < lexer.length) {
        throw new SourceMapParseException("Unexpected trailing characters");
      }
      builder.setExtensions(Collections.unmodifiableMap(extensions));

    } catch (SourceMapParseException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new SourceMapParseException("Parse exception: " + ex);
    }

    return builder.build();
  }

  private static SourceMapSection buildSection(JsonObject section) throws SourceMapParseException {
    JsonElement offsetElement = section.get("offset");
    if (offsetElement == null || !offsetElement.isJsonObject()) {
      throw new SourceMapParseException("Invalid map format: section missing 'offset' object");
    }
    JsonObject offset = offsetElement.getAsJsonObject();
    int line = getStrictInt(offset, "line");
    int column = getStrictInt(offset, "column");

    if (section.has("map") && section.has("url")) {
      throw new SourceMapParseException(
          "Invalid map format: section may not have both 'map' and 'url'");
    } else if (section.has("url")) {
      JsonElement url = section.get("url");
      if (!url.isJsonPrimitive() || !url.getAsJsonPrimitive().isString()) {
        throw new SourceMapParseException("Invalid map format: section 'url' must be a string");
      }
      return SourceMapSection.forURL(url.getAsString(), line, column);
    } else if (section.has("map")) {
      JsonElement map = section.get("map");
      if (map.isJsonPrimitive() && map.getAsJsonPrimitive().isString()) {
        return SourceMapSection.forMap(map.getAsString(), line, column);
      }
      if (map.isJsonObject()) {
        return SourceMapSection.forMap(map.toString(), line, column);
      }
      throw new SourceMapParseException(
          "Invalid map format: section 'map' must be an object or string");
    }

    throw new SourceMapParseException(
        "Invalid map format: section must have either 'map' or 'url'");
  }

  private static int getStrictInt(JsonObject object, String key) throws SourceMapParseException {
    JsonElement element = object.get(key);
    if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
      throw new SourceMapParseException("Invalid map format: expected integer for '" + key + "'");
    }
    String raw = element.getAsString();
    try {
      return Integer.parseInt(raw);
    } catch (NumberFormatException e) {
      throw new SourceMapParseException("Invalid integer for '" + key + "': " + raw, e);
    }
  }

  private static @Nullable String getStringOrNull(JsonObject object, String key) {
    return (object.has(key) && !object.get(key).isJsonNull())
        ? object.get(key).getAsString()
        : null;
  }

  private static String @Nullable [] getJavaStringArray(JsonElement element) {
    if (element == null || element instanceof JsonNull) {
      return null;
    }
    JsonArray array = element.getAsJsonArray();
    int len = array.size();
    String[] result = new String[len];
    for (int i = 0; i < len; i++) {
      JsonElement item = array.get(i);
      result[i] = item.isJsonNull() ? null : item.getAsString();
    }
    return result;
  }

  private static String @Nullable [] readStringArray(SourceMapJsonLexer lexer)
      throws SourceMapParseException {
    lexer.skipWhitespace();
    if (lexer.pos < lexer.length && lexer.json.startsWith("null", lexer.pos)) {
      lexer.pos += 4;
      return null;
    }
    List<String> list = new ArrayList<>();
    lexer.beginArray();
    while (lexer.hasNext()) {
      list.add(lexer.nextStringOrNull());
      lexer.checkComma();
    }
    lexer.endArray();
    return list.toArray(new String[0]);
  }

  private SourceMapObjectParser() {}
}
