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

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkNotNull;
import static com.google.common.base.Preconditions.checkState;
import static com.google.common.base.Strings.isNullOrEmpty;
import static com.google.javascript.jscomp.base.JSCompDoubles.ecmascriptToInt32;
import static com.google.javascript.jscomp.base.JSCompDoubles.ecmascriptToUint32;
import static java.lang.Math.abs;
import static java.lang.Math.max;
import static java.lang.Math.min;

import com.google.common.base.Ascii;
import com.google.common.collect.ImmutableList;
import com.google.javascript.jscomp.colors.StandardColors;
import com.google.javascript.rhino.IR;
import com.google.javascript.rhino.Node;
import com.google.javascript.rhino.Token;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** Just to fold known methods when they are called with constants. */
class PeepholeReplaceKnownMethods extends AbstractPeepholeOptimization {

  private static final String ECMA_WHITESPACE =
      "[ \t\n-\r\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+";
  private static final Pattern TRIM_BOTH_PATTERN =
      Pattern.compile("^" + ECMA_WHITESPACE + "|" + ECMA_WHITESPACE + "\\z");
  private static final Pattern TRIM_START_PATTERN = Pattern.compile("^" + ECMA_WHITESPACE);
  private static final Pattern TRIM_END_PATTERN = Pattern.compile(ECMA_WHITESPACE + "\\z");

  private final boolean late;
  private final boolean useTypes;

  /**
   * @param late When late is true, this mean we are currently running after most of the other
   *     optimizations. In this case we avoid changes that make the code larger (but otherwise
   *     easier to analyze - such as using string splitting).
   */
  PeepholeReplaceKnownMethods(boolean late, boolean useTypes) {
    this.late = late;
    this.useTypes = useTypes;
  }

  @Override
  Node optimizeSubtree(Node subtree) {
    if (NodeUtil.isGoogWeakUsageCall(subtree) && late) {
      // goog.weakUsage(x) -> x.
      Node name = subtree.getSecondChild().detach();
      subtree.replaceWith(name);
      reportChangeToEnclosingScope(name);
      return name;
    } else if (subtree.isCall()) {
      return tryFoldKnownMethods(subtree);
    }
    return subtree;
  }

  private Node tryFoldKnownMethods(Node subtree) {
    // For now we only support string methods .join(),
    // .indexOf(), .substring() and .substr()
    // array method concat()
    // and numeric methods parseInt() and parseFloat().

    checkArgument(subtree.isCall(), subtree);
    subtree = tryFoldArrayJoin(subtree);
    // tryFoldArrayJoin may return a string literal instead of a CALL node
    if (subtree.isCall()) {
      subtree = tryToFoldArrayConcat(subtree);
      checkState(subtree.isCall(), subtree);
      Node callTarget = checkNotNull(subtree.getFirstChild());

      if (callTarget.isGetProp()) {
        if (isASTNormalized() && callTarget.getFirstChild().isQualifiedName()) {
          switch (callTarget.getFirstChild().getQualifiedName()) {
            case "Array" -> {
              return tryFoldKnownArrayMethods(subtree, callTarget);
            }
            case "Math" -> {
              return tryFoldKnownMathMethods(subtree, callTarget);
            }
            case "Number" -> {
              return tryFoldKnownNumberMethods(subtree, callTarget);
            }
            case "String" -> {
              return tryFoldStringFromCharCode(subtree, callTarget);
            }
            default -> {}
          }
        }
        subtree = tryFoldKnownStringMethods(subtree, callTarget);
      } else if (callTarget.isName()) {
        subtree = tryFoldKnownNumericMethods(subtree, callTarget);
      }
    }

    return subtree;
  }

  private Node tryFoldStringFromCharCode(Node subtree, Node callTarget) {
    if (!callTarget.getString().equals("fromCharCode")) {
      return subtree;
    }

    // InlineCostEstimator assumes shortened identifiers, so count the full call separately.
    int callSize = "String.fromCharCode()".length();
    StringBuilder result = new StringBuilder();
    for (Node arg = callTarget.getNext(); arg != null; arg = arg.getNext()) {
      if (!NodeUtil.isNumericLiteral(arg)) {
        return subtree;
      }
      double value = NodeUtil.getNumericLiteralValue(arg);
      // Narrowing the ToInt32 result to char keeps the low 16 bits, as required by ToUint16.
      result.append((char) ecmascriptToInt32(value));
      callSize += CodeConsumer.formatNumber(abs(value)).length();
      if (!arg.isNumber()) {
        callSize++; // Unary sign.
      }
      if (arg.getNext() != null) {
        callSize++; // Comma.
      }
    }

    Node replacement = IR.string(result.toString()).srcref(subtree);
    if (InlineCostEstimator.getCost(replacement) > callSize) {
      return subtree;
    }
    subtree.replaceWith(replacement);
    reportChangeToEnclosingScope(replacement);
    return replacement;
  }

  /** Tries to evaluate a method on the Array object */
  private Node tryFoldKnownArrayMethods(Node subtree, Node callTarget) {
    checkArgument(subtree.isCall() && callTarget.isGetProp());

    // Method node might not be a string if callTarget is a GETELEM.
    // e.g. Array[something]()
    String methodName = callTarget.getString();
    return switch (methodName) {
      case "of" -> {
        subtree.removeFirstChild();

        Node arraylit = new Node(Token.ARRAYLIT);
        arraylit.addChildrenToBack(subtree.removeChildren());
        subtree.replaceWith(arraylit);
        reportChangeToEnclosingScope(arraylit);
        yield arraylit;
      }
      case "isArray" -> tryFoldArrayIsArray(subtree, callTarget);
      default -> subtree;
    };
  }

  /**
   * Try to evaluate Array.isArray:
   *
   * <pre><code>
   *     Array.isArray([]) -> true
   *     Array.isArray([1, 2, 3]) -> true
   *     Array.isArray({}) -> false
   *     Array.isArray(123) -> false
   *     Array.isArray('hello') -> false
   *     Array.isArray(null) -> false
   *     Array.isArray() -> false
   * </code></pre>
   */
  private Node tryFoldArrayIsArray(Node subtree, Node callTarget) {
    checkArgument(subtree.isCall() && callTarget.isGetProp());

    Node firstArg = callTarget.getNext();
    if (firstArg == null) {
      // Array.isArray() with 0 arguments evaluates to Array.isArray(undefined) -> false.
      Node newNode = NodeUtil.booleanNode(false).srcref(subtree);
      subtree.replaceWith(newNode);
      reportChangeToEnclosingScope(newNode);
      return newNode;
    }

    if (firstArg.getNext() != null) {
      // 2 or more arguments: preserve call to avoid dropping potential side effects or arguments.
      return subtree;
    }

    if (mayHaveSideEffects(firstArg)) {
      return subtree;
    }

    boolean isArray;
    if (firstArg.isArrayLit()) {
      isArray = true;
    } else if (NodeUtil.isImmutableValue(firstArg)
        || firstArg.isObjectLit()
        || firstArg.isRegExp()
        || firstArg.isFunction()
        || firstArg.isClass()) {
      isArray = false;
    } else {
      return subtree;
    }

    markFunctionsDeleted(subtree);
    Node newNode = NodeUtil.booleanNode(isArray).srcref(subtree);
    subtree.replaceWith(newNode);
    reportChangeToEnclosingScope(newNode);
    return newNode;
  }

