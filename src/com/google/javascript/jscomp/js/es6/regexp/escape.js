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

/**
 * @fileoverview RegExp.escape polyfill.
 * @suppress {uselessCode}
 */
'require util/polyfill';

$jscomp.polyfill('RegExp.escape', function(orig) {
  if (orig) return orig;

  // SyntaxCharacter (`^ $ \ . * + ? ( ) [ ] { } |`) plus `/`. These are
  // escaped with a single backslash.
  var SYNTAX_CHARACTERS = '^$\\.*+?()[]{}|/';

  // ControlEscape letters for U+0009 through U+000D, in code unit order.
  var CONTROL_ESCAPES = 'tnvfr';

  // The "other punctuators" from EncodeForRegExpEscape. These are escaped as
  // `\xHH`.
  var OTHER_PUNCTUATORS = ',-=<>#&!%:;@~\'`"';

  /**
   * @param {number} code A UTF-16 code unit.
   * @param {number} width The minimum number of hex digits.
   * @return {string} The lowercase hex representation of code, zero-padded.
   */
  function toHex(code, width) {
    var hex = code.toString(16);
    while (hex.length < width) {
      hex = '0' + hex;
    }
    return hex;
  }

  /**
   * Whether the code unit is WhiteSpace or LineTerminator, excluding U+0009 -
   * U+000D, which are handled as ControlEscapes.
   *
   * ECMA-262 defines WhiteSpace as TAB, VT, FF, U+FEFF, and any code point in
   * general category Space_Separator (Zs), and LineTerminator as LF, CR,
   * U+2028, and U+2029. The code points are listed explicitly instead of using
   * `/\s/` because `\s` depends on the engine's Unicode data, and this polyfill
   * runs on Cobalt 9 (which has no native RegExp.escape), whose `\s` does not
   * match U+FEFF but does match U+180E (no longer whitespace since
   * Unicode 6.3).
   *
   * @param {number} code A UTF-16 code unit.
   * @return {boolean}
   */
  function isWhiteSpaceOrLineTerminator(code) {
    return code === 0x20 || code === 0xA0 || code === 0x1680 ||
        (code >= 0x2000 && code <= 0x200A) || code === 0x2028 ||
        code === 0x2029 || code === 0x202F || code === 0x205F ||
        code === 0x3000 || code === 0xFEFF;
  }

  /**
   * Polyfills RegExp.escape.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/RegExp/escape
   * @see https://tc39.es/ecma262/#sec-regexp.escape
   *
   * @param {string} string
   * @return {string}
   */
  var escape = function(string) {
    if (typeof string !== 'string') {
      throw new TypeError('RegExp.escape requires a string argument');
    }
    var len = string.length;
    var result = '';
    for (var i = 0; i < len; i++) {
      var ch = string.charAt(i);
      var code = string.charCodeAt(i);
      var lowerCode = code | 0x20;
      if (i === 0 &&
          ((code >= 0x30 && code <= 0x39) ||
           (lowerCode >= 0x61 && lowerCode <= 0x7A))) {
        // A leading DecimalDigit or AsciiLetter is escaped so that the result
        // can be safely appended after e.g. `\0` or `\c`.
        result += '\\x' + toHex(code, 2);
      } else if (SYNTAX_CHARACTERS.indexOf(ch) !== -1) {
        result += '\\' + ch;
      } else if (code >= 0x09 && code <= 0x0D) {
        result += '\\' + CONTROL_ESCAPES.charAt(code - 0x09);
      } else if (
          OTHER_PUNCTUATORS.indexOf(ch) !== -1 ||
          isWhiteSpaceOrLineTerminator(code)) {
        result +=
            code <= 0xFF ? '\\x' + toHex(code, 2) : '\\u' + toHex(code, 4);
      } else if ((code & 0xF800) === 0xD800) {
        // A surrogate code unit (in the range 0xD800 to 0xDFFF).
        if (code <= 0xDBFF && i + 1 < len &&
            (string.charCodeAt(i + 1) & 0xFC00) === 0xDC00) {
          // A valid surrogate pair encodes a single non-BMP code point, which
          // is never escaped.
          result += ch + string.charAt(i + 1);
          i++;
        } else {
          // Lone surrogates are escaped as `\uHHHH`.
          result += '\\u' + toHex(code, 4);
        }
      } else {
        result += ch;
      }
    }
    return result;
  };

  return escape;
}, 'es_next', 'es3');
