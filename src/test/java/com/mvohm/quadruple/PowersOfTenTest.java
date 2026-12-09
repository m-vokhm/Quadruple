package com.mvohm.quadruple;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import com.mvohm.quadruple.tools.PowersOfTenGenerator;

/**
 * Checks the tables of {@link PowersOfTen}: that they are the output of the generator (not edited by hand),
 * that the generator's result doesn't depend on the precision of its interim values,
 * and that the entries up to {@code 10^±65280} (levels 0 and 1) are correctly rounded, using exact computations.
 */
class PowersOfTenTest {

  private static final int MANT_BITS = 64 * PowersOfTenGenerator.MANT_WORDS;

  @Test
  void tablesShouldBeTheOutputOfTheGenerator() {
    assertThat(PowersOfTen.POS_POWERS_OF_10)
      .isEqualTo(PowersOfTenGenerator.generate(false, PowersOfTenGenerator.PRECISION));
    assertThat(PowersOfTen.NEG_POWERS_OF_10)
      .isEqualTo(PowersOfTenGenerator.generate(true, PowersOfTenGenerator.PRECISION));
  }

  @Test
  void generatorShouldNotDependOnPrecision() {
    assertThat(PowersOfTenGenerator.generate(false, 1024)).isEqualTo(PowersOfTen.POS_POWERS_OF_10);
    assertThat(PowersOfTenGenerator.generate(true, 1024)).isEqualTo(PowersOfTen.NEG_POWERS_OF_10);
  }

  @Test
  void lowerLevelsShouldBeCorrectlyRounded() {
    for (int level = 0; level < 2; level++)
      for (int i = 0; i < PowersOfTenGenerator.LEVEL_SIZES[level]; i++) {
        final int j = (int)PowersOfTenGenerator.powerOfEntry(level, i);
        final int idx = (256 * level + i) * PowersOfTen.ENTRY_SIZE;
        assertThat(entry(PowersOfTen.POS_POWERS_OF_10, idx)).as("10^%s", j).isEqualTo(exactPositive(j));
        assertThat(entry(PowersOfTen.NEG_POWERS_OF_10, idx)).as("10^-%s", j).isEqualTo(exactNegative(j));
      }
  }

  /** The entry as an array of {exponent, mantissa} */
  private static Object[] entry(long[] table, int idx) {
    BigInteger mant = BigInteger.ZERO;
    for (int w = 1; w <= PowersOfTenGenerator.MANT_WORDS; w++)
      mant = mant.shiftLeft(64).or(new BigInteger(Long.toUnsignedString(table[idx + w])));
    return new Object[] { table[idx], mant };
  }

  /** 10^j, the mantissa rounded half-up to MANT_BITS bits */
  private static Object[] exactPositive(int j) {
    final BigInteger x = BigInteger.TEN.pow(j);
    final int bits = x.bitLength();
    final BigInteger mant = bits <= MANT_BITS
        ? x.shiftLeft(MANT_BITS - bits)
        : x.shiftRight(bits - MANT_BITS - 1).add(BigInteger.ONE).shiftRight(1);
    return normalized(mant, bits - 1);
  }

  /** 10^-j, the mantissa rounded half-up to MANT_BITS bits */
  private static Object[] exactNegative(int j) {
    if (j == 0)
      return exactPositive(0);
    final BigInteger d = BigInteger.TEN.pow(j);
    final int bits = d.bitLength();                 // 2^(bits-1) < d < 2^bits, so 2^-bits < 10^-j < 2^-(bits-1)
    final BigInteger[] qr = BigInteger.ONE.shiftLeft(MANT_BITS - 1 + bits).divideAndRemainder(d);
    BigInteger mant = qr[0];
    if (qr[1].shiftLeft(1).compareTo(d) >= 0)
      mant = mant.add(BigInteger.ONE);
    return normalized(mant, -bits);
  }

  private static Object[] normalized(BigInteger mant, long exponent) {
    if (mant.bitLength() > MANT_BITS)               // Rounding carried to a new bit
      return new Object[] { exponent + 1, mant.shiftRight(1) };
    return new Object[] { exponent, mant };
  }

}
