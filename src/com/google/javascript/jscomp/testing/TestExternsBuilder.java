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

package com.google.javascript.jscomp.testing;

import com.google.common.base.Joiner;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.javascript.jscomp.SourceFile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds a string containing standard externs definitions for use in testing.
 *
 * <p>The externs in this file are intentionally far from complete. Please use the actual externs
 * definitions (es3.js, etc.) as a model when you need to add something for a test case.
 */
public class TestExternsBuilder {

  // Closure definitions that are not technically externs but serve a similar purpose.
  private static final String CLOSURE_EXTERNS =
      """
      /** @const */ var goog = {};
      goog.module = function(ns) {};
      goog.module.declareLegacyNamespace = function() {};
      goog.module.preventModuleExportSealing = function() {};
      /** @return {?} */
      goog.module.get = function(ns) {};
      goog.provide = function(ns) {};
      /** @return {?} */
      goog.require = function(ns) {};
      /** @return {?} */
      goog.requireType = function(ns) {};
      goog.requireDynamic = function(ns) {};
      goog.loadModule = function(ns) {};
      /** @return {?} */
      goog.forwardDeclare = function(ns) {};
      goog.setTestOnly = function() {};
      goog.scope = function(fn) {};
      goog.declareModuleId = function(ns) {};
      /**
       * @param {string} name
       * @param {T} defaultValue
       * @return {T}
       * @template T
       */
      goog.define = function(name, defaultValue) {};
      goog.exportSymbol = function(publicName, symbol) {};
      goog.inherits = function(childCtor, parentCtor) {
        childCtor.superClass_ = parentCtor.prototype;
      };
      goog.getMsg = function(str) {};
      /**
       * @param {T} symbol
       * @return {T|undefined}
       * @template T
       * @noinline
       */
      goog.weakUsage = function(symbol) {};
      """;

  /**
   * There are some rare cases where we want to use the closure externs defined above as if they
   * were sources.
   *
   * <p>Using this method avoids the automatic addition of the `@fileoverview` comment containing
   * `@externs`, which forces the compiler to treat the code as externs definitions.
   */
  public static String getClosureExternsAsSource() {
    return CLOSURE_EXTERNS;
  }

  // Runtime library stubs that are not technically externs but serve a similar purpose.
  private static final String JSCOMP_LIBRARIES =
      """
      /** @const */
      var $jscomp = {};
      /**
       * @param {function(new: ?)} subclass
       * @param {function(new: ?)} superclass
       */
      $jscomp.inherits = function(subclass, superclass) {};
      /**
       * @param {!Iterable<T>} iterable
       * @return {!Array<T>}
       * @template T
       */
      $jscomp.arrayFromIterable = function(iterable) {};
      /**
       * @param {string|!Iterable<T>|!IteratorLike<T>|!Arguments} iterable
       * @return {!Iterator<T>}
       * @template T
       */
      $jscomp.makeIterator = function(iterable) {};
      $jscomp.makeAsyncIterator = function(asyncIterable) {};
      /**
       * @param {?} iterator
       * @param {?} iterResult
       * @return {void}
       */
      $jscomp.iteratorClose = function(iterator, iterResult) {};
      /**
       * @param {!IteratorLike<T>} iterator
       * @return {!Array<T>}
       * @template T
       */
      $jscomp.arrayFromIterator = function(iterator) {};
      /**
       * @param {function(): !Generator<?>} generatorFunction
       * @return {!Promise<?>}
       */
      $jscomp.asyncExecutePromiseGeneratorFunction = function(generatorFunction) {};
      /**
       * @param {!Object} target
       * @param {...?Object} var_args
       * @return {!Object}
       */
      $jscomp.assign = function(target, var_args) {};
      /**
       * @param {!Object} target
       * @param {*} propertyKey
       * @param {*} propertyValue
       * @return {!Object}
       */
      $jscomp.createDataProperty = function(target, propertyKey, propertyValue) {};
      /**
      * @type {!Global}
      */
      var globalThis;
      /** @type {!Global} */
      $jscomp.global = globalThis;
      /** @const {typeof Reflect.construct} */
      $jscomp.construct = Reflect.construct;
      /** @constructor */
      $jscomp.AsyncGeneratorWrapper = function(generator) {};
      /** @constructor */
      $jscomp.AsyncGeneratorWrapper$ActionRecord = function(action, value) {};
      /** @enum {number} */
      $jscomp.AsyncGeneratorWrapper$ActionEnum = {
        YIELD_VALUE: 0,
        YIELD_STAR: 1,
        AWAIT_VALUE: 2,
      };\
      """;

  private static final String BIGINT_EXTERNS =
      """
      /**
       * @constructor
       * @param {bigint|number|string} arg
       * @return {bigint}
       */
      function BigInt(arg) {}

      /**
       * @this {BigInt|bigint}
       * @param {number} width
       * @param {bigint} bigint
       * @return {bigint}
       */
      BigInt.asIntN = function(width, bigint) {};

      /**
       * @this {BigInt|bigint}
       * @param {number} width
       * @param {bigint} bigint
       * @return {bigint}
       */
      BigInt.asUintN = function(width, bigint) {};

      /**
       * @param {string|Array<string>=} locales
       * @param {?Object=} options
       * @return {string}
       */
      BigInt.prototype.toLocaleString = function(locales, options) {};

      /**
       * @this {BigInt|bigint}
       * @param {number=} radix
       * @return {string}
       */
      BigInt.prototype.toString = function(radix) {};

      /**
       * @return {bigint}
       */
      BigInt.prototype.valueOf = function() {};
      """;

