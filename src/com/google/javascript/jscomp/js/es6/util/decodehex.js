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
 * @fileoverview Helper for Uint8Array.fromHex and
 * Uint8Array.prototype.setFromHex.
 * @suppress {uselessCode}
 */
'require base';

/**
 * Validates the argument of Uint8Array.fromHex and
 * Uint8Array.prototype.setFromHex and decodes hex pairs directly into a
 * Uint8Array.
 *
 * When `opt_into` is provided, writes at most `opt_into.length` decoded bytes
 * into it and returns `{read, written}`. Otherwise allocates a new Uint8Array
 * of exact length `string.length / 2` and decodes the entire string into it.
 *
 * If `string` is invalid, bytes decoded before the first invalid pair are
 * written before throwing a SyntaxError.
 *
 * @see https://tc39.es/ecma262/multipage/indexed-collections.html#sec-fromhex
 *
 * @param {*} string
 * @param {!Uint8Array=} opt_into
 * @return {!Uint8Array|!Uint8ArraySetFromHexResults}
 */
$jscomp.decodeHex = function(string, opt_into) {
  if (typeof string !== 'string') throw new TypeError('Expected a string');
  var length = string.length;
  if (length % 2 !== 0) throw new SyntaxError('Invalid hex string');
  var into = opt_into || new Uint8Array(length / 2);
  var maxLength = into.length;
  var read = 0;
  var written = 0;

  /**
   * @param {number} c A character code.
   * @return {number} The value of the hex digit, or -1 if it is not one.
   */
  var hexDigit = function(c) {
    if (c >= 0x30 && c <= 0x39) return c - 0x30;  // 0-9
    c |= 0x20;  // Converts A-F to a-f.
    if (c >= 0x61 && c <= 0x66) return c - 0x61 + 10;  // a-f
    return -1;
  };

  while (read < length && written < maxLength) {
    var high = hexDigit(string.charCodeAt(read));
    var low = hexDigit(string.charCodeAt(read + 1));
    if (high < 0 || low < 0) {
      throw new SyntaxError('Invalid hex string');
    }
    into[written++] = (high << 4) | low;
    read += 2;
  }
  return opt_into ?
      /** @type {!Uint8ArraySetFromHexResults} */ ({
        read: read,
        written: written,
      }) :
      into;
};
