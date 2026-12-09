package com.mvohm.quadruple.tools;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Generates the source of {@code com.mvohm.quadruple.PowersOfTen}, the table of powers of ten
 * used for parsing strings.
 *
 * <p>For an exponent {@code |k| = a * 2^24 + b * 2^16 + c * 2^8 + d}, {@code 10^k} is the product of
 * at most four entries, one from each level of the table. Level {@code L} contains
 * {@code 10^(i * 256^L)} (or {@code 10^-(i * 256^L)} for the negative table) for {@code i = 0..255},
 * the highest level only for {@code i = 0..38}, which covers the whole range of exponents of {@code Quadruple}.
 *
 * <p>Each entry is {@link #ENTRY_SIZE} = 5 longs: the binary exponent {@code E} and 256 bits of the mantissa {@code M}
 * (most significant word first), {@code 2^255 <= M < 2^256}, so that
 * {@code 10^j ~= M * 2^(E - 255)}, i.e. {@code E = floor(log2(10^j))}.
 * The mantissa is rounded to the nearest, ties (possible only for exact values) are rounded up;
 * the entries with {@code 0 <= j <= 110} are exact.
 *
 * <p>The values are computed with a floating-point arithmetic having a mantissa of {@link #PRECISION} bits,
 * which gives the error far below the half of the unit of the 256-th bit; the generator verifies that
 * no value is too close to a rounding boundary to be rounded reliably.
 *
 * <p>Usage (from the project root, after {@code mvn test-compile}):
 * <pre>java -cp target/test-classes com.mvohm.quadruple.tools.PowersOfTenGenerator src/main/java/com/mvohm/quadruple/PowersOfTen.java</pre>
 */
public final class PowersOfTenGenerator {

  /** The number of entries in the levels of the table */
  public static final int[] LEVEL_SIZES = { 256, 256, 256, 39 };

  /** The number of bits in the mantissas of the interim values */
  public static final int PRECISION = 512;

  /** The number of words in the mantissa of an entry */
  public static final int MANT_WORDS = 4;
  /** The number of longs in an entry: the exponent and the mantissa */
  public static final int ENTRY_SIZE = MANT_WORDS + 1;

  private static final int MANT_BITS = 64 * MANT_WORDS;

  private PowersOfTenGenerator() {}

  public static void main(String[] args) throws IOException {
    final Path path = Paths.get(args.length > 0 ? args[0] : "src/main/java/com/mvohm/quadruple/PowersOfTen.java");
    final String source = generateSource().replace("\n", "\r\n");   // The main sources use CRLF
    Files.write(path, source.getBytes(StandardCharsets.UTF_8));
    System.out.println("Written " + path.toAbsolutePath());
  }

  /** The exponent of ten of the i-th entry of the given level, positive */
  public static long powerOfEntry(int level, int i) {
    return (long)i << (8 * level);
  }

  /**
   * Computes the table: all the levels one after another, {@link #ENTRY_SIZE} longs per entry
   * @param negative {@code true} for the table of negative powers
   * @param precision the number of bits of the interim values, much greater than 256 (e.g. 512)
   */
  public static long[] generate(boolean negative, int precision) {
    int count = 0;
    for (final int size : LEVEL_SIZES) count += size;
    final long[] table = new long[count * ENTRY_SIZE];
    int idx = 0;
    for (int level = 0; level < LEVEL_SIZES.length; level++)
      for (int i = 0; i < LEVEL_SIZES[level]; i++) {
        final long j = powerOfEntry(level, i);
        BinFloat p = BinFloat.pow10(j, precision);
        final boolean exact = !negative && BigInteger.valueOf(5).pow((int)Math.min(j, precision)).bitLength() <= precision;
        if (negative) p = p.reciprocal();
        p.roundTo(MANT_BITS, exact, table, idx, (negative ? "10^-" : "10^") + j);
        idx += ENTRY_SIZE;
      }
    return table;
  }

  static String generateSource() {
    final StringBuilder sb = new StringBuilder();
    sb.append(HEADER);
    sb.append("  /** The number of longs in an entry: the binary exponent and " + MANT_WORDS + " words of mantissa */\n");
    sb.append("  static final int ENTRY_SIZE = " + ENTRY_SIZE + ";\n\n");
    appendTable(sb, false, "POS_POWERS_OF_10", "posPowers");
    appendTable(sb, true, "NEG_POWERS_OF_10", "negPowers");
    sb.append("} // final class PowersOfTen\n");
    return sb.toString();
  }

  private static void appendTable(StringBuilder sb, boolean negative, String name, String method) {
    final long[] table = generate(negative, PRECISION);
    final String sign = negative ? "-" : "";
    sb.append(String.format("  /** %s powers of ten, 5 longs per entry: binary exponent and 256 bits of mantissa */\n",
                            negative ? "Negative" : "Positive"));
    sb.append(String.format("  static final long[] %s = %s();\n\n", name, method));
    sb.append(String.format("  private static long[] %s() {\n", method));
    sb.append("    return new long[] {\n");
    int idx = 0;
    for (int level = 0; level < LEVEL_SIZES.length; level++) {
      sb.append(String.format("      // Level %d: 10^%s(i * %d)\n", level, sign, 1L << (8 * level)));
      for (int i = 0; i < LEVEL_SIZES[level]; i++) {
        sb.append(String.format("      %11dL, %s, %s, %s, %s, // 10^%s%d\n", table[idx],
            hex(table[idx + 1]), hex(table[idx + 2]), hex(table[idx + 3]), hex(table[idx + 4]), sign, powerOfEntry(level, i)));
        idx += ENTRY_SIZE;
      }
    }
    sb.append("    };\n");
    sb.append(String.format("  } // private static long[] %s() {\n\n", method));
  }

  private static String hex(long v) {
    return String.format("0x%04x_%04x_%04x_%04xL", v >>> 48, v >>> 32 & 0xFFFF, v >>> 16 & 0xFFFF, v & 0xFFFF);
  }

  /** A positive binary floating-point value {@code m * 2^(e - (bits(m) - 1))}, with a normalized mantissa */
  private static final class BinFloat {
    final BigInteger m;   // exactly 'precision' bits
    final long e;         // floor(log2(value))
    final int precision;

    BinFloat(BigInteger m, long e, int precision) {
      this.m = m; this.e = e; this.precision = precision;
    }

    /** 10^j, j >= 0 */
    static BinFloat pow10(long j, int precision) {
      BinFloat result = of(BigInteger.ONE, precision);
      BinFloat square = of(BigInteger.TEN, precision);
      while (j > 0) {                        // Exponentiation by squaring
        if ((j & 1) != 0) result = result.multiply(square);
        j >>>= 1;
        if (j > 0) square = square.multiply(square);
      }
      return result;
    }

    /** An exact value of a small integer */
    static BinFloat of(BigInteger n, int precision) {
      final int bits = n.bitLength();
      return new BinFloat(n.shiftLeft(precision - bits), bits - 1, precision);
    }

    BinFloat multiply(BinFloat other) {
      final BigInteger product = m.multiply(other.m);      // 2 * precision - 1 or 2 * precision bits
      final int extra = product.bitLength() - precision;
      final long e = this.e + other.e + (product.bitLength() - (2 * precision - 1));
      return normalized(roundShift(product, extra), e);
    }

    /** 1 / this, for values that are not powers of two */
    BinFloat reciprocal() {
      if (m.bitCount() == 1)                // An exact power of two (10^0 = 1)
        return new BinFloat(m, -e, precision);
      // 2^(2p - 1) / m is in (2^(p-1), 2^p); value = q * 2^(-e - p)
      final BigInteger[] qr = BigInteger.ONE.shiftLeft(2 * precision - 1).divideAndRemainder(m);
      BigInteger q = qr[0];
      if (qr[1].shiftLeft(1).compareTo(m) >= 0) q = q.add(BigInteger.ONE);
      return normalized(q, -e - 1);
    }

    private BinFloat normalized(BigInteger mant, long e) {
      if (mant.bitLength() > precision)     // Rounding carried to a new bit
        return new BinFloat(mant.shiftRight(1), e + 1, precision);
      return new BinFloat(mant, e, precision);
    }

    /**
     * Rounds to the given number of bits (half-up) and puts the exponent and the mantissa words into the table
     * @param exact {@code true} if the value is exact (no check of the distance from the rounding boundary is needed)
     */
    void roundTo(int bits, boolean exact, long[] table, int idx, String name) {
      final int shift = precision - bits;
      final BigInteger dropped = m.subtract(m.shiftRight(shift).shiftLeft(shift));
      final BigInteger half = BigInteger.ONE.shiftLeft(shift - 1);
      // The error of the interim value is a few units of its last bit; the boundary must be much farther
      if (!exact && dropped.subtract(half).abs().bitLength() < 16)
        throw new IllegalStateException(name + " is too close to a rounding boundary");
      BigInteger mant = roundShift(m, shift);
      long e = this.e;
      if (mant.bitLength() > bits) {
        mant = mant.shiftRight(1);
        e++;
      }
      table[idx] = e;
      for (int w = 0; w < MANT_WORDS; w++)
        table[idx + 1 + w] = mant.shiftRight(64 * (MANT_WORDS - 1 - w)).longValue();
    }

    /** Shifts right by the given number of bits, rounding half-up */
    private static BigInteger roundShift(BigInteger n, int shift) {
      if (shift <= 0) return n.shiftLeft(-shift);
      return n.shiftRight(shift - 1).add(BigInteger.ONE).shiftRight(1);
    }
  }

  private static final String HEADER = """
/*

 Copyright 2021 M.Vokhmentsev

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

// GENERATED by com.mvohm.quadruple.tools.PowersOfTenGenerator (src/test/java), do not edit by hand.

package com.mvohm.quadruple;

/**
 * Tables of powers of ten in binary form, used for parsing strings.
 *
 * <p>For an exponent {@code |k| = a * 2^24 + b * 2^16 + c * 2^8 + d}, {@code 10^k} is the product of
 * at most four entries, one from each level of the table. Level {@code L} (entries starting from {@code 256 * L})
 * contains {@code 10^(i * 256^L)} for {@code i = 0..255} (for {@code i = 0..38} in level 3),
 * or {@code 10^-(i * 256^L)} in the table of negative powers.
 *
 * <p>Each entry is {@link #ENTRY_SIZE} longs: the binary exponent {@code E} and 256 bits of the mantissa {@code M}
 * (most significant word first), {@code 2^255 <= M < 2^256}, so that {@code 10^j ~= M * 2^(E - 255)}.
 * The mantissas are rounded to the nearest; the entries for {@code 10^0 .. 10^110} are exact.
 * The parser uses the higher 192 bits of the mantissas (truncated), {@code toString()} uses all 256.
 */
final class PowersOfTen {

  private PowersOfTen() {}

""";

}
