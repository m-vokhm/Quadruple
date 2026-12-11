package com.mvohm.quadruple;

import static com.mvohm.quadruple.tools.PowersOfTenGenerator.NARROW;
import static com.mvohm.quadruple.tools.PowersOfTenGenerator.WIDE;
import static com.mvohm.quadruple.tools.PowersOfTenGenerator.generate;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;

import org.junit.jupiter.api.Test;

import com.mvohm.quadruple.tools.PowersOfTenGenerator.Layout;

/**
 * Checks the tables of {@link PowersOfTen} and {@link WidePowersOfTen}: that they are the output of the generator
 * (not edited by hand), that the generator's result doesn't depend on the precision of its interim values,
 * and that the entries up to {@code 10^±65280} are correctly rounded, using exact computations.
 */
class PowersOfTenTest {

  /** The greatest power whose entries are checked against exact values */
  private static final long MAX_EXACTLY_CHECKED = 65280;

  @Test
  void tablesShouldBeTheOutputOfTheGenerator() {
    assertThat(PowersOfTen.POS_POWERS_OF_10).isEqualTo(generate(NARROW, false, NARROW.precision()));
    assertThat(PowersOfTen.NEG_POWERS_OF_10).isEqualTo(generate(NARROW, true, NARROW.precision()));
    assertThat(WidePowersOfTen.POS_POWERS_OF_10).isEqualTo(generate(WIDE, false, WIDE.precision()));
    assertThat(WidePowersOfTen.NEG_POWERS_OF_10).isEqualTo(generate(WIDE, true, WIDE.precision()));
  }

  @Test
  void entrySizesShouldMatchTheLayouts() {
    assertThat(PowersOfTen.ENTRY_SIZE).isEqualTo(NARROW.entrySize());
    assertThat(WidePowersOfTen.ENTRY_SIZE).isEqualTo(WIDE.entrySize());
  }

  @Test
  void generatorShouldNotDependOnPrecision() {
    assertThat(generate(NARROW, false, 1024)).isEqualTo(PowersOfTen.POS_POWERS_OF_10);
    assertThat(generate(NARROW, true, 1024)).isEqualTo(PowersOfTen.NEG_POWERS_OF_10);
    assertThat(generate(WIDE, false, 2048)).isEqualTo(WidePowersOfTen.POS_POWERS_OF_10);
    assertThat(generate(WIDE, true, 2048)).isEqualTo(WidePowersOfTen.NEG_POWERS_OF_10);
  }

  @Test
  void lowerPowersShouldBeCorrectlyRounded() {
    checkLowerPowers(NARROW, PowersOfTen.POS_POWERS_OF_10, PowersOfTen.NEG_POWERS_OF_10);
    checkLowerPowers(WIDE, WidePowersOfTen.POS_POWERS_OF_10, WidePowersOfTen.NEG_POWERS_OF_10);
  }

  /** Compares the entries for the powers up to MAX_EXACTLY_CHECKED with the exact values, rounded */
  private static void checkLowerPowers(Layout layout, long[] posTable, long[] negTable) {
    for (int level = 0; level < layout.sizes().length; level++)
      for (int i = 0; i < layout.sizes()[level]; i++) {
        final long j = layout.powerOfEntry(level, i);
        if (j > MAX_EXACTLY_CHECKED) continue;
        final int idx = (layout.levelStart(level) + i) * layout.entrySize();
        assertThat(entry(layout, posTable, idx)).as("%s: 10^%s", layout.className(), j)
          .isEqualTo(exactPositive((int)j, layout.mantBits()));
        assertThat(entry(layout, negTable, idx)).as("%s: 10^-%s", layout.className(), j)
          .isEqualTo(exactNegative((int)j, layout.mantBits()));
      }
  }

  /** The entry as an array of {exponent, mantissa} */
  private static Object[] entry(Layout layout, long[] table, int idx) {
    BigInteger mant = BigInteger.ZERO;
    for (int w = 1; w <= layout.mantWords(); w++)
      mant = mant.shiftLeft(64).or(new BigInteger(Long.toUnsignedString(table[idx + w])));
    return new Object[] { table[idx], mant };
  }

  /** 10^j, the mantissa rounded half-up to the given number of bits */
  private static Object[] exactPositive(int j, int mantBits) {
    final BigInteger x = BigInteger.TEN.pow(j);
    final int bits = x.bitLength();
    final BigInteger mant = bits <= mantBits
        ? x.shiftLeft(mantBits - bits)
        : x.shiftRight(bits - mantBits - 1).add(BigInteger.ONE).shiftRight(1);
    return normalized(mant, bits - 1, mantBits);
  }

  /** 10^-j, the mantissa rounded half-up to the given number of bits */
  private static Object[] exactNegative(int j, int mantBits) {
    if (j == 0)
      return exactPositive(0, mantBits);
    final BigInteger d = BigInteger.TEN.pow(j);
    final int bits = d.bitLength();                 // 2^(bits-1) < d < 2^bits, so 2^-bits < 10^-j < 2^-(bits-1)
    final BigInteger[] qr = BigInteger.ONE.shiftLeft(mantBits - 1 + bits).divideAndRemainder(d);
    BigInteger mant = qr[0];
    if (qr[1].shiftLeft(1).compareTo(d) >= 0)
      mant = mant.add(BigInteger.ONE);
    return normalized(mant, -bits, mantBits);
  }

  private static Object[] normalized(BigInteger mant, long exponent, int mantBits) {
    if (mant.bitLength() > mantBits)               // Rounding carried to a new bit
      return new Object[] { exponent + 1, mant.shiftRight(1) };
    return new Object[] { exponent, mant };
  }

}
