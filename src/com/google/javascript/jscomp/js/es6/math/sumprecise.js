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
 * @fileoverview Math.sumPrecise polyfill.
 * @suppress {uselessCode}
 */
'require es6/util/makeiterator';
'require util/polyfill';

$jscomp.polyfill('Math.sumPrecise', function(orig) {
  if (orig) return orig;

  /** 2^1023, half of the smallest power of two that overflows a double. */
  var TWO_1023 = 8.98846567431158e307;
  /** 2^970, half of the spacing between doubles just below 2^1024. */
  var TWO_970 = 9.9792015476736e291;
  /** The largest finite double, 2^1024 - 2^971. */
  var MAX_DOUBLE = 1.7976931348623157e308;

  /**
   * Closes `iterator` before throwing an error. Any error thrown while closing
   * the iterator is ignored in favor of the error about to be thrown.
   *
   * @param {?} iterator
   * @return {void}
   * @suppress {reportUnknownTypes}
   */
  var closeIterator = function(iterator) {
    try {
      var returnMethod = iterator['return'];
      if (returnMethod != null) returnMethod.call(iterator);
    } catch (ignored) {
    }
  };

  /**
   * Returns the sum of the numbers in the given iterable, computed as if with
   * infinite precision and then rounded once to the nearest double.
   *
   * Polyfills the static function Math.sumPrecise().
   *
   * This uses Shewchuk's algorithm, as in Python's `math.fsum` and the
   * proposal's reference polyfill: the exact running sum is kept as a list of
   * non-overlapping doubles (`partials`) in increasing order of magnitude, each
   * new value being added with error-free two-sum operations. To avoid
   * intermediate overflow, whenever a two-sum overflows, 2^1024 is moved out of
   * the running sum into the integer `overflow`, so the exact sum is always
   * `overflow * 2^1024 + sum(partials)`. Finally, the partials are added from
   * largest to smallest until the sum becomes inexact, then the result is
   * corrected for round-half-to-even across the remaining partials.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Math/sumPrecise
   * @see https://github.com/tc39/proposal-math-sum
   *
   * @param {!Iterable<number>} items
   * @return {number}
   */
  var sumPrecise = function(items) {
    if (items == null) {
      throw new TypeError('Math.sumPrecise called on null or undefined');
    }
    var iterator = $jscomp.makeIterator(items);
    /** @type {!Array<number>} */
    var partials = [];
    var overflow = 0;
    // The sum of all non-finite values: 0 until a NaN or infinity is seen.
    var nonFinite = 0;
    var allNegativeZero = true;
    var count = 0;
    var x, y, t, hi, lo, i, used;
    for (var next = iterator.next(); !next.done; next = iterator.next()) {
      x = next.value;
      // Only reachable in theory: the spec allows implementations to assume
      // that inputs are "reasonably sized".
      if (++count >= 9007199254740992) {
        closeIterator(iterator);
        throw new RangeError('Too many values');
      }
      if (typeof x !== 'number') {
        closeIterator(iterator);
        throw new TypeError('Value is not a number');
      }
      if (x - x !== 0) {
        // NaN or +/-Infinity. Infinity + -Infinity is NaN, as required.
        nonFinite += x;
        continue;
      }
      // Once the sum is NaN or infinite, finite values no longer matter, but
      // the remaining values must still be checked to be numbers.
      if (nonFinite !== 0) continue;
      if (x === 0) {
        if (1 / x > 0) allNegativeZero = false;
        continue;
      }
      allNegativeZero = false;
      used = 0;
      for (i = 0; i < partials.length; i++) {
        y = partials[i];
        if (Math.abs(x) < Math.abs(y)) {
          t = x;
          x = y;
          y = t;
        }
        hi = x + y;
        if (hi === Infinity || hi === -Infinity) {
          // x and y have the same sign and |x| >= 2^1023, so subtracting
          // 2^1024 from x (in two exact steps) makes the two-sum exact again.
          t = hi > 0 ? 1 : -1;
          overflow += t;
          x = x - t * TWO_1023 - t * TWO_1023;
          if (Math.abs(x) < Math.abs(y)) {
            t = x;
            x = y;
            y = t;
          }
          hi = x + y;
        }
        lo = y - (hi - x);
        if (lo !== 0) partials[used++] = lo;
        x = hi;
      }
      partials.length = used;
      if (x !== 0) partials.push(x);
    }

    if (nonFinite !== 0) return nonFinite;
    if (allNegativeZero) return -0;

    var n = partials.length - 1;
    hi = 0;
    lo = 0;
    if (overflow !== 0) {
      y = n >= 0 ? partials[n--] : 0;
      // The exact sum is overflow * 2^1024 + y + (smaller partials), where the
      // smaller partials cannot cancel out 2^1024.
      if (overflow > 1 || overflow < -1 || overflow * y > 0) {
        return overflow * Infinity;
      }
      // Compute (overflow * 2^1024 + y) / 2 to avoid overflow.
      x = overflow * TWO_1023;
      hi = x + y / 2;
      lo = (y / 2 - (hi - x)) * 2;
      if (Math.abs(hi) === TWO_1023) {
        // The sum rounds to infinity unless it is just below the midpoint
        // between MAX_DOUBLE and 2^1024, where round-half-to-even would
        // otherwise round away from MAX_DOUBLE.
        if (lo === -overflow * TWO_970 && n >= 0 &&
            overflow * partials[n] < 0) {
          return overflow * MAX_DOUBLE;
        }
        return overflow * Infinity;
      }
      if (lo !== 0) {
        partials[++n] = lo;
        lo = 0;
      }
      hi *= 2;
    }

    while (n >= 0) {
      x = hi;
      y = partials[n--];
      hi = x + y;
      lo = y - (hi - x);
      if (lo !== 0) break;
    }
    // If the rounding error `lo` is exactly half an ulp of `hi`, the next
    // partial decides which way to round.
    if (n >= 0 &&
        ((lo < 0 && partials[n] < 0) || (lo > 0 && partials[n] > 0))) {
      y = lo * 2;
      x = hi + y;
      if (y === x - hi) hi = x;
    }
    return hi;
  };

  return sumPrecise;
}, 'es_next', 'es3');
