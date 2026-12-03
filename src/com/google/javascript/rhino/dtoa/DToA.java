/*
 *
 * ***** BEGIN LICENSE BLOCK *****
 * Version: MPL 1.1/GPL 2.0
 *
 * The contents of this file are subject to the Mozilla Public License Version
 * 1.1 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 * http://www.mozilla.org/MPL/
 *
 * Software distributed under the License is distributed on an "AS IS" basis,
 * WITHOUT WARRANTY OF ANY KIND, either express or implied. See the License
 * for the specific language governing rights and limitations under the
 * License.
 *
 * The Original Code is Rhino code, released
 * May 6, 1999.
 *
 * The Initial Developer of the Original Code is
 * Netscape Communications Corporation.
 * Portions created by the Initial Developer are Copyright (C) 1997-1999
 * the Initial Developer. All Rights Reserved.
 *
 * Contributor(s):
 *   Waldemar Horwat
 *   Roger Lawrence
 *   Attila Szegedi
 *
 * Alternatively, the contents of this file may be used under the terms of
 * the GNU General Public License Version 2 or later (the "GPL"), in which
 * case the provisions of the GPL are applicable instead of those above. If
 * you wish to allow use of your version of this file only under the terms of
 * the GPL and not to allow others to use your version of this file under the
 * MPL, indicate your decision by deleting the provisions above and replacing
 * them with the notice and other provisions required by the GPL. If you do
 * not delete the provisions above, a recipient may use your version of this
 * file under either the MPL or the GPL.
 *
 * ***** END LICENSE BLOCK ***** */

/****************************************************************
 *
 * The author of this software is David M. Gay.
 *
 * Copyright (c) 1991, 2000, 2001 by Lucent Technologies.
 *
 * Permission to use, copy, modify, and distribute this software for any
 * purpose without fee is hereby granted, provided that this entire notice
 * is included in all copies of any software which is or includes a copy
 * or modification of this software and in all copies of the supporting
 * documentation for such software.
 *
 * THIS SOFTWARE IS BEING PROVIDED "AS IS", WITHOUT ANY EXPRESS OR IMPLIED
 * WARRANTY.  IN PARTICULAR, NEITHER THE AUTHOR NOR LUCENT MAKES ANY
 * REPRESENTATION OR WARRANTY OF ANY KIND CONCERNING THE MERCHANTABILITY
 * OF THIS SOFTWARE OR ITS FITNESS FOR ANY PARTICULAR PURPOSE.
 *
 ***************************************************************/
package com.google.javascript.rhino.dtoa;

import static com.google.common.base.Preconditions.checkArgument;

import java.math.BigInteger;

public final class DToA {

  private static final int Frac_mask = 0xfffff;
  private static final int Exp_shift = 20;
  private static final int Exp_msk1 = 0x100000;

  private static final int Bias = 1023;
  private static final int P = 53;

  private static final int Exp_shift1 = 20;
  private static final int Exp_mask = 0x7ff00000;
  private static final int Bndry_mask = 0xfffff;
  private static final int Log2P = 1;

  private static final int Exp_11 = 0x3ff00000;
  private static final int Ten_pmax = 22;
  private static final int Frac_mask1 = 0xfffff;
  private static final int Int_max = 14;

  private static final double tens[] = {
    1e0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11, 1e12, 1e13, 1e14, 1e15, 1e16,
    1e17, 1e18, 1e19, 1e20, 1e21, 1e22
  };

  private static int lo0bits(int y) {
    int k;
    int x = y;

    if ((x & 7) != 0) {
      if ((x & 1) != 0) return 0;
      if ((x & 2) != 0) {
        return 1;
      }
      return 2;
    }
    k = 0;
    if ((x & 0xffff) == 0) {
      k = 16;
      x >>>= 16;
    }
    if ((x & 0xff) == 0) {
      k += 8;
      x >>>= 8;
    }
    if ((x & 0xf) == 0) {
      k += 4;
      x >>>= 4;
    }
    if ((x & 0x3) == 0) {
      k += 2;
      x >>>= 2;
    }
    if ((x & 1) == 0) {
      k++;
      x >>>= 1;
      if ((x & 1) == 0) return 32;
    }
    return k;
  }

  /* Return the number (0 through 32) of most significant zero bits in x. */
  private static int hi0bits(int x) {
    int k = 0;

    if ((x & 0xffff0000) == 0) {
      k = 16;
      x <<= 16;
    }
    if ((x & 0xff000000) == 0) {
      k += 8;
      x <<= 8;
    }
    if ((x & 0xf0000000) == 0) {
      k += 4;
      x <<= 4;
    }
    if ((x & 0xc0000000) == 0) {
      k += 2;
      x <<= 2;
    }
    if ((x & 0x80000000) == 0) {
      k++;
      if ((x & 0x40000000) == 0) return 32;
    }
    return k;
  }

