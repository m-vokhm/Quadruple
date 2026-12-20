package com.mvohm.quadruple.tools;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Generates the sources of {@code com.mvohm.quadruple.ExpTables} and {@code com.mvohm.quadruple.LogTables},
 * the constants and tables for the exponential and logarithmic functions of {@code QuadMath}.
 * All values are unsigned fixed-point numbers, least significant word first, rounded to the nearest.
 * <p>{@code ExpTables}:
 * <ul>
 *   <li>{@code LN2_BY_256}: {@code ln(2) / 256} with 256 fractional bits (4 words), {@code LN2_BY_256_WIDE}: the same
 *   with 320 fractional bits (5 words);</li>
 *   <li>{@code POWERS_OF_TWO_WIDE}: {@code 2^(j/256) - 1}, {@code j = 0..255}, with 256 fractional bits (4 words per entry);</li>
 *   <li>{@code INVERSE_FACTORIALS_WIDE}: {@code 1/n!}, {@code n = 2..27}, with 256 fractional bits (4 words per entry).</li>
 * </ul>
 * {@code LogTables}:
 * <ul>
 *   <li>{@code LOGARITHMS_WIDE}: {@code ln(1 + j/256)}, {@code j = 0..255}, with 256 fractional bits (4 words per entry);</li>
 *   <li>{@code INVERSES_WIDE}: {@code 1/i}, {@code i = 2..38}, with 256 fractional bits (4 words per entry);</li>
 *   <li>{@code INV_LN2}: {@code 1/ln(2)} with 256 fractional bits (5 words), {@code INV_LN10}: {@code 1/ln(10)}
 *   with 256 fractional bits (4 words).</li>
 * </ul>
 * The tables with 192 fractional bits ({@code POWERS_OF_TWO}, {@code INVERSE_FACTORIALS}, {@code LOGARITHMS}, {@code INVERSES})
 * are the wide ones rounded at run time; {@code ExpTablesTest} checks that it gives the correctly rounded values.
 * The logarithms are computed with 130 decimal digits as {@code 2 atanh(j / (512 + j))}.
 * The powers of two are computed exactly: {@code floor(2^(j/256) * 2^(b+1))} is the 256th root of {@code 2^(j + (b+1) * 256)}
 * rounded down, i.e. eight nested integer square roots, and {@code round(y) == floor((floor(2y) + 1) / 2)};
 * {@code ln(2)} is computed with 130 decimal digits ({@code 2 atanh(1/3)}).
 *
 * <p>Usage (from the project root, after {@code mvn test-compile}):
 * <pre>java -cp target/test-classes com.mvohm.quadruple.tools.ExpTablesGenerator src/main/java/com/mvohm/quadruple</pre>
 */
public final class ExpTablesGenerator {

  private ExpTablesGenerator() {}

  public static final int TABLE_SIZE = 256;
  public static final int FIRST_FACTORIAL = 2, LAST_FACTORIAL = 27;
  /** The number of fractional bits in the narrow tables (computed from the wide ones at run time) */
  public static final int FRACTION_BITS = 192;
  /** The number of fractional bits in the wide tables */
  public static final int WIDE_FRACTION_BITS = 256;

  public static void main(String[] args) throws IOException {
    final Path dir = Paths.get(args.length > 0 ? args[0] : "src/main/java/com/mvohm/quadruple");
    for (final String name: new String[] {"ExpTables", "LogTables"}) {
      final Path path = dir.resolve(name + ".java");
      final String source = name.equals("ExpTables") ? generateSource() : generateLogSource();
      Files.write(path, source.replace("\n", "\r\n").getBytes(StandardCharsets.UTF_8));   // The main sources use CRLF
      System.out.println("Written " + path.toAbsolutePath());
    }
  }

  public static final int FIRST_INVERSE = 2, LAST_INVERSE = 38;
  private static final MathContext MC = new MathContext(130);