  private static final String NUMBER_EXTERNS =
      """
      /**
       * @constructor
       * @param {*=} arg
       * @return {number}
       */
      function Number(arg) {}

      /**
       * @this {Number|number}
       * @param {number=} radix
       * @return {string}
       */
      Number.prototype.toString = function(radix) {};

      /**
       * @return {number}
       */
      Number.prototype.valueOf = function() {};
      """;

  private static final String UINT8ARRAY_EXTERNS =
      """
      /**
       * @constructor
       * @implements {IArrayLike<number>}
       * @param {*=} arg
       * @param {number=} opt_byteOffset
       * @param {number=} opt_length
       */
      function Uint8Array(arg, opt_byteOffset, opt_length) {}

      /** @type {number} */
      Uint8Array.prototype.length;

      /**
       * @param {number=} begin
       * @param {number=} end
       * @return {!Uint8Array}
       * @nosideeffects
       */
      Uint8Array.prototype.slice = function(begin, end) {};

      /**
       * @param {number} searchElement
       * @param {number=} opt_fromIndex
       * @return {number}
       * @nosideeffects
       */
      Uint8Array.prototype.indexOf = function(searchElement, opt_fromIndex) {};

      /**
       * @param {number} searchElement
       * @param {number=} opt_fromIndex
       * @return {boolean}
       * @nosideeffects
       */
      Uint8Array.prototype.includes = function(searchElement, opt_fromIndex) {};
      """;

  private static final String ARRAYBUFFER_EXTERNS =
      """
      /**
       * @constructor
       * @param {number} length
       */
      function ArrayBuffer(length) {}

      /** @type {number} */
      ArrayBuffer.prototype.byteLength;

      /**
       * @param {number=} begin
       * @param {number=} end
       * @return {!ArrayBuffer}
       * @nosideeffects
       */
      ArrayBuffer.prototype.slice = function(begin, end) {};
      """;

  private static final String ITERABLE_EXTERNS =
      """
      // Symbol is needed for Symbol.iterator
      /**
       * @constructor
       * @param {*=} opt_description
       * @return {symbol}
       * @nosideeffects
       */
      function Symbol(opt_description) {}

      /** @const {!symbol} */ Symbol.iterator;

      /**
       * @record
       * @template TYield
       */
      function IIterableResult() {};
      /** @type {boolean} */
      IIterableResult.prototype.done;
      /** @type {TYield} */
      IIterableResult.prototype.value;

      /**
       * @record
       * @template T, TReturn, TNext
       */
      function IteratorLike() {}
      /**
       * @param {T=} value
       * @return {!IIterableResult<T>}
       */
      IteratorLike.prototype.next;
      /**
       * @type {((function(T=): !IIterableResult<T>)|undefined)}
       */
      IteratorLike.prototype.return;
      /**
       * @type {((function(?=): !IIterableResult<T>)|undefined)}
       */
      IteratorLike.prototype.throw;

      /**
       * @interface
       * @template T, TReturn, TNext
       */
      function Iterable() {}

      /**
       * @return {!IteratorLike<T, ?, *>}
       * @suppress {externsValidation}
       */
      Iterable.prototype[Symbol.iterator] = function() {};

      /**
       * @interface
       * @extends {IteratorLike<T, ?, *>}
       * @extends {Iterable<T, ?, *>}
       * @template T, TReturn, TNext
       */
      function IteratorIterable() {}

      /**
       * @constructor
       * @abstract
       * @implements {IteratorIterable<T, TReturn, TNext>}
       * @template T, TReturn, TNext
       * @return {?}
       */
      function Iterator() {}
      /**
       * @param {string|!Iterable<T>|!IteratorLike<T>} iterable
       * @return {!Iterator<T>}
       * @template T
       */
      Iterator.from = function(iterable) {};
      /**
       * @override
       * @param {?=} value
       * @return {!IIterableResult<T>}
       */
      Iterator.prototype.next;
      /**
       * @override
       * @type {((function(T=): !IIterableResult<T>)|undefined)}
       */
      Iterator.prototype.return;
      /**
       * @override
       * @type {((function(?=): !IIterableResult<T>)|undefined)}
       */
      Iterator.prototype.throw;
      /**
       * @override
       * @return {!Iterator<T, TReturn, TNext>}
       * @suppress {externsValidation}
       */
      Iterator.prototype[Symbol.iterator] = function() {};
      /**
       * @template U
       * @param {function(T, number): U} mapperFn
       * @return {!Iterator<U>}
       */
      Iterator.prototype.map;
      /**
       * @param {function(T, number): *} filtererFn
       * @return {!Iterator<T>}
       */
      Iterator.prototype.filter;
      /**
       * @param {number} limit
       * @return {!Iterator<T>}
       */
      Iterator.prototype.take;
      /**
       * @param {number} limit
       * @return {!Iterator<T>}
       */
      Iterator.prototype.drop;
      /**
       * @template U
       * @param {function(T, number): (!Iterable<U>|!IteratorLike<U>|!Iterator<U>)} mapperFn
       * @return {!Iterator<U>}
       */
      Iterator.prototype.flatMap;
      /**
       * @template U
       * @param {function(U, T, number): U} reducerFn
       * @param {U=} initialValue
       * @return {U}
       */
      Iterator.prototype.reduce;
      /**
       * @return {!Array<T>}
       */
      Iterator.prototype.toArray;
      /**
       * @param {function(T, number): *} callbackFn
       * @return {void}
       */
      Iterator.prototype.forEach;
      /**
       * @param {function(T, number): *} predicate
       * @return {boolean}
       */
      Iterator.prototype.some;
      /**
       * @param {function(T, number): *} predicate
       * @return {boolean}
       */
      Iterator.prototype.every;
      /**
       * @param {function(T, number): *} predicate
       * @return {T|undefined}
       */
      Iterator.prototype.find;

      /**
       * @constructor
       * @abstract
       * @extends {Iterator<T, ?, *>}
       * @template T, TReturn, TNext
       * @return {?} Needed because parseTestCode treats synthetic externs as
       *     non-extern code and infers void return for empty function bodies.
       */
      function Generator() {}
      /**
       * @param {?=} opt_value
       * @return {!IIterableResult<T>}
       * @override
       */
      Generator.prototype.next = function(opt_value) {};
      /**
       * @override
       * @param {T=} value
       * @return {!IIterableResult<T>}
       */
      Generator.prototype.return = function(value) {};
      /**
       * @override
       * @param {?=} exception
       * @return {!IIterableResult<T>}
       */
      Generator.prototype.throw = function(exception) {};
      """;

