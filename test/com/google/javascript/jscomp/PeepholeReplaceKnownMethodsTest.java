/*
 * Copyright 2011 The Closure Compiler Authors.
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

package com.google.javascript.jscomp;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static com.google.common.collect.Iterables.getOnlyElement;
import static com.google.common.truth.Truth.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.javascript.jscomp.CompilerOptions.LanguageMode;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {#link {@link PeepholeReplaceKnownMethods} */
@RunWith(JUnit4.class)
public final class PeepholeReplaceKnownMethodsTest extends CompilerTestCase {

  private boolean late = true;
  private boolean useTypes = true;

  public PeepholeReplaceKnownMethodsTest() {
    super(
        MINIMAL_EXTERNS
            + """
            /** @type {function(this: Array, ...*): !Array<?>} */ function returnArrayType() {}
            /** @type {function(this: Array, ...*): !Array<?>|string} */ function returnUnionType(){}
            /** @constructor */ function Foo(){}
            /** @type {function(this: Foo, ...*): !Foo} */ Foo.prototype.concat
            var obj = new Foo();
            /**
             * @param {...T} var_args
             * @return {!Array<T>}
             * @template T
             */
            Array.of = function(var_args) {};
            """);
  }

  @Override
  @Before
  public void setUp() throws Exception {
    super.setUp();
    late = true;
    useTypes = true;
    disableTypeCheck();
    enableNormalize();
  }

  @Override
  protected CompilerPass getProcessor(final Compiler compiler) {
    return new PeepholeOptimizationsPass(
        compiler, getName(), new PeepholeReplaceKnownMethods(late, useTypes));
  }

  @Test
  public void testStringIndexOf() {
    fold("x = 'abcdef'.indexOf('g')", "x = -1");
    fold("x = 'abcdef'.indexOf('b')", "x = 1");
    fold("x = 'abcdefbe'.indexOf('b', 2)", "x = 6");
    fold("x = 'abcdef'.indexOf('bcd')", "x = 1");
    fold("x = 'abcdefsdfasdfbcdassd'.indexOf('bcd', 4)", "x = 13");

    fold("x = 'abcdef'.lastIndexOf('b')", "x = 1");
    fold("x = 'abcdefbe'.lastIndexOf('b')", "x = 6");
    fold("x = 'abcdefbe'.lastIndexOf('b', 5)", "x = 1");

    // Both elements must be strings. Don't do anything if either one is not
    // string.
    fold("x = 'abc1def'.indexOf(1)", "x = 3");
    fold("x = 'abcNaNdef'.indexOf(NaN)", "x = 3");
    fold("x = 'abcundefineddef'.indexOf(undefined)", "x = 3");
    fold("x = 'abcnulldef'.indexOf(null)", "x = 3");
    fold("x = 'abctruedef'.indexOf(true)", "x = 3");

    // The following test case fails with JSC_PARSE_ERROR. Hence omitted.
    // foldSame("x = 1.indexOf('bcd');");
    foldSame("x = NaN.indexOf('bcd')");
    foldSame("x = undefined.indexOf('bcd')");
    foldSame("x = null.indexOf('bcd')");
    foldSame("x = true.indexOf('bcd')");
    foldSame("x = false.indexOf('bcd')");

    // Avoid dealing with regex or other types.
    foldSame("x = 'abcdef'.indexOf(/b./)");
    foldSame("x = 'abcdef'.indexOf({a:2})");
    foldSame("x = 'abcdef'.indexOf([1,2])");

    // Template Strings
    foldSame("x = `abcdef`.indexOf('b')");
    foldSame("x = `Hello ${name}`.indexOf('a')");
    foldSame("x = tag `Hello ${name}`.indexOf('a')");
  }

  @Test
  public void testFoldStringIncludes() {
    // Fold String.prototype.includes with Constant Arguments
    // Under ECMA-262 § 22.1.3.8, String.prototype.includes evaluates substring search with position
    // clamping.
    fold("x = 'hello world'.includes('world')", "x = true");
    fold("x = 'foo'.includes('bar')", "x = false");
    fold("x = 'abcdef'.includes('bc')", "x = true");
    fold("x = 'abcdef'.includes('xyz')", "x = false");
    fold("x = 'abc'.includes('')", "x = true");
    fold("x = ''.includes('')", "x = true");

    // Positional search & clamping
    fold("x = 'abc'.includes('a', 1)", "x = false");
    fold("x = 'abc'.includes('b', 1)", "x = true");
    fold("x = 'abc'.includes('c', 2)", "x = true");
    fold("x = 'abcdef'.includes('bc', 1)", "x = true");
    fold("x = 'abcdef'.includes('bc', 2)", "x = false");
    fold("x = 'abc'.includes('a', -5)", "x = true");
    fold("x = 'abc'.includes('a', 10)", "x = false");
    fold("x = 'abcdef'.includes('bc', -5)", "x = true");
    fold("x = 'abcdef'.includes('bc', 100)", "x = false");
    fold("x = 'abc'.includes('', 100)", "x = true");
    foldSame("x = 'abc'.includes('a', NaN)");
    foldSame("x = 'abc'.includes('a', Infinity)");
    foldSame("x = 'abc'.includes('a', -Infinity)");
    fold("x = 'abc'.includes('a', 0.9)", "x = true");
    fold("x = 'abc'.includes('a', 1.1)", "x = false");
    fold("x = 'abc'.includes('a', null)", "x = true");
    fold("x = 'abc'.includes('a', undefined)", "x = true");
    fold("x = 'abc'.includes('a', void 0)", "x = true");
    fold("x = 'abc'.includes('a', -0)", "x = true");
    fold("x = 'abc'.includes('a', +0)", "x = true");
    fold("x = 'abc'.includes('a', +1)", "x = false");

    // Coercions
    fold("x = '123'.includes(2)", "x = true");
    fold("x = 'true'.includes(true)", "x = true");
    fold("x = 'abc1def'.includes(1)", "x = true");
    fold("x = 'abctruedef'.includes(true)", "x = true");
    fold("x = 'abcnulldef'.includes(null)", "x = true");
    fold("x = 'abcundefineddef'.includes(undefined)", "x = true");
    fold("x = 'abcNaNdef'.includes(NaN)", "x = true");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = 'abc'.includes()"); // zero arguments
    foldSame("x = str.includes('a')"); // non-literal receiver
    foldSame("x = 'abc'.includes(y)"); // non-constant argument
    foldSame("x = 'abc'.includes((foo(), 'a'))"); // side-effecting argument
    foldSame("x = 'abc'.includes(/a/)"); // regex argument throws TypeError at runtime (ECMA-262 §
    // 22.1.3.8)
    foldSame("x = 'abcdef'.includes(/bc/)");
    foldSame("x = 'abcdef'.includes('bc', pos)"); // non-constant position
    foldSame("x = 'abcdef'.includes('bc', 1, 2)"); // unexpected extra arguments
    foldSame("x = 'abcdef'.includes({a: 2})");
    foldSame("x = 'abcdef'.includes([1, 2])");
    foldSame("x = 'abc'.includes('a', {valueOf() { return 1; }})");
    foldSame("x = 'abc'.includes('a', '0b1')");
    foldSame("x = 'abc'.includes('a', '1d')");
    foldSame("x = 'abc'.includes('a', {})");
    foldSame("x = tag `Hello ${name}`.includes('a')");
  }

  @Test
  public void testFoldStringStartsWith() {
    // Fold String.prototype.startsWith with Constant Arguments
    // Under ECMA-262 § 22.1.3.24, String.prototype.startsWith evaluates substring prefix matching
    // with position clamping.
    fold("x = 'abcdef'.startsWith('abc')", "x = true");
    fold("x = 'abcdef'.startsWith('def')", "x = false");
    fold("x = 'abcdef'.startsWith('bc')", "x = false");
    fold("x = 'abcdef'.startsWith('')", "x = true");
    fold("x = ''.startsWith('')", "x = true");

    // Positional search & clamping
    fold("x = 'abcdef'.startsWith('bc', 1)", "x = true");
    fold("x = 'abcdef'.startsWith('bc', 2)", "x = false");
    fold("x = 'abcdef'.startsWith('abc', -5)", "x = true");
    fold("x = 'abcdef'.startsWith('', 2)", "x = true");
    fold("x = 'abcdef'.startsWith('bc', 100)", "x = false");
    fold("x = 'abcdef'.startsWith('bc', null)", "x = false");
    fold("x = 'abcdef'.startsWith('abc', null)", "x = true");
    fold("x = 'abcdef'.startsWith('bc', undefined)", "x = false");
    fold("x = 'abcdef'.startsWith('abc', undefined)", "x = true");
    fold("x = 'abcdef'.startsWith('abc', void 0)", "x = true");
    fold("x = 'abcdef'.startsWith('bc', -0)", "x = false");
    fold("x = 'abcdef'.startsWith('abc', -0)", "x = true");
    fold("x = 'abcdef'.startsWith('abc', +0)", "x = true");
    fold("x = 'abcdef'.startsWith('bc', +1)", "x = true");

    // Coercions
    fold("x = '12345'.startsWith(1)", "x = true");
    fold("x = 'true'.startsWith(true)", "x = true");
    fold("x = '1abcdef'.startsWith(1)", "x = true");
    fold("x = 'abc1def'.startsWith(1)", "x = false");
    fold("x = 'trueabcdef'.startsWith(true)", "x = true");
    fold("x = 'abctruedef'.startsWith(true)", "x = false");
    fold("x = 'nullabcdef'.startsWith(null)", "x = true");
    fold("x = 'undefinedabcdef'.startsWith(undefined)", "x = true");
    fold("x = 'NaNabcdef'.startsWith(NaN)", "x = true");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = str.startsWith('a')"); // non-literal receiver
    foldSame("x = 'abc'.startsWith(y)"); // non-constant argument
    foldSame("x = 'abc'.startsWith((foo(), 'a'))"); // side-effecting argument
    foldSame("x = 'abc'.startsWith(/a/)"); // regex argument throws TypeError at runtime (ECMA-262 §
    // 22.1.3.24)
    foldSame("x = 'abcdef'.startsWith(/abc/)");
    foldSame("x = 'abcdef'.startsWith(foo)");
    foldSame("x = 'abcdef'.startsWith('bc', pos)"); // non-constant position
    foldSame("x = 'abcdef'.startsWith('bc', 1, 2)"); // unexpected extra arguments
    foldSame("x = 'abcdef'.startsWith({a: 2})");
    foldSame("x = 'abcdef'.startsWith([1, 2])");
    foldSame("x = 'abcdef'.startsWith('bc', {valueOf() { return 1; }})");
    foldSame("x = 'abcdef'.startsWith('bc', '0b1')");
    foldSame("x = 'abcdef'.startsWith('bc', '1d')");
    foldSame("x = 'abcdef'.startsWith('bc', {})");
    foldSame("x = 'abcdef'.startsWith('abc', NaN)");
    foldSame("x = 'abcdef'.startsWith('abc', Infinity)");
    foldSame("x = 'abcdef'.startsWith('abc', -Infinity)");
    foldSame("x = tag `Hello ${name}`.startsWith('a')");
  }