  /** @return {@code round(ln(2) / 256 * 2^(64 * words))} */
  public static long[] ln2By256(int words) {
    return words(rounded(ln(BigInteger.valueOf(512), BigInteger.valueOf(256)), 64 * words - 8, "ln(2)"), words);
  }

  /** @return {@code round(ln(1 + j/256) * 2^bits)} for {@code j = 0..255}, {@code bits/64} words per entry */
  public static long[] logarithms(int bits) {
    final int w = bits / 64;
    final long[] table = new long[TABLE_SIZE * w];
    for (int j = 1; j < TABLE_SIZE; j++)
      System.arraycopy(words(rounded(ln(BigInteger.valueOf(256 + j), BigInteger.valueOf(256)), bits, "ln(1 + " + j + "/256)"), w),
                       0, table, w * j, w);
    return table;
  }

  /** @return {@code round(2^bits / i)} for {@code i = FIRST_INVERSE..LAST_INVERSE}, {@code bits/64} words per entry */
  public static long[] inverses(int bits) {
    final int w = bits / 64;
    final long[] table = new long[(LAST_INVERSE - FIRST_INVERSE + 1) * w];
    for (int i = FIRST_INVERSE; i <= LAST_INVERSE; i++) {
      final BigInteger rounded = BigInteger.ONE.shiftLeft(bits + 1).divide(BigInteger.valueOf(i)).add(BigInteger.ONE).shiftRight(1);
      System.arraycopy(words(rounded, w), 0, table, w * (i - FIRST_INVERSE), w);
    }
    return table;
  }

  /** @return {@code round(2^256 / ln(2))}, 5 words */
  public static long[] invLn2() {
    return words(rounded(BigDecimal.ONE.divide(ln(BigInteger.TWO, BigInteger.ONE), MC), 256, "1/ln(2)"), 5);
  }

  /** @return {@code round(2^256 / ln(10))}, 4 words */
  public static long[] invLn10() {   // ln(10) = 3 ln(2) + ln(10/8)
    final BigDecimal ln10 = ln(BigInteger.TWO, BigInteger.ONE).multiply(BigDecimal.valueOf(3)).add(ln(BigInteger.TEN, BigInteger.valueOf(8)), MC);
    return words(rounded(BigDecimal.ONE.divide(ln10, MC), 256, "1/ln(10)"), 4);
  }

  /** @return {@code ln(p/q)} for {@code q <= p < 3q}, as {@code 2 atanh((p - q) / (p + q))}, 130 digits */
  private static BigDecimal ln(BigInteger p, BigInteger q) {
    final BigDecimal u = new BigDecimal(p.subtract(q)).divide(new BigDecimal(p.add(q)), MC), u2 = u.multiply(u, MC);
    BigDecimal sum = BigDecimal.ZERO, power = u;
    for (int i = 0; i < 400 && power.signum() != 0; i++) {
      sum = sum.add(power.divide(BigDecimal.valueOf(2 * i + 1), MC), MC);
      power = power.multiply(u2, MC);
      if (power.compareTo(new BigDecimal("1e-140")) < 0) break;
    }
    return sum.multiply(BigDecimal.valueOf(2), MC);
  }

  /** @return {@code round(v * 2^bits)}, checking that it's not too close to a rounding boundary */
  private static BigInteger rounded(BigDecimal v, int bits, String name) {
    final BigDecimal scaled = v.multiply(new BigDecimal(BigInteger.ONE.shiftLeft(bits)));
    final BigDecimal fraction = scaled.subtract(new BigDecimal(scaled.toBigInteger())).abs();
    if (fraction.subtract(new BigDecimal("0.5")).abs().compareTo(new BigDecimal("1e-30")) < 0)
      throw new IllegalStateException(name + " is too close to a rounding boundary");
    return scaled.setScale(0, RoundingMode.HALF_UP).toBigInteger();
  }