  private static final String STRING_EXTERNS =
      """
      /**
       * @constructor
       * @implements {Iterable<string>}
       * @param {*=} arg
       * @return {string}
       */
      function String(arg) {}
      /** @override @return {!Iterator<string>} */
      String.prototype[Symbol.iterator] = function() {};
      /** @type {number} */
      String.prototype.length;
      /**
       * @this {!String|string}
       * @param {number=} begin
       * @param {number=} end
       * @return {string}
       */
      String.prototype.slice = function(begin, end) {};
      /**
       * @this {!String|string}
       * @param {*=} opt_separator
       * @param {number=} opt_limit
       * @return {!Array<string>}
       */
      String.prototype.split = function(opt_separator, opt_limit) {};
      /**
       * @this {!String|string}
       * @param {string} search_string
       * @param {number=} opt_position
       * @return {boolean}
       * @nosideeffects
       */
      String.prototype.startsWith = function(search_string, opt_position) {};
      /**
       * @this {!String|string}
       * @param {?} regex
       * @param {?} str
       * @param {string=} opt_flags
       * @return {string}
       */
      String.prototype.replace = function(regex, str, opt_flags) {};
      /**
       * @this {!String|string}
       * @param {number} index
       * @return {string}
       */
      String.prototype.charAt = function(index) {};
      /**
       * @this {!String|string}
       * @param {...*} var_args
       * @return {string}
       */
      String.prototype.concat = function(var_args) {};
      /**
       * @this {!String|string}
       * @param {*} regexp
       * @return {!Array<string>}
       */
      String.prototype.match = function(regexp) {};
      /**
       * @this {!String|string}
       * @return {string}
       */
      String.prototype.toLowerCase = function() {};
      /**
       * @param {number} count
       * @this {!String|string}
       * @return {string}
       * @nosideeffects
       */
      String.prototype.repeat = function(count) {};
      /**
       * @param {string} searchString
       * @param {number=} position
       * @return {boolean}
       * @nosideeffects
       */
      String.prototype.includes = function(searchString, position) {};
      /**
       * @this {!String|string}
       * @param {string|null} searchValue
       * @param {(number|null)=} fromIndex
       * @return {number}
       */
      String.prototype.indexOf = function(searchValue, fromIndex) {};
      """;
  private static final String FUNCTION_EXTERNS =
      """
      /**
       * @constructor
       * @param {...*} var_args
       */
      function Function(var_args) {}
      /** @type {!Function} */ Function.prototype.apply;
      /** @type {!Function} */ Function.prototype.bind;
      /** @type {!Function} */ Function.prototype.call;
      /** @type {number} */
      Function.prototype.length;
      /** @type {string} */
      Function.prototype.name;
      """;
  private static final String OBJECT_EXTERNS =
      """
      /**
       * @record
       * @template THIS
       */
      function ObjectPropertyDescriptor() {}
      /** @type {(*|undefined)} */
      ObjectPropertyDescriptor.prototype.value;
      /** @type {(function(this: THIS):?)|undefined} */
      ObjectPropertyDescriptor.prototype.get;

      /** @type {(function(this: THIS, ?):void)|undefined} */
      ObjectPropertyDescriptor.prototype.set;

      /** @type {boolean|undefined} */
      ObjectPropertyDescriptor.prototype.writable;

      /** @type {boolean|undefined} */
      ObjectPropertyDescriptor.prototype.enumerable;

      /** @type {boolean|undefined} */
      ObjectPropertyDescriptor.prototype.configurable;

      /**
       * @constructor
       * @param {*=} opt_value
       * @return {!Object}
       * @template K,V
       */
      function Object(opt_value) {}

      /** @type {?Object} */ Object.prototype.__proto__;
      /** @return {string} */
      Object.prototype.toString = function() {};
      /**
       * @param {*} propertyName
       * @return {boolean}
       */
      Object.prototype.hasOwnProperty = function(propertyName) {};
      /** @type {?Function} */ Object.prototype.constructor;
      /** @return {*} */
      Object.prototype.valueOf = function() {};
      /**
       * @param {!Object} obj
       * @param {string} prop
       * @return {!ObjectPropertyDescriptor|undefined}
       * @nosideeffects
       */
      Object.getOwnPropertyDescriptor = function(obj, prop) {};
      /**
       * @param {!Object} obj
       * @param {string | symbol} prop
       * @param {!ObjectPropertyDescriptor} descriptor
       * @return {!Object}
       */
      Object.defineProperty = function(obj, prop, descriptor) {};

      /**
       * @template T
       * @param {T} obj
       * @param {!Object<string|symbol, !ObjectPropertyDescriptor<T>>} props
       * @return {T}
       */
      Object.defineProperties = function(obj, props) {};

      /**
       * @param {?Object} proto
       * @param {?Object=} opt_properties
       * @return {!Object}
       */
      Object.create = function(proto, opt_properties) {};
      /**
       * @param {!Object} obj
       * @param {?} proto
       * @return {!Object}
       */
      Object.setPrototypeOf = function(obj, proto) {};
      /**
       * @param {!Object} obj
       * @return {?Object}
       * @nosideeffects
       */
      Object.getPrototypeOf = function(obj) {};

      /**
       * @param {!Object} target
       * @param {...(Object|null|undefined)} var_args
       * @return {!Object}
       */
      Object.assign = function(target, var_args) {};

      /**
       * @param {T} obj
       * @return {T}
       * @template T
       */
      Object.seal = function(obj) {}
      """;

