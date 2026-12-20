package com.mvohm.quadruple;

import static com.mvohm.quadruple.tools.ExpTablesGenerator.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@code ExpTables} and {@code LogTables}: must be the output of {@code ExpTablesGenerator}, and the values must be correctly rounded,
 * which is checked independently of the generator, with exact integer arithmetic.
 */
public class ExpTablesTest {

  @Test
  void tablesShouldBeTheOutputOfTheGenerator() {
    assertThat(ExpTables.LN2_BY_256).isEqualTo(ln2By256(4));
    assertThat(ExpTables.LN2_BY_256_WIDE).isEqualTo(ln2By256(5));
    assertThat(ExpTables.POWERS_OF_TWO_WIDE).isEqualTo(powersOfTwo(WIDE_FRACTION_BITS));
    assertThat(ExpTables.INVERSE_FACTORIALS_WIDE).isEqualTo(inverseFactorials(WIDE_FRACTION_BITS));
    // The narrow tables, rounded at run time, must be the same as the correctly rounded ones
    assertThat(ExpTables.POWERS_OF_TWO).isEqualTo(powersOfTwo(FRACTION_BITS));
    assertThat(ExpTables.INVERSE_FACTORIALS).isEqualTo(inverseFactorials(FRACTION_BITS));
    assertThat(ExpTables.FIRST_FACTORIAL).isEqualTo(FIRST_FACTORIAL);
    assertThat(ExpTables.LAST_FACTORIAL).isEqualTo(LAST_FACTORIAL);
  }

