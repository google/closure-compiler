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
 * @fileoverview Helper for Uint8Array.fromBase64 and
 * Uint8Array.prototype.setFromBase64.
 * @suppress {uselessCode}
 */
'require base';
'require es6/util/base64options';

/**
 * Validates the arguments of Uint8Array.fromBase64 and
 * Uint8Array.prototype.setFromBase64 and decodes base64 bytes directly into a
 * Uint8Array.
 *
 * When `opt_into` is provided, writes at most `opt_into.length` decoded bytes
 * into it and returns `{read, written}`. Otherwise allocates a new Uint8Array
 * and decodes the entire string into it.
 *
 * If `string` is invalid, bytes decoded before the first invalid chunk are
 * written before throwing a SyntaxError.
 *
 * @see https://tc39.es/ecma262/multipage/indexed-collections.html#sec-frombase64
 *
 * @param {*} string
 * @param {*} options
 * @param {!Uint8Array=} opt_into
 * @return {!Uint8Array|!Uint8ArraySetFromBase64Results}
 */
$jscomp.decodeBase64 = function(string, options, opt_into) {
  if (typeof string !== 'string') throw new TypeError('Expected a string');
  var opts = $jscomp.getOptionsObject(options);
  var alphabet = $jscomp.getBase64Alphabet(opts);
  var lastChunkHandling =
      /** @type {!Uint8ArrayBase64Options} */ (opts).lastChunkHandling;
  if (lastChunkHandling === undefined) lastChunkHandling = 'loose';
  if (lastChunkHandling !== 'loose' && lastChunkHandling !== 'strict' &&
      lastChunkHandling !== 'stop-before-partial') {
    throw new TypeError('Invalid lastChunkHandling');
  }
  var stopBeforePartial = lastChunkHandling === 'stop-before-partial';
  var length = string.length;
  var maxLength = Infinity;
  if (opt_into) {
    maxLength = opt_into.length;
    if (maxLength === 0 && opt_into.buffer && opt_into.buffer.detached) {
      throw new TypeError('ArrayBuffer is detached');
    }
  }
  var into = opt_into || new Uint8Array(Math.floor(length * 3 / 4));
  var read = 0;
  var written = 0;
  // The 6-bit values of the characters in the current chunk.
  var chunk = 0;
  var chunkLength = 0;
  var index = 0;

  /**
   * @param {number} charsRead
   * @return {!Uint8Array|!Uint8ArraySetFromBase64Results}
   */
  var finish = function(charsRead) {
    if (opt_into) return {read: charsRead, written: written};
    if (written === into.length) return into;
    var trimmed = new Uint8Array(written);
    if (written) trimmed.set(into.subarray(0, written));
    return trimmed;
  };

  /** @return {!SyntaxError} */
  var syntaxError = function() {
    return new SyntaxError('Invalid base64 string');
  };

  /** @return {void} */
  var skipAsciiWhitespace = function() {
    while (index < length) {
      var c = string.charCodeAt(index);
      if (c !== 0x09 && c !== 0x0A && c !== 0x0C && c !== 0x0D && c !== 0x20) {
        return;
      }
      index++;
    }
  };

  /**
   * Writes the bytes of the current partial chunk of 2 or 3 characters.
   * @param {boolean} throwOnExtraBits
   * @return {void}
   */
  var decodePartialChunk = function(throwOnExtraBits) {
    if (chunkLength === 2) {
      if (throwOnExtraBits && (chunk & 0xF)) throw syntaxError();
      into[written++] = chunk >> 4;
    } else {
      if (throwOnExtraBits && (chunk & 0x3)) throw syntaxError();
      into[written++] = chunk >> 10;
      into[written++] = (chunk >> 2) & 0xFF;
    }
  };

  if (maxLength === 0) return finish(0);
  while (true) {
    skipAsciiWhitespace();
    if (index === length) {
      if (chunkLength > 0) {
        if (stopBeforePartial) return finish(read);
        if (lastChunkHandling === 'strict' || chunkLength === 1) {
          throw syntaxError();
        }
        decodePartialChunk(false);
      }
      return finish(length);
    }
    var c = string.charCodeAt(index++);
    if (c === 0x3D /* = */) {
      if (chunkLength < 2) throw syntaxError();
      skipAsciiWhitespace();
      if (chunkLength === 2) {
        if (index === length) {
          if (stopBeforePartial) return finish(read);
          throw syntaxError();
        }
        if (string.charCodeAt(index) === 0x3D) {
          index++;
          skipAsciiWhitespace();
        }
      }
      if (index < length) throw syntaxError();
      decodePartialChunk(lastChunkHandling === 'strict');
      return finish(length);
    }
    var value;
    if (c >= 0x41 && c <= 0x5A) {  // A-Z
      value = c - 0x41;
    } else if (c >= 0x61 && c <= 0x7A) {  // a-z
      value = c - 0x61 + 26;
    } else if (c >= 0x30 && c <= 0x39) {  // 0-9
      value = c - 0x30 + 52;
    } else if (c === (alphabet === 'base64' ? 0x2B : 0x2D)) {  // + or -
      value = 62;
    } else if (c === (alphabet === 'base64' ? 0x2F : 0x5F)) {  // / or _
      value = 63;
    } else {
      throw syntaxError();
    }
    // Stop before a partial chunk whose decoded bytes would not fit.
    var remaining = maxLength - written;
    if ((remaining === 1 && chunkLength === 2) ||
        (remaining === 2 && chunkLength === 3)) {
      return finish(read);
    }
    chunk = (chunk << 6) | value;
    if (++chunkLength === 4) {
      into[written++] = chunk >> 16;
      into[written++] = (chunk >> 8) & 0xFF;
      into[written++] = chunk & 0xFF;
      chunk = 0;
      chunkLength = 0;
      read = index;
      if (written === maxLength) return finish(read);
    }
  }
};