  @Test
  public void testFoldStringEndsWith() {
    // Fold String.prototype.endsWith with Constant Arguments
    // Under ECMA-262 § 22.1.3.7, String.prototype.endsWith evaluates substring suffix matching with
    // endPosition clamping.
    fold("x = 'abcdef'.endsWith('def')", "x = true");
    fold("x = 'abcdef'.endsWith('abc')", "x = false");
    fold("x = 'abcdef'.endsWith('de')", "x = false");
    fold("x = 'abcdef'.endsWith('')", "x = true");
    fold("x = ''.endsWith('')", "x = true");

    // Positional search & clamping
    fold("x = 'abcdef'.endsWith('abc', 3)", "x = true");
    fold("x = 'abcdef'.endsWith('bcd', 4)", "x = true");
    fold("x = 'abcdef'.endsWith('de', 5)", "x = true");
    fold("x = 'abcdef'.endsWith('def', 100)", "x = true");
    fold("x = 'abcdef'.endsWith('', -5)", "x = true");
    fold("x = 'abcdef'.endsWith('a', -5)", "x = false");
    fold("x = 'abcdef'.endsWith('def', undefined)", "x = true");
    fold("x = 'abcdef'.endsWith('def', void 0)", "x = true");
    fold("x = 'abcdef'.endsWith('def', null)", "x = false");
    fold("x = 'abcdef'.endsWith('', null)", "x = true");
    fold("x = 'abcdef'.endsWith('def', -0)", "x = false");
    fold("x = 'abcdef'.endsWith('', -0)", "x = true");
    fold("x = 'abcdef'.endsWith('def', +0)", "x = false");
    fold("x = 'abcdef'.endsWith('de', +5)", "x = true");

    // Coercions
    fold("x = '12345'.endsWith(5)", "x = true");
    fold("x = 'true'.endsWith(true)", "x = true");
    fold("x = 'abcdef1'.endsWith(1)", "x = true");
    fold("x = '1abcdef'.endsWith(1)", "x = false");
    fold("x = 'abcdeftrue'.endsWith(true)", "x = true");
    fold("x = 'trueabcdef'.endsWith(true)", "x = false");
    fold("x = 'abcdefnull'.endsWith(null)", "x = true");
    fold("x = 'abcdefundefined'.endsWith(undefined)", "x = true");
    fold("x = 'abcdefNaN'.endsWith(NaN)", "x = true");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = str.endsWith('a')"); // non-literal receiver
    foldSame("x = 'abc'.endsWith(y)"); // non-constant argument
    foldSame("x = 'abc'.endsWith((foo(), 'a'))"); // side-effecting argument
    foldSame("x = 'abc'.endsWith(/def/)"); // regex argument throws TypeError at runtime (ECMA-262 §
    // 22.1.3.7)
    foldSame("x = 'abcdef'.endsWith(/def/)");
    foldSame("x = 'abcdef'.endsWith(foo)");
    foldSame("x = 'abcdef'.endsWith('de', pos)"); // non-constant endPosition
    foldSame("x = 'abcdef'.endsWith('de', 5, 2)"); // unexpected extra arguments
    foldSame("x = 'abcdef'.endsWith({a: 2})");
    foldSame("x = 'abcdef'.endsWith([1, 2])");
    foldSame("x = 'abcdef'.endsWith('de', {valueOf() { return 5; }})");
    foldSame("x = 'abcdef'.endsWith('de', '0b101')");
    foldSame("x = 'abcdef'.endsWith('de', '5d')");
    foldSame("x = 'abcdef'.endsWith('de', {})");
    foldSame("x = 'abcdef'.endsWith('def', NaN)");
    foldSame("x = 'abcdef'.endsWith('def', Infinity)");
    foldSame("x = 'abcdef'.endsWith('def', -Infinity)");
    foldSame("x = tag `Hello ${name}`.endsWith('a')");
  }

  @Test
  public void testFoldStringTrimStart() {
    // Fold String.prototype.trimStart / trimLeft with Constant Arguments
    // Under ECMA-262 § 22.1.3.34 (trimStart) and Annex § B.2.2.15 (trimLeft), leading WhiteSpace
    // and LineTerminator characters are removed.
    fold("x = '   foo   '.trimStart()", "x = 'foo   '");
    fold("x = '   foo   '.trimLeft()", "x = 'foo   '");
    fold("x = 'foo   '.trimStart()", "x = 'foo   '");
    fold("x = 'foo   '.trimLeft()", "x = 'foo   '");
    fold("x = ''.trimStart()", "x = ''");
    fold("x = ''.trimLeft()", "x = ''");
    fold("x = '   '.trimStart()", "x = ''");
    fold("x = '   '.trimLeft()", "x = ''");
    fold("x = '\\uFEFF\\u00A0\\t\\n foo \\t\\n'.trimStart()", "x = 'foo \\t\\n'");
    fold("x = '\\uFEFF\\u00A0\\t\\n foo \\t\\n'.trimLeft()", "x = 'foo \\t\\n'");
    fold(
        "x = '\\u1680\\u2000\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000foo \\t'.trimStart()",
        "x = 'foo \\t'");
    fold(
        "x = '\\u1680\\u2000\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000foo \\t'.trimLeft()",
        "x = 'foo \\t'");
    fold("x = '\\u0085x'.trimStart()", "x = '\\u0085x'");
    fold("x = '\\u0085x'.trimLeft()", "x = '\\u0085x'");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = str.trimStart()"); // non-literal receiver
    foldSame("x = str.trimLeft()");
    foldSame("x = '   foo   '.trimStart(1)"); // unexpected extra arguments
    foldSame("x = '   foo   '.trimLeft(1)");
    foldSame("x = '   foo   '.trimStart(foo())"); // side-effecting argument
    foldSame("x = '   foo   '.trimLeft(foo())");
    foldSame("x = tag `   foo   `.trimStart()");
    foldSame("x = tag `   foo   `.trimLeft()");
  }

  @Test
  public void testFoldStringTrimEnd() {
    // Fold String.prototype.trimEnd / trimRight with Constant Arguments
    // Under ECMA-262 § 22.1.3.33 (trimEnd) and Annex § B.2.2.16 (trimRight), trailing WhiteSpace
    // and LineTerminator characters are removed.
    fold("x = '   foo   '.trimEnd()", "x = '   foo'");
    fold("x = '   foo   '.trimRight()", "x = '   foo'");
    fold("x = '   foo'.trimEnd()", "x = '   foo'");
    fold("x = '   foo'.trimRight()", "x = '   foo'");
    fold("x = ''.trimEnd()", "x = ''");
    fold("x = ''.trimRight()", "x = ''");
    fold("x = '   '.trimEnd()", "x = ''");
    fold("x = '   '.trimRight()", "x = ''");
    fold("x = '\\t\\n foo \\uFEFF\\u00A0\\t\\n'.trimEnd()", "x = '\\t\\n foo'");
    fold("x = '\\t\\n foo \\uFEFF\\u00A0\\t\\n'.trimRight()", "x = '\\t\\n foo'");
    fold(
        "x = '\\t foo\\u1680\\u2000\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000'.trimEnd()",
        "x = '\\t foo'");
    fold(
        "x = '\\t foo\\u1680\\u2000\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000'.trimRight()",
        "x = '\\t foo'");
    fold("x = 'x\\u0085'.trimEnd()", "x = 'x\\u0085'");
    fold("x = 'x\\u0085'.trimRight()", "x = 'x\\u0085'");
    fold("x = 'abc \\u0085'.trimEnd()", "x = 'abc \\u0085'");
    fold("x = 'abc \\u0085'.trimRight()", "x = 'abc \\u0085'");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = str.trimEnd()"); // non-literal receiver
    foldSame("x = str.trimRight()");
    foldSame("x = '   foo   '.trimEnd(1)"); // unexpected extra arguments
    foldSame("x = '   foo   '.trimRight(1)");
    foldSame("x = '   foo   '.trimEnd(foo())"); // side-effecting argument
    foldSame("x = '   foo   '.trimRight(foo())");
    foldSame("x = tag `   foo   `.trimEnd()");
    foldSame("x = tag `   foo   `.trimRight()");
  }

