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
 * @fileoverview Polyfills for the ECMAScript 2026 Map and WeakMap upsert
 * methods, getOrInsert and getOrInsertComputed.
 * @suppress {uselessCode}
 */
'require es6/map';
'require es6/weakmap';
'require util/polyfill';

/**
 * Throws a TypeError if `obj` is not a Map.
 * @param {?} obj The object the method is called on.
 * @return {void}
 */
$jscomp.checkIsMapInstance = function(obj) {
  if (!(obj instanceof Map)) {
    throw new TypeError('Method must be called on an instance of Map.');
  }
};

/**
 * Throws a TypeError if `obj` is not a WeakMap or `key` cannot be a WeakMap
 * key.
 *
 * Unlike the spec's CanBeHeldWeakly, this accepts all symbols. Registered
 * symbols are rejected later by WeakMap.prototype.set, which happens after the
 * callback of getOrInsertComputed has run.
 *
 * @param {?} obj The object the method is called on.
 * @param {?} key
 * @return {void}
 */
$jscomp.checkWeakMapInstanceAndKey = function(obj, key) {
  if (!(obj instanceof WeakMap)) {
    throw new TypeError('Method must be called on an instance of WeakMap.');
  }
  var type = typeof key;
  if ((type !== 'object' || key === null) && type !== 'function' &&
      type !== 'symbol') {
    throw new TypeError('Invalid value used as weak map key');
  }
};

$jscomp.polyfill('Map.prototype.getOrInsert', function(orig) {
  if (orig) return orig;

  /**
   * Returns the value for `key`, first setting it to `value` if `key` is not
   * already in the map.
   *
   * Polyfills Map.prototype.getOrInsert().
   * @see https://tc39.es/ecma262/#sec-map.prototype.getorinsert
   *
   * @this {!Map<K, V>}
   * @param {K} key
   * @param {V} value
   * @return {V}
   * @template K, V
   */
  var getOrInsert = function(key, value) {
    $jscomp.checkIsMapInstance(this);
    if (Map.prototype.has.call(this, key)) {
      return Map.prototype.get.call(this, key);
    }
    Map.prototype.set.call(this, key, value);
    return value;
  };

  return getOrInsert;
}, 'es_next', 'es3');

$jscomp.polyfill('Map.prototype.getOrInsertComputed', function(orig) {
  if (orig) return orig;

  /**
   * Returns the value for `key`, first setting it to `callback(key)` if `key`
   * is not already in the map.
   *
   * Polyfills Map.prototype.getOrInsertComputed().
   * @see https://tc39.es/ecma262/#sec-map.prototype.getorinsertcomputed
   *
   * @this {!Map<K, V>}
   * @param {K} key
   * @param {function(K): V} callback
   * @return {V}
   * @template K, V
   */
  var getOrInsertComputed = function(key, callback) {
    $jscomp.checkIsMapInstance(this);
    if (typeof callback !== 'function') {
      throw new TypeError('Callback must be a function.');
    }
    // CanonicalizeKeyedCollectionKey: the callback receives +0 for -0.
    if (key === 0) key = /** @type {K} */ (0);
    if (Map.prototype.has.call(this, key)) {
      return Map.prototype.get.call(this, key);
    }
    var value = callback(key);
    // The callback may have added `key`; set overwrites it in place.
    Map.prototype.set.call(this, key, value);
    return value;
  };

  return getOrInsertComputed;
}, 'es_next', 'es3');

$jscomp.polyfill('WeakMap.prototype.getOrInsert', function(orig) {
  if (orig) return orig;

  /**
   * Returns the value for `key`, first setting it to `value` if `key` is not
   * already in the map.
   *
   * Polyfills WeakMap.prototype.getOrInsert().
   * @see https://tc39.es/ecma262/#sec-weakmap.prototype.getorinsert
   *
   * @this {!WeakMap<K, V>}
   * @param {K} key
   * @param {V} value
   * @return {V}
   * @template K, V
   */
  var getOrInsert = function(key, value) {
    $jscomp.checkWeakMapInstanceAndKey(this, key);
    if (WeakMap.prototype.has.call(this, key)) {
      return WeakMap.prototype.get.call(this, key);
    }
    WeakMap.prototype.set.call(this, key, value);
    return value;
  };

  return getOrInsert;
}, 'es_next', 'es3');

$jscomp.polyfill('WeakMap.prototype.getOrInsertComputed', function(orig) {
  if (orig) return orig;

  /**
   * Returns the value for `key`, first setting it to `callback(key)` if `key`
   * is not already in the map.
   *
   * Polyfills WeakMap.prototype.getOrInsertComputed().
   * @see https://tc39.es/ecma262/#sec-weakmap.prototype.getorinsertcomputed
   *
   * @this {!WeakMap<K, V>}
   * @param {K} key
   * @param {function(K): V} callback
   * @return {V}
   * @template K, V
   */
  var getOrInsertComputed = function(key, callback) {
    $jscomp.checkWeakMapInstanceAndKey(this, key);
    if (typeof callback !== 'function') {
      throw new TypeError('Callback must be a function.');
    }
    if (WeakMap.prototype.has.call(this, key)) {
      return WeakMap.prototype.get.call(this, key);
    }
    var value = callback(key);
    // The callback may have added `key`; set overwrites it.
    WeakMap.prototype.set.call(this, key, value);
    return value;
  };

  return getOrInsertComputed;
}, 'es_next', 'es3');