  private Node tryFoldKnownNumberMethods(Node subtree, Node callTarget) {
    checkArgument(subtree.isCall() && callTarget.isGetProp());
    String methodName = callTarget.getString();
    switch (methodName) {
      case "parseInt", "parseFloat" -> {
        Node firstArg = callTarget.getNext();
        if ((firstArg != null && firstArg.isStringLit()) || NodeUtil.isNumericLiteral(firstArg)) {
          return tryFoldParseNumber(subtree, methodName, firstArg);
        }
        return subtree;
      }
      default -> {}
    }

    // Get the only number arg as a double as long as it is the only argument
    Node valueNode = callTarget.getNext();
    if (valueNode == null || valueNode.getNext() != null) {
      return subtree;
    }
    Double onlyArg = getSideEffectFreeNumberValueNoConversion(valueNode);
    Node replacement = null;
    if (onlyArg != null) {
      switch (methodName) {
        case "isFinite" -> replacement = NodeUtil.booleanNode(Double.isFinite(onlyArg));
        case "isNaN" -> replacement = NodeUtil.booleanNode(Double.isNaN(onlyArg));
        case "isSafeInteger" ->
            replacement =
                NodeUtil.booleanNode(
                    onlyArg < Math.pow(2, 53)
                        && onlyArg >= (-1 * (Math.pow(2, 53) - 1))
                        && onlyArg.longValue() == onlyArg.doubleValue());
        default -> {}
      }
    } else if (!mayHaveSideEffects(valueNode)
        && (NodeUtil.isImmutableValue(valueNode) || NodeUtil.isLiteralValue(valueNode, false))) {
      switch (methodName) {
        case "isFinite", "isNaN", "isSafeInteger" -> replacement = NodeUtil.booleanNode(false);
        default -> {}
      }
    }
    if (replacement != null) {
      subtree.replaceWith(replacement);
      reportChangeToEnclosingScope(replacement);
      return replacement;
    }
    return subtree;
  }

  /** Tries to evaluate a method on the Math object */
  private Node tryFoldKnownMathMethods(Node subtree, Node callTarget) {
    checkArgument(subtree.isCall() && callTarget.isGetProp());

    // first collect the arguments, if they are all numbers then we proceed
    List<Double> args = ImmutableList.of();
    for (Node arg = callTarget.getNext(); arg != null; arg = arg.getNext()) {
      Double d = getSideEffectFreeNumberValue(arg);
      if (d != null) {
        if (args.isEmpty()) {
          // lazily allocate, most calls will not be optimizable
          args = new ArrayList<>();
        }
        args.add(d);
      } else {
        return subtree;
      }
    }
    Double replacement = null;
    String methodName = callTarget.getString();
    // NOTE: the standard does not define precision for these methods, but we are conservative, so
    // for now we only implement the methods that are guaranteed to not increase the size of the
    // numeric constants.
    if (args.size() == 1) {
      double arg = args.get(0);
      switch (methodName) {
        case "abs" -> replacement = Math.abs(arg);
        case "ceil" -> replacement = Math.ceil(arg);
        case "floor" -> replacement = Math.floor(arg);
        case "fround" -> {
          if (Double.isNaN(arg) || Double.isInfinite(arg) || arg == 0) {
            replacement = arg;
            // if the double is exactly representable as a float, then just cast since no rounding
            // is involved
          } else if ((float) arg == arg) {
            // TODO(b/155511629): This condition is always true after J2CL transpilation.
            replacement = Double.valueOf((float) arg);
          } else {
            // (float) arg does not necessarily use the correct rounding mode, so don't do anything
            replacement = null;
          }
        }
        case "round" -> {
          if (Double.isNaN(arg) || Double.isInfinite(arg)) {
            replacement = arg;
          } else if (arg >= -0.5
              && (arg < 0.0 || (arg == 0.0 && Double.doubleToRawLongBits(arg) < 0))) {
            replacement = -0.0;
          } else if (arg == Math.floor(arg)) {
            // Already an integer. Math.round(double) saturates at the long range, so it would
            // turn e.g. 1e20 into 2^63.
            replacement = arg;
          } else {
            replacement = (double) Math.round(arg);
          }
        }
        case "sign" -> replacement = Math.signum(arg);
        case "trunc" -> {
          if (Double.isNaN(arg) || Double.isInfinite(arg)) {
            replacement = arg;
          } else {
            replacement = Math.signum(arg) * Math.floor(Math.abs(arg));
          }
        }
        case "clz32" ->
            replacement = (double) Integer.numberOfLeadingZeros(ecmascriptToUint32(arg));
        default -> {}
      }
    }
    // handle the variadic functions now if we haven't already
    // For each of these we could allow for some of the values to be unknown and either reduce to
    // NaN or simplify the existing args. e.g. Math.max(3, x, 2) -> Math.max(3, x)
    if (replacement == null) {
      switch (methodName) {
        case "max" -> {
          double result = Double.NEGATIVE_INFINITY;
          for (Double d : args) {
            result = max(result, d);
          }
          replacement = result;
        }
        case "min" -> {
          double result = Double.POSITIVE_INFINITY;
          for (Double d : args) {
            result = min(result, d);
          }
          replacement = result;
        }
        case "imul" -> {
          if (args.size() < 2) {
            replacement = 0d;
          } else {
            // Ignore args3+
            replacement =
                (double) (ecmascriptToInt32(args.get(0)) * ecmascriptToInt32(args.get(1)));
          }
        }
        case "pow" -> {
          if (args.size() == 2) {
            replacement = Math.pow(args.get(0), args.get(1));
          }
        }
        default -> {}
      }
    }

    if (replacement != null) {
      Node numberNode = NodeUtil.numberNode(replacement, subtree);
      subtree.replaceWith(numberNode);
      reportChangeToEnclosingScope(numberNode);
      return numberNode;
    }
    return subtree;
  }