  private static void stuffBits(byte bits[], int offset, int val) {
    bits[offset] = (byte) (val >> 24);
    bits[offset + 1] = (byte) (val >> 16);
    bits[offset + 2] = (byte) (val >> 8);
    bits[offset + 3] = (byte) (val);
  }

  /* Convert d into the form b*2^e, where b is an odd integer.  b is the returned
   * Bigint and e is the returned binary exponent.  Return the number of significant
   * bits in b in bits.  d must be finite and nonzero. */
  private static BigInteger d2b(double d, int[] e, int[] bits) {
    byte dbl_bits[];
    int i, k, y, z, de;
    long dBits = Double.doubleToLongBits(d);
    int d0 = (int) (dBits >>> 32);
    int d1 = (int) (dBits);

    z = d0 & Frac_mask;
    d0 &= 0x7fffffff; /* clear sign bit, which we ignore */

    if ((de = (d0 >>> Exp_shift)) != 0) z |= Exp_msk1;

    if ((y = d1) != 0) {
      dbl_bits = new byte[8];
      k = lo0bits(y);
      y >>>= k;
      if (k != 0) {
        y |= z << (32 - k);
        z >>= k;
      }
      stuffBits(dbl_bits, 4, y);
      stuffBits(dbl_bits, 0, z);
      i = (z != 0) ? 2 : 1;
    } else {
      //        JS_ASSERT(z);
      dbl_bits = new byte[4];
      k = lo0bits(z);
      z >>>= k;
      stuffBits(dbl_bits, 0, z);
      k += 32;
      i = 1;
    }
    if (de != 0) {
      e[0] = de - Bias - (P - 1) + k;
      bits[0] = P - k;
    } else {
      e[0] = de - Bias - (P - 1) + 1 + k;
      // Match Gay's dtoa.c `hi0bits(x[i - 1])`: read the highest nonzero 32-bit word (`z` when
      // nonzero, otherwise the shifted/merged lower word `y`).
      bits[0] = 32 * i - hi0bits(z != 0 ? z : y);
    }
    return new BigInteger(dbl_bits);
  }



  /* dtoa for IEEE arithmetic (dmg): convert double to ASCII string.
   *
   * Inspired by "How to Print Floating-Point Numbers Accurately" by
   * Guy L. Steele, Jr. and Jon L. White [Proc. ACM SIGPLAN '90, pp. 92-101].
   *
   * Modifications:
   *  1. Rather than iterating, we use a simple numeric overestimate
   *     to determine k = floor(log10(d)).  We scale relevant
   *     quantities using O(log2(k)) rather than O(k) multiplications.
   *  2. For some modes > 2 (corresponding to ecvt and fcvt), we don't
   *     try to generate digits strictly left to right.  Instead, we
   *     compute with fewer bits and propagate the carry if necessary
   *     when rounding the final digit up.  This is often faster.
   *  3. Under the assumption that input will be rounded nearest,
   *     mode 0 renders 1e23 as 1e23 rather than 9.999999999999999e22.
   *     That is, we allow equality in stopping tests when the
   *     round-nearest rule will give the same floating-point value
   *     as would satisfaction of the stopping test with strict
   *     inequality.
   *  4. We remove common factors of powers of 2 from relevant
   *     quantities.
   *  5. When converting floating-point integers less than 1e16,
   *     we use floating-point arithmetic rather than resorting
   *     to multiple-precision integers.
   *  6. When asked to produce fewer than 15 digits, we first try
   *     to get by with floating-point arithmetic; we resort to
   *     multiple-precision integer arithmetic only if we cannot
   *     guarantee that the floating-point calculation has given
   *     the correctly rounded result.  For k requested digits and
   *     "uniformly" distributed input, the probability is
   *     something like 10^(k-15) that we must resort to the Long
   *     calculation.
   */

  private static int word0(double d) {
    long dBits = Double.doubleToLongBits(d);
    return (int) (dBits >> 32);
  }

  private static double setWord0(double d, int i) {
    long dBits = Double.doubleToLongBits(d);
    dBits = ((long) i << 32) | (dBits & 0x0FFFFFFFFL);
    return Double.longBitsToDouble(dBits);
  }

  private static int word1(double d) {
    long dBits = Double.doubleToLongBits(d);
    return (int) (dBits);
  }