  private static final String REFLECT_EXTERNS =
      """
      /** @const */
      var Reflect = {}

      /**
       * @param {function(new: ?, ...?)} targetConstructorFn
       * @param {!Array<?>} argList
       * @param {function(new: TARGET, ...?)=} opt_newTargetConstructorFn
       * @return {TARGET}
       * @template TARGET
       * @nosideeffects
       */
      Reflect.construct = function(
          targetConstructorFn, argList, opt_newTargetConstructorFn) {};

      /**
       * @param {!Object} target
       * @param {?Object} proto
       * @return {boolean}
       */
      Reflect.setPrototypeOf = function(target, proto) {};
      """;

  private static final String ARRAY_EXTERNS =
      """
      /**
       * @interface
       * @template KEY1, VALUE1
       */
      function IObject() {};

      /**
       * @record
       * @extends IObject<number, VALUE2>
       * @template VALUE2
       */
      function IArrayLike() {};

      /** @type {number} */
      IArrayLike.prototype.length;

      /**
       * @template T
       * @record
       * @extends {IArrayLike<T>}
       * @extends {Iterable<T>}
       */
      function ReadonlyArray(var_args) {}
      /** @type {number} */ ReadonlyArray.prototype.length;
      /**
       * @param {?function(this:S, T, number, !Array<T>): ?} callback
       * @param {S=} opt_thisobj
       * @this {!IArrayLike<T>|string}
       * @template T,S
       * @return {undefined}
       */
      ReadonlyArray.prototype.forEach;
      /**
       * @param {?function(this:S, T, number, !Array<T>): ?} callback
       * @param {S=} opt_thisobj
       * @return {!Array<T>}
       * @this {!IArrayLike<T>|string}
       * @template T,S
       */
      ReadonlyArray.prototype.filter;
      /**
       * @param {...*} var_args
       * @return {!Array<?>}
       * @this {*}
       */
      ReadonlyArray.prototype.concat;
      /**
       * @param {number=} begin Zero-based index at which to begin extraction.
       * @param {number=} end Zero-based index at which to end extraction.  slice
       * extracts up to but not including end.
       * @return {!Array<T>}
       * @this {!IArrayLike<T>|string}
       * @template T
       * @nosideeffects
       */
      ReadonlyArray.prototype.slice;
      /**
       * @param {T} elem
       * @param {number=} fromIndex
       * @return {number}
       * @this {!IArrayLike<T>|string}
       * @template T
       */
      ReadonlyArray.prototype.indexOf = function(elem, fromIndex) {};
      /**
       * @return {!IteratorIterable<T>}
       */
      ReadonlyArray.prototype.values;
      /**
       * @param {T} searchElement
       * @param {number=} fromIndex
       * @return {boolean}
       * @this {!IArrayLike<T>|string}
       * @template T
       * @nosideeffects
       */
      ReadonlyArray.prototype.includes;
      /**
       * @template T
       * @constructor
       * @implements {ReadonlyArray<T>}
       * @implements {IArrayLike<T>}
       * @implements {Iterable<T>}
       * @param {...*} var_args
       * @return {!Array<?>}
       */
      function Array(var_args) {}
      /** @override */
      Array.prototype[Symbol.iterator] = function() {};
      /** @override @type {number} */ Array.prototype.length;
      /**
       * @param {*} arr
       * @return {boolean}
       */
      Array.isArray = function(arr) {};

      /**
       * @param {string|!IArrayLike<T>|!Iterable<T>} arrayLike
       * @param {function(this:S, (string|T), number): R=} mapFn
       * @param {S=} thisObj
       * @return {!Array<R>}
       * @template T,S,R
       */
      Array.from = function(arrayLike, mapFn, thisObj) {}

      /**
       * @param {...T} var_args
       * @return {number} The new length of the array.
       * @this {!IArrayLike<T>}
       * @template T
       * @modifies {this}
       */
      Array.prototype.push = function(var_args) {};
      /**
       * @this {!IArrayLike<T>}
       * @return {T}
       * @template T
       */
      Array.prototype.shift = function() {};
      /**
       * @override
       * @param {?function(this:S, T, number, !Array<T>): ?} callback
       * @param {S=} opt_thisobj
       * @this {!IArrayLike<T>|string}
       * @template T,S
       * @return {undefined}
       */
      Array.prototype.forEach = function(callback, opt_thisobj) {};
      /**
       * @override
       * @param {?function(this:S, T, number, !Array<T>): ?} callback
       * @param {S=} opt_thisobj
       * @return {!Array<T>}
       * @this {!IArrayLike<T>|string}
       * @template T,S
       */
      Array.prototype.filter = function(callback, opt_thisobj) {};
      /**
       * @override
       * @param {...*} var_args
       * @return {!Array<?>}
       * @this {*}
       */
      Array.prototype.concat = function(var_args) {};
      /**
       * @override
       * @param {number=} begin Zero-based index at which to begin extraction.
       * @param {number=} end Zero-based index at which to end extraction.  slice
       * extracts up to but not including end.
       * @return {!Array<T>}
       * @this {!IArrayLike<T>|string}
       * @template T
       * @nosideeffects
       */
      Array.prototype.slice = function(begin, end) {};

      /**
       * @override
       * @return {!IteratorIterable<T>}
       */
      Array.prototype.values;

      /**
       * @override
       * @param {T} searchElement
       * @param {number=} fromIndex
       * @return {boolean}
       * @this {!IArrayLike<T>|string}
       * @template T
       * @nosideeffects
       */
      Array.prototype.includes = function(searchElement, fromIndex) {};

      /**
       * @param {T} elem
       * @param {number=} fromIndex
       * @return {number}
       * @this {!IArrayLike<T>|string}
       * @template T
       * @override
       */
      Array.prototype.indexOf = function(elem, fromIndex) {};
      """;
  private static final String MAP_EXTERNS =
      """
      /**
       * @interface
       * @extends {Iterable<K|V>}
       * @template K, V
       */
      function ReadonlyMap() {}
      /**
       * @return {!IteratorIterable<K|V>}
       */
      ReadonlyMap.prototype.entries = function() {};
      /**
       * @constructor @struct
       * @param {?Iterable<!Array<K|V>>|!Array<!Array<K|V>>=} opt_iterable
       * @implements {ReadonlyMap<K, V>}
       * @template K, V
       */
      function Map(opt_iterable) {}
      /** @override */
      Map.prototype[Symbol.iterator] = function() {};
      /**
       * @override
       * @return {!IteratorIterable<K|V>}
       */
      Map.prototype.entries = function() {};\
      """;