  @Test
  public void testFoldStringTrim() {
    fold("x = '   foo   '.trim()", "x = 'foo'");
    fold("x = 'foo   '.trim()", "x = 'foo'");
    fold("x = '   foo'.trim()", "x = 'foo'");
    fold("x = ''.trim()", "x = ''");
    fold("x = '   '.trim()", "x = ''");
    fold("x = '\\uFEFF\\u00A0\\t\\n foo \\t\\n\\uFEFF\\u00A0'.trim()", "x = 'foo'");
    fold(
        "x = '\\u1680\\u2000\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000foo\\u1680\\u2000\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000'.trim()",
        "x = 'foo'");
    fold("x = '\\u0085x\\u0085'.trim()", "x = '\\u0085x\\u0085'");
    fold("x = '\\u0085'.trim()", "x = '\\u0085'");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = str.trim()");
    foldSame("x = '   foo   '.trim(1)");
    foldSame("x = '   foo   '.trim(foo())");
    foldSame("x = tag `   foo   `.trim()");
  }

  @Test
  public void testFoldStringAt() {
    // Fold String.prototype.at with Constant Index
    // Baseline current behavior and guards:
    // Under ECMA-262 § 22.1.3.1, String.prototype.at evaluates relative indexing with negative
    // index normalization and out-of-bounds undefined (void 0) return.
    // Future optimization fold targets:
    // - 'hello'.at() -> 'h'
    // - 'hello'.at(undefined) -> 'h'
    // - 'hello'.at(0) -> 'h'
    // - 'hello'.at(1) -> 'e'
    // - 'hello'.at(4) -> 'o'
    // - 'hello'.at(-1) -> 'o'
    // - 'hello'.at(-2) -> 'l'
    // - 'hello'.at(-5) -> 'h'
    // - 'hello'.at(5) -> void 0
    // - 'hello'.at(10) -> void 0
    // - 'hello'.at(-6) -> void 0
    // - 'hello'.at(-10) -> void 0
    // - ''.at(0) -> void 0
    // - ''.at(-1) -> void 0
    // - 'hello'.at(Infinity) -> void 0
    // - 'hello'.at(-Infinity) -> void 0
    // - 'hello'.at(1.9) -> 'e'
    // - 'hello'.at(-1.9) -> 'o'
    // - 'hello'.at(0.5) -> 'h'
    // - 'hello'.at(-0.5) -> 'h'
    // - 'hello'.at(4.1) -> 'o'
    // - 'hello'.at(4.9) -> 'o'
    // - '123'.at(0) -> '1'
    // - 'hello'.at(null) -> 'h'
    // - 'hello'.at(false) -> 'h'
    // - 'hello'.at(true) -> 'e'
    // - 'hello'.at(NaN) -> 'h'
    // - 'hello'.at('1') -> 'e'
    // - '\\ud834\udd1e'.at(0) -> '\\ud834'
    // - '\\ud834\udd1e'.at(1) -> '\\udd1e'
    // - '\\ud834\udd1e'.at(-1) -> '\\udd1e'
    // - '\\ud834\udd1e'.at(-2) -> '\\ud834'
    fold("x = 'hello'.at()", "x = 'h'");
    fold("x = 'hello'.at(undefined)", "x = 'h'");
    fold("x = 'hello'.at(0)", "x = 'h'");
    fold("x = 'hello'.at(1)", "x = 'e'");
    fold("x = 'hello'.at(4)", "x = 'o'");

    // Negative relative indices
    fold("x = 'hello'.at(-1)", "x = 'o'");
    fold("x = 'hello'.at(-2)", "x = 'l'");
    fold("x = 'hello'.at(-5)", "x = 'h'");

    // Out-of-bounds (evaluates to void 0)
    fold("x = 'hello'.at(5)", "x = void 0");
    fold("x = 'hello'.at(10)", "x = void 0");
    fold("x = 'hello'.at(-6)", "x = void 0");
    fold("x = 'hello'.at(-10)", "x = void 0");
    fold("x = ''.at(0)", "x = void 0");
    fold("x = ''.at(-1)", "x = void 0");
    fold("x = ''.at(-0.5)", "x = void 0");
    fold("x = 'hello'.at(Infinity)", "x = void 0");
    fold("x = 'hello'.at(-Infinity)", "x = void 0");

    // Floating-point truncation
    fold("x = 'hello'.at(1.9)", "x = 'e'");
    fold("x = 'hello'.at(-1.9)", "x = 'o'");
    fold("x = 'hello'.at(0.5)", "x = 'h'");
    fold("x = 'hello'.at(-0.5)", "x = 'h'");
    fold("x = 'hello'.at(4.1)", "x = 'o'");
    fold("x = 'hello'.at(4.9)", "x = 'o'");
    fold("x = 'hello'.at(-5.1)", "x = 'h'");
    fold("x = 'hello'.at(-5.9)", "x = 'h'");
    fold("x = 'a'.at(-1.5)", "x = 'a'");
    fold("x = 'hello'.at(-6.0)", "x = void 0");
    fold("x = 'hello'.at(-6.1)", "x = void 0");

    // Coercions
    fold("x = '123'.at(0)", "x = '1'");
    fold("x = 'hello'.at(null)", "x = 'h'");
    fold("x = 'hello'.at(false)", "x = 'h'");
    fold("x = 'hello'.at(true)", "x = 'e'");
    fold("x = 'hello'.at(NaN)", "x = 'h'");
    fold("x = 'hello'.at('1')", "x = 'e'");

    // Surrogate pairs & code units
    fold("x = '\\ud834\udd1e'.at(0)", "x = '\\ud834'");
    fold("x = '\\ud834\udd1e'.at(1)", "x = '\\udd1e'");
    fold("x = '\\ud834\udd1e'.at(-1)", "x = '\\udd1e'");
    fold("x = '\\ud834\udd1e'.at(-2)", "x = '\\ud834'");

    // Negative / Guard cases (Must NOT fold)
    foldSame("x = str.at(0)"); // non-literal receiver
    foldSame("x = 'hello'.at(y)"); // non-constant argument
    foldSame("x = 'hello'.at((foo(), 1))"); // side-effecting argument
    foldSame("x = 'hello'.at(foo())");
    foldSame("x = 'hello'.at(0, 1)"); // unexpected extra arguments
    foldSame("x = 'hello'.at(0, foo())");
    foldSame("x = 'hello'.at({a: 1})");
    foldSame("x = 'hello'.at([1])");
    foldSame("x = `hello`.at(0)");
    foldSame("x = `hello ${name}`.at(0)");
    foldSame("x = tag `hello`.at(0)");
  }

  @Test
  public void testStringJoinAddSparse() {
    fold("x = [,,'a'].join(',')", "x = ',,a'");
  }

  @Test
  public void testNoStringJoin() {
    foldSame("x = [].join(',',2)");
    foldSame("x = [].join(f)");
  }

  @Test
  public void testStringJoinAdd() {
    fold("x = ['a', 'b', 'c'].join('')", "x = \"abc\"");
    fold("x = [].join(',')", "x = \"\"");
    fold("x = ['a'].join(',')", "x = \"a\"");
    fold("x = ['a', 'b', 'c'].join(',')", "x = \"a,b,c\"");
    fold("x = ['a', foo, 'b', 'c'].join(',')", "x = [\"a\",foo,\"b,c\"].join()");
    fold("x = [foo, 'a', 'b', 'c'].join(',')", "x = [foo,\"a,b,c\"].join()");
    fold("x = ['a', 'b', 'c', foo].join(',')", "x = [\"a,b,c\",foo].join()");

    // Works with numbers
    fold("x = ['a=', 5].join('')", "x = \"a=5\"");
    fold("x = ['a', '5'].join(7)", "x = \"a75\"");

    // Works on boolean
    fold("x = ['a=', false].join('')", "x = \"a=false\"");
    fold("x = ['a', '5'].join(true)", "x = \"atrue5\"");
    fold("x = ['a', '5'].join(false)", "x = \"afalse5\"");

    // Only optimize if it's a size win.
    fold(
        "x = ['a', '5', 'c'].join('a very very very long chain')",
        "x = [\"a\",\"5\",\"c\"].join(\"a very very very long chain\")");

    // Template strings
    fold("x = [`a`, `b`, `c`].join(``)", "x = 'abc'");
    fold("x = [`a`, `b`, `c`].join('')", "x = 'abc'");

    // TODO(user): Its possible to fold this better.
    foldSame("x = ['', foo].join('-')");
    foldSame("x = ['', foo, ''].join()");

    fold(
        "x = ['', '', foo, ''].join(',')", //
        "x = [ ','  , foo, ''].join()");
    fold(
        "x = ['', '', foo, '', ''].join(',')", //
        "x = [ ',',   foo,  ','].join()");

    fold(
        "x = ['', '', foo, '', '', bar].join(',')", //
        "x = [ ',',   foo,  ',',   bar].join()");

    fold(
        "x = [1,2,3].join('abcdef')", //
        "x = '1abcdef2abcdef3'");

    fold("x = [1,2].join()", "x = '1,2'");
    fold("x = [1, 2].join(undefined)", "x = '1,2'");
    fold("x = [1, 2].join(void 0)", "x = '1,2'");
    fold("x = [null,undefined,''].join(',')", "x = ',,'");
    fold("x = [null,undefined,0].join(',')", "x = ',,0'");
    // This can be folded but we don't currently.
    foldSame("x = [[1,2],[3,4]].join()"); // would like: "x = '1,2,3,4'"
  }