  /* Return b * 5^k.  k must be nonnegative. */
  // XXXX the C version built a cache of these
  private static BigInteger pow5mult(BigInteger b, int k) {
    return b.multiply(BigInteger.valueOf(5).pow(k));
  }

  private static boolean roundOff(StringBuilder buf) {
    int i = buf.length();
    while (i != 0) {
      --i;
      char c = buf.charAt(i);
      if (c != '9') {
        buf.setCharAt(i, (char) (c + 1));
        buf.setLength(i + 1);
        return false;
      }
    }
    buf.setLength(0);
    return true;
  }

  /*
   * Shortest decimal significand that yields positive finite d when read in and rounded to
   * nearest, with trailing zeros suppressed. Always emits at least one digit and returns the
   * decimal point position relative to the first digit.
   */
  private static int jsDtoa(double d, StringBuilder buf) {
    // NOMUTANTS(SBR): Internal fail-fast precondition; sole caller numberToString already filters NaN, zero, negative, and infinite values.
    checkArgument(d > 0.0 && Double.isFinite(d));

    int b2, b5, i, j, j1, k, m2, s2, s5;
    char dig;
    long L;
    long x;
    BigInteger b, b1, delta, mlo, mhi, S;
    int[] be = new int[1];
    int[] bbits = new int[1];
    double d2, ds;
    boolean specCase;
    boolean denorm;
    boolean kCheck;

    b = d2b(d, be, bbits);
    if ((i = (word0(d) >>> Exp_shift1 & (Exp_mask >> Exp_shift1))) != 0) {
      d2 = setWord0(d, (word0(d) & Frac_mask1) | Exp_11);
      /* log(x)   ~=~ log(1.5) + (x-1.5)/1.5
       * log10(x)  =  log(x) / log(10)
       *      ~=~ log(1.5)/log(10) + (x-1.5)/(1.5*log(10))
       * log10(d) = (i-Bias)*log(2)/log(10) + log10(d2)
       *
       * This suggests computing an approximation k to log10(d) by
       *
       * k = (i - Bias)*0.301029995663981
       *  + ( (d2-1.5)*0.289529654602168 + 0.176091259055681 );
       *
       * We want k to be too large rather than too small.
       * The error in the first-order Taylor series approximation
       * is in our favor, so we just round up the constant enough
       * to compensate for any error in the multiplication of
       * (i - Bias) by 0.301029995663981; since |i - Bias| <= 1077,
       * and 1077 * 0.30103 * 2^-52 ~=~ 7.2e-14,
       * adding 1e-13 to the constant term more than suffices.
       * Hence we adjust the constant term to 0.1760912590558.
       * (We could get a more accurate k by invoking log10,
       *  but this is probably not worthwhile.)
       */
      i -= Bias;
      denorm = false;
    } else {
      /* d is denormalized */
      i = bbits[0] + be[0] + (Bias + (P - 1) - 1);
      // Treat word1(d) as unsigned 32-bit (matching ULong in Gay's dtoa.c) so i == 32 subnormals
      // with bit 31 set do not sign-extend to a negative long and make d2 negative.
      long loWord = Integer.toUnsignedLong(word1(d));
      x = (i > 32) ? ((long) word0(d)) << (64 - i) | (loWord >>> (i - 32)) : loWord << (32 - i);
      //            d2 = x;
      //            word0(d2) -= 31*Exp_msk1; /* adjust exponent */
      d2 = setWord0(x, word0(x) - 31 * Exp_msk1);
      i -= (Bias + (P - 1) - 1) + 1;
      denorm = true;
    }
    /* At this point d = f*2^i, where 1 <= f < 2.  d2 is an approximation of f. */
    ds = (d2 - 1.5) * 0.289529654602168 + 0.1760912590558 + i * 0.301029995663981;
    k = (int) ds;
    if (ds < 0.0 && ds != k) k--; /* want k = floor(ds) */
    kCheck = true;
    if (k >= 0 && k <= Ten_pmax) {
      if (d < tens[k]) k--;
      // NOMUTANTS(SBR): Fast-path flag only; leaving kCheck true runs b.compareTo(S) < 0, which is false once tens[k] adjusts k.
      kCheck = false;
    }
    /* At this point floor(log10(d)) <= k <= floor(log10(d))+1.
    If kCheck is zero, we're guaranteed that k = floor(log10(d)). */
    j = bbits[0] - i - 1;
    /* At this point d = b/2^j, where b is an odd integer. */
    if (j >= 0) {
      b2 = 0;
      s2 = j;
    } else {
      b2 = -j;
      s2 = 0;
    }
    if (k >= 0) {
      b5 = 0;
      s5 = k;
      s2 += k;
    } else {
      b2 -= k;
      b5 = -k;
      s5 = 0;
    }
    /* At this point d/10^k = (b * 2^b2 * 5^b5) / (2^s2 * 5^s5), where b is an odd integer,
    b2 >= 0, b5 >= 0, s2 >= 0, and s5 >= 0. */

    /* Do we have a "small" integer? */

    if (be[0] >= 0 && k <= Int_max) {
      /* Yes. */
      ds = tens[k];
      for (; ; ) {
        L = (long) (d / ds);
        d -= L * ds;
        buf.append((char) ('0' + L));
        d *= 10.0;
        if (d == 0) break;
      }
      return k + 1;
    }

    m2 = b2;
    i = (denorm) ? be[0] + Bias + (P - 1) : 1 + P - bbits[0];
    /* i is 1 plus the number of trailing zero bits in d's significand. Thus,
    (2^m2 * 5^b5) / (2^(s2+i) * 5^s5) = (1/2 lsb of d)/10^k. */
    b2 += i;
    s2 += i;
    mhi = BigInteger.valueOf(1);
    /* (mhi * 2^m2 * 5^b5) / (2^s2 * 5^s5) = one-half of last input significant digit,
    divided by 10^k. */

    /* We still have d/10^k = (b * 2^b2 * 5^b5) / (2^s2 * 5^s5).  Reduce common factors in
    b2, m2, and s2 without changing the equalities. */
    if (m2 > 0 && s2 > 0) {
      i = (m2 < s2) ? m2 : s2;
      b2 -= i;
      m2 -= i;
      s2 -= i;
    }

    /* Fold b5 into b and mhi. */
    if (b5 > 0) {
      mhi = pow5mult(mhi, b5);
      b1 = mhi.multiply(b);
      b = b1;
    }
    /* Now we have d/10^k = (b * 2^b2) / (2^s2 * 5^s5) and
    (mhi * 2^m2) / (2^s2 * 5^s5) = one-half of last input significant digit, divided by 10^k. */

    S = BigInteger.valueOf(1);
    if (s5 > 0) S = pow5mult(S, s5);
    /* Now we have d/10^k = (b * 2^b2) / (S * 2^s2) and
    (mhi * 2^m2) / (S * 2^s2) = one-half of last input significant digit, divided by 10^k. */

    /* Check for special case that d is a normalized power of 2 above Double.MIN_NORMAL. */
    // NOMUTANTS(ROR): Only Double.MIN_NORMAL has word1 == 0, frac == 0, and biased exponent 1, and its 16/17-digit distances do not fall in (0.25 ULP, 0.5 ULP).
    boolean hasAsymmetricLowerUlp = (word0(d) & (Exp_mask & Exp_mask << 1)) != 0;
    specCase = false;
    if ((word1(d) == 0) && ((word0(d) & Bndry_mask) == 0) && hasAsymmetricLowerUlp) {
      /* The special case.  Here we want to be within a quarter of the last input
      significant digit instead of one half of it when the decimal output string's value is less than d.  */
      b2 += Log2P;
      s2 += Log2P;
      specCase = true;
    }

    /* Arrange for convenient computation of quotients:
     * shift left if necessary so divisor has 4 leading 0 bits.
     *
     * Perhaps we should just compute leading 28 bits of S once
     * and for all and pass them and a shift to quorem, so it
     * can do shifts and ors to compute the numerator for q.
     */
    byte[] S_bytes = S.toByteArray();
    int S_hiWord = 0;
    for (int idx = 0; idx < 4; idx++) {
      S_hiWord = (S_hiWord << 8);
      if (idx < S_bytes.length) S_hiWord |= (S_bytes[idx] & 0xFF);
    }
    if ((i = (((s5 != 0) ? 32 - hi0bits(S_hiWord) : 1) + s2) & 0x1f) != 0) i = 32 - i;
    /* i is the number of leading zero bits in the most significant word of S*2^s2. */
    if (i > 4) {
      i -= 4;
      b2 += i;
      m2 += i;
      s2 += i;
    } else if (i < 4) {
      i += 28;
      b2 += i;
      m2 += i;
      s2 += i;
    }
    /* Now S*2^s2 has exactly four leading zero bits in its most significant word. */
    if (b2 > 0) b = b.shiftLeft(b2);
    if (s2 > 0) S = S.shiftLeft(s2);
    /* Now we have d/10^k = b/S and
    (mhi * 2^m2) / S = maximum acceptable error, divided by 10^k. */
    if (kCheck) {
      if (b.compareTo(S) < 0) {
        k--;
        b = b.multiply(BigInteger.valueOf(10)); /* we botched the k estimate */
        mhi = mhi.multiply(BigInteger.valueOf(10));
      }
    }
    /* At this point 1 <= d/10^k = b/S < 10. */

    mhi = mhi.shiftLeft(m2);

    /* Compute mlo -- check for special case
     * that d is a normalized power of 2.
     */

    mlo = mhi;
    if (specCase) {
      mhi = mhi.shiftLeft(Log2P);
    }
    /* mlo/S = maximum acceptable error, divided by 10^k, if the output is less than d. */
    /* mhi/S = maximum acceptable error, divided by 10^k, if the output is greater than d. */

    for (; ; ) {
      BigInteger[] divResult = b.divideAndRemainder(S);
      b = divResult[1];
      dig = (char) (divResult[0].intValue() + '0');
      /* Do we yet have the shortest decimal string
       * that will round to d?
       */
      j = b.compareTo(mlo);
      /* j is b/S compared with mlo/S. */
      delta = S.subtract(mhi);
      j1 = (delta.signum() <= 0) ? 1 : b.compareTo(delta);
      /* j1 is b/S compared with 1 - mhi/S. */
      if ((j1 == 0) && ((word1(d) & 1) == 0)) {
        if (dig == '9') {
          buf.append('9');
          if (roundOff(buf)) {
            k++;
            buf.append('1');
          }
          return k + 1;
        }
        if (j > 0) dig++;
        buf.append(dig);
        return k + 1;
      }
      if ((j < 0) || ((j == 0) && ((word1(d) & 1) == 0))) {
        if (j1 > 0) {
          /* Either dig or dig+1 would work here as the least significant decimal digit.
          Use whichever would produce a decimal value closer to d. */
          b = b.shiftLeft(1);
          j1 = b.compareTo(S);
          if (((j1 > 0) || (j1 == 0 && ((dig & 1) == 1))) && (dig++ == '9')) {
            buf.append('9');
            if (roundOff(buf)) {
              k++;
              buf.append('1');
            }
            return k + 1;
          }
        }
        buf.append(dig);
        return k + 1;
      }
      if (j1 > 0) {
        if (dig == '9') {
          buf.append('9');
          if (roundOff(buf)) {
            k++;
            buf.append('1');
          }
          return k + 1;
        }
        buf.append((char) (dig + 1));
        return k + 1;
      }
      buf.append(dig);
      b = b.multiply(BigInteger.valueOf(10));
      // NOMUTANTS(LCR): Fast path avoiding a second BigInteger multiply when mlo and mhi share the same value.
      if (mlo == mhi) {
        mlo = mhi = mhi.multiply(BigInteger.valueOf(10));
      } else {
        mlo = mlo.multiply(BigInteger.valueOf(10));
        mhi = mhi.multiply(BigInteger.valueOf(10));
      }
    }
  }

