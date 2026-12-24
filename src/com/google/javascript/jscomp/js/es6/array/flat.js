/*
 * Copyright 2018 The Closure Compiler Authors.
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

/** @fileoverview @suppress {uselessCode} */
'require util/polyfill';
'require util/tointegerorinfinity';

$jscomp.polyfill('Array.prototype.flat', function(orig) {
  if (orig) return orig;

  /**
   * Polyfills Array.prototype.flat.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Array/flat
   *
   * @param {number=} depth
   * @return {!Array<S>}
   * @this {!IArrayLike<T>}
   * @template T, S
   * @suppress {reportUnknownTypes}
   */
  var flat = function(depth) {
    // TODO(sdh): Consider respecting Symbol.species (b/121061255).
    // The spec reads the length before converting depth, which is observable
    // when converting depth changes the length.
    var length = +this.length;
    // Implements ToLength.
    length = length > 0 ? Math.min(Math.floor(length), 9007199254740991) : 0;
    depth = depth === undefined ? 1 : $jscomp.toIntegerOrInfinity(depth);
    var flattened = [];
    // Indexed by hand rather than with forEach, which would re-read the length.
    for (var i = 0; i < length; i++) {
      // Absent indices are skipped, not flattened as undefined.
      if (!(i in this)) continue;
      var element = this[i];
      if (Array.isArray(element) && depth > 0) {
        var inner = Array.prototype.flat.call(element, depth - 1);
        flattened.push.apply(flattened, inner);
      } else {
        flattened.push(element);
      }
    }
    return flattened;
  };

  return flat;
}, 'es9', 'es5');