  /** Try to evaluate known String methods .indexOf(), .substr(), .substring() */
  private Node tryFoldKnownStringMethods(Node subtree, Node callTarget) {
    checkArgument(subtree.isCall() && callTarget.isGetProp());

    // check if this is a call on a string method
    // then dispatch to specific folding method.
    Node stringNode = callTarget.getFirstChild();

    boolean isStringLiteral = stringNode.isStringLit();
    String functionNameString = callTarget.getString();
    Node firstArg = callTarget.getNext();
    if (isStringLiteral) {
      if (functionNameString.equals("split")) {
        return tryFoldStringSplit(subtree, stringNode, firstArg);
      } else if (firstArg == null) {
        switch (functionNameString) {
          case "toLowerCase" -> {
            return tryFoldStringToLowerCase(subtree, stringNode);
          }
          case "toUpperCase" -> {
            return tryFoldStringToUpperCase(subtree, stringNode);
          }
          case "trim", "trimStart", "trimEnd", "trimLeft", "trimRight" -> {
            return tryFoldStringTrim(subtree, stringNode, functionNameString);
          }
          case "at" -> {
            return tryFoldStringAt(subtree, stringNode, null);
          }
          default -> {}
        }
      } else {
        if (NodeUtil.isImmutableValue(firstArg)) {
          switch (functionNameString) {
            case "indexOf", "lastIndexOf" -> {
              return tryFoldStringIndexOf(subtree, functionNameString, stringNode, firstArg);
            }
            case "includes" -> {
              return tryFoldStringIncludes(subtree, stringNode, firstArg);
            }
            case "startsWith" -> {
              return tryFoldStringStartsWith(subtree, stringNode, firstArg);
            }
            case "endsWith" -> {
              return tryFoldStringEndsWith(subtree, stringNode, firstArg);
            }
            case "at" -> {
              return tryFoldStringAt(subtree, stringNode, firstArg);
            }
            case "substr" -> {
              return tryFoldStringSubstr(subtree, stringNode, firstArg);
            }
            case "substring", "slice" -> {
              return tryFoldStringSubstringOrSlice(subtree, stringNode, firstArg);
            }
            case "charAt" -> {
              return tryFoldStringCharAt(subtree, stringNode, firstArg);
            }
            case "charCodeAt" -> {
              return tryFoldStringCharCodeAt(subtree, stringNode, firstArg);
            }
            case "replace" -> {
              return tryFoldStringReplace(subtree, stringNode, firstArg);
            }
            case "replaceAll" -> {
              return tryFoldStringReplaceAll(subtree, stringNode, firstArg);
            }
            default -> {}
          }
        }
      }
    }
    if (useTypes
        && firstArg != null
        && (isStringLiteral
            || (stringNode.hasColor() && StandardColors.STRING.equals(stringNode.getColor())))) {
      if (subtree.hasXChildren(3)) {
        Double maybeStart = getSideEffectFreeNumberValue(firstArg);
        if (maybeStart != null) {
          int start = maybeStart.intValue();
          Double maybeLengthOrEnd = getSideEffectFreeNumberValue(firstArg.getNext());
          if (maybeLengthOrEnd != null) {
            switch (functionNameString) {
              case "substr" -> {
                int length = maybeLengthOrEnd.intValue();
                if (start >= 0 && length == 1) {
                  return replaceWithCharAt(subtree, callTarget, firstArg);
                }
              }
              case "substring", "slice" -> {
                int end = maybeLengthOrEnd.intValue();
                // unlike slice and substring, chatAt can not be used with negative indexes
                if (start >= 0 && end - start == 1) {
                  return replaceWithCharAt(subtree, callTarget, firstArg);
                }
              }
              default -> {}
            }
          }
        }
      }
    }
    return subtree;
  }

  /** Try to evaluate known Numeric methods parseInt(), parseFloat() */
  private Node tryFoldKnownNumericMethods(Node subtree, Node callTarget) {
    checkArgument(subtree.isCall());

    if (isASTNormalized()) {
      // check if this is a call on a string method
      // then dispatch to specific folding method.
      String functionNameString = callTarget.getString();
      Node firstArgument = callTarget.getNext();
      if ((firstArgument != null)
          && (firstArgument.isStringLit() || NodeUtil.isNumericLiteral(firstArgument))
          && (functionNameString.equals("parseInt") || functionNameString.equals("parseFloat"))) {
        subtree = tryFoldParseNumber(subtree, functionNameString, firstArgument);
      }
    }
    return subtree;
  }


  /**
   * Returns The lowered string Node.
   *
   * <p>This method is believed to be correct independent of the locale of the compiler and the JSVM
   * executing the compiled code, assuming both are implementations of Unicode are correct.
   *
   * @see <a href="https://tc39.es/ecma262/#sec-string.prototype.tolowercase"></a>
   * @see <a href="https://unicode.org/faq/casemap_charprop.html#5"></a>
   * @see <a
   *     href="https://docs.oracle.com/javase/8/docs/api/java/lang/String.html#toLowerCase-java.util.Locale-"></a>
   */
  private Node tryFoldStringToLowerCase(Node subtree, Node stringNode) {
    String lowered = stringNode.getString().toLowerCase(Locale.ROOT);
    Node replacement = IR.string(lowered);
    subtree.replaceWith(replacement);
    reportChangeToEnclosingScope(replacement);
    return replacement;
  }

  /**
   * Returns The upped string Node.
   *
   * <p>This method is believed to be correct independent of the locale of the compiler and the JSVM
   * executing the compiled code, assuming both are implementations of Unicode are correct.
   *
   * @see <a href="https://tc39.es/ecma262/#sec-string.prototype.touppercase"></a>
   * @see <a href="https://unicode.org/faq/casemap_charprop.html#5"></a>
   * @see <a
   *     href="https://docs.oracle.com/javase/8/docs/api/java/lang/String.html#toUpperCase-java.util.Locale-"></a>
   */
  private Node tryFoldStringToUpperCase(Node subtree, Node stringNode) {
    String upped = stringNode.getString().toUpperCase(Locale.ROOT);
    Node replacement = IR.string(upped);
    subtree.replaceWith(replacement);
    reportChangeToEnclosingScope(replacement);
    return replacement;
  }

