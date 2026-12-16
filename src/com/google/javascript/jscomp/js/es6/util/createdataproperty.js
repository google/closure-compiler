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
 * @fileoverview Runtime support for transpiled computed properties.
 * @suppress {uselessCode}
 */
'require base';
'require util/defineproperty';

/**
 * Defines a computed property on an object literal that is being transpiled.
 *
 * Per ECMA-262 PropertyDefinitionEvaluation, a computed property creates an
 * own data property (CreateDataPropertyOrThrow). A plain `obj[key] = value`
 * assignment instead invokes setters or fails on read-only properties, so
 * `{[key]: value}` with key `"__proto__"` would mutate the prototype, and a key
 * matching an own accessor on the literal would invoke its setter or fail if
 * getter-only. Primitive string and symbol keys absent from `obj` use a plain
 * assignment (note: this assumes `obj`'s prototype is not a `Proxy` with a
 * `has` or `set` trap); object keys and other values go directly to
 * `$jscomp.defineProperty` so ToPropertyKey runs at most once.
 *
 * @param {!Object} obj The object literal under construction.
 * @param {*} key The computed property key.
 * @param {*} value The property value.
 * @return {!Object} The object literal under construction.
 * @noinline Prevent inlining so RemoveUnusedCode can drop dead calls on unused
 *     object literals.
 */
$jscomp.createDataProperty = function(obj, key, value) {
  if ((typeof key == 'string' || typeof key == 'symbol') && !(key in obj)) {
    obj[key] = value;
  } else {
    $jscomp.defineProperty(obj, /** @type {string|symbol} */ (key), {
      value: value,
      enumerable: true,
      configurable: true,
      writable: true
    });
  }
  return obj;
};