  /** @return {@code round(2^(j/256) * 2^bits) - 2^bits} for {@code j = 0..255}, {@code bits/64} words per entry */
  public static long[] powersOfTwo(int bits) {
    final int w = bits / 64;
    final long[] table = new long[TABLE_SIZE * w];
    for (int j = 0; j < TABLE_SIZE; j++) {
      BigInteger root = BigInteger.ONE.shiftLeft(j + (bits + 1) * TABLE_SIZE);
      for (int i = 0; i < 8; i++)                                  // 256 = 2^8
        root = root.sqrt();                                        // floor(2^(j/256) * 2^(bits + 1))
      final BigInteger rounded = root.add(BigInteger.ONE).shiftRight(1);
      System.arraycopy(words(rounded.clearBit(bits), w), 0, table, w * j, w);
    }
    return table;
  }

  /** @return {@code round(2^bits / n!)} for {@code n = FIRST_FACTORIAL..LAST_FACTORIAL}, {@code bits/64} words per entry */
  public static long[] inverseFactorials(int bits) {
    final int w = bits / 64;
    final long[] table = new long[(LAST_FACTORIAL - FIRST_FACTORIAL + 1) * w];
    BigInteger factorial = BigInteger.ONE;
    for (int n = 1; n <= LAST_FACTORIAL; n++) {
      factorial = factorial.multiply(BigInteger.valueOf(n));
      if (n < FIRST_FACTORIAL) continue;
      final BigInteger rounded = BigInteger.ONE.shiftLeft(bits + 1).divide(factorial).add(BigInteger.ONE).shiftRight(1);
      System.arraycopy(words(rounded, w), 0, table, w * (n - FIRST_FACTORIAL), w);
    }
    return table;
  }

  /** @return the lower {@code count} words of the value, least significant first */
  public static long[] words(BigInteger value, int count) {
    if (value.bitLength() > 64 * count)
      throw new IllegalArgumentException("The value doesn't fit into " + count + " words: " + value.toString(16));
    final long[] result = new long[count];
    for (int i = 0; i < count; i++)
      result[i] = value.shiftRight(64 * i).longValue();
    return result;
  }

  static String generateSource() {
    final StringBuilder sb = new StringBuilder();
    sb.append(LICENSE).append("""
        // GENERATED by com.mvohm.quadruple.tools.ExpTablesGenerator (src/test/java), do not edit by hand.

        package com.mvohm.quadruple;

        /**
         * Constants and tables for the exponential functions of {@link QuadMath}. All values are unsigned fixed-point
         * numbers, least significant word first, rounded to the nearest.
         */
        final class ExpTables {

          private ExpTables() {}

          /** {@code ln(2) / 256} with 256 fractional bits (4 words) */
          static final long[] LN2_BY_256 = {
        """);
    appendWords(sb, ln2By256(4), 4, i -> "");
    sb.append("""
          };

          /** {@code ln(2) / 256} with 320 fractional bits (5 words) */
          static final long[] LN2_BY_256_WIDE = {
        """);
    appendWords(sb, ln2By256(5), 5, i -> "");
    sb.append("""
          };

          /** The first and the last {@code n} of {@link #INVERSE_FACTORIALS} */
          static final int FIRST_FACTORIAL = %d, LAST_FACTORIAL = %d;

          /** {@code 1/n!} for {@code n = FIRST_FACTORIAL..LAST_FACTORIAL}, with 256 fractional bits (4 words per entry) */
          static final long[] INVERSE_FACTORIALS_WIDE = {
        """.formatted(FIRST_FACTORIAL, LAST_FACTORIAL));
    appendWords(sb, inverseFactorials(WIDE_FRACTION_BITS), 4, i -> "1/" + (i + FIRST_FACTORIAL) + "!");
    sb.append("""
          };

          /** {@link #INVERSE_FACTORIALS_WIDE}, rounded to 192 fractional bits (3 words per entry) */
          static final long[] INVERSE_FACTORIALS = WideInt.narrowed(INVERSE_FACTORIALS_WIDE);

          /** {@code 2^(j/256) - 1} for {@code j = 0..255}, with 256 fractional bits (4 words per entry) */
          static final long[] POWERS_OF_TWO_WIDE = powersOfTwo();

          /** {@link #POWERS_OF_TWO_WIDE}, rounded to 192 fractional bits (3 words per entry) */
          static final long[] POWERS_OF_TWO = WideInt.narrowed(POWERS_OF_TWO_WIDE);

          private static long[] powersOfTwo() {
            return new long[] {
        """);
    appendWords(sb, powersOfTwo(WIDE_FRACTION_BITS), 4, i -> "2^(" + i + "/256)");
    sb.append("""
            };
          }

        }
        """);
    return sb.toString();
  } // static String generateSource() {