  private static final String ARGUMENTS_EXTERNS =
      """
      /**
       * @constructor
       * @implements {IArrayLike<?>}
       * @implements {Iterable<?>}
       */
      function Arguments() {}

      /** @type {number} */
      Arguments.prototype.length;
      /** @override */
      Arguments.prototype[Symbol.iterator] = function() {};

      /** @type {!Arguments} */
      var arguments;
      """;

  private static final String CONSOLE_EXTERNS =
      """
      /** @constructor */
      function Console() {};

      /**
       * @param {...*} var_args
       * @return {undefined}
       */
      Console.prototype.log = function(var_args) {};

      /** @const {!Console} */
      var console;
      """;

  private static final String ALERT_EXTERNS =
      """
      /**
       * @param {*} message
       * @return {undefined}
       */
      function alert(message) {}
      """;

  private static final String UNDEFINED_EXTERNS =
      """
      /** @type {undefined} */
      var undefined;
      """;

  private static final String INFINITY_EXTERNS =
      """
      /**
       * @type {number}
       * @see http://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Infinity
       * @const
       */
      var Infinity;
      """;

  private static final String NAN_EXTERNS =
      """
      /**
       * @type {number}
       * @see http://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/NaN
       * @const
       */
      var NaN;
      """;

  private static final String PROMISE_EXTERNS =
      """

      /**
       * @typedef {{then: ?}}
       */
      var Thenable;


      /**
       * @interface
       * @template TYPE
       */
      function IThenable() {}


      /**
       * @param {?(function(TYPE):VALUE)=} opt_onFulfilled
       * @param {?(function(*): *)=} opt_onRejected
       * @return {RESULT}
       * @template VALUE
       *
       * @template RESULT := type('IThenable',
       * cond(isUnknown(VALUE), unknown(),
       * mapunion(VALUE, (V) =>
       * cond(isTemplatized(V) && sub(rawTypeOf(V), 'IThenable'),
       * templateTypeOf(V, 0),
       * cond(sub(V, 'Thenable'),
       * unknown(),
       * V)))))
       * =:
       */
      IThenable.prototype.then = function(opt_onFulfilled, opt_onRejected) {};


      /**
       * @param {function(
       * function((TYPE|IThenable<TYPE>|Thenable|null)=),
       * function(*=))} resolver
       * @constructor
       * @implements {IThenable<TYPE>}
       * @template TYPE
       */
      function Promise(resolver) {}


      /**
       * @param {VALUE=} opt_value
       * @return {RESULT}
       * @template VALUE
       * @template RESULT := type('Promise',
       * cond(isUnknown(VALUE), unknown(),
       * mapunion(VALUE, (V) =>
       * cond(isTemplatized(V) && sub(rawTypeOf(V), 'IThenable'),
       * templateTypeOf(V, 0),
       * cond(sub(V, 'Thenable'),
       * unknown(),
       * V)))))
       * =:
       */
      Promise.resolve = function(opt_value) {};


      /**
       * @param {*=} opt_error
       * @return {!Promise<?>}
       */
      Promise.reject = function(opt_error) {};


      /**
       * @param {!Iterable<VALUE>} iterable
       * @return {!Promise<!Array<RESULT>>}
       * @template VALUE
       * @template RESULT := mapunion(VALUE, (V) =>
       * cond(isUnknown(V),
       * unknown(),
       * cond(isTemplatized(V) && sub(rawTypeOf(V), 'IThenable'),
       * templateTypeOf(V, 0),
       * cond(sub(V, 'Thenable'), unknown(), V))))
       * =:
       */
      Promise.all = function(iterable) {};


      /**
       * @param {!Iterable<VALUE>} iterable
       * @return {!Promise<RESULT>}
       * @template VALUE
       * @template RESULT := mapunion(VALUE, (V) =>
       * cond(isUnknown(V),
       * unknown(),
       * cond(isTemplatized(V) && sub(rawTypeOf(V), 'IThenable'),
       * templateTypeOf(V, 0),
       * cond(sub(V, 'Thenable'), unknown(), V))))
       * =:
       */
      Promise.race = function(iterable) {};


      /**
       * @param {?(function(this:void, TYPE):VALUE)=} opt_onFulfilled
       * @param {?(function(this:void, *): *)=} opt_onRejected
       * @return {RESULT}
       * @template VALUE
       *
       * @template RESULT := type('Promise',
       * cond(isUnknown(VALUE), unknown(),
       * mapunion(VALUE, (V) =>
       * cond(isTemplatized(V) && sub(rawTypeOf(V), 'IThenable'),
       * templateTypeOf(V, 0),
       * cond(sub(V, 'Thenable'),
       * unknown(),
       * V)))))
       * =:
       * @override
       */
      Promise.prototype.then = function(opt_onFulfilled, opt_onRejected) {};


      /**
       * @param {function(*): RESULT} onRejected
       * @return {!Promise<RESULT>}
       * @template RESULT
       */
      Promise.prototype.catch = function(onRejected) {};


      /**
       * @param {function()} callback
       * @return {!Promise<TYPE>}
       */
      Promise.prototype.finally = function(callback) {};
      """;

