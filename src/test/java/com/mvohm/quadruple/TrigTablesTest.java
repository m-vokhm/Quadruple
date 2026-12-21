package com.mvohm.quadruple;

import static com.mvohm.quadruple.tools.TrigTablesGenerator.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

import org.junit.jupiter.api.Test;

import com.mvohm.quadruple.testutil.ReductionWorstCases;

/**
 * {@code TrigTables}: must be the output of {@code TrigTablesGenerator}, and the values must be correct, which is checked
 * by other formulas than those of the generator: {@code pi} by the Gauss-Legendre algorithm, {@code sin(j/128)} and
 * {@code cos(j/128)} by their Taylor series at {@code j/128}. Also checks that {@code TWO_OVER_PI} is long enough
 * for the worst cases of the argument reduction.
 */
public class TrigTablesTest {

  private static final MathContext MC = new MathContext(560);       // ~1860 bits
  private static final BigDecimal PI = piGaussLegendre();

  @Test
  void tablesShouldBeTheOutputOfTheGenerator() {
    assertThat(TrigTables.TWO_OVER_PI).isEqualTo(twoOverPi());
    assertThat(TrigTables.PI_OVER_2).isEqualTo(piOverTwo());
    assertThat(TrigTables.SINES).isEqualTo(sines());
    assertThat(TrigTables.COSINES).isEqualTo(cosines());
    assertThat(TrigTables.LAST_ENTRY).isEqualTo(LAST_ENTRY);
  }

  /** {@code t = floor(2/pi * 2^n)}: {@code t <= 2/pi * 2^n < t + 1} */
  @Test
  void twoOverPiShouldBeTruncatedCorrectly() {
    final int bits = 64 * TrigTables.TWO_OVER_PI.length;
    final BigDecimal t = new BigDecimal(value(TrigTables.TWO_OVER_PI, 0, TrigTables.TWO_OVER_PI.length));
    final BigDecimal v = BigDecimal.valueOf(2).divide(PI, MC).multiply(new BigDecimal(BigInteger.ONE.shiftLeft(bits)), MC);
    assertThat(t).isLessThanOrEqualTo(v);
    assertThat(t.add(BigDecimal.ONE)).isGreaterThan(v);
  }

  @Test
  void piOverTwoShouldBeCorrectlyRounded() {
    final BigDecimal t = new BigDecimal(value(TrigTables.PI_OVER_2, 0, 5));
    final BigDecimal v = PI.divide(BigDecimal.valueOf(2), MC).multiply(new BigDecimal(BigInteger.ONE.shiftLeft(256)), MC);
    assertThat(t.subtract(v).abs()).isLessThan(new BigDecimal("0.5"));
  }

  @Test
  void sinesAndCosinesShouldBeCorrectlyRounded() {
    final MathContext mc = new MathContext(130);
    final BigDecimal scale = new BigDecimal(BigInteger.ONE.shiftLeft(FRACTION_BITS));
    for (int j = 0; j <= TrigTables.LAST_ENTRY; j++) {
      final BigDecimal x = BigDecimal.valueOf(j).divide(BigDecimal.valueOf(128));
      BigDecimal sin = BigDecimal.ZERO, cos = BigDecimal.ZERO, term = BigDecimal.ONE;
      for (int n = 0; n < 100; n++) {
        final BigDecimal signed = (n & 2) == 0 ? term : term.negate();
        if ((n & 1) == 0) cos = cos.add(signed, mc);
        else              sin = sin.add(signed, mc);
        term = term.multiply(x, mc).divide(BigDecimal.valueOf(n + 1), mc);
      }
      final BigDecimal s = new BigDecimal(value(TrigTables.SINES, j, 3)), c = new BigDecimal(value(TrigTables.COSINES, j, 4));
      assertThat(s.subtract(sin.multiply(scale, mc)).abs()).as("sin(%d/128)", j).isLessThan(new BigDecimal("0.5"));
      assertThat(c.subtract(cos.multiply(scale, mc)).abs()).as("cos(%d/128)", j).isLessThan(new BigDecimal("0.5"));
    }
    assertThat(TrigTables.LAST_ENTRY).as("round(128 * pi/4)").isEqualTo(Math.round(32 * Math.PI));
  }

