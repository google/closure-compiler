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
 * @fileoverview Uint8Array.prototype.toHex polyfill.
 * @suppress {uselessCode}
 */
'require es6/util/validateuint8array';
'require util/polyfill';

$jscomp.polyfill('Uint8Array.prototype.toHex', function(orig) {
  if (orig) return orig;

  /**
   * Encodes the contents of this Uint8Array as a lowercase hex string.
   *
   * Polyfills the method Uint8Array.prototype.toHex().
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Uint8Array/toHex
   *
   * @return {string}
   * @this {!Uint8Array}
   */
  var polyfill = function() {
    $jscomp.validateUint8Array(this);
    var out = '';
    for (var i = 0; i < this.length; i++) {
      var b = this[i];
      out += (b < 16 ? '0' : '') + b.toString(16);
    }
    return out;
  };

  return polyfill;
}, 'es_next', 'es5');
