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
 * @fileoverview Uint8Array.prototype.setFromHex polyfill.
 * @suppress {uselessCode}
 */
'require es6/util/decodehex';
'require es6/util/validateuint8array';
'require util/polyfill';

$jscomp.polyfill('Uint8Array.prototype.setFromHex', function(orig) {
  if (orig) return orig;

  /**
   * Decodes a hex encoded string into this Uint8Array.
   *
   * Polyfills the method Uint8Array.prototype.setFromHex().
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Uint8Array/setFromHex
   *
   * @param {string} string
   * @return {!Uint8ArraySetFromHexResults}
   * @this {!Uint8Array}
   */
  var polyfill = function(string) {
    $jscomp.validateUint8Array(this);
    return /** @type {!Uint8ArraySetFromHexResults} */ (
        $jscomp.decodeHex(string, this));
  };

  return polyfill;
}, 'es_next', 'es5');