  @Test
  public void testStringJoinAdd_b1992789() {
    fold("x = ['a'].join('')", "x = \"a\"");
    foldSame("x = [foo()].join('')");
    foldSame("[foo()].join('')");
    fold("[null].join('')", "''");
  }

  @Test
  public void testFoldStringSubstr() {
    fold("x = 'abcde'.substr(0,2)", "x = 'ab'");
    fold("x = 'abcde'.substr(1,2)", "x = 'bc'");
    fold("x = 'abcde'.substr(2)", "x = 'cde'");

    // we should be leaving negative indexes alone for now
    foldSame("x = 'abcde'.substr(-1)");
    foldSame("x = 'abcde'.substr(1, -2)");
    foldSame("x = 'abcde'.substr(1, 2, 3)");
    foldSame("x = 'a'.substr(0, 2)");

    // start + length must not overflow int
    foldSame("x = 'abcde'.substr(1, Infinity)");
    foldSame("x = 'abcde'.substr(1, 2147483647)");
    foldSame("x = 'abcde'.substr(2, 4294967296)");
    foldSame("x = 'abcde'.substr(Infinity, Infinity)");

    // an undefined length means "to the end of the string", the same as omitting it
    fold("x = 'abcde'.substr(1, undefined)", "x = 'bcde'");
    fold("x = 'abcde'.substr(0, void 0)", "x = 'abcde'");
    fold("x = 'abcde'.substr(undefined, undefined)", "x = 'abcde'");
    foldSame("x = 'abcde'.substr(1, void f())");
    foldSame("x = 'abcde'.substr(1, undefined, 3)");

    // null is not undefined: it still converts to a length of 0
    fold("x = 'abcde'.substr(1, null)", "x = ''");

    // an out-of-range start is still left alone when the length is undefined
    foldSame("x = 'abcde'.substr(-1, undefined)");
    foldSame("x = 'abcde'.substr(10, undefined)");

    // Template strings
    foldSame("x = `abcdef`.substr(0,2)");
    foldSame("x = `abc ${xyz} def`.substr(0,2)");
  }

  @Test
  public void testFoldStringReplace() {
    fold("'c'.replace('c','x')", "'x'");
    fold("'ac'.replace('c','x')", "'ax'");
    fold("'ca'.replace('c','x')", "'xa'");
    fold("'ac'.replace('c','xxx')", "'axxx'");
    fold("'ca'.replace('c','xxx')", "'xxxa'");

    // only one instance replaced
    fold("'acaca'.replace('c','x')", "'axaca'");
    fold("'ab'.replace('','x')", "'xab'");

    foldSame("'acaca'.replace(/c/,'x')"); // this will affect the global RegExp props
    foldSame("'acaca'.replace(/c/g,'x')"); // this will affect the global RegExp props

    // not a literal
    foldSame("x.replace('x','c')");

    foldSame("'Xyz'.replace('Xyz', '$$')"); // would fold to '$'
    foldSame("'PreXyzPost'.replace('Xyz', '$&')"); // would fold to 'PreXyzPost'
    foldSame("'PreXyzPost'.replace('Xyz', '$`')"); // would fold to 'PrePrePost'
    foldSame("'PreXyzPost'.replace('Xyz', '$\\'')"); // would fold to  'PrePostPost'
    foldSame("'PreXyzPostXyz'.replace('Xyz', '$\\'')"); // would fold to 'PrePostXyzPostXyz'
    foldSame("'123'.replace('2', '$`')"); // would fold to '113'
  }

  @Test
  public void testFoldStringReplaceAll() {
    fold("x = 'abcde'.replaceAll('bcd','c')", "x = 'ace'");
    fold("x = 'abcde'.replaceAll('c','xxx')", "x = 'abxxxde'");
    fold("x = 'abcde'.replaceAll('xxx','c')", "x = 'abcde'");
    fold("'ab'.replaceAll('','x')", "'xaxbx'");

    fold("x = 'c_c_c'.replaceAll('c','x')", "x = 'x_x_x'");

    foldSame("x = 'acaca'.replaceAll(/c/,'x')"); // this should throw
    foldSame("x = 'acaca'.replaceAll(/c/g,'x')"); // this will affect the global RegExp props

    // not a literal
    foldSame("x.replaceAll('x','c')");

    foldSame("'Xyz'.replaceAll('Xyz', '$$')"); // would fold to '$'
    foldSame("'PreXyzPost'.replaceAll('Xyz', '$&')"); // would fold to 'PreXyzPost'
    foldSame("'PreXyzPost'.replaceAll('Xyz', '$`')"); // would fold to 'PrePrePost'
    foldSame("'PreXyzPost'.replaceAll('Xyz', '$\\'')"); // would fold to  'PrePostPost'
    foldSame("'PreXyzPostXyz'.replaceAll('Xyz', '$\\'')"); // would fold to 'PrePostXyzPost'
    foldSame("'123'.replaceAll('2', '$`')"); // would fold to '113'
  }

  @Test
  public void testFoldStringSubstring() {
    fold("x = 'abcde'.substring(0,2)", "x = 'ab'");
    fold("x = 'abcde'.substring(1,2)", "x = 'b'");
    fold("x = 'abcde'.substring(2)", "x = 'cde'");

    // we should be leaving negative, out-of-bound, and inverted indices alone for now
    foldSame("x = 'abcde'.substring(-1)");
    foldSame("x = 'abcde'.substring(1, -2)");
    foldSame("x = 'abcde'.substring(1, 2, 3)");
    foldSame("x = 'abcde'.substring(2, 0)");
    foldSame("x = 'a'.substring(0, 2)");

    // an undefined end means "to the end of the string", the same as omitting it
    fold("x = 'abcde'.substring(0, undefined)", "x = 'abcde'");
    fold("x = 'abcde'.substring(2, void 0)", "x = 'cde'");
    fold("x = 'abcde'.substring(undefined, undefined)", "x = 'abcde'");
    foldSame("x = 'abcde'.substring(2, void f())");
    foldSame("x = 'abcde'.substring(0, undefined, 3)");

    // null is not undefined: it still converts to an end of 0
    fold("x = 'abcde'.substring(0, null)", "x = ''");

    // an out-of-range start is still left alone when the end is undefined
    foldSame("x = 'abcde'.substring(-1, undefined)");
    foldSame("x = 'abcde'.substring(10, undefined)");

    // Template strings
    foldSame("x = `abcdef`.substring(0,2)");
    foldSame("x = `abcdef ${abc}`.substring(0,2)");
  }

  @Test
  public void testFoldStringSlice() {
    fold("x = 'abcde'.slice(0,2)", "x = 'ab'");
    fold("x = 'abcde'.slice(1,2)", "x = 'b'");
    fold("x = 'abcde'.slice(2)", "x = 'cde'");

    // we should be leaving negative, out-of-bound, and inverted indices alone for now
    foldSame("x = 'abcde'.slice(-1)");
    foldSame("x = 'abcde'.slice(1, -2)");
    foldSame("x = 'abcde'.slice(1, 2, 3)");
    foldSame("x = 'abcde'.slice(2, 0)");
    foldSame("x = 'a'.slice(0, 2)");

    // an undefined end means "to the end of the string", the same as omitting it
    fold("x = 'abcde'.slice(0, undefined)", "x = 'abcde'");
    fold("x = 'abcde'.slice(2, void 0)", "x = 'cde'");
    fold("x = 'abcde'.slice(undefined, undefined)", "x = 'abcde'");
    foldSame("x = 'abcde'.slice(2, void f())");
    foldSame("x = 'abcde'.slice(0, undefined, 3)");

    // null is not undefined: it still converts to an end of 0
    fold("x = 'abcde'.slice(0, null)", "x = ''");

    // an out-of-range start is still left alone when the end is undefined
    foldSame("x = 'abcde'.slice(-1, undefined)");
    foldSame("x = 'abcde'.slice(10, undefined)");

    // Template strings
    foldSame("x = `abcdef`.slice(0,2)");
    foldSame("x = `abcdef ${abc}`.slice(0,2)");
  }

