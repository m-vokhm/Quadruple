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

import static com.mvohm.quadruple.TrigTables.*;
import static com.mvohm.quadruple.WideInt.*;

/**
 * The trigonometric functions for {@link QuadMath}.
 * <p>
 * <b>Argument reduction</b> ({@link #reduce(Quadruple)}): {@code x = k pi/2 + r}, {@code |r| <= pi/4}, by the
 * Payne-Hanek method. For {@code |x| = s * 2^p}, {@code s < 2^129}, {@code x * 2/pi} modulo 4 is computed as the product
 * of {@code s} and a window of 512 bits of {@code 2/pi} ({@code TrigTables.TWO_OVER_PI}), starting from the bit
 * of the weight {@code 2^(p - 510)}: the higher bits only add multiples of 4 to the product, the lower ones,
 * less than {@code 2^-381}. The product has 510 fractional bits; the two bits above them give {@code k} modulo 4.
 * Since {@code |r| >= 2^-140.05} for any {@code x < 2^1024} (see {@code ReductionWorstCases} in the tests),
 * the relative error of {@code r} is less than {@code 2^-238}.
 */
final class Trigonometry {

  private Trigonometry() {}

  /** Arguments less than this by magnitude ({@code < pi/4}) are not reduced */
  private static final double REDUCTION_THRESHOLD = 0.78;
  /** The number of words of the window of {@code 2/pi} */
  private static final int WINDOW_WORDS = 8;
  /** The number of fractional bits of {@code x * 2/pi} computed with the window */
  private static final int FRACTION_BITS = 64 * WINDOW_WORDS - 2;
  /** The weight of the least significant bit of {@code TWO_OVER_PI} is {@code 2^-TABLE_BITS} */
  private static final int TABLE_BITS = 64 * TWO_OVER_PI.length;

  /**
   * The reduced argument: {@code x = k pi/2 + r}
   * @param quadrant {@code k} modulo 4, 0..3
   * @param r {@code r} before the rounding, {@code |r| <= ~pi/4}
   */
  record Reduced(int quadrant, Wide r) {}

  /** @return {@code k} modulo 4 and {@code r} such that {@code x = k pi/2 + r}, for a finite {@code |x| < 2^1024} */
  static Reduced reduce(Quadruple x) {
    final long[] s = new long[3];
    final long p = unpack(x, s);                              // |x| = s * 2^p
    if (Math.abs(x.doubleValue()) < REDUCTION_THRESHOLD)
      return new Reduced(0, new Wide(x.negative, s, p));

    // The window: the bits start .. start + 511 of TWO_OVER_PI (counted from its least significant bit);
    // in the product with s, the bit start has the weight 2^(start - TABLE_BITS + p) = 2^-FRACTION_BITS
    final long start = TABLE_BITS - FRACTION_BITS - p;
    final long[] window = shifted(TWO_OVER_PI, -start, WINDOW_WORDS);
    final long[] product = multiply(s, window);               // x * 2/pi = product * 2^-FRACTION_BITS, modulo 4
    final long[] fraction = words(product, 0, WINDOW_WORDS);
    int quadrant = (int)(fraction[WINDOW_WORDS - 1] >>> 62);  // The bits 510 and 511
    fraction[WINDOW_WORDS - 1] &= -1L >>> 2;
    boolean negative = false;
    if ((fraction[WINDOW_WORDS - 1] >>> 61) != 0) {           // fraction >= 1/2: the next k, r < 0
      quadrant = quadrant + 1 & 3;
      negate(fraction);                                       // 2^512 - f, modulo 2^510: 2^510 - f
      fraction[WINDOW_WORDS - 1] &= -1L >>> 2;
      negative = true;
    }
    final int top = bitLength(fraction) - 1;                  // fraction > 2^-141 * 2^510
    final long[] head = shifted(fraction, 255 - top, 4);      // The upper 256 bits, truncated
    final long[] r = multiply(head, PI_OVER_2);               // pi/2 has 256 fractional bits
    final long lsb = top - 255 - FRACTION_BITS - 256;
    if (x.negative)
      return new Reduced(-quadrant & 3, new Wide(!negative, r, lsb));
    return new Reduced(quadrant, new Wide(negative, r, lsb));
  } // static Reduced reduce(Quadruple x) {

}
