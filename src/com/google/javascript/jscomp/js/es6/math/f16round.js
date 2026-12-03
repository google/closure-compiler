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
 * @fileoverview Math.f16round polyfill.
 * @suppress {uselessCode}
 */
'require util/polyfill';

$jscomp.polyfill('Math.f16round', function(orig) {
  if (orig) return orig;

  /**
   * Rounds the given double-precision number to the nearest IEEE 754
   * half-precision (binary16) value, using round-half-to-even.
   *
   * Polyfills the static function Math.f16round().
   *
   * Using `Float16Array` would be simpler, but `Float16Array` was added in
   * ES2025 alongside `Math.f16round` and is unavailable in the browsers and
   * output targets (down to ES3) that need this polyfill.
   *
   * The binary16 values in the binade [2^e, 2^(e+1)) are spaced 2^(e-10) apart,
   * for e in [-14, 15]. Subnormal binary16 values (below 2^-14) are spaced
   * 2^-24 apart, the same as in the lowest normal binade. So we find the
   * spacing `q` for the magnitude of the input, then round `abs / q` to the
   * nearest even integer. Since `q` is always a power of two, `abs / q` and
   * `rounded * q` are computed exactly in double precision, so no double
   * rounding can occur.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Math/f16round
   *
   * @param {number} x
   * @return {number} The closest binary16 value to the argument.
   */
  var f16round = function(x) {
    var n = +x;
    // NaN, +/-0, and +/-Infinity are returned unchanged.
    if (n === 0 || isNaN(n) || n === Infinity || n === -Infinity) return n;
    var sign = n < 0 ? -1 : 1;
    var abs = n < 0 ? -n : n;
    // 65520 is halfway between the largest finite binary16 value, 65504, and
    // the next value with its exponent, 65536 = 2^16. Since 65504 has an odd
    // significand, round-half-to-even rounds 65520 up, so it overflows.
    if (abs >= 65520) return sign * Infinity;
    // Spacing between binary16 values below 2^-13: 2^-24.
    var q = 5.9604644775390625e-8;
    // Upper bound (exclusive) of the binade with spacing `q`: 2^-13.
    var limit = 1.220703125e-4;
    while (abs >= limit) {
      limit *= 2;
      q *= 2;
    }
    var scaled = abs / q;
    var rounded = Math.floor(scaled);
    var remainder = scaled - rounded;
    if (remainder > 0.5 || (remainder === 0.5 && rounded % 2 !== 0)) {
      rounded++;
    }
    // When `rounded` is 0 this produces -0 for negative inputs, as required.
    return sign * (rounded * q);
  };

  return f16round;
}, 'es_next', 'es3');
