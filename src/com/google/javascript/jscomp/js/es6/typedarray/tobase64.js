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
 * @fileoverview Uint8Array.prototype.toBase64 polyfill.
 * @suppress {uselessCode}
 */
'require es6/util/base64options';
'require es6/util/validateuint8array';
'require util/polyfill';

$jscomp.polyfill('Uint8Array.prototype.toBase64', function(orig) {
  if (orig) return orig;

  /**
   * Encodes the contents of this Uint8Array as a base64 string.
   *
   * Polyfills the method Uint8Array.prototype.toBase64().
   *
   * The optional options argument is read from `arguments` so that the
   * function's length is 0, as in the spec.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Uint8Array/toBase64
   *
   * @return {string}
   * @this {!Uint8Array}
   */
  var polyfill = function() {
    $jscomp.validateUint8Array(this);
    var opts = $jscomp.getOptionsObject(arguments[0]);
    var chars =
        'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789' +
        ($jscomp.getBase64Alphabet(opts) === 'base64' ? '+/' : '-_');
    var omitPadding =
        !!(/** @type {!Uint8ArrayToBase64Options} */ (opts).omitPadding);
    var length = this.length;
    if (length === 0 && this.buffer && this.buffer.detached) {
      throw new TypeError('ArrayBuffer is detached');
    }
    var out = '';
    var i = 0;
    var bits;
    for (; i + 2 < length; i += 3) {
      bits = (this[i] << 16) | (this[i + 1] << 8) | this[i + 2];
      out += chars.charAt(bits >> 18) + chars.charAt((bits >> 12) & 63) +
          chars.charAt((bits >> 6) & 63) + chars.charAt(bits & 63);
    }
    var rest = length - i;
    if (rest) {
      bits = (this[i] << 16) | (rest === 2 ? this[i + 1] << 8 : 0);
      out += chars.charAt(bits >> 18) + chars.charAt((bits >> 12) & 63);
      if (rest === 2) {
        out += chars.charAt((bits >> 6) & 63);
      } else if (!omitPadding) {
        out += '=';
      }
      if (!omitPadding) out += '=';
    }
    return out;
  };

  return polyfill;
}, 'es_next', 'es5');
