/*
 * Copyright 2026 The Closure Compiler Authors.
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

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * A JSON lexer optimized for large string extraction. By using String.substring() on the source
 * contents, it avoids the massive GC churn caused by JsonReader's internal StringBuilder resizing
 * when parsing large Base64 VLQ mapping strings.
 */
final class SourceMapJsonLexer {
  static final int MAX_NESTING_DEPTH = 1000;

  final String json;
  int pos = 0;
  final int length;

  SourceMapJsonLexer(String json) {
    this.json = json;
    this.length = json.length();
  }

  void skipWhitespace() {
    while (pos < length) {
      char c = json.charAt(pos);
      if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
        pos++;
      } else {
        break;
      }
    }
  }

  boolean hasNext() {
    skipWhitespace();
    if (pos >= length) {
      return false;
    }
    char c = json.charAt(pos);
    return c != ']' && c != '}';
  }

  void skipXssiPrefix() {
    skipWhitespace();
    if (json.startsWith(")]}'\n", pos)) {
      pos += 5;
    } else if (json.startsWith(")]}'\r\n", pos)) {
      pos += 6;
    }
  }

  void beginObject() throws SourceMapParseException {
    skipWhitespace();
    if (pos < length && json.charAt(pos) == '{') {
      pos++;
    } else {
      throw new SourceMapParseException("Expected '{'");
    }
  }

  void endObject() throws SourceMapParseException {
    skipWhitespace();
    if (pos < length && json.charAt(pos) == '}') {
      pos++;
    } else {
      throw new SourceMapParseException("Expected '}'");
    }
  }

  void beginArray() throws SourceMapParseException {
    skipWhitespace();
    if (pos < length && json.charAt(pos) == '[') {
      pos++;
    } else {
      throw new SourceMapParseException("Expected '['");
    }
  }

  void endArray() throws SourceMapParseException {
    skipWhitespace();
    if (pos < length && json.charAt(pos) == ']') {
      pos++;
    } else {
      throw new SourceMapParseException("Expected ']'");
    }
  }

  @CanIgnoreReturnValue
  String nextName() throws SourceMapParseException {
    String name = nextString();
    skipWhitespace();
    if (pos < length && json.charAt(pos) == ':') {
      pos++;
    } else {
      throw new SourceMapParseException("Expected ':'");
    }
    return name;
  }

  @Nullable String nextStringOrNull() throws SourceMapParseException {
    skipWhitespace();
    if (pos < length && json.startsWith("null", pos)) {
      pos += 4;
      return null;
    }
    return nextString();
  }

  @CanIgnoreReturnValue
  String nextString() throws SourceMapParseException {
    skipWhitespace();
    if (pos >= length || json.charAt(pos) != '"') {
      throw new SourceMapParseException("Expected string");
    }
    pos++; // skip quote
    int start = pos;
    boolean hasEscape = false;
    while (pos < length) {
      char c = json.charAt(pos);
      if (c == '"') {
        break;
      }
      if (c < 0x20) {
        // JSON strings must escape control characters (RFC 8259 section 7); a raw
        // newline/control here means the input is not valid JSON.
        throw new SourceMapParseException("Unescaped control character in string");
      }
      if (c == '\\') {
        hasEscape = true;
        pos++;
      }
      pos++;
    }
    if (pos >= length) {
      throw new SourceMapParseException("Unterminated string");
    }
    String result;
    if (!hasEscape) {
      result = json.substring(start, pos);
    } else {
      result = unescape(json, start, pos);
    }
    pos++; // skip quote
    return result;
  }

  int nextInt() throws SourceMapParseException {
    skipWhitespace();
    int start = pos;
    if (pos < length && json.charAt(pos) == '-') {
      pos++;
    }
    int digitStart = pos;
    while (pos < length && json.charAt(pos) >= '0' && json.charAt(pos) <= '9') {
      pos++;
    }
    if (digitStart == pos) {
      throw new SourceMapParseException("Expected integer");
    }
    if (pos - digitStart > 1 && json.charAt(digitStart) == '0') {
      // JSON numbers may not have leading zeroes (e.g. "03" is not valid JSON).
      throw new SourceMapParseException("Invalid integer: " + json.substring(start, pos));
    }
    try {
      return Integer.parseInt(json, start, pos, 10);
    } catch (NumberFormatException e) {
      throw new SourceMapParseException("Invalid integer: " + json.substring(start, pos), e);
    }
  }

  String nextRawValue() throws SourceMapParseException {
    skipWhitespace();
    int start = pos;
    skipValue();
    return json.substring(start, pos);
  }

  void skipValue() throws SourceMapParseException {
    skipWhitespace();
    if (pos >= length) {
      throw new SourceMapParseException("Unexpected end of input");
    }
    char first = json.charAt(pos);
    if (first != '{' && first != '[') {
      skipPrimitive(first);
      return;
    }

    // Track enclosing container types iteratively (true = object, false = array) with an explicit
    // nesting bound so deeply nested untrusted JSON throws SourceMapParseException instead of
    // StackOverflowError.
    boolean[] isObjectStack = new boolean[16];
    int depth = 0;

    while (true) {
      skipWhitespace();
      if (pos >= length) {
        throw new SourceMapParseException("Unexpected end of input");
      }
      char c = json.charAt(pos);
      if (c == '{' || c == '[') {
        if (depth >= MAX_NESTING_DEPTH) {
          throw new SourceMapParseException("Maximum JSON nesting depth exceeded");
        }
        boolean isObject = (c == '{');
        pos++;
        if (!hasNext()) {
          if (isObject) {
            endObject();
          } else {
            endArray();
          }
          if (depth == 0) {
            return;
          }
        } else {
          if (depth == isObjectStack.length) {
            isObjectStack =
                Arrays.copyOf(isObjectStack, Math.min(isObjectStack.length * 2, MAX_NESTING_DEPTH));
          }
          isObjectStack[depth++] = isObject;
          if (isObject) {
            nextName();
          }
          continue;
        }
      } else {
        skipPrimitive(c);
      }

      while (depth > 0) {
        checkComma();
        boolean isObject = isObjectStack[depth - 1];
        if (hasNext()) {
          if (isObject) {
            nextName();
          }
          break;
        }
        if (isObject) {
          endObject();
        } else {
          endArray();
        }
        depth--;
      }
      if (depth == 0) {
        return;
      }
    }
  }

  private void skipPrimitive(char c) throws SourceMapParseException {
    if (c == '"') {
      nextString();
    } else if (c == 't' && json.startsWith("true", pos)) {
      pos += 4;
    } else if (c == 'f' && json.startsWith("false", pos)) {
      pos += 5;
    } else if (c == 'n' && json.startsWith("null", pos)) {
      pos += 4;
    } else if (c == '-' || (c >= '0' && c <= '9')) {
      skipNumber();
    } else {
      throw new SourceMapParseException("Unexpected character: " + c);
    }
  }

  /**
   * Consumes one JSON number: {@code -?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?} (RFC 8259
   * section 6). Anything else (leading zeroes, a bare {@code -}, {@code 1e}, {@code 1-2-3}, ...)
   * is rejected instead of being silently skipped as part of an unknown field.
   */
  private void skipNumber() throws SourceMapParseException {
    int start = pos;
    if (pos < length && json.charAt(pos) == '-') {
      pos++;
    }
    if (pos >= length || !isDigit(json.charAt(pos))) {
      throw invalidNumber(start);
    }
    if (json.charAt(pos) == '0') {
      pos++;
    } else {
      while (pos < length && isDigit(json.charAt(pos))) {
        pos++;
      }
    }
    if (pos < length && json.charAt(pos) == '.') {
      pos++;
      if (pos >= length || !isDigit(json.charAt(pos))) {
        throw invalidNumber(start);
      }
      while (pos < length && isDigit(json.charAt(pos))) {
        pos++;
      }
    }
    if (pos < length && (json.charAt(pos) == 'e' || json.charAt(pos) == 'E')) {
      pos++;
      if (pos < length && (json.charAt(pos) == '+' || json.charAt(pos) == '-')) {
        pos++;
      }
      if (pos >= length || !isDigit(json.charAt(pos))) {
        throw invalidNumber(start);
      }
      while (pos < length && isDigit(json.charAt(pos))) {
        pos++;
      }
    }
  }

  private SourceMapParseException invalidNumber(int start) {
    return new SourceMapParseException(
        "Invalid number: " + json.substring(start, Math.min(length, pos + 1)));
  }

  private static boolean isDigit(char c) {
    return c >= '0' && c <= '9';
  }

  void checkComma() throws SourceMapParseException {
    boolean hasComma = tryConsumeComma();
    if (hasComma && !hasNext()) {
      throw new SourceMapParseException("Unexpected trailing comma");
    }
    if (!hasComma && hasNext()) {
      throw new SourceMapParseException("Expected ','");
    }
  }

  @CanIgnoreReturnValue
  boolean tryConsumeComma() {
    skipWhitespace();
    if (pos < length && json.charAt(pos) == ',') {
      pos++;
      return true;
    }
    return false;
  }

  private static String unescape(String s, int start, int end) throws SourceMapParseException {
    StringBuilder sb = new StringBuilder(end - start);
    for (int i = start; i < end; i++) {
      char c = s.charAt(i);
      if (c == '\\') {
        if (i + 1 >= end) {
          throw new SourceMapParseException("Invalid escape sequence");
        }
        i++;
        char next = s.charAt(i);
        switch (next) {
          case '"' -> sb.append('"');
          case '\\' -> sb.append('\\');
          case '/' -> sb.append('/');
          case 'b' -> sb.append('\b');
          case 'f' -> sb.append('\f');
          case 'n' -> sb.append('\n');
          case 'r' -> sb.append('\r');
          case 't' -> sb.append('\t');
          case 'u' -> {
            if (i + 4 >= end) {
              throw new SourceMapParseException("Invalid unicode escape sequence");
            }
            sb.append(parseUnicodeEscape(s, i + 1));
            i += 4;
          }
          default -> throw new SourceMapParseException("Invalid escape sequence: \\" + next);
        }
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  private static char parseUnicodeEscape(String s, int offset) throws SourceMapParseException {
    return (char)
        ((parseHexDigit(s, offset, 0) << 12)
            | (parseHexDigit(s, offset, 1) << 8)
            | (parseHexDigit(s, offset, 2) << 4)
            | parseHexDigit(s, offset, 3));
  }

  private static int parseHexDigit(String s, int offset, int index) throws SourceMapParseException {
    char ch = s.charAt(offset + index);
    if (ch >= '0' && ch <= '9') {
      return ch - '0';
    } else if (ch >= 'a' && ch <= 'f') {
      return ch - 'a' + 10;
    } else if (ch >= 'A' && ch <= 'F') {
      return ch - 'A' + 10;
    }
    throw new SourceMapParseException("Invalid unicode escape: " + s.substring(offset, offset + 4));
  }
}