  /**
   * @return The trimmed string Node.
   */
  private Node tryFoldStringTrim(Node subtree, Node stringNode, String functionName) {
    // See ECMA-262 § 22.1.3.32 (trim), § 22.1.3.34 (trimStart), § 22.1.3.33 (trimEnd),
    // Annex B.2.2.15 (trimLeft), Annex B.2.2.16 (trimRight), § 12.2, and § 12.3
    // All Unicode whitespace + LineTerminator + BOM
    String result =
        switch (functionName) {
          case "trim" -> TRIM_BOTH_PATTERN.matcher(stringNode.getString()).replaceAll("");
          case "trimStart", "trimLeft" ->
              TRIM_START_PATTERN.matcher(stringNode.getString()).replaceAll("");
          case "trimEnd", "trimRight" ->
              TRIM_END_PATTERN.matcher(stringNode.getString()).replaceAll("");
          default -> null;
        };
    if (result == null) {
      return subtree;
    }
    Node replacement = IR.string(result).srcref(subtree);
    subtree.replaceWith(replacement);
    reportChangeToEnclosingScope(replacement);
    return replacement;
  }

  /**
   * @param input string representation of a number
   * @return string with leading and trailing zeros removed
   */
  private static String normalizeNumericString(String input) {
    if (isNullOrEmpty(input)) {
      return input;
    }

    int startIndex = 0;
    int endIndex = input.length() - 1;

    // Remove leading zeros
    while (startIndex < input.length()
        && input.charAt(startIndex) == '0'
        && input.charAt(startIndex) != '.') {
      startIndex++;
    }

    // Remove trailing zeros only after the decimal
    if (input.indexOf('.') >= 0) {
      while (endIndex >= 0 && input.charAt(endIndex) == '0') {
        endIndex--;
      }
      if (input.charAt(endIndex) == '.') {
        endIndex--;
      }
    }
    if (startIndex >= endIndex) {
      return input;
    }

    return input.substring(startIndex, endIndex + 1);
  }

  /**
   * Try to evaluate parseInt, parseFloat:
   *
   * <pre><code>
   *     parseInt("1") -> 1
   *     parseInt("1", 10) -> 1
   *     parseFloat("1.11") -> 1.11
   * </code></pre>
   */
  private Node tryFoldParseNumber(Node n, String functionName, Node firstArg) {
    checkArgument(n.isCall());

    boolean isParseInt = functionName.equals("parseInt");
    Node secondArg = firstArg.getNext();

    // Second argument is only used as the radix for parseInt
    int radix = 0;
    if (secondArg != null) {
      if (!isParseInt) {
        return n;
      }

      // Third-argument and non-numeric second arg are problematic. Discard.
      if (secondArg.getNext() != null || !secondArg.isNumber()) {
        return n;
      } else {
        double tmpRadix = secondArg.getDouble();
        if (tmpRadix != (int) tmpRadix) {
          return n;
        }
        radix = (int) tmpRadix;
        if (radix < 0 || radix == 1 || radix > 36) {
          return n;
        }
      }
    }

    if (!isParseInt) {
      // parseFloat logic
      String stringVal;
      if (NodeUtil.isNumericLiteral(firstArg)) {
        double value = NodeUtil.getNumericLiteralValue(firstArg);
        // parseFloat converts its argument to a string first, so numeric -0 becomes "0".
        Node numericNode = NodeUtil.numberNode(value == 0 ? 0 : value, n);
        n.replaceWith(numericNode);
        reportChangeToEnclosingScope(numericNode);
        return numericNode;
      } else {
        stringVal = getSideEffectFreeStringValue(firstArg);
        if (stringVal == null) {
          return n;
        }
        Double checkVal = NodeUtil.getStringNumberValue(stringVal);
        if (checkVal == null) {
          return n;
        }
        stringVal = NodeUtil.trimJsWhiteSpace(stringVal);
        if (stringVal.isEmpty()) {
          return n;
        }
        if (stringVal.equals("0")) {
          Node newNode = IR.number(0);
          n.replaceWith(newNode);
          reportChangeToEnclosingScope(newNode);
          return newNode;
        }
        String normalizedNewVal = "0";
        try {
          double newVal = Double.parseDouble(stringVal);
          Node newNode = NodeUtil.numberNode(newVal, n);
          normalizedNewVal = normalizeNumericString(String.valueOf(newVal));
          if (!normalizeNumericString(stringVal).equals(normalizedNewVal)) {
            return n;
          }
          n.replaceWith(newNode);
          reportChangeToEnclosingScope(newNode);
          return newNode;
        } catch (NumberFormatException e) {
          return n;
        }
      }
    }

    // parseInt logic following ECMA-262 semantics
    String stringVal = getSideEffectFreeStringValue(firstArg);
    if (stringVal == null) {
      return n;
    }

    stringVal = NodeUtil.trimJsWhiteSpace(stringVal);
    if (stringVal.isEmpty()) {
      return n;
    }

    boolean isNegative = false;
    if (stringVal.startsWith("-")) {
      isNegative = true;
      stringVal = stringVal.substring(1);
    } else if (stringVal.startsWith("+")) {
      stringVal = stringVal.substring(1);
    }

    if (radix == 0 || radix == 16) {
      if (stringVal.length() > 1 && Ascii.equalsIgnoreCase(stringVal.substring(0, 2), "0x")) {
        radix = 16;
        stringVal = stringVal.substring(2);
      } else if (radix == 0) {
        if (!isEcmaScript5OrGreater() && stringVal.startsWith("0")) {
          return n;
        }
        radix = 10;
      }
    }

    int endDigitIndex = 0;
    while (endDigitIndex < stringVal.length()) {
      char c = stringVal.charAt(endDigitIndex);
      if (getRadixDigit(c, radix) < 0) {
        break;
      }
      endDigitIndex++;
    }

    if (endDigitIndex == 0) {
      return n;
    }

    String digits = stringVal.substring(0, endDigitIndex);
    double newVal;
    try {
      BigInteger bi = new BigInteger(digits, radix);
      newVal = bi.doubleValue();
    } catch (NumberFormatException e) {
      return n;
    }

    if (isNegative) {
      newVal = -newVal;
    }

    Node newNode = NodeUtil.numberNode(newVal, n);
    n.replaceWith(newNode);
    reportChangeToEnclosingScope(newNode);
    return newNode;
  }

  private static int getRadixDigit(char c, int radix) {
    if (c >= '0' && c <= '9') {
      int d = c - '0';
      return d < radix ? d : -1;
    }
    if (c >= 'a' && c <= 'z') {
      int d = c - 'a' + 10;
      return d < radix ? d : -1;
    }
    if (c >= 'A' && c <= 'Z') {
      int d = c - 'A' + 10;
      return d < radix ? d : -1;
    }
    return -1;
  }

