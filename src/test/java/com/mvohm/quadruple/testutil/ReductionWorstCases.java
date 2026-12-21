package com.mvohm.quadruple.testutil;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import com.mvohm.quadruple.tools.TrigTablesGenerator;

/**
 * The arguments of the trigonometric functions closest to the multiples of {@code pi/2}, for each binary order
 * {@code p = -1..1023} (i.e. {@code 2^p <= |x| < 2^(p+1)}, the range of the exact argument reduction).
 * <p>
 * For {@code x = M * 2^(p-128)}, {@code M < 2^129}, {@code |x - k pi/2| = pi/2 * |M alpha - k|}, where
 * {@code alpha = 2^(p-128) * 2/pi}, and only the fractional part of {@code alpha} matters. By the theory of continued
 * fractions, the minimum of {@code |M alpha - k|} over {@code 0 < M < 2^129} is attained at the denominator of
 * the last convergent of {@code alpha} below {@code 2^129} (a best approximation), so it's a lower bound for the
 * significands of exactly 129 bits, too. The denominators are returned as the worst arguments (they may have
 * fewer than 129 bits, then the value belongs to a lower binary order, but it's representable anyway).
 */
public final class ReductionWorstCases {

  private ReductionWorstCases() {}

  /** The first and the last binary order */
  public static final int FIRST_ORDER = -1, LAST_ORDER = 1023;
  /** The number of bits of {@code 2/pi} used here */
  private static final int PRECISION = 2400;

  /**
   * A worst case: {@code x = significand * 2^(order - 128)}
   * @param log2Distance {@code log2|x - k pi/2|}, the minimum for the order
   */
  public record Case(int order, BigInteger significand, double log2Distance) {}

  private static List<Case> cases;

  /** @return the worst case for each binary order from {@code FIRST_ORDER} to {@code LAST_ORDER} */
  public static synchronized List<Case> cases() {
    if (cases == null) {
      final BigInteger pi = TrigTablesGenerator.pi(PRECISION + 64);
      final BigInteger twoOverPi = BigInteger.ONE.shiftLeft(2 * (PRECISION + 64) + 1).divide(pi).shiftRight(64);
      final List<Case> list = new ArrayList<>();
      for (int p = FIRST_ORDER; p <= LAST_ORDER; p++)
        list.add(worstCase(p, twoOverPi));
      cases = List.copyOf(list);
    }
    return cases;
  }

  /** @return the minimum of {@code log2|x - k pi/2|} over all the orders */
  public static double minimumLog2Distance() {
    return cases().stream().mapToDouble(Case::log2Distance).min().orElseThrow();
  }

  private static Case worstCase(int p, BigInteger twoOverPi) {
    final int denominatorBits = PRECISION - (p - 128);                   // alpha = a / 2^denominatorBits
    final BigInteger b = BigInteger.ONE.shiftLeft(denominatorBits);
    final BigInteger a = twoOverPi.mod(b);                                // The fractional part
    final BigInteger limit = BigInteger.ONE.shiftLeft(129);
    BigInteger h0 = BigInteger.ZERO, h1 = BigInteger.ONE, k0 = BigInteger.ONE, k1 = BigInteger.ZERO;   // Convergents
    BigInteger n = a, d = b, bestH = null, bestK = null;
    while (d.signum() != 0) {
      final BigInteger[] qr = n.divideAndRemainder(d);
      final BigInteger h = qr[0].multiply(h1).add(h0), k = qr[0].multiply(k1).add(k0);
      if (k.compareTo(limit) >= 0) break;
      if (k.signum() > 0) {
        bestH = h;
        bestK = k;
      }
      h0 = h1; h1 = h; k0 = k1; k1 = k;
      n = d;
      d = qr[1];
    }
    final BigInteger distance = bestK.multiply(a).subtract(bestH.multiply(b)).abs();   // |M alpha - k| * 2^denominatorBits
    final double log2 = log2(distance) - denominatorBits + Math.log(Math.PI / 2) / Math.log(2);
    return new Case(p, bestK, log2);
  }

  private static double log2(BigInteger v) {
    final int shift = Math.max(0, v.bitLength() - 60);
    return Math.log(v.shiftRight(shift).doubleValue()) / Math.log(2) + shift;
  }

}
