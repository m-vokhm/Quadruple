/*

 Copyright 2026 M.Vokhmentsev

 Licensed under the Apache License, Version 2.0 (the "License");
 you may not use this file except in compliance with the License.
 You may obtain a copy of the License at

     http://www.apache.org/licenses/LICENSE-2.0

 Unless required by applicable law or agreed to in writing, software
 distributed under the License is distributed on an "AS IS" BASIS,
 WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 See the License for the specific language governing permissions and
 limitations under the License.

*/

package com.mvohm.quadruple;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.WideInt.*;

/**
 * {@code pow(x, y)} for {@link QuadMath}.
 * <p>
 * For integer {@code y}, when {@code x^y} may be exactly representable or be a midpoint between two adjacent
 * representable values, it's computed exactly and rounded once: {@code x = M * 2^E} with an odd {@code M};
 * if {@code M == 1}, {@code x^y = 2^(y E)}; if {@code y > 0} and {@code M^y} has no more than 512 bits,
 * it's computed exactly. Otherwise, {@code x^y} has an odd significand with more than 130 bits (or is not a binary fraction
 * at all) and can be neither representable nor a midpoint.
 * <p>
 * In other cases, {@code |x|^y = exp(y ln|x|)}, where {@code ln|x|} has 256 fractional bits (or the relative precision
 * of 256 bits, for {@code x} close to 1), the product is exact, and the exponent is computed with 256 fractional bits.
 * Since {@code |y ln|x|| < 2^31}, the relative error of the result is less than about {@code 2^-215},
 * i.e. less than {@code 2^-86} ulp.
 */
final class Powers {

  private Powers() {}

  /** For {@code y} whose odd part has more bits, {@code M^y} is not computed exactly */
  private static final int EXACT_POWER_BITS = 512;
  /** For {@code |y E|} greater than this, {@code 2^(y E)} overflows or underflows */
  private static final double POWER_OF_TWO_LIMIT = 1e11;

  /** The kinds of {@code y} */
  private static final int NOT_INTEGER = 0, EVEN = 1, ODD = 2;

  /**
   * Assigns {@code x^y} to {@code result}, which may be the same instance as {@code x} or {@code y}
   * @return {@code result}
   */
  static Quadruple pow(Quadruple result, Quadruple x, Quadruple y) {
    if (y.isZero())
      return assign(result, false, EXPONENT_BIAS, 0, 0);
    if (x.isNaN() || y.isNaN())
      return result.assignNaN();
    if (y.isInfinite()) {
      final int c = compareWithOne(x);                        // |x| vs 1
      if (c == 0)
        return result.assignNaN();
      return c > 0 == y.negative ? assign(result, false, 0, 0, 0) : assign(result, false, INFINITY_EXPONENT, 0, 0);
    }
    final int kind = kind(y);
    final boolean negative = x.negative && kind == ODD;
    if (x.isZero() || x.isInfinite())                         // 0^y = 0 or Infinity, Infinity^y = Infinity or 0
      return y.negative == x.isZero() ? assign(result, negative, INFINITY_EXPONENT, 0, 0) : assign(result, negative, 0, 0, 0);
    if (x.negative && kind == NOT_INTEGER)
      return result.assignNaN();

    final long[] s = new long[3];
    long e = unpack(x, s);                                    // |x| = s * 2^e
    final int zeros = s[0] != 0 ? Long.numberOfTrailingZeros(s[0]) : 64 + Long.numberOfTrailingZeros(s[1]);
    final long[] m = shifted(s, -zeros, 3);                   // The odd part, |x| = m * 2^e
    e += zeros;
    if (kind != NOT_INTEGER) {
      if (m[0] == 1 && m[1] == 0 && m[2] == 0)
        return powerOfTwo(result, negative, y, e);
      final int bits = bitLength(m);
      final double estimate = y.doubleValue() * bits;         // y may be huge
      if (!y.negative && estimate <= EXACT_POWER_BITS)
        return round(result, negative, power(m, (int)y.doubleValue()), e * (long)y.doubleValue());
    }
    return exponentOfLogarithm(result, negative, x, y);
  } // static Quadruple pow(Quadruple result, Quadruple x, Quadruple y) {