  private static final String I_TEMPLATE_ARRAY_EXTERNS =
      """
      /**
       * @constructor
       * @extends {Array<string>}
       */
      function ITemplateArray() {}\
      """;

  private static final String ASYNC_ITERABLE_EXTERNS =
      """
      /**
       * @const {symbol}
       */
      Symbol.asyncIterator;
      /**
       * @interface
       * @template T, TReturn, TNext
       */
      function AsyncIterator() {}
      /**
       * @param {?=} opt_value
       * @return {!Promise<!IIterableResult<T>>}
       */
      AsyncIterator.prototype.next;
      /**
       * @interface
       * @template T, TReturn, TNext
       */
      function AsyncIterable() {}
      /**
       * @return {!AsyncIterator<T,?,*>}
       */
      AsyncIterable.prototype[Symbol.asyncIterator] = function() {};
      /**
       * @interface
       * @extends {AsyncIterator<T,?,*>}
       * @extends {AsyncIterable<T,?,*>}
       * @template T, TReturn, TNext
       */
      function AsyncIteratorIterable() {}
      /**
       * @interface
       * @extends {AsyncIteratorIterable<T,?,*>}
       * @template T, TReturn, TNext
       */
      function AsyncGenerator() {}
      /**
       * @param {?=} opt_value
       * @return {!Promise<!IIterableResult<T>>}
       * @override
       */
      AsyncGenerator.prototype.next = function(opt_value) {};
      /**
       * @param {T} value
       * @return {!Promise<!IIterableResult<T>>}
       */
      AsyncGenerator.prototype.return = function(value) {};
      /**
       * @param {?} exception
       * @return {!Promise<!IIterableResult<T>>}
       */
      AsyncGenerator.prototype.throw = function(exception) {};\
      """;

