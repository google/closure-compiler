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

'require util/polyfill';
'require util/tointegerorinfinity';

$jscomp.polyfill('Array.prototype.fill', function(orig) {
  if (orig) return orig;

  /**
   * Fills elements of an array with a constant value.
   *
   * @this {!IArrayLike<VALUE>}
   * @param {VALUE} value Value to fill.
   * @param {number=} opt_start Start index, or zero if omitted.
   * @param {number=} opt_end End index, or length if omitted.
   * @return {!IArrayLike<VALUE>} The array, with the fill performed in-place.
   * @template VALUE
   * @suppress {reportUnknownTypes, strictPrimitiveOperators}
   */
  var polyfill = function(value, opt_start, opt_end) {
    var length = +this.length;
    // Implements ToLength.
    length = length > 0 ? Math.min(Math.floor(length), 9007199254740991) : 0;
    var start = $jscomp.toIntegerOrInfinity(opt_start);
    start = start < 0 ? Math.max(0, length + start) : Math.min(start, length);
    var end =
        opt_end === undefined ? length : $jscomp.toIntegerOrInfinity(opt_end);
    end = end < 0 ? Math.max(0, length + end) : Math.min(end, length);
    for (var i = start; i < end; i++) {
      this[i] = value;
    }
    return this;
  };

  return polyfill;
}, 'es6', 'es3');