  @Test
  public void testFoldStringCharAt() {
    fold("x = 'abcde'.charAt(0)", "x = 'a'");
    fold("x = 'abcde'.charAt(1)", "x = 'b'");
    fold("x = 'abcde'.charAt(2)", "x = 'c'");
    fold("x = 'abcde'.charAt(3)", "x = 'd'");
    fold("x = 'abcde'.charAt(4)", "x = 'e'");
    foldSame("x = 'abcde'.charAt(5)"); // or x = ''
    foldSame("x = 'abcde'.charAt(-1)"); // or x = ''
    foldSame("x = 'abcde'.charAt(y)");
    foldSame("x = 'abcde'.charAt()"); // or x = 'a'
    foldSame("x = 'abcde'.charAt(0, ++z)"); // or (++z, 'a')
    foldSame("x = 'abcde'.charAt(null)"); // or x = 'a'
    foldSame("x = 'abcde'.charAt(true)"); // or x = 'b'
    fold("x = '\\ud834\udd1e'.charAt(0)", "x = '\\ud834'");
    fold("x = '\\ud834\udd1e'.charAt(1)", "x = '\\udd1e'");

    // Template strings
    foldSame("x = `abcdef`.charAt(0)");
    foldSame("x = `abcdef ${abc}`.charAt(0)");
  }

  @Test
  public void testFoldStringFromCharCode() {
    fold("x = String.fromCharCode(115)", "x = 's'");
    fold("x = String.fromCharCode()", "x = ''");
    fold("x = String.fromCharCode(65, 66, 67)", "x = 'ABC'");
    fold("x = String.fromCharCode(0xFEFF)", "x = '\\uFEFF'");
    fold("x = String.fromCharCode(4294967361.5, -65470.9)", "x = 'AB'");
    fold("x = String.fromCharCode(0xD83D, 0xDE00)", "x = '\\uD83D\\uDE00'");
  }

  @Test
  public void testFoldStringFromCharCodeNul() throws Exception {
    assertFoldedStringSurvivesCompilerState("String.fromCharCode(0)", "\\x00");
  }

  @Test
  public void testFoldStringFromCharCodeLoneSurrogate() throws Exception {
    assertFoldedStringSurvivesCompilerState("String.fromCharCode(0xD800)", "\\ud800");
  }

  private void assertFoldedStringSurvivesCompilerState(String call, String escape)
      throws Exception {
    String expected = "x=\"" + escape + "\";";
    fold("x=" + call, expected);

    Compiler compiler = getLastCompiler();
    ByteArrayOutputStream state = new ByteArrayOutputStream();
    compiler.saveState(state);

    Compiler restored = createCompiler();
    restored.init(
        compiler.getExternsInOrder().stream()
            .map(CompilerInput::getSourceFile)
            .collect(toImmutableList()),
        ImmutableList.of(getOnlyElement(compiler.getInputsInOrder()).getSourceFile()),
        compiler.getOptions());
    restored.restoreState(new ByteArrayInputStream(state.toByteArray()));
    assertThat(restored.toSource()).isEqualTo(expected);
  }

  @Test
  public void testStringFromCharCodePreservesCallsOutsideFoldScope() {
    foldSame("x = String.fromCharCode(65, foo())");
    foldSame("x = String.fromCharCode(...[65, 66])");
    foldSame("x = String.fromCharCode('65')");
    foldSame("x = obj.String.fromCharCode(65)");
    fold(
        "function f(String) { return String.fromCharCode(65); }",
        "function f(String$jscomp$1) { return String$jscomp$1.fromCharCode(65); }");
  }

  @Test
  public void testStringFromCharCodeKeepsShorterCall() {
    foldSame("x = String.fromCharCode(1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1)");
  }

  @Test
  public void testStringFromCharCodeCountsNegativeSigns() {
    fold(
        "x = String.fromCharCode(-1, -1, -1, -1, -1, -1)",
        "x = '\\uffff\\uffff\\uffff\\uffff\\uffff\\uffff'");
  }

  @Test
  public void testFoldStringCharCodeAt() {
    fold("x = 'abcde'.charCodeAt(0)", "x = 97");
    fold("x = 'abcde'.charCodeAt(1)", "x = 98");
    fold("x = 'abcde'.charCodeAt(2)", "x = 99");
    fold("x = 'abcde'.charCodeAt(3)", "x = 100");
    fold("x = 'abcde'.charCodeAt(4)", "x = 101");
    foldSame("x = 'abcde'.charCodeAt(5)"); // or x = (0/0)
    foldSame("x = 'abcde'.charCodeAt(-1)"); // or x = (0/0)
    foldSame("x = 'abcde'.charCodeAt(y)");
    foldSame("x = 'abcde'.charCodeAt()"); // or x = 97
    foldSame("x = 'abcde'.charCodeAt(0, ++z)"); // or (++z, 97)
    foldSame("x = 'abcde'.charCodeAt(null)"); // or x = 97
    foldSame("x = 'abcde'.charCodeAt(true)"); // or x = 98
    fold("x = '\\ud834\udd1e'.charCodeAt(0)", "x = 55348");
    fold("x = '\\ud834\udd1e'.charCodeAt(1)", "x = 56606");

    // Template strings
    foldSame("x = `abcdef`.charCodeAt(0)");
    foldSame("x = `abcdef ${abc}`.charCodeAt(0)");
  }

  @Test
  public void testFoldStringSplit() {
    late = false;
    fold("x = 'abcde'.split('foo')", "x = ['abcde']");
    fold("x = 'abcde'.split()", "x = ['abcde']");
    fold("x = 'abcde'.split(null)", "x = ['abcde']");
    fold("x = 'a b c d e'.split(' ')", "x = ['a','b','c','d','e']");
    fold("x = 'a b c d e'.split(' ', 0)", "x = []");
    fold("x = 'abcde'.split('cd')", "x = ['ab','e']");
    fold("x = 'a b c d e'.split(' ', 1)", "x = ['a']");
    fold("x = 'a b c d e'.split(' ', 3)", "x = ['a','b','c']");
    fold("x = 'a b c d e'.split(null, 1)", "x = ['a b c d e']");
    // A null separator is converted with ToString, so it splits on the text "null".
    fold("x = 'anullb'.split(null)", "x = ['a','b']");
    fold("x = 'null'.split(null)", "x = ['','']");
    fold("x = 'anullbnullc'.split(null, 2)", "x = ['a','b']");
    foldSame("x = 'anullb'.split(undefined)");
    fold("x = 'aaaaa'.split('a')", "x = ['', '', '', '', '', '']");
    fold("x = 'xyx'.split('x')", "x = ['', 'y', '']");

    // Empty separator
    fold("x = 'abcde'.split('')", "x = ['a','b','c','d','e']");
    fold("x = 'abcde'.split('', 3)", "x = ['a','b','c']");

    // Empty separator AND empty string
    fold("x = ''.split('')", "x = []");

    // Separator equals string
    fold("x = 'aaa'.split('aaa')", "x = ['','']");
    fold("x = ' '.split(' ')", "x = ['','']");

    foldSame("x = 'abcde'.split(/ /)");
    fold("x = 'abcde'.split(' ', -1)", "x = ['abcde']");

    // Template strings
    foldSame("x = `abcdef`.split()");
    foldSame("x = `abcdef ${abc}`.split()");

    late = true;
    foldSame("x = 'a b c d e'.split(' ')");
  }

  @Test
  public void testJoinBug() {
    fold("var x = [].join();", "var x = '';");
    foldSame("var x = [x].join();");
    foldSame("var x = [x,y].join();");
    foldSame("var x = [x,y,z].join();");

    foldSame(
        """
        shape['matrix'] = [
            Number(headingCos2).toFixed(4),
            Number(-headingSin2).toFixed(4),
            Number(headingSin2 * yScale).toFixed(4),
            Number(headingCos2 * yScale).toFixed(4),
            0,
            0
          ].join()
        """);
  }

  @Test
  public void testJoinSpread1() {
    foldSame("var x = [...foo].join('');");
    foldSame("var x = [...someMap.keys()].join('');");
    foldSame("var x = [foo, ...bar].join('');");
    foldSame("var x = [...foo, bar].join('');");
    foldSame("var x = [...foo, 'bar'].join('');");
    foldSame("var x = ['1', ...'2', '3'].join('');");
    foldSame("var x = ['1', ...['2'], '3'].join('');");
  }

  @Test
  public void testJoinSpread2() {
    fold("var x = [...foo].join(',');", "var x = [...foo].join();");
    fold("var x = [...someMap.keys()].join(',');", "var x = [...someMap.keys()].join();");
    fold("var x = [foo, ...bar].join(',');", "var x = [foo, ...bar].join();");
    fold("var x = [...foo, bar].join(',');", "var x = [...foo, bar].join();");
    fold("var x = [...foo, 'bar'].join(',');", "var x = [...foo, 'bar'].join();");
    fold("var x = ['1', ...'2', '3'].join(',');", "var x = ['1', ...'2', '3'].join();");
    fold("var x = ['1', ...['2'], '3'].join(',');", "var x = ['1', ...['2'], '3'].join();");
  }