  private static void jsDtostr(StringBuilder buffer, double d) {
    /* Position of decimal point relative to first digit returned by jsDtoa */
    int decPt = jsDtoa(d, buffer);
    /* Number of significand digits returned by jsDtoa */
    int nDigits = buffer.length();

    if (decPt < -5 || decPt > 21) {
      /* Insert a decimal point if more than one significand digit */
      if (nDigits != 1) {
        buffer.insert(1, '.');
      }
      buffer.append('e');
      if (decPt > 0) {
        buffer.append('+');
      }
      buffer.append(decPt - 1);
    } else if (nDigits < decPt) {
      /* Pad with zeros at the end */
      do {
        buffer.append('0');
      } while (buffer.length() < decPt);
    } else if (decPt != nDigits) {
      /* Some kind of a fraction in fixed notation */
      if (decPt > 0) {
        /* dd...dd . dd...dd */
        buffer.insert(decPt, '.');
      } else {
        /* 0 . 00...00dd...dd */
        for (int i = 0; i < 1 - decPt; i++) buffer.insert(0, '0');
        buffer.insert(1, '.');
      }
    }
  }

  public static String numberToString(double value) {
    if (Double.isNaN(value)) return "NaN";
    if (value == 0.0) return "0";
    if (value < 0) return "-" + numberToString(-value);
    if (Double.isInfinite(value)) return "Infinity";

    StringBuilder buffer = new StringBuilder();
    DToA.jsDtostr(buffer, value);
    return buffer.toString();
  }

  private DToA() {}
}
