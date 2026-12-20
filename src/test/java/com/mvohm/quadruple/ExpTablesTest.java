package com.mvohm.quadruple;

import static com.mvohm.quadruple.tools.ExpTablesGenerator.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;

import org.junit.jupiter.api.Test;

/**
 * {@code ExpTables}: must be the output of {@code ExpTablesGenerator}, and the values must be correctly rounded,
 * which is checked independently of the generator, with exact integer arithmetic.
 */
public class ExpTablesTest {

  @Test
  void tablesShouldBeTheOutputOfTheGenerator() {
    assertThat(ExpTables.LN2_BY_256).isEqualTo(ln2By256());
    assertThat(ExpTables.POWERS_OF_TWO).isEqualTo(powersOfTwo());
    assertThat(ExpTables.INVERSE_FACTORIALS).isEqualTo(inverseFactorials());
    assertThat(ExpTables.FIRST_FACTORIAL).isEqualTo(FIRST_FACTORIAL);
    assertThat(ExpTables.LAST_FACTORIAL).isEqualTo(LAST_FACTORIAL);
  }

  /** {@code t} is {@code round(v)} if {@code 2t - 1 <= 2v < 2t + 1} */
  @Test
  void powersOfTwoShouldBeCorrectlyRounded() {
    for (int j = 0; j < 256; j++) {
      final BigInteger t = value(ExpTables.POWERS_OF_TWO, j, 3).setBit(FRACTION_BITS);        // 2^(j/256) * 2^192
      final BigInteger twoV = BigInteger.ONE.shiftLeft(j + (FRACTION_BITS + 1) * 256);       // (2v)^256
      final BigInteger twoT = t.shiftLeft(1);
      assertThat(twoT.subtract(BigInteger.ONE).pow(256)).as("2^(%d/256), lower bound", j).isLessThanOrEqualTo(twoV);
      assertThat(twoT.add(BigInteger.ONE).pow(256)).as("2^(%d/256), upper bound", j).isGreaterThan(twoV);
    }
  }

  @Test
  void inverseFactorialsShouldBeCorrectlyRounded() {
    BigInteger factorial = BigInteger.ONE;
    for (int n = 1; n <= LAST_FACTORIAL; n++) {
      factorial = factorial.multiply(BigInteger.valueOf(n));
      if (n < FIRST_FACTORIAL) continue;
      final BigInteger twoT = value(ExpTables.INVERSE_FACTORIALS, n - FIRST_FACTORIAL, 3).shiftLeft(1);
      final BigInteger twoV = BigInteger.ONE.shiftLeft(FRACTION_BITS + 1);                 // 2v * n!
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
  }

  /** @return entry {@code i} of the table, {@code size} words, as an unsigned integer */
  private static BigInteger value(long[] table, int i, int size) {
    BigInteger v = BigInteger.ZERO;
    for (int k = size - 1; k >= 0; k--)
      v = v.shiftLeft(64).or(BigInteger.valueOf(table[i * size + k]).and(BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE)));
    return v;
  }

}