  /**
   * Try to evaluate String.indexOf/lastIndexOf:
   *
   * <pre><code>
   *     "abcdef".indexOf("bc") -> 1
   *     "abcdefbc".indexOf("bc", 3) -> 6
   * </code></pre>
   */
  private Node tryFoldStringIndexOf(Node n, String functionName, Node lstringNode, Node firstArg) {
    checkArgument(n.isCall());
    checkArgument(lstringNode.isStringLit());

    String lstring = lstringNode.getString();
    boolean isIndexOf = functionName.equals("indexOf");
    Node secondArg = firstArg.getNext();
    String searchValue = getSideEffectFreeStringValue(firstArg);
    // searchValue must be a valid string.
    if (searchValue == null) {
      return n;
    }
    int fromIndex = isIndexOf ? 0 : lstring.length();
    if (secondArg != null) {
      // Third-argument and non-numeric second arg are problematic. Discard.
      if (secondArg.getNext() != null || !secondArg.isNumber()) {
        return n;
      } else {
        fromIndex = (int) secondArg.getDouble();
      }
    }
    int indexVal =
        isIndexOf
            ? lstring.indexOf(searchValue, fromIndex)
            : lstring.lastIndexOf(searchValue, fromIndex);
    Node newNode = NodeUtil.numberNode(indexVal, n);
    n.replaceWith(newNode);
    reportChangeToEnclosingScope(newNode);

    return newNode;
  }

  /**
   * Try to evaluate String.prototype.includes:
   *
   * <pre><code>
   *     "abcdef".includes("bc") -> true
   *     "abcdef".includes("bc", 2) -> false
   * </code></pre>
   */
  private Node tryFoldStringIncludes(Node n, Node lstringNode, Node firstArg) {
    checkArgument(n.isCall());
    checkArgument(lstringNode.isStringLit());

    if (firstArg.isRegExp()) {
      return n;
    }

    String lstring = lstringNode.getString();
    String searchValue = getSideEffectFreeStringValue(firstArg);
    if (searchValue == null) {
      return n;
    }

    Node secondArg = firstArg.getNext();
    int fromIndex = 0;
    if (secondArg != null) {
      if (secondArg.getNext() != null || mayHaveSideEffects(secondArg)) {
        return n;
      }
      if (NodeUtil.isNumericLiteral(secondArg)) {
        double posVal = NodeUtil.getNumericLiteralValue(secondArg);
        fromIndex = (int) Math.min(Math.max(posVal, 0), lstring.length());
      } else if (!NodeUtil.isNullOrUndefined(secondArg)) {
        return n;
      }
    }

    boolean contains = lstring.indexOf(searchValue, fromIndex) != -1;
    Node newNode = NodeUtil.booleanNode(contains).srcref(n);
    n.replaceWith(newNode);
    reportChangeToEnclosingScope(newNode);
    return newNode;
  }

  /**
   * Try to evaluate String.prototype.startsWith:
   *
   * <pre><code>
   *     "abcdef".startsWith("abc") -> true
   *     "abcdef".startsWith("bc", 1) -> true
   * </code></pre>
   */
  private Node tryFoldStringStartsWith(Node n, Node lstringNode, Node firstArg) {
    checkArgument(n.isCall());
    checkArgument(lstringNode.isStringLit());

    if (firstArg.isRegExp()) {
      return n;
    }

    String lstring = lstringNode.getString();
    String searchValue = getSideEffectFreeStringValue(firstArg);
    if (searchValue == null) {
      return n;
    }

    Node secondArg = firstArg.getNext();
    int start = 0;
    if (secondArg != null) {
      if (secondArg.getNext() != null || mayHaveSideEffects(secondArg)) {
        return n;
      }
      if (NodeUtil.isNumericLiteral(secondArg)) {
        double posVal = NodeUtil.getNumericLiteralValue(secondArg);
        start = (int) Math.min(Math.max(posVal, 0), lstring.length());
      } else if (!NodeUtil.isNullOrUndefined(secondArg)) {
        return n;
      }
    }

    boolean result = lstring.startsWith(searchValue, start);
    Node newNode = NodeUtil.booleanNode(result).srcref(n);
    n.replaceWith(newNode);
    reportChangeToEnclosingScope(newNode);
    return newNode;
  }

  /**
   * Try to evaluate String.prototype.endsWith:
   *
   * <pre><code>
   *     "abcdef".endsWith("def") -> true
   *     "abcdef".endsWith("de", 5) -> true
   * </code></pre>
   */
  private Node tryFoldStringEndsWith(Node n, Node lstringNode, Node firstArg) {
    checkArgument(n.isCall());
    checkArgument(lstringNode.isStringLit());

    if (firstArg.isRegExp()) {
      return n;
    }

    String lstring = lstringNode.getString();
    String searchValue = getSideEffectFreeStringValue(firstArg);
    if (searchValue == null) {
      return n;
    }

    Node secondArg = firstArg.getNext();
    int end = lstring.length();
    if (secondArg != null) {
      if (secondArg.getNext() != null || mayHaveSideEffects(secondArg)) {
        return n;
      }
      if (NodeUtil.isNumericLiteral(secondArg)) {
        double posVal = NodeUtil.getNumericLiteralValue(secondArg);
        end = (int) Math.min(Math.max(posVal, 0), lstring.length());
      } else if (secondArg.isNull()) {
        end = 0;
      } else if (NodeUtil.isUndefined(secondArg)) {
        end = lstring.length();
      } else {
        return n;
      }
    }

    int searchLength = searchValue.length();
    int start = end - searchLength;
    boolean result = start >= 0 && lstring.startsWith(searchValue, start);
    Node newNode = NodeUtil.booleanNode(result).srcref(n);
    n.replaceWith(newNode);
    reportChangeToEnclosingScope(newNode);
    return newNode;
  }

