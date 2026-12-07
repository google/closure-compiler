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
 * @fileoverview Helpers to read the options of the Uint8Array base64 methods.
 * @suppress {uselessCode}
 */
'require base';
'require util/checkisobject';

/**
 * Returns `options` if it is an Object, or an empty object if it is undefined.
 * Throws a TypeError otherwise.
 *
 * @see https://tc39.es/ecma262/multipage/abstract-operations.html#sec-getoptionsobject
 *
 * @param {*} options
 * @return {!Object}
 */
$jscomp.getOptionsObject = function(options) {
  if (options === undefined) return Object.create(null);
  return /** @type {!Object} */ ($jscomp.checkIsObject(options));
};

/**
 * Reads and validates the `alphabet` option of the Uint8Array base64 methods.
 *
 * @see https://tc39.es/ecma262/multipage/indexed-collections.html#sec-uint8array.frombase64
 *
 * @param {!Object} opts The result of $jscomp.getOptionsObject.
 * @return {string} Either 'base64' or 'base64url'.
 */
$jscomp.getBase64Alphabet = function(opts) {
  var alphabet = /** @type {!Uint8ArrayBase64Options} */ (opts).alphabet;
  if (alphabet === undefined) return 'base64';
  if (alphabet !== 'base64' && alphabet !== 'base64url') {
    throw new TypeError('Invalid alphabet');
  }
  return alphabet;
};
