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
 * @fileoverview Array.fromAsync polyfill.
 * @suppress {uselessCode}
 */
'require es6/promise/promise';
'require es6/symbol';
'require util/checkisobject';
'require util/polyfill';

$jscomp.polyfill('Array.fromAsync', function(orig) {
  if (orig) return orig;

  /**
   * Implements GetMethod(obj, key).
   *
   * @param {?} obj
   * @param {symbol} key
   * @return {(function(this:?): ?)|undefined}
   */
  var getMethod = function(obj, key) {
    var method = obj[key];
    if (method == null) return undefined;
    if (typeof method != 'function') {
      throw new TypeError('Symbol iterator method is not a function');
    }
    return /** @type {function(this:?): ?} */ (method);
  };

  /**
   * Creates a new Array from an async iterable, iterable, or array-like
   * object, awaiting each value.
   *
   * <p>Polyfills the static function Array.fromAsync(). Does not support
   * constructor inheritance (i.e. (subclass of Array).fromAsync).
   *
   * <p>Iteration is implemented with Promise reactions rather than async
   * functions so that this polyfill does not depend on transpiling async
   * functions. Each step of the loop is started from a fresh Promise reaction,
   * so neither the stack nor the Promise resolution chain grows with the
   * number of elements.
   *
   * <p>The optional mapFn and thisArg arguments are read from `arguments` so
   * that the function's length is 1, as specified.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Array/fromAsync
   * @see https://tc39.es/ecma262/#sec-array.fromasync
   *
   * @param {string|!IArrayLike<?>|!Iterable<?>|!AsyncIterable<?>} asyncItems
   *     An async iterable, iterable, or array-like.
   * @return {!Promise<!Array<?>>}
   * @suppress {reportUnknownTypes}
   */
  var fromAsync = function(asyncItems) {
    // Function to call on each value. Its results are awaited.
    var mapFn = arguments[1];
    // Object to use as 'this' when calling mapFn.
    var thisArg = arguments[2];
    // The executor runs synchronously, like the start of an async function,
    // and an exception thrown from it rejects the returned Promise.
    return new Promise(function(resolve, reject) {
      if (mapFn !== undefined && typeof mapFn != 'function') {
        throw new TypeError('Array.fromAsync: mapfn is not a function');
      }
      if (asyncItems == null) {
        throw new TypeError(
            'Array.fromAsync requires an iterable or array-like object');
      }
      var items = /** @type {?} */ (asyncItems);
      var result = [];
      var k = 0;

      /**
       * Appends a mapped value to the result and signals that iteration should
       * continue.
       *
       * @param {?} mappedValue
       * @return {boolean}
       */
      var pushMappedValue = function(mappedValue) {
        result.push(mappedValue);
        return false;
      };

      /**
       * Awaits the result of mapFn, if any, and appends it to the result.
       *
       * @param {?} value
       * @param {(function(?): ?)=} onMapError Called with the error if mapFn
       *     throws or its result rejects.
       * @return {boolean|!Promise<boolean>} false, as iteration is not done.
       */
      var addValue = function(value, onMapError) {
        if (!mapFn) {
          result.push(value);
          return false;
        }
        try {
          return Promise.resolve(mapFn.call(thisArg, value, k))
              .then(pushMappedValue, onMapError);
        } catch (error) {
          if (onMapError) return onMapError(error);
          throw error;
        }
      };

      /**
       * Runs `step` for k = 0, 1, 2, ... until it returns (a Promise for)
       * true, then resolves with the result. Rejects if any step fails.
       *
       * @param {function(): (boolean|!Promise<boolean>)} step
       */
      var loop = function(step) {
        /** @param {boolean} done */
        var onStep = function(done) {
          if (done) {
            resolve(result);
          } else {
            k++;
            iterate();
          }
        };
        var iterate = function() {
          var stepResult;
          try {
            stepResult = step();
          } catch (error) {
            reject(error);
            return;
          }
          if (stepResult === true) {
            resolve(result);
            return;
          }
          Promise.resolve(stepResult).then(onStep, reject);
        };
        iterate();
      };

      var iterator;
      var nextMethod;
      var asyncIteratorMethod = getMethod(items, Symbol.asyncIterator);
      if (asyncIteratorMethod !== undefined) {
        iterator = $jscomp.checkIsObject(asyncIteratorMethod.call(items));
        nextMethod = iterator.next;

        /**
         * Implements AsyncIteratorClose(iterator, throwCompletion).
         *
         * @param {?} error
         * @return {?} Rejects with error after awaiting iterator.return(), if
         *     it exists.
         */
        var closeAsyncIterator = function(error) {
          try {
            var returnMethod = iterator['return'];
            if (returnMethod != null) {
              var rethrow = function() {
                throw error;
              };
              return Promise.resolve(returnMethod.call(iterator))
                  .then(rethrow, rethrow);
            }
          } catch (ignored) {
            // The original error takes precedence.
          }
          throw error;
        };

        /**
         * @param {?} iterResult
         * @return {boolean|!Promise<boolean>}
         */
        var onAsyncNext = function(iterResult) {
          $jscomp.checkIsObject(iterResult);
          if (iterResult.done) return true;
          // Unlike the other cases, values from an async iterator are
          // not awaited unless there is a mapFn.
          return addValue(iterResult.value, closeAsyncIterator);
        };

        loop(function() {
          return Promise.resolve(nextMethod.call(iterator)).then(onAsyncNext);
        });
        return;
      }

      var syncIteratorMethod = getMethod(items, Symbol.iterator);
      if (syncIteratorMethod !== undefined) {
        iterator = $jscomp.checkIsObject(syncIteratorMethod.call(items));
        nextMethod = iterator.next;

        /**
         * Implements IteratorClose(iterator, throwCompletion), ignoring any
         * error from iterator.return().
         */
        var closeSyncIterator = function() {
          try {
            var returnMethod = iterator['return'];
            if (returnMethod != null) returnMethod.call(iterator);
          } catch (ignored) {
            // The original error takes precedence.
          }
        };

        var syncDone = false;

        /**
         * @param {?} error
         * @return {?}
         */
        var onSyncError = function(error) {
          if (!syncDone) closeSyncIterator();
          throw error;
        };

        /**
         * @param {?} awaitedValue
         * @return {boolean|!Promise<boolean>}
         */
        var onSyncValue = function(awaitedValue) {
          if (syncDone) return true;
          return addValue(awaitedValue, onSyncError);
        };

        // Behaves like iterating over CreateAsyncFromSyncIterator(iterator),
        // which awaits each value.
        loop(function() {
          var iterResult = $jscomp.checkIsObject(nextMethod.call(iterator));
          syncDone = !!iterResult.done;
          return Promise.resolve(iterResult.value)
              .then(onSyncValue, onSyncError);
        });
        return;
      }

      // Neither async iterable nor iterable, so treat it as array-like.
      var arrayLike = Object(items);
      var len = +arrayLike.length;
      // Implements ToLength.
      len = len > 0 ? Math.min(Math.floor(len), 9007199254740991) : 0;

      loop(function() {
        if (k >= len) return true;
        return Promise.resolve(arrayLike[k]).then(addValue);
      });
    });
  };

  return fromAsync;
}, 'es_next', 'es3');