  @Test
  // Keep ASCII 'I'/'i' written as Unicode escapes so that the UTF-16 code units in case-folding
  // assertions for dotted and dotless I align visually with non-ASCII escapes.
  @SuppressWarnings("UnicodeEscape")
  public void testToUpper() {
    fold("'a'.toUpperCase()", "'A'");
    fold("'A'.toUpperCase()", "'A'");
    fold("'aBcDe'.toUpperCase()", "'ABCDE'");

    foldSame("`abc`.toUpperCase()");
    foldSame("`a ${bc}`.toUpperCase()");

    /*
     * Make sure things aren't totally broken for non-ASCII strings, non-exhaustive.
     *
     * <p>This includes things like:
     *
     * <ul>
     *   <li>graphemes with multiple code-points
     *   <li>graphemes represented by multiple graphemes in other cases
     *   <li>graphemes whose case changes are not round-trippable
     *   <li>graphemes that change case in a position sentitive way
     * </ul>
     */
    fold("'\u0049'.toUpperCase()", "'\u0049'");
    fold("'\u0069'.toUpperCase()", "'\u0049'");
    fold("'\u0130'.toUpperCase()", "'\u0130'");
    fold("'\u0131'.toUpperCase()", "'\u0049'");
    fold("'\u0049\u0307'.toUpperCase()", "'\u0049\u0307'");
    fold("'ß'.toUpperCase()", "'SS'");
    fold("'SS'.toUpperCase()", "'SS'");
    fold("'σ'.toUpperCase()", "'Σ'");
    fold("'σς'.toUpperCase()", "'ΣΣ'");
  }

  @Test
  // Keep ASCII 'I'/'i' written as Unicode escapes so that the UTF-16 code units in case-folding
  // assertions for dotted and dotless I align visually with non-ASCII escapes.
  @SuppressWarnings("UnicodeEscape")
  public void testToLower() {
    fold("'A'.toLowerCase()", "'a'");
    fold("'a'.toLowerCase()", "'a'");
    fold("'aBcDe'.toLowerCase()", "'abcde'");

    foldSame("`ABC`.toLowerCase()");
    foldSame("`A ${BC}`.toLowerCase()");

    /*
     * Make sure things aren't totally broken for non-ASCII strings, non-exhaustive.
     *
     * <p>This includes things like:
     *
     * <ul>
     *   <li>graphemes with multiple code-points
     *   <li>graphemes with multiple representations
     *   <li>graphemes represented by multiple graphemes in other cases
     *   <li>graphemes whose case changes are not round-trippable
     *   <li>graphemes that change case in a position sentitive way
     * </ul>
     */
    fold("'\u0049'.toLowerCase()", "'\u0069'");
    fold("'\u0069'.toLowerCase()", "'\u0069'");
    fold("'\u0130'.toLowerCase()", "'\u0069\u0307'");
    fold("'\u0131'.toLowerCase()", "'\u0131'");
    fold("'\u0049\u0307'.toLowerCase()", "'\u0069\u0307'");
    fold("'ß'.toLowerCase()", "'ß'");
    fold("'SS'.toLowerCase()", "'ss'");
    fold("'Σ'.toLowerCase()", "'σ'");
    fold("'ΣΣ'.toLowerCase()", "'σς'");
  }

  @Test
  public void testFoldMathFunctionsBug() {
    foldSame("Math[0]()");
  }

  @Test
  public void testFoldMathFunctions_abs() {
    foldSame("Math.abs(Math.random())");

    fold("Math.abs('-1')", "1");
    fold("Math.abs(-2)", "2");
    fold("Math.abs(null)", "0");
    fold("Math.abs('')", "0");
    fold("Math.abs([])", "0");
    fold("Math.abs([2])", "2");
    fold("Math.abs([1,2])", "NaN");
    fold("Math.abs({})", "NaN");
    fold("Math.abs('string');", "NaN");
  }

  @Test
  public void testFoldMathFunctions_imul() {
    foldSame("Math.imul(Math.random(),2)");
    fold("Math.imul(-1,1)", "-1");
    fold("Math.imul(2,2)", "4");
    fold("Math.imul(2)", "0");
    fold("Math.imul(2,3,5)", "6");
    fold("Math.imul(0xfffffffe, 5)", "-10");
    fold("Math.imul(0xffffffff, 5)", "-5");
    fold("Math.imul(0xfffffffffffff34f, 0xfffffffffff342)", "13369344");
    fold("Math.imul(0xfffffffffffff34f, -0xfffffffffff342)", "-13369344");
    fold("Math.imul(NaN, 2)", "0");
  }

  @Test
  public void testFoldMathFunctions_ceil() {
    foldSame("Math.ceil(Math.random())");

    fold("Math.ceil(1)", "1");
    fold("Math.ceil(1.5)", "2");
    fold("Math.ceil(1.3)", "2");
    fold("Math.ceil(-1.3)", "-1");
  }

  @Test
  public void testFoldMathFunctions_floor() {
    foldSame("Math.floor(Math.random())");

    fold("Math.floor(1)", "1");
    fold("Math.floor(1.5)", "1");
    fold("Math.floor(1.3)", "1");
    fold("Math.floor(-1.3)", "-2");
  }

  @Test
  public void testFoldMathFunctions_fround() {
    foldSame("Math.fround(Math.random())");

    fold("Math.fround(NaN)", "NaN");
    fold("Math.fround(Infinity)", "Infinity");
    fold("Math.fround(1)", "1");
    fold("Math.fround(0)", "0");
  }

  @Test
  public void testFoldMathFunctions_fround_j2cl() {
    foldSame("Math.fround(1.2)");
  }

  @Test
  public void testFoldMathFunctions_round() {
    foldSame("Math.round(Math.random())");
    fold("Math.round(NaN)", "NaN");
    fold("Math.round(3.5)", "4");
    fold("Math.round(-3.5)", "-3");
    fold("x = Math.round(-0.5)", "x = -0.0");
    fold("x = Math.round(-0.1)", "x = -0.0");
    fold("x = Math.round(-0.0)", "x = -0.0");
    fold("x = Math.round(0.0)", "x = 0");
    fold("x = Math.round(-0.51)", "x = -1");
    fold("x = Math.round(1e20)", "x = 1e20");
    fold("x = Math.round(-1e20)", "x = -1e20");
    fold("x = Math.round(9.3e18)", "x = 9.3e18");
    fold("x = Math.round(1e300)", "x = 1e300");
    // (Number.MAX_SAFE_INTEGER / 2) = (2^52 - 0.5): largest non-integral double before ULP >= 1.0.
    fold("x = Math.round(4503599627370495.5)", "x = 4503599627370496");
  }

  @Test
  public void testFoldMathFunctions_sign() {
    foldSame("Math.sign(Math.random())");
    fold("Math.sign(NaN)", "NaN");
    fold("Math.sign(3.5)", "1");
    fold("Math.sign(-3.5)", "-1");
  }

  @Test
  public void testFoldMathFunctions_trunc() {
    foldSame("Math.trunc(Math.random())");
    fold("Math.sign(NaN)", "NaN");
    fold("Math.trunc(3.5)", "3");
    fold("Math.trunc(-3.5)", "-3");
  }

  @Test
  public void testFoldMathFunctions_clz32() {
    fold("Math.clz32(0)", "32");
    int x = 1;
    for (int i = 31; i >= 0; i--) {
      fold("Math.clz32(" + x + ")", "" + i);
      fold("Math.clz32(" + (2 * x - 1) + ")", "" + i);
      x *= 2;
    }
    fold("Math.clz32('52')", "26");
    fold("Math.clz32([52])", "26");
    fold("Math.clz32([52, 53])", "32");

    // Overflow cases
    fold("Math.clz32(0x100000000)", "32");
    fold("Math.clz32(0x100000001)", "31");

    // NaN -> 0
    fold("Math.clz32(NaN)", "32");
    fold("Math.clz32('foo')", "32");
    fold("Math.clz32(Infinity)", "32");
  }

  @Test
  public void testFoldMathFunctions_max() {
    foldSame("Math.max(Math.random(), 1)");

    fold("Math.max()", "-Infinity");
    fold("Math.max(0)", "0");
    fold("Math.max(0, 1)", "1");
    fold("Math.max(0, 1, -1, 200)", "200");
  }

  @Test
  public void testFoldMathFunctions_min() {
    foldSame("Math.min(Math.random(), 1)");

    fold("Math.min()", "Infinity");
    fold("Math.min(3)", "3");
    fold("Math.min(0, 1)", "0");
    fold("Math.min(0, 1, -1, 200)", "-1");
  }

  @Test
  public void testFoldMathFunctions_pow() {
    fold("Math.pow(1, 2)", "1");
    fold("Math.pow(2, 0)", "1");
    fold("Math.pow(2, 2)", "4");
    fold("Math.pow(2, 32)", "4294967296");
    fold("Math.pow(Infinity, 0)", "1");
    fold("Math.pow(Infinity, 1)", "Infinity");
    fold("Math.pow('a', 33)", "NaN");
  }

  @Test
  public void testFoldNumberFunctions_isSafeInteger() {
    fold("Number.isSafeInteger(1)", "true");
    fold("Number.isSafeInteger(1.5)", "false");
    fold("Number.isSafeInteger(9007199254740991)", "true");
    fold("Number.isSafeInteger(9007199254740992)", "false");
    fold("Number.isSafeInteger(-9007199254740991)", "true");
    fold("Number.isSafeInteger(-9007199254740992)", "false");
    fold("Number.isSafeInteger(undefined)", "false");
    fold("Number.isSafeInteger('str')", "false");
  }

  @Test
  public void testFoldNumberFunctions_isFinite() {
    fold("Number.isFinite(1)", "true");
    fold("Number.isFinite(1.5)", "true");
    fold("Number.isFinite(NaN)", "false");
    fold("Number.isFinite(Infinity)", "false");
    fold("Number.isFinite(-Infinity)", "false");
    fold("Number.isFinite(undefined)", "false");
    fold("Number.isFinite(null)", "false");
    fold("Number.isFinite('str')", "false");
  }

