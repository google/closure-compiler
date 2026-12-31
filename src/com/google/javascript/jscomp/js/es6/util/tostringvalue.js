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
 * @fileoverview Provides the ToString abstract operation, which a transpiled
 * template literal needs for its substitutions. Concatenating with `+` is not
 * equivalent: it runs ToPrimitive with the default hint and so reaches
 * `valueOf` before `toString`, where ToString uses the string hint and reaches
 * `toString` first.
 *
 * See https://262.ecma-international.org/6.0/#sec-tostring
 *
 * @suppress {uselessCode}
 */
'require base';

/**
 * `String()` is ToString for every value but a symbol, which it describes
 * instead of rejecting, so a symbol keeps going through concatenation to throw
 * the TypeError ToString calls for.
 *
 * @param {*} value
 * @return {string}
 */
$jscomp.toStringValue = function(value) {
  var type = typeof value;
  return type == 'object' || type == 'function' ? String(value) : '' + value;
};