  /** @return {@code x^y = exp(y ln|x|)} (with the given sign), for a finite non-zero {@code x} */
  private static Quadruple exponentOfLogarithm(Quadruple result, boolean negative, Quadruple x, Quadruple y) {
    final Wide power = powWide(x, y);
    if (power == null)                                        // Overflow or underflow: y ln|x| > 0 or < 0
      return y.negative == compareWithOne(x) > 0 ? assign(result, negative, 0, 0, 0) : assign(result, negative, INFINITY_EXPONENT, 0, 0);
    return round(result, negative, power.words(), power.lsbExponent());
  }

  /**
   * @return {@code |x|^y = exp(y ln|x|)} before the rounding, for finite non-zero {@code x} and {@code y},
   * or null if {@code |y ln|x|| > EXP_LIMIT}, i.e. the result overflows or underflows
   */
  static Wide powWide(Quadruple x, Quadruple y) {
    final Wide log = Logarithms.logWide256(x);
    final long[] sy = new long[3];
    final long py = unpack(y, sy);
    final long[] product = multiply(sy, log.words());         // |z| = |y ln|x|| = product * 2^lsb
    final long lsb = py + log.lsbExponent();
    final long top = lsb + bitLength(product) - 1;
    if (top >= 31)
      return null;
    final long[] z = shifted(product, lsb + 320, 6);          // 320 fractional bits
    if (z[5] > Exponentials.EXP_LIMIT)
      return null;
    return Exponentials.expWide320(y.negative != log.negative(), z);
  }

  /** @return {@code 2^(y e)} (with the given sign) for an integer {@code y} */
  private static Quadruple powerOfTwo(Quadruple result, boolean negative, Quadruple y, long e) {
    if (e == 0)
      return assign(result, negative, EXPONENT_BIAS, 0, 0);
    final double estimate = y.doubleValue() * e;
    if (Math.abs(estimate) > POWER_OF_TWO_LIMIT)
      return estimate < 0 ? assign(result, negative, 0, 0, 0) : assign(result, negative, INFINITY_EXPONENT, 0, 0);
    return round(result, negative, new long[] {1}, (long)y.doubleValue() * e);   // |y| < 1e11 is exact in double
  }

  /** @return {@code m^n} for {@code n >= 1}, exactly */
  private static long[] power(long[] m, int n) {
    long[] result = null, square = m;
    while (true) {
      if ((n & 1) != 0)
        result = result == null ? square : multiply(result, square);
      n >>>= 1;
      if (n == 0)
        return result;
      square = multiply(square, square);
    }
  }

  /** @return {@code NOT_INTEGER}, {@code EVEN} or {@code ODD} for a finite non-zero {@code y} */
  private static int kind(Quadruple y) {
    final long exponent = (y.exponent & 0xFFFF_FFFFL) - EXPONENT_BIAS;     // Subnormal values are less than 1
    if (y.exponent == 0 || exponent < 0)
      return NOT_INTEGER;
    if (exponent > 128)
      return EVEN;
    final int fractionBits = 128 - (int)exponent;             // The position of the unit bit in the significand
    final long[] s = {y.mantLo, y.mantHi, 1};
    if (fractionBits > 0 && lowBitsAreNotZero(s, fractionBits))
      return NOT_INTEGER;
    return (bitsAt(s, fractionBits) & 1) != 0 ? ODD : EVEN;
  }

  /** @return the sign of {@code |x| - 1} for a non-NaN {@code x} */
  private static int compareWithOne(Quadruple x) {
    final long exponent = x.exponent & 0xFFFF_FFFFL;
    if (exponent != EXPONENT_BIAS)
      return exponent > EXPONENT_BIAS ? 1 : -1;
    return (x.mantHi | x.mantLo) == 0 ? 0 : 1;
  }

}
