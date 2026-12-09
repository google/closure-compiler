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
 * @fileoverview Error.isError polyfill.
 * @suppress {uselessCode}
 */
'require util/global';
'require util/polyfill';

$jscomp.polyfill('Error.isError', function(orig) {
  if (orig) return orig;

  /**
   * Error.prototype and the NativeError prototypes are ordinary objects since
   * ES2015, but ES5 engines (and some early ES2015 engines) give them an
   * internal [[Class]] of "Error", so Object.prototype.toString reports them as
   * `[object Error]` too.
   * @const {!Array<!Object>}
   */
  var errorPrototypes = [
    Error.prototype, EvalError.prototype, RangeError.prototype,
    ReferenceError.prototype, SyntaxError.prototype, TypeError.prototype,
    URIError.prototype
  ];

  /**
   * DOMException.prototype, if DOMException exists in this realm.
   * @type {?Object}
   */
  var domExceptionProto = null;

  /**
   * WebIDL brand-checking getter for DOMException.prototype.name, if available.
   * Unlike Error.prototype, DOMException.prototype defines Symbol.toStringTag
   * as "DOMException" in ES2015+ environments, so DOMException.prototype and
   * Object.create(DOMException.prototype) both report `[object DOMException]`.
   * Calling the getter rejects any object without a genuine DOMException
   * internal slot.
   * @type {?Function}
   */
  var domExceptionBrandCheck = null;
  var domExceptionCtor =
      (/** @type {!Object<string, *>} */ ($jscomp.global))['DOMException'];
  if (typeof domExceptionCtor === 'function' ||
      (typeof domExceptionCtor === 'object' && domExceptionCtor !== null)) {
    var domExceptionCtorProto =
        (/** @type {!Object<string, *>} */ (domExceptionCtor))['prototype'];
    if (typeof domExceptionCtorProto === 'object' &&
        domExceptionCtorProto !== null) {
      domExceptionProto = domExceptionCtorProto;
      if (typeof Object.getOwnPropertyDescriptor === 'function') {
        var desc = Object.getOwnPropertyDescriptor(
            /** @type {!Object<string, *>} */ (domExceptionProto), 'name');
        if (desc && typeof desc.get === 'function') {
          domExceptionBrandCheck = desc.get;
        }
      }
    }
  }

  /**
   * Returns whether the given value is a native Error instance.
   *
   * Polyfills the static function Error.isError().
   *
   * The spec checks for an [[ErrorData]] internal slot, which script cannot
   * observe directly. Object.prototype.toString reports `[object Error]` for
   * objects with that slot (including errors from other realms), but not for
   * objects that merely inherit from Error.prototype. Platform DOMException
   * objects also have an [[ErrorData]] slot, so `[object DOMException]` is
   * accepted when it passes a DOMException brand check (or prototype exclusion
   * on pre-WebIDL engines).
   *
   * This is a best-effort approximation: an object whose Symbol.toStringTag is
   * 'Error' is misreported as an error, and an error whose Symbol.toStringTag
   * was overridden is misreported as a non-error.
   *
   * @see https://developer.mozilla.org/en-US/docs/Web/JavaScript/Reference/Global_Objects/Error/isError
   *
   * @param {*} value
   * @return {boolean}
   */
  var isError = function(value) {
    if (!value || typeof value !== 'object') {
      return false;
    }
    var tag;
    try {
      tag = Object.prototype.toString.call(value);
    } catch (e) {
      return false;
    }
    if (tag === '[object DOMException]') {
      if (domExceptionBrandCheck) {
        try {
          domExceptionBrandCheck.call(value);
          return true;
        } catch (e) {
          return false;
        }
      }
      return domExceptionProto !== null && value !== domExceptionProto;
    }
    if (tag !== '[object Error]') {
      return false;
    }
    for (var i = 0; i < errorPrototypes.length; i++) {
      if (value === errorPrototypes[i]) return false;
    }
    return true;
  };

  return isError;
}, 'es_next', 'es3');
