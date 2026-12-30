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

/**
 * @fileoverview Polyfill for array destructuring.
 */
'require es6/util/makeiterator';
'require es6/util/arrayfromiterator';


/**
 * Copies the values from an Iterable into an Array.
 * @param {string|!Array<T>|!Iterable<T>|!Arguments} iterable
 * @return {!Array<T>}
 * @template T
 * @suppress {reportUnknownTypes}
 */
$jscomp.arrayFromIterable = function(iterable) {
  // Spread reads values through the iterable's own iterator, so an array that
  // replaced Symbol.iterator cannot be read by index. Callers also pass this
  // result to Array.prototype.concat, which reads it by index and consults
  // Symbol.isConcatSpreadable, so even a plain array has to be copied into a
  // dense array that carries neither holes nor the original's own
  // Symbol.isConcatSpreadable property.
  // NOTE: Disabling typechecking because [] not allowed on @struct.
  var arrayIterator = typeof Symbol != 'undefined' && Symbol.iterator &&
      (/** @type {?} */ (Array.prototype)[Symbol.iterator]);
  var readableByIndex = iterable instanceof Array &&
      (!arrayIterator ||
       (/** @type {?} */ (iterable)[Symbol.iterator]) === arrayIterator);
  if (readableByIndex) {
    var length = iterable.length;
    var copy = Array(length);
    for (var i = 0; i < length; i++) {
      copy[i] = iterable[i];
    }
    return copy;
  }
  return $jscomp.arrayFromIterator($jscomp.makeIterator(iterable));
};
