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
 * @fileoverview Promise.try polyfill.
 * @suppress {uselessCode}
 */
'require util/polyfill';
'require es6/promise/promise';

$jscomp.polyfill('Promise.try', function(orig) {
  if (orig) return orig;

  /**
   * Implements the NewPromiseCapability(C) abstract operation.
   *
   * @see https://tc39.es/ecma262/#sec-newpromisecapability
   *
   * @param {*} C The constructor to create a new promise with.
   * @return {{
   *   promise: !Promise<?>,
   *   resolve: function(*): void,
   *   reject: function(*): void
   * }}
   */
  function newPromiseCapability(C) {
    if (typeof C !== 'function') {
      throw new TypeError('Promise.try: receiver is not a constructor');
    }
    /** @type {*} */
    var resolve = undefined;
    /** @type {*} */
    var reject = undefined;
    var PromiseCtor =
        /** @type {function(new:Promise<?>, function(*, *): void)} */ (C);
    var promise = new PromiseCtor(function(res, rej) {
      // GetCapabilitiesExecutor: the executor may only be called once with
      // the resolving functions.
      if (resolve !== undefined || reject !== undefined) {
        throw new TypeError('Promise.try: executor already invoked');
      }
      resolve = res;
      reject = rej;
    });
    if (typeof resolve !== 'function' || typeof reject !== 'function') {
      throw new TypeError('Promise.try: resolve or reject is not callable');
    }
    return {
      promise: promise,
      resolve: /** @type {function(*): void} */ (resolve),
      reject: /** @type {function(*): void} */ (reject)
    };
  }

  /**
   * Polyfills Promise.try.
   *
   * Synchronously calls `callbackFn` with the remaining arguments and returns a
   * promise (created with `this` as the constructor) settled with the result:
   * rejected if `callbackFn` throws, otherwise resolved via PromiseResolve so
   * that a promise of the same constructor is returned as-is.
   *
   * Only `callbackFn` is a declared parameter so that `Promise.try.length` is 1
   * as in the spec. Additional arguments are read from `arguments`.
   *
   * @see https://tc39.es/ecma262/#sec-promise.try
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Promise/try
   *
   * @this {*}
   * @param {function(this: null, ...*): (TYPE|!PromiseLike<TYPE>)} callbackFn
   * @return {!Promise<TYPE>}
   * @template TYPE
   */
  var polyfill = function(callbackFn) {
    'use strict';
    var C = this;
    // NOTE: when the polyfill is emitted as sloppy-mode code, a nullish or
    // primitive receiver is boxed before we see it, so this check passes and
    // the TypeError comes from newPromiseCapability() after calling callbackFn.
    if (C == null || (typeof C !== 'object' && typeof C !== 'function')) {
      throw new TypeError('Promise.try called on a non-object');
    }
    var args = Array.prototype.slice.call(arguments, 1);
    var result;
    try {
      // Throws a TypeError, which becomes a rejection, if callbackFn is not
      // callable.
      result = Function.prototype.apply.call(callbackFn, undefined, args);
    } catch (e) {
      var rejectCapability = newPromiseCapability(C);
      // Call via a local so `this` is undefined, per Call(reject, undefined).
      var reject = rejectCapability.reject;
      reject(e);
      return /** @type {!Promise<TYPE>} */ (rejectCapability.promise);
    }
    // PromiseResolve(C, result): return promises created by C unchanged.
    // `instanceof Promise` approximates the spec's IsPromise check, which
    // tests for the [[PromiseState]] internal slot.
    if (result instanceof Promise && result.constructor === C) {
      return /** @type {!Promise<TYPE>} */ (result);
    }
    var resolveCapability = newPromiseCapability(C);
    // Call via a local so `this` is undefined, per Call(resolve, undefined).
    var resolve = resolveCapability.resolve;
    resolve(result);
    return /** @type {!Promise<TYPE>} */ (resolveCapability.promise);
  };

  return polyfill;
}, 'es_next', 'es3');