  // Test cases that perform transpilation of ES6 classes but use a non-injecting compiler need
  // these definitions.
  private static final String ES6_CLASS_TRANSPILATION_EXTERNS =
      """
      var $jscomp = {};

      /**
       * @param {?} subClass
       * @param {?} superClass
       * @return {?} newClass
       */
      $jscomp.inherits = function(subClass, superClass) {};
      """;

  private static final String MATH_EXTERNS =
      """

      /** @const */
      var Math = {};

      /**
       * @return {number}
       * @nosideeffects
       */
      Math.random = function() {};

      /**
       * @param {number} a
       * @param {number} b
       * @return {number}
       * @nosideeffects
       */
      Math.max = function(a, b) {};

      /**
       * @param {number} a
       * @param {number} b
       * @return {number}
       * @nosideeffects
       */
      Math.min = function(a, b) {};

      /**
       * @param {number} a
       * @param {number} b
       * @return {number}
       * @nosideeffects
       */
      Math.pow = function(a, b) {};
      """;

  private static final String REG_EXP_EXTERNS =
      """
      /**
       * @constructor
       * @param {*=} opt_pattern
       * @param {*=} opt_flags
       * @return {!RegExp}
       * @throws {SyntaxError} if opt_pattern is an invalid pattern.
       */
      function RegExp(opt_pattern, opt_flags) {}
      /**
       * @param {*} str The string to search.
       * @return {?RegExpResult}
       */
      RegExp.prototype.exec = function(str) {};
      /**
       * @constructor
       * @extends {Array<string>}
       */
      var RegExpResult = function() {};
      /** @type {string} */
      RegExp.$1;\
      """;

  private static final String HTML_ELEMENT_EXTERNS =
      """
      /** @constructor */
      function Node() {}
      /** @constructor @extends {Node} */
      function Element() {}
      /** @constructor @extends {Element} */
      function HTMLElement() {}\
      """;

  private static final String POLYMER_EXTERNS =
      """

      /**
       * @param {!Object} init
       * @return {!function(new:HTMLElement)}
       */
      function Polymer(init) {}

      Polymer.ElementMixin = function(mixin) {}

      /** @typedef {!Object} */
      var PolymerElementProperties;

      /** @interface */
      function Polymer_ElementMixin() {}
      /** @type {string} */
      Polymer_ElementMixin.prototype._importPath;

      /**
      * @interface
      * @extends {Polymer_ElementMixin}
      */
      function Polymer_LegacyElementMixin(){}
      /** @type {boolean} */
      Polymer_LegacyElementMixin.prototype.isAttached;
      /**
       * @constructor
       * @extends {HTMLElement}
       * @implements {Polymer_LegacyElementMixin}
       */
      var PolymerElement = function() {};  // Polymer 1

      /** @constructor @extends {HTMLElement} */
      Polymer.Element = function() {};  // Polymer 2
      """;

  private boolean includeBigIntExterns = false;
  private boolean includeNumberExterns = false;
  private boolean includeUint8ArrayExterns = false;
  private boolean includeArrayBufferExterns = false;
  private boolean includeIterableExterns = false;
  private boolean includeStringExterns = false;
  private boolean includeFunctionExterns = false;
  private boolean includeObjectExterns = false;
  private boolean includeArrayExterns = false;
  private boolean includeMapExterns = false;
  private boolean includeArgumentsExterns = false;
  private boolean includeUndefinedExterns = false;
  private boolean includeInfinityExterns = false;
  private boolean includeNaNExterns = false;
  private boolean includeITemplateArrayExterns = false;
  private boolean includeConsoleExterns = false;
  private boolean includeAlertExterns = false;
  private boolean includePromiseExterns = false;
  private boolean includeAsyncIterableExterns = false;
  private boolean includeEs6ClassTranspilationExterns = false;
  private boolean includeReflectExterns = false;
  private boolean includeClosureExterns = false;
  private boolean includeJSCompLibraries = false;
  private boolean includeMathExterns = false;
  private boolean includeRegExpExterns = false;
  private boolean includeHtmlElementExterns = false;
  private boolean includePolymerExterns = false;
  private final List<String> extraExterns = new ArrayList<>();

