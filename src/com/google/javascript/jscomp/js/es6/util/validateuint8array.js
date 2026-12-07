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
 * @fileoverview Helper for the Uint8Array base64 and hex methods.
 * @suppress {uselessCode}
 */
'require base';

/**
 * Throws a TypeError if `ta` is not a Uint8Array or if its underlying
 * ArrayBuffer is detached.
 *
 * Note: This checks the result of `Object.prototype.toString`, so unlike the
 * spec it accepts objects whose `Symbol.toStringTag` is 'Uint8Array'. Detached
 * buffer detection relies on `ArrayBuffer.prototype.detached` (ES2024) and runs
 * before reading `options` on pre-detached buffers.
 *
 * @see https://tc39.es/ecma262/multipage/indexed-collections.html#sec-validateuint8array
 *
 * @param {*} ta
 * @return {void}
 */
$jscomp.validateUint8Array = function(ta) {
  if (Object.prototype.toString.call(ta) !== '[object Uint8Array]') {
    throw new TypeError('Expected a Uint8Array');
  }
  var u8 = /** @type {!Uint8Array} */ (ta);
  if (u8.byteLength === 0 && u8.buffer && u8.buffer.detached) {
    throw new TypeError('ArrayBuffer is detached');
  }
};