  @Test
  public void testFoldNumberFunctions_isNaN() {
    fold("Number.isNaN(1)", "false");
    fold("Number.isNaN(1.5)", "false");
    fold("Number.isNaN(NaN)", "true");
    fold("Number.isNaN(undefined)", "false");
    fold("Number.isNaN(void 0)", "false");
    fold("Number.isNaN(null)", "false");
    fold("Number.isNaN('str')", "false");
    fold("Number.isNaN(0)", "false");
    // unknown function may have side effects
    foldSame("Number.isNaN(+(void unknown()))");
  }

  @Test
  public void testFoldParseNumbers() {
    // Template Strings
    foldSame("x = parseInt(`123`)");
    foldSame("x = parseInt(` 123`)");
    foldSame("x = parseInt(`12 ${a}`)");
    foldSame("x = parseFloat(`1.23`)");

    setAcceptedLanguage(LanguageMode.ECMASCRIPT5);

    fold("x = parseInt('123')", "x = 123");
    fold("x = parseInt(' 123')", "x = 123");
    fold("x = parseInt('123', 10)", "x = 123");
    fold("x = parseInt('0xA')", "x = 10");
    fold("x = parseInt('0xA', 16)", "x = 10");
    fold("x = parseInt('07', 8)", "x = 7");
    fold("x = parseInt('08')", "x = 8");
    fold("x = parseInt('0')", "x = 0");
    fold("x = parseInt('-0')", "x = -0");
    fold("x = parseFloat('0')", "x = 0");
    fold("x = parseFloat('1.23')", "x = 1.23");
    fold("x = parseFloat('-1.23')", "x = -1.23");
    fold("x = parseFloat('1.2300')", "x = 1.23");
    fold("x = parseFloat(' 0.3333')", "x = 0.3333");
    fold("x = parseFloat('0100')", "x = 100");
    fold("x = parseFloat('0100.000')", "x = 100");

    // Mozilla Dev Center test cases
    fold("x = parseInt(' 0xF', 16)", "x = 15");
    fold("x = parseInt(' F', 16)", "x = 15");
    fold("x = parseInt('17', 8)", "x = 15");
    fold("x = parseInt('015', 10)", "x = 15");
    fold("x = parseInt('1111', 2)", "x = 15");
    fold("x = parseInt('12', 13)", "x = 15");
    fold("x = parseInt(15.99, 10)", "x = 15");
    fold("x = parseInt(-15.99, 10)", "x = -15");
    fold("x = parseInt('-15.99', 10)", "x = -15");
    fold("x = parseFloat('3.14')", "x = 3.14");
    fold("x = parseFloat(3.14)", "x = 3.14");
    fold("x = parseFloat(-3.14)", "x = -3.14");
    fold("x = parseFloat('-3.14')", "x = -3.14");
    fold("x = parseFloat(-0)", "x = 0");
    fold("x = Number.parseFloat(-0)", "x = 0");
    fold("x = parseFloat('-0')", "x = -0");

    // Valid calls - trailing non-digits or hex prefixes
    fold("x = parseInt('FXX123', 16)", "x = 15");
    fold("x = parseInt('15*3', 10)", "x = 15");
    fold("x = parseInt('15e2', 10)", "x = 15");
    fold("x = parseInt('15px', 10)", "x = 15");
    fold("x = parseInt('-0x08')", "x = -8");
    fold("x = parseInt('0xa', 10)", "x = 0");
    fold("x = parseInt('+123')", "x = 123");
    fold("x = parseInt('+0xA')", "x = 10");
    foldSame("x = parseInt('1', -1)");
    foldSame("x = parseFloat('3.14more non-digit characters')");
    foldSame("x = parseFloat('314e-2')");
    foldSame("x = parseFloat('0.0314E+2')");
    foldSame("x = parseFloat('3.333333333333333333333333')");

    // Invalid calls / un-foldable
    foldSame("x = parseInt('')");

    // Large numbers and precision tests (beyond 32-bit int)
    fold("x = parseInt('2147483648')", "x = 2147483648");
    fold("x = parseInt(2147483648)", "x = 2147483648");
    fold("x = parseInt('9007199254740991')", "x = 9007199254740991");
    fold("x = parseInt(9007199254740991)", "x = 9007199254740991");
    fold("x = parseInt('0x80000000')", "x = 2147483648");
    fold("x = parseInt('0x80000000', 16)", "x = 2147483648");
    fold("x = parseInt(1234567890123.45)", "x = 1234567890123");
    fold("x = parseInt(1e21)", "x = 1");
    fold("x = parseInt(0.0000001)", "x = 1");
    setAcceptedLanguage(LanguageMode.ECMASCRIPT3);
    foldSame("x = parseInt('08')");
  }

  @Test
  public void testFoldParseOctalNumbers() {
    setAcceptedLanguage(LanguageMode.ECMASCRIPT5);

    fold("x = parseInt('021', 8)", "x = 17");
    fold("x = parseInt('-021', 8)", "x = -17");
  }

  @Test
  public void testReplaceWithCharAt() {
    enableTypeCheck();
    replaceTypesWithColors();
    disableCompareJsDoc();

    foldStringTyped("a.substring(0, 1)", "a.charAt(0)");
    foldSameStringTyped("a.substring(-4, -3)");
    foldSameStringTyped("a.substring(i, j + 1)");
    foldSameStringTyped("a.substring(i, i + 1)");
    foldSameStringTyped("a.substring(1, 2, 3)");
    foldSameStringTyped("a.substring()");
    foldSameStringTyped("a.substring(1)");
    foldSameStringTyped("a.substring(1, 3, 4)");
    foldSameStringTyped("a.substring(-1, 3)");
    foldSameStringTyped("a.substring(2, 1)");
    foldSameStringTyped("a.substring(3, 1)");

    foldStringTyped("a.slice(4, 5)", "a.charAt(4)");
    foldSameStringTyped("a.slice(-2, -1)");
    foldStringTyped("var /** number */ i; a.slice(0, 1)", "var /** number */ i; a.charAt(0)");
    foldSameStringTyped("a.slice(i, j + 1)");
    foldSameStringTyped("a.slice(i, i + 1)");
    foldSameStringTyped("a.slice(1, 2, 3)");
    foldSameStringTyped("a.slice()");
    foldSameStringTyped("a.slice(1)");
    foldSameStringTyped("a.slice(1, 3, 4)");
    foldSameStringTyped("a.slice(-1, 3)");
    foldSameStringTyped("a.slice(2, 1)");
    foldSameStringTyped("a.slice(3, 1)");

    foldStringTyped("a.substr(0, 1)", "a.charAt(0)");
    foldStringTyped("a.substr(2, 1)", "a.charAt(2)");
    foldSameStringTyped("a.substr(-2, 1)");
    foldSameStringTyped("a.substr(bar(), 1)");
    foldSameStringTyped("''.substr(bar(), 1)");
    foldSameStringTyped("a.substr(2, 1, 3)");
    foldSameStringTyped("a.substr(1, 2, 3)");
    foldSameStringTyped("a.substr()");
    foldSameStringTyped("a.substr(1)");
    foldSameStringTyped("a.substr(1, 2)");
    foldSameStringTyped("a.substr(1, 2, 3)");

    enableTypeCheck();

    foldSame("function f(/** ? */ a) { a.substring(0, 1); }");
    foldSame("function f(/** ? */ a) { a.substr(0, 1); }");
    foldSame(
        """
        /** @constructor */ function A() {};
        A.prototype.substring = function(begin$jscomp$1, end$jscomp$1) {};
        function f(/** !A */ a) { a.substring(0, 1); }
        """);
    foldSame(
        """
        /** @constructor */ function A() {};
        A.prototype.slice = function(begin$jscomp$1, end$jscomp$1) {};
        function f(/** !A */ a) { a.slice(0, 1); }
        """);

    useTypes = false;
    foldSameStringTyped("a.substring(0, 1)");
    foldSameStringTyped("a.substr(0, 1)");
    foldSameStringTyped("''.substring(i, i + 1)");
  }

  @Test
  public void testReplaceWithCharAt_withJSTypes() {
    enableTypeCheck();
    // enableNormalize() in setUp() implicitly enables multistage compilation, which converts
    // JSTypes to Colors; disable it here so stringNode.hasColor() is tested on Stage 1 JSTypes.
    disableMultistageCompilation();

    foldSameStringTyped("a.substring(0, 1)");
    foldSameStringTyped("a.slice(0, 1)");
    foldSameStringTyped("a.substr(0, 1)");
    fold("'abc'.substring(+0, 1)", "'abc'.charAt(+0)");
  }

  @Test
  public void testFoldConcatChaining() {
    enableTypeCheck();
    replaceTypesWithColors();

    fold("[1,2].concat(1).concat(2,['abc']).concat('abc')", "[1,2].concat(1,2,['abc'],'abc')");
    fold("[].concat(['abc']).concat(1).concat([2,3])", "['abc'].concat(1,[2,3])");

    // cannot fold concat based on type information
    foldSame("returnArrayType().concat(returnArrayType()).concat(1).concat(2)");
    foldSame("returnArrayType().concat(returnUnionType()).concat(1).concat(2)");
    fold(
        "[1,2,1].concat(1).concat(returnArrayType()).concat(2)",
        "[1,2,1].concat(1).concat(returnArrayType(),2)");
    fold(
        "[1].concat(1).concat(2).concat(returnArrayType())",
        "[1].concat(1,2).concat(returnArrayType())");
    foldSame("[].concat(1).concat(returnArrayType())");
    foldSame("obj.concat([1,2]).concat(1)");
  }