  /** {@code t} is {@code round(v)} if {@code 2t - 1 <= 2v < 2t + 1} */
  @ParameterizedTest
  @ValueSource(ints = {FRACTION_BITS, WIDE_FRACTION_BITS})
  void powersOfTwoShouldBeCorrectlyRounded(int bits) {
    final long[] table = bits == FRACTION_BITS ? ExpTables.POWERS_OF_TWO : ExpTables.POWERS_OF_TWO_WIDE;
    for (int j = 0; j < 256; j++) {
      final BigInteger t = value(table, j, bits / 64).setBit(bits);                           // 2^(j/256) * 2^bits
      final BigInteger twoV = BigInteger.ONE.shiftLeft(j + (bits + 1) * 256);                 // (2v)^256
      final BigInteger twoT = t.shiftLeft(1);
      assertThat(twoT.subtract(BigInteger.ONE).pow(256)).as("2^(%d/256), lower bound", j).isLessThanOrEqualTo(twoV);
      assertThat(twoT.add(BigInteger.ONE).pow(256)).as("2^(%d/256), upper bound", j).isGreaterThan(twoV);
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {FRACTION_BITS, WIDE_FRACTION_BITS})
  void inverseFactorialsShouldBeCorrectlyRounded(int bits) {
    final long[] table = bits == FRACTION_BITS ? ExpTables.INVERSE_FACTORIALS : ExpTables.INVERSE_FACTORIALS_WIDE;
    BigInteger factorial = BigInteger.ONE;
    for (int n = 1; n <= LAST_FACTORIAL; n++) {
      factorial = factorial.multiply(BigInteger.valueOf(n));
      if (n < FIRST_FACTORIAL) continue;
      final BigInteger twoT = value(table, n - FIRST_FACTORIAL, bits / 64).shiftLeft(1);
      final BigInteger twoV = BigInteger.ONE.shiftLeft(bits + 1);                          // 2v * n!
      assertThat(twoT.subtract(BigInteger.ONE).multiply(factorial)).as("1/%d!, lower bound", n).isLessThanOrEqualTo(twoV);
      assertThat(twoT.add(BigInteger.ONE).multiply(factorial)).as("1/%d!, upper bound", n).isGreaterThan(twoV);
    }
  }

  /** ln 2 by another series, {@code sum(1 / (k 2^k))} */
  @Test
  void ln2ShouldBeCorrectlyRounded() {
    final MathContext mc = new MathContext(130);
    BigDecimal ln2 = BigDecimal.ZERO, half = BigDecimal.ONE;
    for (int k = 1; k < 460; k++) {
      half = half.divide(BigDecimal.valueOf(2), mc);
      ln2 = ln2.add(half.divide(BigDecimal.valueOf(k), mc), mc);
    }
    final BigDecimal scaled = ln2.multiply(new BigDecimal(BigInteger.ONE.shiftLeft(248)), mc);
    final BigDecimal table = new BigDecimal(value(ExpTables.LN2_BY_256, 0, 4));
    assertThat(table.subtract(scaled).abs()).isLessThan(new BigDecimal("0.5"));
    final BigDecimal scaledWide = ln2.multiply(new BigDecimal(BigInteger.ONE.shiftLeft(312)), mc);
    final BigDecimal tableWide = new BigDecimal(value(ExpTables.LN2_BY_256_WIDE, 0, 5));
    assertThat(tableWide.subtract(scaledWide).abs()).isLessThan(new BigDecimal("0.5"));
  }

  @Test
  void logTablesShouldBeTheOutputOfTheGenerator() {
    assertThat(LogTables.LOGARITHMS_WIDE).isEqualTo(logarithms(WIDE_FRACTION_BITS));
    assertThat(LogTables.INVERSES_WIDE).isEqualTo(inverses(WIDE_FRACTION_BITS));
    assertThat(LogTables.LOGARITHMS).isEqualTo(logarithms(FRACTION_BITS));
    assertThat(LogTables.INVERSES).isEqualTo(inverses(FRACTION_BITS));
    assertThat(LogTables.INV_LN2).isEqualTo(invLn2());
    assertThat(LogTables.INV_LN10).isEqualTo(invLn10());
    assertThat(LogTables.FIRST_INVERSE).isEqualTo(FIRST_INVERSE);
    assertThat(LogTables.LAST_INVERSE).isEqualTo(LAST_INVERSE);
  }

  /** By the exponent: {@code exp((t - 1/2) / 2^bits) <= 1 + j/256 <= exp((t + 1/2) / 2^bits)} */
  @ParameterizedTest
  @ValueSource(ints = {FRACTION_BITS, WIDE_FRACTION_BITS})
  void logarithmsShouldBeCorrectlyRounded(int bits) {
    final long[] table = bits == FRACTION_BITS ? LogTables.LOGARITHMS : LogTables.LOGARITHMS_WIDE;
    final BigDecimal unit = new BigDecimal(BigInteger.ONE.shiftLeft(bits + 1));               // 2^(bits + 1)
    for (int j = 0; j < 256; j++) {
      final BigInteger twoT = value(table, j, bits / 64).shiftLeft(1);
      final BigDecimal c = BigDecimal.ONE.add(BigDecimal.valueOf(j).divide(BigDecimal.valueOf(256)));
      final BigDecimal lower = exp(new BigDecimal(twoT.subtract(BigInteger.ONE)).divide(unit, MC));
      final BigDecimal upper = exp(new BigDecimal(twoT.add(BigInteger.ONE)).divide(unit, MC));
      assertThat(lower).as("ln(1 + %d/256), lower bound", j).isLessThanOrEqualTo(c);
      assertThat(upper).as("ln(1 + %d/256), upper bound", j).isGreaterThanOrEqualTo(c);
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {FRACTION_BITS, WIDE_FRACTION_BITS})
  void inversesShouldBeCorrectlyRounded(int bits) {
    final long[] table = bits == FRACTION_BITS ? LogTables.INVERSES : LogTables.INVERSES_WIDE;
    for (int i = FIRST_INVERSE; i <= LAST_INVERSE; i++) {
      final BigInteger twoT = value(table, i - FIRST_INVERSE, bits / 64).shiftLeft(1);
      final BigInteger twoV = BigInteger.ONE.shiftLeft(bits + 1);
      final BigInteger n = BigInteger.valueOf(i);
      assertThat(twoT.subtract(BigInteger.ONE).multiply(n)).as("1/%d, lower bound", i).isLessThanOrEqualTo(twoV);
      assertThat(twoT.add(BigInteger.ONE).multiply(n)).as("1/%d, upper bound", i).isGreaterThan(twoV);
    }
  }

  /** With ln(2) = sum(1 / (k 2^k)) and ln(10) = 3 ln(2) + ln(1.25), ln(1.25) = sum(0.2^k / k) */
  @Test
  void inverseLogarithmsShouldBeCorrectlyRounded() {
    BigDecimal ln2 = BigDecimal.ZERO, half = BigDecimal.ONE, ln125 = BigDecimal.ZERO, fifth = BigDecimal.ONE;
    for (int k = 1; k < 460; k++) {
      half = half.divide(BigDecimal.valueOf(2), MC);
      ln2 = ln2.add(half.divide(BigDecimal.valueOf(k), MC), MC);
      fifth = fifth.multiply(new BigDecimal("0.2"), MC);
      ln125 = ln125.add(fifth.divide(BigDecimal.valueOf(k), MC), MC);
    }
    final BigDecimal ln10 = ln2.multiply(BigDecimal.valueOf(3)).add(ln125, MC);
    final BigDecimal scale = new BigDecimal(BigInteger.ONE.shiftLeft(256));
    final BigDecimal half1 = new BigDecimal("0.5");
    assertThat(new BigDecimal(value(LogTables.INV_LN2, 0, 5)).subtract(scale.divide(ln2, MC)).abs()).isLessThan(half1);
    assertThat(new BigDecimal(value(LogTables.INV_LN10, 0, 4)).subtract(scale.divide(ln10, MC)).abs()).isLessThan(half1);
  }

  private static final MathContext MC = new MathContext(130);

  /** @return exp(x) for 0 <= x < 1, by the series */
  private static BigDecimal exp(BigDecimal x) {
    BigDecimal sum = BigDecimal.ONE, term = BigDecimal.ONE;
    for (int n = 1; n < 200; n++) {
      term = term.multiply(x, MC).divide(BigDecimal.valueOf(n), MC);
      sum = sum.add(term, MC);
    }
    return sum;
  }

  /** @return entry {@code i} of the table, {@code size} words, as an unsigned integer */
  private static BigInteger value(long[] table, int i, int size) {
    BigInteger v = BigInteger.ZERO;
    for (int k = size - 1; k >= 0; k--)
      v = v.shiftLeft(64).or(BigInteger.valueOf(table[i * size + k]).and(BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)));
    return v;
  }

}