  static String generateLogSource() {
    final StringBuilder sb = new StringBuilder();
    sb.append(LICENSE).append("""
        // GENERATED by com.mvohm.quadruple.tools.ExpTablesGenerator (src/test/java), do not edit by hand.

        package com.mvohm.quadruple;

        /**
         * Constants and tables for the logarithmic functions of {@link QuadMath}. All values are unsigned fixed-point
         * numbers, least significant word first, rounded to the nearest.
         */
        final class LogTables {

          private LogTables() {}

          /** {@code 1/ln(2)} with 256 fractional bits (5 words) */
          static final long[] INV_LN2 = {
        """);
    appendWords(sb, invLn2(), 5, i -> "");
    sb.append("""
          };

          /** {@code 1/ln(10)} with 256 fractional bits (4 words) */
          static final long[] INV_LN10 = {
        """);
    appendWords(sb, invLn10(), 4, i -> "");
    sb.append("""
          };

          /** The first and the last {@code i} of {@link #INVERSES} */
          static final int FIRST_INVERSE = %d, LAST_INVERSE = %d;

          /** {@code 1/i} for {@code i = FIRST_INVERSE..LAST_INVERSE}, with 256 fractional bits (4 words per entry) */
          static final long[] INVERSES_WIDE = {
        """.formatted(FIRST_INVERSE, LAST_INVERSE));
    appendWords(sb, inverses(WIDE_FRACTION_BITS), 4, i -> "1/" + (i + FIRST_INVERSE));
    sb.append("""
          };

          /** {@link #INVERSES_WIDE}, rounded to 192 fractional bits (3 words per entry) */
          static final long[] INVERSES = WideInt.narrowed(INVERSES_WIDE);

          /** {@code ln(1 + j/256)} for {@code j = 0..255}, with 256 fractional bits (4 words per entry) */
          static final long[] LOGARITHMS_WIDE = logarithms();

          /** {@link #LOGARITHMS_WIDE}, rounded to 192 fractional bits (3 words per entry) */
          static final long[] LOGARITHMS = WideInt.narrowed(LOGARITHMS_WIDE);

          private static long[] logarithms() {
            return new long[] {
        """);
    appendWords(sb, logarithms(WIDE_FRACTION_BITS), 4, i -> "ln(1 + " + i + "/256)");
    sb.append("""
            };
          }

        }
        """);
    return sb.toString();
  } // static String generateLogSource() {

  private static void appendWords(StringBuilder sb, long[] values, int perLine, java.util.function.IntFunction<String> comment) {
    for (int i = 0; i < values.length; i += perLine) {
      sb.append("      ");
      for (int k = 0; k < perLine; k++)
        sb.append(hex(values[i + k])).append(", ");
      final String c = comment.apply(i / perLine);
      sb.setLength(sb.length() - 1);
      sb.append(c.isEmpty() ? "" : " // " + c).append('\n');
    }
  }

  private static String hex(long value) {
    final String h = String.format("%016x", value);
    return "0x" + h.substring(0, 4) + "_" + h.substring(4, 8) + "_" + h.substring(8, 12) + "_" + h.substring(12) + "L";
  }

  private static final String LICENSE = """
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

      """;

}
