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
 * would instead invoke an inherited setter, so `{[key]: value}` with a key of
 * `"__proto__"` would replace the prototype of the new object rather than add a
 * property to it, and a key that names an accessor already defined on the
 * literal would call that accessor. The `in` check keeps the common case a
 * simple assignment.
 *
 * @param {!Object} obj The object literal under construction.
 * @param {?} key The computed property key.
 * @param {?} value The property value.
 * @return {!Object} The object literal under construction.
 */
$jscomp.createDataProperty = function(obj, key, value) {
  if (key in obj) {
    $jscomp.defineProperty(obj, key, {
      value: value,
      enumerable: true,
      configurable: true,
      writable: true
    });
  } else {
    obj[key] = value;
  }
  return obj;
};