  /**
   * Try to evaluate String.prototype.at:
   *
   * <pre><code>
   *     "abcdef".at(0) -> "a"
   *     "abcdef".at(-1) -> "f"
   *     "abcdef".at(10) -> void 0
   * </code></pre>
   */
  private Node tryFoldStringAt(Node n, Node stringNode, Node firstArg) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());

    double posVal;
    if (firstArg == null) {
      posVal = 0.0;
    } else {
      if (firstArg.getNext() != null) {
        return n;
      }
      Double maybePos = getSideEffectFreeNumberValue(firstArg);
      if (maybePos == null) {
        return n;
      }
      posVal = maybePos.isNaN() ? 0.0 : maybePos;
    }

    String stringVal = stringNode.getString();
    int len = stringVal.length();

    Node replacement;
    if (Double.isInfinite(posVal) || posVal >= len || posVal <= -(len + 1)) {
      replacement = NodeUtil.newUndefinedNode(n);
    } else {
      long intPos = (long) posVal;
      long k = (intPos >= 0) ? intPos : len + intPos;
      if (k < 0 || k >= len) {
        replacement = NodeUtil.newUndefinedNode(n);
      } else {
        replacement = IR.string(String.valueOf(stringVal.charAt((int) k))).srcref(n);
      }
    }

    n.replaceWith(replacement);
    reportChangeToEnclosingScope(replacement);
    return replacement;
  }

  /** Try to fold an array join: ['a', 'b', 'c'].join('') -> 'abc'; */
  private Node tryFoldArrayJoin(Node n) {
    checkState(n.isCall(), n);
    Node callTarget = n.getFirstChild();

    if (callTarget == null || !callTarget.isGetProp()) {
      return n;
    }

    Node right = callTarget.getNext();
    if (right != null) {
      if (right.getNext() != null || !NodeUtil.isImmutableValue(right)) {
        return n;
      }
    }

    Node arrayNode = callTarget.getFirstChild();

    if (!arrayNode.isArrayLit() || !callTarget.getString().equals("join")) {
      return n;
    }

    if (right != null
        && (NodeUtil.isUndefined(right)
            || (right.isStringLit() && ",".equals(right.getString())))) {
      // "," is the default, it doesn't need to be explicit
      right.detach();
      reportChangeToEnclosingScope(n);
    }

    // logic above ensures that `right` is immutable, so no need to check for
    // side effects with getSideEffectFreeStringValue(right)
    String joinString =
        (right == null || NodeUtil.isUndefined(right)) ? "," : NodeUtil.getStringValue(right);
    List<Node> arrayFoldedChildren = new ArrayList<>();
    StringBuilder sb = null;
    int foldedSize = 0;
    Node prev = null;
    Node elem = arrayNode.getFirstChild();
    // Merges adjacent String nodes.
    while (elem != null) {
      if (NodeUtil.isImmutableValue(elem) || elem.isEmpty()) {
        if (sb == null) {
          sb = new StringBuilder();
        } else {
          sb.append(joinString);
        }
        String elementStr = NodeUtil.getArrayElementStringValue(elem);
        if (elementStr == null) {
          return n; // TODO(nickreid): Is this ever null?
        }
        sb.append(elementStr);
      } else {
        if (sb != null) {
          checkNotNull(prev);
          // + 2 for the quotes.
          foldedSize += sb.length() + 2;
          arrayFoldedChildren.add(IR.string(sb.toString()).srcrefIfMissing(prev));
          sb = null;
        }
        foldedSize += InlineCostEstimator.getCost(elem);
        arrayFoldedChildren.add(elem);
      }
      prev = elem;
      elem = elem.getNext();
    }

    if (sb != null) {
      checkNotNull(prev);
      // + 2 for the quotes.
      foldedSize += sb.length() + 2;
      arrayFoldedChildren.add(IR.string(sb.toString()).srcrefIfMissing(prev));
    }
    // one for each comma.
    foldedSize += arrayFoldedChildren.size() - 1;

    int originalSize = InlineCostEstimator.getCost(n);
    switch (arrayFoldedChildren.size()) {
      case 0 -> {
        Node emptyStringNode = IR.string("");
        n.replaceWith(emptyStringNode);
        reportChangeToEnclosingScope(emptyStringNode);
        return emptyStringNode;
      }
      case 1 -> {
        Node foldedStringNode = arrayFoldedChildren.remove(0);
        // The spread isn't valid outside any array literal (or would change meaning)
        // so don't try to fold it.
        if (foldedStringNode.isSpread() || foldedSize > originalSize) {
          return n;
        }
        if (foldedStringNode.isStringLit()) {
          arrayNode.detachChildren();
          n.replaceWith(foldedStringNode);
          reportChangeToEnclosingScope(foldedStringNode);
          return foldedStringNode;
        } else {
          // Because of special case behavior for `null` and `undefined` values, there's no safe way
          // to convert `[someNonStringValue].join()` to something shorter.
          // e.g. String(someNonStringValue) would turn `null` into `"null"`, which isn't right.
          return n;
        }
      }
      default -> {
        if (arrayNode.hasXChildren(arrayFoldedChildren.size())) {
          // No folding could actually be performed.
          return n;
        }
        int kJoinOverhead = "[].join()".length();
        foldedSize += kJoinOverhead;
        foldedSize += (right != null) ? InlineCostEstimator.getCost(right) : 0;
        if (foldedSize > originalSize) {
          return n;
        }
        arrayNode.detachChildren();
        for (Node node : arrayFoldedChildren) {
          arrayNode.addChildToBack(node);
        }
        reportChangeToEnclosingScope(arrayNode);
      }
    }

    return n;
  }

  /** Try to fold .substr() calls on strings */
  private Node tryFoldStringSubstr(Node n, Node stringNode, Node arg1) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());
    checkArgument(arg1 != null);

    int start;
    int length;
    String stringAsString = stringNode.getString();

    Double maybeStart = getSideEffectFreeNumberValue(arg1);
    if (maybeStart != null) {
      start = maybeStart.intValue();
    } else {
      return n;
    }

    Node arg2 = arg1.getNext();
    if (arg2 != null) {
      Double maybeLength = getSideEffectFreeNumberValue(arg2);
      if (maybeLength != null) {
        // An undefined length means "to the end of the string", the same as omitting it.
        length =
            NodeUtil.isUndefined(arg2) ? stringAsString.length() - start : maybeLength.intValue();
      } else {
        return n;
      }

      if (arg2.getNext() != null) {
        // If we got more args than we expected, bail out.
        return n;
      }
    } else {
      // parameter 2 not passed
      length = stringAsString.length() - start;
    }

    // Don't handle these cases. The specification actually does
    // specify the behavior in some of these cases, but we haven't
    // done a thorough investigation that it is correctly implemented
    // in all browsers.
    // Compare against the remaining length instead of computing start + length, which can
    // overflow when the length argument is large (e.g. Infinity saturates to Integer.MAX_VALUE).
    if ((start < 0) || (length < 0) || length > stringAsString.length() - start) {
      return n;
    }

    String result = stringAsString.substring(start, start + length);
    Node resultNode = IR.string(result);

    Node parent = n.getParent();
    n.replaceWith(resultNode);
    reportChangeToEnclosingScope(parent);
    return resultNode;
  }

  /** Try to fold .substring() or .slice() calls on strings */
  private Node tryFoldStringSubstringOrSlice(Node n, Node stringNode, Node arg1) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());
    checkArgument(arg1 != null);

    int start;
    int end;
    String stringAsString = stringNode.getString();

    Double maybeStart = getSideEffectFreeNumberValue(arg1);
    if (maybeStart != null) {
      start = maybeStart.intValue();
    } else {
      return n;
    }

    Node arg2 = arg1.getNext();
    if (arg2 != null) {
      Double maybeEnd = getSideEffectFreeNumberValue(arg2);
      if (maybeEnd != null) {
        // An undefined end means "to the end of the string", the same as omitting it.
        end = NodeUtil.isUndefined(arg2) ? stringAsString.length() : maybeEnd.intValue();
      } else {
        return n;
      }

      if (arg2.getNext() != null) {
        // If we got more args than we expected, bail out.
        return n;
      }
    } else {
      // parameter 2 not passed
      end = stringAsString.length();
    }

    // Don't handle these cases. The specification actually does
    // specify the behavior in some of these cases, but we haven't
    // done a thorough investigation that it is correctly implemented
    // in all browsers.
    if ((end > stringAsString.length())
        || (start > stringAsString.length())
        || (start < 0)
        || (end < 0)
        || (start > end)) {
      return n;
    }

    String result = stringAsString.substring(start, end);
    Node resultNode = IR.string(result);

    Node parent = n.getParent();
    n.replaceWith(resultNode);
    reportChangeToEnclosingScope(parent);
    return resultNode;
  }

  private Node replaceWithCharAt(Node n, Node callTarget, Node firstArg) {
    // TODO(moz): Maybe correct the arity of the function type here.
    callTarget.setString("charAt");
    firstArg.getNext().detach();
    reportChangeToEnclosingScope(firstArg);
    return n;
  }

  /** Try to fold .charAt() calls on strings */
  private Node tryFoldStringCharAt(Node n, Node stringNode, Node arg1) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());

    int index;
    String stringAsString = stringNode.getString();

    if (arg1 != null && arg1.isNumber() && arg1.getNext() == null) {
      index = (int) arg1.getDouble();
    } else {
      return n;
    }

    if (index < 0 || stringAsString.length() <= index) {
      // http://es5.github.com/#x15.5.4.4 says "" is returned when index is
      // out of bounds but we bail.
      return n;
    }

    Node resultNode = IR.string(stringAsString.substring(index, index + 1));
    Node parent = n.getParent();
    n.replaceWith(resultNode);
    reportChangeToEnclosingScope(parent);
    return resultNode;
  }

  /** Try to fold .replace() calls on strings */
  private Node tryFoldStringReplace(Node n, Node stringNode, Node arg1) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());

    Node arg2 = arg1.getNext();
    if (arg2 == null || arg2.getNext() != null) {
      // too few or too many parameters
      return n;
    }

    if (!arg1.isStringLit() || !arg2.isStringLit()) {
      // only string literals are supported for folding.
      return n;
    }

    String lookForPattern = arg1.getString();
    String replacementPattern = arg2.getString();
    if (replacementPattern.contains("$")) {
      // 'special' replacements aren't supported yet.
      return n;
    }

    String original = stringNode.getString();

    int index = original.indexOf(lookForPattern);
    if (index == -1) {
      return n;
    }

    // Java "replace" acts like JavaScript's "replaceAll" here we only want to replace the first
    // instance of the string
    String newString =
        original.substring(0, index)
            + replacementPattern
            + original.substring(index + lookForPattern.length());

    Node resultNode = IR.string(newString).srcref(stringNode);
    Node parent = n.getParent();
    n.replaceWith(resultNode);
    reportChangeToEnclosingScope(parent);
    return resultNode;
  }

  /** Try to fold .replaceAll() calls on strings */
  private Node tryFoldStringReplaceAll(Node n, Node stringNode, Node arg1) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());

    Node arg2 = arg1.getNext();
    if (arg2 == null || arg2.getNext() != null) {
      // too few or too many parameters
      return n;
    }

    if (!arg1.isStringLit() || !arg2.isStringLit()) {
      // only string literals are supported for folding.
      return n;
    }

    String replacementPattern = arg2.getString();
    if (replacementPattern.contains("$")) {
      // 'special' replacements aren't supported yet.
      return n;
    }

    // Java "replace" acts like JavaScript's "replaceAll" and replaces all occurrences.
    String original = stringNode.getString();
    String newString = original.replace(arg1.getString(), replacementPattern);

    Node resultNode = IR.string(newString).srcref(stringNode);
    Node parent = n.getParent();
    n.replaceWith(resultNode);
    reportChangeToEnclosingScope(parent);
    return resultNode;
  }

  /** Try to fold .charCodeAt() calls on strings */
  private Node tryFoldStringCharCodeAt(Node n, Node stringNode, Node arg1) {
    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());

    int index;
    String stringAsString = stringNode.getString();

    if (arg1 != null && arg1.isNumber() && arg1.getNext() == null) {
      index = (int) arg1.getDouble();
    } else {
      return n;
    }

    if (index < 0 || stringAsString.length() <= index) {
      // http://es5.github.com/#x15.5.4.5 says NaN is returned when index is
      // out of bounds but we bail.
      return n;
    }

    Node resultNode = IR.number(stringAsString.charAt(index));
    Node parent = n.getParent();
    n.replaceWith(resultNode);
    reportChangeToEnclosingScope(parent);
    return resultNode;
  }

  /**
   * Support function for jsSplit, find the first occurrence of separator within stringValue
   * starting at startIndex.
   */
  private static int jsSplitMatch(String stringValue, int startIndex, String separator) {

    if (startIndex + separator.length() > stringValue.length()) {
      return -1;
    }

    int matchIndex = stringValue.indexOf(separator, startIndex);

    if (matchIndex < 0) {
      return -1;
    }

    return matchIndex;
  }

  /** Implement the JS String.split method using a string separator. */
  private String[] jsSplit(String stringValue, String separator, int limit) {
    checkArgument(limit >= 0);
    checkArgument(stringValue != null);

    // For limits of 0, return an empty array
    if (limit == 0) {
      return new String[0];
    }

    // If a separator is not specified, return the entire string as
    // the only element of an array.
    if (separator == null) {
      return new String[] {stringValue};
    }

    List<String> splitStrings = new ArrayList<>();

    // If an empty string is specified for the separator, split apart each
    // character of the string.
    if (separator.isEmpty()) {
      for (int i = 0; i < stringValue.length() && i < limit; i++) {
        splitStrings.add(stringValue.substring(i, i + 1));
      }
    } else {
      int startIndex = 0;
      int matchIndex;
      while ((matchIndex = jsSplitMatch(stringValue, startIndex, separator)) >= 0
          && splitStrings.size() < limit) {
        splitStrings.add(stringValue.substring(startIndex, matchIndex));

        startIndex = matchIndex + separator.length();
      }

      if (splitStrings.size() < limit) {
        if (startIndex < stringValue.length()) {
          splitStrings.add(stringValue.substring(startIndex));
        } else {
          splitStrings.add("");
        }
      }
    }

    return splitStrings.toArray(new String[0]);
  }

  /** Try to fold .split() calls on strings */
  private Node tryFoldStringSplit(Node n, Node stringNode, Node arg1) {
    if (late) {
      return n;
    }

    checkArgument(n.isCall());
    checkArgument(stringNode.isStringLit());

    String separator = null;
    String stringValue = stringNode.getString();

    // Maximum number of possible splits
    int limit = stringValue.length() + 1;

    if (arg1 != null) {
      if (arg1.isStringLit() || arg1.isNull()) {
        // Only `undefined` means "no separator"; any other value is converted with ToString, so
        // `str.split(null)` splits on the text "null".
        separator = NodeUtil.getStringValue(arg1);
      } else {
        return n;
      }

      Node arg2 = arg1.getNext();
      if (arg2 != null) {
        if (NodeUtil.isNumericLiteral(arg2)) {
          long uint32Limit =
              Integer.toUnsignedLong(ecmascriptToUint32(NodeUtil.getNumericLiteralValue(arg2)));
          limit = (int) Math.min(uint32Limit, limit);
        } else {
          return n;
        }
      }
    }

    // Split the string and convert the returned array into JS nodes
    String[] stringArray = jsSplit(stringValue, separator, limit);
    Node arrayOfStrings = IR.arraylit();
    for (String element : stringArray) {
      arrayOfStrings.addChildToBack(IR.string(element).srcref(stringNode));
    }

    Node parent = n.getParent();
    n.replaceWith(arrayOfStrings);
    reportChangeToEnclosingScope(parent);
    return arrayOfStrings;
  }

  private Node tryToFoldArrayConcat(Node n) {
    checkArgument(n.isCall(), n);

    if (!isASTNormalized() || !useTypes) {
      return n;
    }
    ConcatFunctionCall concatFunctionCall = createConcatFunctionCallForNode(n);
    if (concatFunctionCall == null) {
      return n;
    }
    concatFunctionCall = tryToRemoveArrayLiteralFromFrontOfConcat(concatFunctionCall);
    checkNotNull(concatFunctionCall);
    return tryToFoldConcatChaining(concatFunctionCall);
  }

  /**
   * Check if we have this code pattern `[].concat(exactlyArrayArgument,...*)` and if yes replace
   * empty array literal from the front of concatenation by the first argument of concat function
   * call `[].concat(arr,1)` -> `arr.concat(1)`.
   */
  private ConcatFunctionCall tryToRemoveArrayLiteralFromFrontOfConcat(
      ConcatFunctionCall concatFunctionCall) {
    checkNotNull(concatFunctionCall);

    Node callNode = concatFunctionCall.callNode;
    Node arrayLiteralToRemove = concatFunctionCall.calleeNode;
    if (!arrayLiteralToRemove.isArrayLit() || arrayLiteralToRemove.hasChildren()) {
      return concatFunctionCall;
    }
    Node firstArg = concatFunctionCall.firstArgumentNode;
    if (!containsExactlyArray(firstArg)) {
      return concatFunctionCall;
    }

    firstArg.detach();
    arrayLiteralToRemove.replaceWith(firstArg);

    reportChangeToEnclosingScope(callNode);
    return createConcatFunctionCallForNode(callNode);
  }

  /**
   * Check if we have this code pattern `array.concat(...*).concat(sideEffectFreeArguments)` and if
   * yes fold chained concat functions, so `arr.concat(a).concat(b)` will be fold into
   * `arr.concat(a,b)`.
   */
  private Node tryToFoldConcatChaining(ConcatFunctionCall concatFunctionCall) {
    checkNotNull(concatFunctionCall);

    Node concatCallNode = concatFunctionCall.callNode;

    Node maybeFunctionCall = concatFunctionCall.calleeNode;
    if (!maybeFunctionCall.isCall()) {
      return concatCallNode;
    }
    ConcatFunctionCall previousConcatFunctionCall =
        createConcatFunctionCallForNode(maybeFunctionCall);
    if (previousConcatFunctionCall == null) {
      return concatCallNode;
    }
    // make sure that arguments in second concat function call can't change the array
    // so we can fold chained concat functions
    // to clarify, consider this code
    // here we can't fold concatenation
    // var a = [];
    // a.concat(1).concat(a.push(1)); -> [1,1]
    // a.concat(1,a.push(1)); -> [1,1,1]
    for (Node arg = concatFunctionCall.firstArgumentNode; arg != null; arg = arg.getNext()) {
      if (mayHaveSideEffects(arg)) {
        return concatCallNode;
      }
    }

    // perform folding
    Node previousConcatCallNode = previousConcatFunctionCall.callNode;
    Node arg = concatFunctionCall.firstArgumentNode;
    while (arg != null) {
      Node currentArg = arg;
      arg = arg.getNext();
      previousConcatCallNode.addChildToBack(currentArg.detach());
    }
    concatCallNode.replaceWith(previousConcatCallNode.detach());
    reportChangeToEnclosingScope(previousConcatCallNode);
    return previousConcatCallNode;
  }

  private abstract static class ConcatFunctionCall {
    private final Node callNode;
    private final Node calleeNode;
    private final @Nullable Node firstArgumentNode;

    ConcatFunctionCall(Node callNode, Node calleeNode, Node firstArgumentNode) {
      this.callNode = checkNotNull(callNode);
      this.calleeNode = checkNotNull(calleeNode);
      this.firstArgumentNode = firstArgumentNode;
    }
  }

  /**
   * If the argument node is a call to `Array.prototype.concat`, then return a `ConcatFunctionCall`
   * object for it, otherwise return `null`.
   */
  private static @Nullable ConcatFunctionCall createConcatFunctionCallForNode(Node n) {
    checkArgument(n.isCall(), n);
    Node callTarget = checkNotNull(n.getFirstChild());
    if (!callTarget.isGetProp() || !callTarget.getString().equals("concat")) {
      return null;
    }
    Node calleeNode = callTarget.getFirstChild();
    if (!containsExactlyArray(calleeNode)) {
      return null;
    }
    Node firstArgumentNode = n.getSecondChild();
    return new ConcatFunctionCall(n, calleeNode, firstArgumentNode) {};
  }

  /** Check if a node is a known array. Checks for array literals and nested .concat calls */
  private static boolean containsExactlyArray(Node n) {
    if (n == null) {
      return false;
    }

    if (n.isArrayLit()) {
      return true;
    }

    // Check for "[].concat(1)"
    if (!n.isCall()) {
      return false;
    }
    Node callee = n.getFirstChild();
    return callee.isGetProp()
        && callee.getString().equals("concat")
        && containsExactlyArray(callee.getFirstChild());
  }
}