  @Test
  public void testRemoveArrayLiteralFromFrontOfConcat() {
    enableTypeCheck();
    // Keep Stage 1 JSTypes on the AST (without multistage Color conversion from enableNormalize())
    // so tryFoldKnownStringMethods exercises the stringNode.hasColor() guard on JSType nodes.
    disableMultistageCompilation();

    fold("[].concat([1,2,3],1)", "[1,2,3].concat(1)");

    foldSame("[1,2,3].concat(returnArrayType())");
    // Call method with the same name as Array.prototype.concat
    foldSame("obj.concat([1,2,3])");

    foldSame("[].concat(1,[1,2,3])");
    foldSame("[].concat(1)");
    fold("[].concat([1])", "[1].concat()");

    // Chained folding of empty array lit
    fold("[].concat([], [1,2,3], [4])", "[1,2,3].concat([4])");
    fold("[].concat([]).concat([1]).concat([2,3])", "[1].concat([2,3])");

    // Cannot fold based on type information
    foldSame("[].concat(returnArrayType(),1)");
    foldSame("[].concat(returnArrayType())");
    foldSame("[].concat(returnUnionType())");
  }

  @Test
  public void testArrayOfSpread() {
    fold("x = Array.of(...['a', 'b', 'c'])", "x = [...['a', 'b', 'c']]");
    fold("x = Array.of(...['a', 'b', 'c',])", "x = [...['a', 'b', 'c']]");
    fold("x = Array.of(...['a'], ...['b', 'c'])", "x = [...['a'], ...['b', 'c']]");
    fold("x = Array.of('a', ...['b', 'c'])", "x = ['a', ...['b', 'c']]");
    fold("x = Array.of('a', ...['b', 'c'])", "x = ['a', ...['b', 'c']]");
  }

  @Test
  public void testArrayOfNoSpread() {
    fold("x = Array.of('a', 'b', 'c')", "x = ['a', 'b', 'c']");
    fold("x = Array.of('a', ['b', 'c'])", "x = ['a', ['b', 'c']]");
    fold("x = Array.of('a', ['b', 'c'],)", "x = ['a', ['b', 'c']]");
  }

  @Test
  public void testArrayOfNoArgs() {
    fold("x = Array.of()", "x = []");
  }

  @Test
  public void testArrayOfNoChange() {
    foldSame("x = Array.of.apply(window, ['a', 'b', 'c'])");
    foldSame("x = ['a', 'b', 'c']");
    foldSame("x = [Array.of, 'a', 'b', 'c']");
  }

  @Test
  public void testFoldArrayBug() {
    foldSame("Array[123]()");
  }

  @Test
  public void testFoldArrayIsArray() {
    // Under ECMA-262 § 23.1.2.2 and § 7.2.2 (IsArray), Array.isArray determines whether the
    // argument is an Array exotic object.

    // Positive fold cases (Array literals)
    fold("x = Array.isArray([])", "x = true");
    fold("x = Array.isArray([,])", "x = true");
    fold("x = Array.isArray([1, 2, 3])", "x = true");
    fold("x = Array.isArray(['a', 'b'])", "x = true");

    // Positive fold cases (Non-array primitives)
    fold("x = Array.isArray(123)", "x = false");
    fold("x = Array.isArray(1n)", "x = false");
    fold("x = Array.isArray(0)", "x = false");
    fold("x = Array.isArray('hello')", "x = false");
    fold("x = Array.isArray('')", "x = false");
    fold("x = Array.isArray(`abc`)", "x = false");
    fold("x = Array.isArray(true)", "x = false");
    fold("x = Array.isArray(false)", "x = false");
    fold("x = Array.isArray(null)", "x = false");
    fold("x = Array.isArray(undefined)", "x = false");
    fold("x = Array.isArray(void 0)", "x = false");
    fold("x = Array.isArray(NaN)", "x = false");
    fold("x = Array.isArray(Infinity)", "x = false");
    fold("x = Array.isArray(-Infinity)", "x = false");

    // Positive fold cases (Object literals & other reference types)
    fold("x = Array.isArray({})", "x = false");
    fold("x = Array.isArray({0: 'a', length: 1})", "x = false");
    fold("x = Array.isArray(/abc/)", "x = false");
    fold("x = Array.isArray(function() {})", "x = false");
    fold("x = Array.isArray(() => {})", "x = false");
    fold("x = Array.isArray(class {})", "x = false");

    // Positive fold cases (Omitted argument -> evaluates as undefined)
    fold("x = Array.isArray()", "x = false");

    // Negative / Guard cases (MUST NOT fold)
    foldSame("x = Array.isArray(x)"); // unknown variable
    foldSame("x = Array.isArray(foo())"); // side-effecting function call
    foldSame("x = Array.isArray((foo(), []))"); // side-effecting sequence expression
    foldSame("x = Array.isArray([foo()])"); // array literal containing side-effecting element
    foldSame("x = Array.isArray([...x])"); // array literal with spread element
    foldSame("x = Array.isArray(class extends foo() {})");
    foldSame("x = Array.isArray(class { static { foo(); } })");
    foldSame("x = Array.isArray(class { [foo()]() {} })");
    foldSame("x = Array.isArray([], 1)"); // unexpected extra arguments
    foldSame("x = window.Array.isArray([])"); // non-standard qualified receiver
    fold(
        "function f(Array) { return Array.isArray([]); }",
        "function f(Array$jscomp$1) { return Array$jscomp$1.isArray([]); }"); // shadowed Array
    // identifier
  }

  @Test
  public void testBatchD_objectStaticMethods() {
    // OPP-016: Object.keys, Object.values, Object.entries guards and current behavior
    foldSame("x = Object.keys({a: 1, b: 2})");
    foldSame("x = Object.keys({})");
    foldSame("x = Object.values({a: 1, b: 2})");
    foldSame("x = Object.entries({a: 1, b: 2})");
    foldSame("x = Object.keys(obj)");
    foldSame("x = Object.keys({a: foo(), b: 2})");
    foldSame("x = Object.values({get a() { return 1; }})");

    // OPP-017: Object.assign guards and current behavior
    foldSame("x = Object.assign({}, {a: 1}, {b: 2})");
    foldSame("x = Object.assign({a: 1}, {b: 2})");
    foldSame("x = Object.assign(target, {})");
    foldSame("x = Object.assign({}, obj)");
    foldSame("x = Object.assign({}, {a: foo()})");
    foldSame("x = Object.assign({}, {get a() { return 1; }})");

    // OPP-018: Object.is guards and current behavior
    foldSame("x = Object.is('a', 'a')");
    foldSame("x = Object.is(1, 1)");
    foldSame("x = Object.is(NaN, NaN)");
    foldSame("x = Object.is(0, -0)");
    foldSame("x = Object.is(a, 'hello')");
    foldSame("x = Object.is(a, b)");
  }

  @Test
  public void testBatchD_mathAndNumberStaticMethods() {
    // OPP-019: Number.isInteger, Number.isFinite, Number.isNaN, Math methods
    foldSame("x = Number.isInteger(1)");
    foldSame("x = Number.isInteger(1.5)");
    foldSame("x = Number.isInteger('1')");
    foldSame("x = Number.isInteger(NaN)");
    foldSame("x = Number.isInteger(Infinity)");
    foldSame("x = Number.isInteger(x)");

    // Existing Math/Number fold checks and edge guards
    fold("Math.abs(-5)", "5");
    fold("Math.abs(5)", "5");
    fold("Math.sign(5)", "1");
    fold("Math.sign(-5)", "-1");
    fold("Math.trunc(5.7)", "5");
    fold("Math.trunc(-5.7)", "-5");
    fold("Math.clz32(1)", "31");

    fold("Number.isFinite(100)", "true");
    fold("Number.isFinite(Infinity)", "false");
    fold("Number.isNaN(NaN)", "true");
    fold("Number.isNaN(100)", "false");
    fold("Number.isNaN('hello')", "false");
    fold("Number.isFinite('100')", "false");
    foldSame("Number.isFinite(x)");
    foldSame("Math.abs(x)");
    foldSame("Math.sign(x)");
    foldSame("Math.trunc(x)");
  }

  private void foldSame(String js) {
    testSame(js);
  }

  private void fold(String js, String expected) {
    test(js, expected);
  }

  private void foldSameStringTyped(String js) {
    foldStringTyped(js, js);
  }

  private void foldStringTyped(String js, String expected) {
    test(
        "function f(/** string */ a) {" + js + "}",
        "function f(/** string */ a) {" + expected + "}");
  }

  @Test
  public void testStringSplit_uint32Limit() {
    late = false;
    fold("x = 'a,b'.split(',', 4294967296)", "x = []");
    fold("x = 'a,b'.split(',', 0)", "x = []");
    fold("x = 'a,b'.split(',', 1)", "x = ['a']");
    fold("x = 'a,b'.split(',', -1)", "x = ['a', 'b']");
  }
}