  @CanIgnoreReturnValue
  public TestExternsBuilder addBigInt() {
    includeBigIntExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addNumber() {
    includeNumberExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addUint8Array() {
    includeUint8ArrayExterns = true;
    addArray(); // Uint8Array implements IArrayLike<number>
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addArrayBuffer() {
    includeArrayBufferExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addIterable() {
    includeIterableExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addString() {
    includeStringExterns = true;
    addIterable(); // String implements Iterable<string>
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addFunction() {
    includeFunctionExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addObject() {
    includeObjectExterns = true;
    addFunction(); // Object.prototype.constructor has type {?Function}
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addArray() {
    includeArrayExterns = true;
    addIterable(); // Array implements Iterable
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addMap() {
    includeMapExterns = true;
    addArray(); // Map requires array for its ctor arg.
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addArguments() {
    includeArgumentsExterns = true;
    addArray(); // Arguments implements IArrayLike
    addIterable(); // Arguments implements Iterable
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addUndefined() {
    includeUndefinedExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addInfinity() {
    includeInfinityExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addNaN() {
    includeNaNExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addITemplateArray() {
    includeITemplateArrayExterns = true;
    addArray(); // ITemplateArray extends Array
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addPromise() {
    includePromiseExterns = true;
    addIterable(); // Promise.all() and Promise.race() need Iterable
    return this;
  }

  /** Adds declaration of `console.log()` */
  @CanIgnoreReturnValue
  public TestExternsBuilder addConsole() {
    includeConsoleExterns = true;
    return this;
  }

  /** Adds declaration of `alert(message)` */
  @CanIgnoreReturnValue
  public TestExternsBuilder addAlert() {
    includeAlertExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addAsyncIterable() {
    includeAsyncIterableExterns = true;
    addIterable(); // IIterableResult + Symbol
    addPromise(); // Promise
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addReflect() {
    includeReflectExterns = true;
    addObject(); // Reflect shares many things in common with Object
    return this;
  }

  /**
   * Externs needed for successful transpilation of ES6 classes without injecting the runtime code.
   *
   * <p>ES6 class transpilation depends on some runtime code that we often don't want to actually
   * generate in test cases, so we use a non-injecting compiler and include these externs
   * definitions to keep the type checker happy.
   */
  @CanIgnoreReturnValue
  public TestExternsBuilder addEs6ClassTranspilationExterns() {
    includeEs6ClassTranspilationExterns = true;
    addFunction(); // need definition of Function.prototype.apply
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addClosureExterns() {
    includeClosureExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addJSCompLibraries() {
    includeJSCompLibraries = true;
    addArguments(); // need definition of Arguments
    addIterable(); // need definition of Iterable and Array
    addReflect(); // need Reflect.construct
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addMath() {
    includeMathExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addRegExp() {
    addArray(); // RegExpResult needs definition of Array
    includeRegExpExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addHtmlElement() {
    includeHtmlElementExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addPolymer() {
    addHtmlElement();
    includePolymerExterns = true;
    return this;
  }

  @CanIgnoreReturnValue
  public TestExternsBuilder addExtra(String... lines) {
    Collections.addAll(extraExterns, lines);
    return this;
  }

  public String build() {
    List<String> externSections = new ArrayList<>();
    externSections.add(
        """
        /**
         * @fileoverview
         * @externs
         */
        """);
    if (includeBigIntExterns) {
      externSections.add(BIGINT_EXTERNS);
    }
    if (includeNumberExterns) {
      externSections.add(NUMBER_EXTERNS);
    }
    if (includeIterableExterns) {
      externSections.add(ITERABLE_EXTERNS);
    }
    if (includeStringExterns) {
      externSections.add(STRING_EXTERNS);
    }
    if (includeFunctionExterns) {
      externSections.add(FUNCTION_EXTERNS);
    }
    if (includeObjectExterns) {
      externSections.add(OBJECT_EXTERNS);
    }
    if (includeArrayExterns) {
      externSections.add(ARRAY_EXTERNS);
    }
    if (includeUint8ArrayExterns) {
      externSections.add(UINT8ARRAY_EXTERNS);
    }
    if (includeArrayBufferExterns) {
      externSections.add(ARRAYBUFFER_EXTERNS);
    }
    if (includeMapExterns) {
      externSections.add(MAP_EXTERNS);
    }
    if (includeReflectExterns) {
      externSections.add(REFLECT_EXTERNS);
    }
    if (includeArgumentsExterns) {
      externSections.add(ARGUMENTS_EXTERNS);
    }
    if (includeUndefinedExterns) {
      externSections.add(UNDEFINED_EXTERNS);
    }
    if (includeInfinityExterns) {
      externSections.add(INFINITY_EXTERNS);
    }
    if (includeNaNExterns) {
      externSections.add(NAN_EXTERNS);
    }
    if (includeITemplateArrayExterns) {
      externSections.add(I_TEMPLATE_ARRAY_EXTERNS);
    }
    if (includeConsoleExterns) {
      externSections.add(CONSOLE_EXTERNS);
    }
    if (includeAlertExterns) {
      externSections.add(ALERT_EXTERNS);
    }
    if (includePromiseExterns) {
      externSections.add(PROMISE_EXTERNS);
    }
    if (includeAsyncIterableExterns) {
      externSections.add(ASYNC_ITERABLE_EXTERNS);
    }
    if (includeMathExterns) {
      externSections.add(MATH_EXTERNS);
    }
    if (includeRegExpExterns) {
      externSections.add(REG_EXP_EXTERNS);
    }
    if (includeEs6ClassTranspilationExterns) {
      externSections.add(ES6_CLASS_TRANSPILATION_EXTERNS);
    }
    if (includeClosureExterns) {
      externSections.add(CLOSURE_EXTERNS);
    }
    if (includeJSCompLibraries) {
      externSections.add(JSCOMP_LIBRARIES);
    }
    if (includeHtmlElementExterns) {
      externSections.add(HTML_ELEMENT_EXTERNS);
    }
    if (includePolymerExterns) {
      externSections.add(POLYMER_EXTERNS);
    }
    externSections.addAll(extraExterns);
    return Joiner.on('\n').join(externSections);
  }

  public SourceFile buildExternsFile(String filePath) {
    String externsString = build();
    return SourceFile.fromCode(filePath, externsString);
  }
}