  /**
   * The reduced argument is at least {@code 2^-141}; to know it with 200 significant bits, the fractional part of
   * {@code x * 2/pi} is needed down to {@code 2^-341}, i.e. the bits of {@code 2/pi} down to {@code 2^-(1023 + 1 + 341)}.
   */
  /** Checks {@code atan(j/128)} by Taylor's series after halving the argument 3 times: {@code atan x = 2 atan(x / (1 + sqrt(1 + x^2)))} */
  @Test
  void arctangentsShouldBeCorrectlyRounded() {
    final MathContext mc = new MathContext(130);
    final BigDecimal scale = new BigDecimal(BigInteger.ONE.shiftLeft(FRACTION_BITS));
    for (int j = 0; j <= TrigTables.LAST_ARCTANGENT; j++) {
      BigDecimal x = BigDecimal.valueOf(j).divide(BigDecimal.valueOf(128));
      for (int i = 0; i < 3; i++)
        x = x.divide(BigDecimal.ONE.add(BigDecimal.ONE.add(x.multiply(x)).sqrt(mc)), mc);
      final BigDecimal x2 = x.multiply(x, mc);
      BigDecimal atan = BigDecimal.ZERO, power = x;
      for (int k = 1; k < 400; k += 2) {
        final BigDecimal term = power.divide(BigDecimal.valueOf(k), mc);
        atan = (k & 2) == 0 ? atan.add(term, mc) : atan.subtract(term, mc);
        power = power.multiply(x2, mc);
      }
      final BigDecimal t = new BigDecimal(value(TrigTables.ARCTANGENTS, j, 3));
      assertThat(t.subtract(atan.multiply(BigDecimal.valueOf(8)).multiply(scale, mc)).abs()).as("atan(%d/128)", j)
        .isLessThan(new BigDecimal("0.5"));
    }
    assertThat(new BigDecimal(value(TrigTables.ARCTANGENTS, 128, 3)).multiply(BigDecimal.valueOf(4)).divide(scale, mc)
               .subtract(PI).abs()).as("4 atan(1) = pi").isLessThan(new BigDecimal("1e-57"));
  }

  @Test
  void twoOverPiShouldBeLongEnoughForTheWorstCases() {
    final double worst = ReductionWorstCases.minimumLog2Distance();
    assertThat(worst).as("log2 of the minimum |x - k pi/2|").isGreaterThan(-141).isLessThan(-139);
    final int needed = ReductionWorstCases.LAST_ORDER + 1 + 200 + (int)Math.ceil(-worst);
    assertThat(64 * TrigTables.TWO_OVER_PI.length).as("bits of 2/pi").isGreaterThanOrEqualTo(needed + 64);
  }

  /** The worst cases must really be that close: checked with the independent {@code pi} */
  @Test
  void worstCasesShouldBeConfirmedIndependently() {
    for (final ReductionWorstCases.Case c: ReductionWorstCases.cases()) {
      final BigDecimal x = new BigDecimal(c.significand()).multiply(power2(c.order() - 128), MC);
      final BigDecimal halfPi = PI.divide(BigDecimal.valueOf(2), MC);
      final BigDecimal k = x.divide(halfPi, MC).setScale(0, java.math.RoundingMode.HALF_EVEN);
      final BigDecimal r = x.subtract(k.multiply(halfPi, MC), MC).abs();
      final double actual = log2(r);
      assertThat(actual).as("order %d", c.order()).isCloseTo(c.log2Distance(), org.assertj.core.data.Offset.offset(1e-6));
    }
  }

  private static double log2(BigDecimal v) {
    final int shift = v.unscaledValue().bitLength() - 60;
    final double top = new BigDecimal(v.unscaledValue().shiftRight(Math.max(shift, 0))).doubleValue();
    return Math.log(top) / Math.log(2) + Math.max(shift, 0) - v.scale() * Math.log(10) / Math.log(2);
  }

  private static BigDecimal power2(int n) {
    return n >= 0 ? new BigDecimal(BigInteger.ONE.shiftLeft(n)) : BigDecimal.ONE.divide(new BigDecimal(BigInteger.ONE.shiftLeft(-n)));
  }

  /** @return {@code pi} by the Gauss-Legendre algorithm */
  private static BigDecimal piGaussLegendre() {
    BigDecimal a = BigDecimal.ONE, b = BigDecimal.ONE.divide(BigDecimal.valueOf(2).sqrt(MC), MC);
    BigDecimal t = new BigDecimal("0.25"), p = BigDecimal.ONE;
    for (int i = 0; i < 12; i++) {
      final BigDecimal an = a.add(b).divide(BigDecimal.valueOf(2), MC);
      b = a.multiply(b, MC).sqrt(MC);
      t = t.subtract(p.multiply(a.subtract(an).pow(2), MC), MC);
      a = an;
      p = p.multiply(BigDecimal.valueOf(2));
    }
    return a.add(b).pow(2).divide(t.multiply(BigDecimal.valueOf(4)), MC);
  }

  /** @return entry {@code i} of the table, {@code words} words per entry, as an unsigned integer */
  private static BigInteger value(long[] table, int i, int words) {
    BigInteger v = BigInteger.ZERO;
    for (int k = words - 1; k >= 0; k--)
      v = v.shiftLeft(64).or(new BigInteger(Long.toUnsignedString(table[i * words + k])));
    return v;
  }

}
