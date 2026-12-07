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

package com.mvohm.quadruple;

import static com.mvohm.quadruple.Quadruple.EXPONENT_BIAS;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_INFINITY;
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.HIGHER_32_BITS;
import static com.mvohm.quadruple.Quadruple.LOG2_10;
import static com.mvohm.quadruple.Quadruple.LOWER_32_BITS;
import static com.mvohm.quadruple.Quadruple.MAX_EXP10;
import static com.mvohm.quadruple.Quadruple.MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.MIN_EXP10;
import static com.mvohm.quadruple.Quadruple.MIN_NORMAL;
import static com.mvohm.quadruple.Quadruple.MIN_VALUE;
import static com.mvohm.quadruple.Quadruple.NEGATIVE_INFINITY;
import static com.mvohm.quadruple.Quadruple.NaN;
import static com.mvohm.quadruple.Quadruple.POSITIVE_INFINITY;
import static com.mvohm.quadruple.Conversions.log2;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A class that parses a string containing a numeric value and sets the fields of its {@code Quadruple} owner accordingly.
 * Contains involved static methods, constants, and interim variables
 */
final class StringParser {

  static final ThreadLocal<StringParser> parser = ThreadLocal.withInitial(StringParser::new);

  /** A pattern used to strip leading zeroes from integer numbers */
  private static final Pattern LEADING_ZEROES_PTRN = Pattern.compile("(^0+)(\\d*)");

  /** The maximum number of digits in the mantissa that are taken into account */
  private static final int MAX_MANTISSA_LENGTH  = 59;  // 2^192 = 6.277e57, so the 58-th digit after point may affect the result

  Quadruple owner;

  /**
   * A mapping of string designations of special values,
   * used by {@link StringParser#parse(String, Quadruple)}
   */
  @SuppressWarnings("serial")
  private static final Map<String, Quadruple> QUADRUPLE_CONSTS = new HashMap<>() {{
    put("quadruple.min_value",           MIN_VALUE);
    put("min_value",                     MIN_VALUE);
    put("quadruple.max_value",           MAX_VALUE);
    put("max_value",                     MAX_VALUE);
    put("quadruple.min_normal",          MIN_NORMAL);
    put("min_normal",                    MIN_NORMAL);
    put("quadruple.nan",                 NaN);
    put("nan",                           NaN);
    put("quadruple.negative_infinity",   NEGATIVE_INFINITY);
    put("negative_infinity",             NEGATIVE_INFINITY);
    put("-infinity",                     NEGATIVE_INFINITY);
    put("quadruple.positive_infinity",   POSITIVE_INFINITY);
    put("positive_infinity",             POSITIVE_INFINITY);
    put("infinity",                      POSITIVE_INFINITY);
    put("+infinity",                     POSITIVE_INFINITY);
  }};

  /**
   * A decomposer and container to extract and store the parts of the string representing a number.
   * Its fields are set by the {@link #decompose(String)} method and used to build a Quadruple value
   * @author misa
   */
  private static class NumberParts {

    /** Decimal exponent of the number  */
    private long exp10;
    /** Sign flag ({@code true} for negatives) */
    private boolean negative;
    /** Mantissa without the dot and leading/trailing zeros */
    private String mantStr;
    /** exponent correction, derived from mantissa */
    private int expCorrection;


    private String sourceStr;

    private static final Pattern FP_STRING_PTRN = Pattern.compile(
        "^(\\+|-)?((\\d*\\.)?(\\d*))(e(\\+|-)?0*(\\d+))?$", // 19.11.29 17:37:04 Enable any number of zeroes before exponent
        Pattern.CASE_INSENSITIVE);

    /**
     * Decomposes an input string containing a floating-point number
     * into parts (sign, mantissa, exponent, and necessary exponent correction depending on the mantissa)
     * and sets appropriately the inner fields to be used by subsequent processing
     * @param source the source String
     * @return the reference of this instance
     */
    private NumberParts decompose(String source) {
      this.sourceStr = source;

      final Matcher m = FP_STRING_PTRN.matcher(source);         //   "^(\\+|-)?((\\d*\\.)?(\\d+))(e(\\+|-)?(\\d+))?$"
      if (!m.find())
        throw new NumberFormatException("Invalid number: '"+source+"'");

      final boolean negative        = ("-".equals(m.group(1)));
      final String expString        = m.group(5);
      final String intPartString    = m.group(3);
      final String fractPartString  = m.group(4);

      this.negative = negative;
      exp10 = extractExp10(expString);
      expCorrection = buildMantString(intPartString, fractPartString ); // and exp correction

      return this;
    } // NumberParts.decompose(String source) {

    /**
     * Builds a String containing the mantissa of the floating-point number being parsed
     * as a string of digits without trailing or leading zeros.
     * Finds the exponent correction depending on the point position and the number of leading zeroes.
     * @param intPartString the integer part of the mantissa, (m.b. including the dot)
     * @param fractPartString the integer part of the mantissa
     */
    private int buildMantString(String intPartString, String fractPartString) {
      int expCorrection = uniteMantString(intPartString, fractPartString);

      final Matcher m2 = LEADING_ZEROES_PTRN.matcher(mantStr);     // Strip leading zeroes
      if (m2.find()) {
        mantStr = m2.group(2);
        expCorrection -= m2.group(1).length();                     // - number of leading zeroes stripped
      }
      mantStr = mantStr.replaceFirst("0*$", "");            // Strip trailing zeroes
      return expCorrection;
    } // NumberParts.findMantString(String intPartString, String fractPartString) {

    /**
     * Unites the integer part of the mantissa with the fractional part and computes
     * necessary exponent correction that depends on the position of the decimal point
     * @param intPartString the integer part of the mantissa, may be null for empty mantissa (e.g. "e123"), or consist of only "."
     * @param fractPartString the fractional part of the mantissa, may be empty for e.g. "33.e5"
     * @return the exponent correction to be added to the explicitely expressed number's exponent
     */
    private int uniteMantString(String intPartString, String fractPartString) {
      if (intPartString == null) {
        intPartString = fractPartString;
        fractPartString = "";
      }

      intPartString = intPartString.replaceFirst("\\.$", "");
      if (intPartString.isEmpty() && fractPartString.isEmpty())
        throw new NumberFormatException("Invalid number: "+sourceStr);

      mantStr = intPartString + fractPartString;      // mantissa as a string
      return intPartString.length() - 1;              // 10.0 = 1e1, 1.0 = 1e0, 0.1 = 1e-1 etc;
    } // private int NumberParts.uniteMantString( String intPartString, String fractPartString) {

    private static final Pattern EXP_STR_PTRN = Pattern.compile("e(\\+|-)?(\\d+)");

    /**
     * Extracts a long value of the exponent from a substring
     * containing the exponent of the floating-point number being parsed,
     * e.g. "e+646456993"
     * @param expString substring containing the exponent, may be null if the number is in decimal format (without exponent)
     * @return numeric exponent value
     */
    private static long extractExp10(String expString) {
      long exp10 = 0;
      if (expString != null) {
        final Matcher m = EXP_STR_PTRN.matcher(expString); // It will surely find, otherwise it couldn't get here
        if (m.find()) {
          exp10 = parseLong(m.group(2));
          if ("-".equals(m.group(1))) exp10 = -exp10;
        }
      }
      return exp10;
    } // private static long NumberParts.extractExp10(String expString) {

    /**
     * Parses a String containing an unsigned long number.
     * For values greater than   999_999_999_999_999_999 (1e18-1) returns {@code Long.MAX_VALUE / 2},
     * which is far beyond the range of exponents, and still can't overflow when the correction
     * for the position of the decimal point (an {@code int}) is added to it.
     * @param longString string representation of a number
     * @return a long value represented by the longString
     */
    private static long parseLong(String longString) {
      if (longString.length() > 18) return Long.MAX_VALUE / 2;
      return Long.parseLong(longString);
    }

  } // private static class NumberParts {

  final NumberParts PARTS = new NumberParts();

  /**
   * Parses a string containing a floating-point number and sets the fields
   * of the owner (a {@code Quadruple} instance)
   * <br>uses static arrays
   * <b><i>BUFFER_4x64_B, BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_6x32_C, BUFFER_12x32</i></b>
   * @param source input string to parse
   * @param owner the Quadruple instance whose fields are to set so that it has the value presented by the <b>source</b>
   * @return the <b>owner</b> with the values of the fields modified to correspond to the value presented by the <b>source</b>
   */
  Quadruple parse(String source, Quadruple owner) {
    source = source.trim().toLowerCase();

    final Quadruple qConst = QUADRUPLE_CONSTS.get(source);   // Is it one of the standard constants -- NaN, Infinity etc.?
    if (qConst != null)                                // Yes
      return owner.assign(qConst);                    // respective Quadruple value

    source = source.replaceAll("\\_", "");            // Separator '_' is allowed in numbers
    this.owner = owner;
    buildQuadruple(PARTS.decompose(source));          // Parse and set the owner's fields
    return owner;
  }

  /**
   * Builds a quadruple value based on the parts of the decimal floating-point number.
   * Puts the value into the owner's fields
   * <br>uses static arrays
   * <b><i>BUFFER_4x64_B, BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_6x32_C, BUFFER_12x32</i></b>,
   * @param parts contains parts of the parsed number -- integer and fractional parts of the decimal mantissa, exponent, and sign.
   */
  private void buildQuadruple(NumberParts parts) {
    final long[] buff6x32c = Quadruple.threadLocalBuffers.get().BUFFER_6x32_C; // BUFFER_6x32_A;

    owner.negative = parts.negative;
    long exp10 = parts.exp10;                         // Explicitely expressed exponent
    final int exp10Corr = parseMantissa(parts, buff6x32c);  // Finds numeric value of the decimal mantissa
                                                            // and puts it into buff_6x32_C. Returns necessary exponent correction
    if (exp10Corr == 0 && Buffers.isEmpty(buff6x32c)) {       // Mantissa == 0?
      owner.assignZero(false);                        // value = 0
      return;
    }

    exp10 += exp10Corr; // takes account of the point position in the mant string
                        // and possible carry as a result of round-up (like 9.99e1 -> 1.0e2)

    if (exceedsAcceptableExponentRange(exp10)) return;  // exp10 < MIN_EXP10 or exp10 > MAX_EXP10. Assigns corresponding value to the owner in this case.

    final long exp2 = findBinaryExponent(exp10, buff6x32c);
    findBinaryMantissa((int)exp10, exp2, buff6x32c);  // Finds binary mantissa and possible exponent correction. Fills the owner's fields.
  } // private static void buildQuadruple(NumberParts parts) {

  /**
   * Finds the numeric value of the normalized decimal mantissa
   * in "quasidecimal" format ( M * 2^192 / 10, so that 1.0 becomes 0x19..99, and 9.99..99 becomes 0xFF..FF)
   * and puts it into the given buffer.
   * Finds and returns the exponent correction to be added to the number's exponent
   * (depending on the position of the decimal point in the original mantissa and possible rounding up), so that
   * 0.123 corresponds to expCorr == -1,  1.23 to expCorr == 0, and 123000.0 to expCorr = 5.
   * @param parts a {@code NumberParts} instance containing the parts of the number
   * @param buffer a buffer to put the numeric value to
   * @return exponent correction to be added to the parsed number's exponent
  /**/
  private static int parseMantissa(NumberParts parts, long[] buffer) {
    if (parts.mantStr.isEmpty()) { // There's nothing but zeroes
      Arrays.fill(buffer, 0);
      return 0;
    } else { // find numeric value of the mantissa
      // Rounding may result in additional exponent correction
      return parseMantString(parts.mantStr, buffer) + parts.expCorrection;
    }
  } // private static void parseMantissa(NumberParts parts, long[] buffer) {

  /** Parses the given String, containing a long decimal number,
   * and sets its numeric 192-bit value in the given buffer.
   * May require to increment exponent if (10^n) - 1 ( == 99..99) gets rounded up to 10^n ( == 100..00),
   * returns 1 in such case, otherwise returns 1.
   * @param mantStr a String containing the decimal number to be parsed
   * @param buffer a buffer to put the found value to
   * @return exponent correction to be added to the explicit exponent of the number
   */
  private static int parseMantString(String mantStr, long[] buffer) { //
    int expCorr = 0;
    final StringBuilder sb = new StringBuilder(mantStr);
    // Limit the string length to avoid unnecessary fuss
    if (sb.length() > MAX_MANTISSA_LENGTH) { // Strip extra digits that can't affect the result
      final boolean carry = sb.charAt(MAX_MANTISSA_LENGTH) >= '5'; // The highest digit to be truncated
      sb.delete(MAX_MANTISSA_LENGTH, sb.length());
      if (carry)                           // Round-up: add carry
        expCorr += Formatter.addCarry(sb); // May add an extra digit in front of it (99..99 -> 100)
    }
    findNumericMantValue(sb, buffer);
    return expCorr;
  } // private static int parseMantString(String mantStr, long[] buffer) {

  /**
   * Converts a string of digits to a 192-bit "quasidecimal" numeric value
   * @param sb a StringBuilder containing the digits of the mantissa
   * @param buffer a buffer to put the found value to
   */
  private static void findNumericMantValue(StringBuilder sb, long[] buffer) {
    assert buffer.length == 6: "findMantValue(): buffer length must be 6";
    Arrays.fill(buffer, 0);
    for (int i = sb.length() - 1; i >= 0; i--) { // digits, starting from the last
      buffer[0] |= (long)Character.digit(sb.charAt(i), 10) << 32;
      Buffers.divBuffBy10(buffer);
    }
  } // private static void findNumericMantValue(StringBuilder sb, long[] buffer) {

  /**
   * Checks that the decimal exponent value doesn't exceed the possible range.<br>
   * if exponent < MIN_EXP10, assigns 0 to the owner and returns {@code true}.
   * if exponent > MAX_EXP10, assigns Infinity to the owner and returns {@code true}.
   * Otherwise returns {@code false}.
   */
  private boolean exceedsAcceptableExponentRange(long exp10) {
    if (exp10 < MIN_EXP10) {              // exp < MIN_EXP10. Can be nothing but 0
      owner.assignZero(false);            // return 0.0 preserving sign
      return true;
    } else if (exp10 > MAX_EXP10) {        // exp > MIN_EXP10. Can be nothing but Infinity
      owner.assignInfinity(false);        // return Infinity preserving sign
      return true;
    }
    return false;
  }

  /** (2^63) / 10 =~ 9.223372e17*/
  private static final double TWO_POW_63_DIV_10 = 922337203685477580d; // 2^63 / 10

  /**
   * Finds binary exponent, using decimal exponent and mantissa.<br>
   * exp2 = exp10 * log<sub>2</sub>(10) + log<sub>2</sub>(mant)<br>
   * @param exp10 decimal exponent
   * @param mantissa array of longs containing decimal mantissa (divided by 10)
   * @return found value of binary exponent
   */
  private static long findBinaryExponent(long exp10, long[] mantissa) {
    final long mant10 =  mantissa[0] << 31 | mantissa[1] >>> 1;   // Higher 63 bits of the mantissa, in range
                                                                  // 0x0CC..CCC -- 0x7FF..FFF (2^63/10 -- 2^63-1)
    final double mant10d = mant10 / TWO_POW_63_DIV_10;            // decimal value of the mantissa in range 1.0..9.9999...
    return (long) Math.floor( (exp10) * LOG2_10 + log2(mant10d) ); // Binary exponent
  } // private static long findBinaryExponent(long exp10, long[] mantissa) {

  /**
   * Finds binary mantissa based on the given decimal mantissa and binary exponent,
   * <pre>mant<sub>2</sub> = mant<sub>10</sub> * 10^exp<sub>10</sub> / 2^exp<sub>2</sub></pre>
   * Assigns the found mantissa value to the owner's fields mantHi, mantLo and sets its binary exponent.
   * <br>uses static arrays
   * <b><i>BUFFER_4x64_B, BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_12x32</i></b>,
   * @param exp10 decimal exponent from the source string
   * @param exp2 binary mantissa found from decimal mantissa
   * @param mantissa a buffer containing unpacked quasidecimal mantissa (6 x 32 bits)
   */
  private void findBinaryMantissa(int exp10, long exp2, long[] mantissa) {
    final long[] powerOf2 = PowersOfTwo.powerOfTwo(-exp2); // pow(2, -exp2): division by 2^exp2 is multiplication by 2^(-exp2) actually
    long[] product = Quadruple.threadLocalBuffers.get().BUFFER_12x32; // use it for the product (M * 10^E / 2^e)
    product = multUnpacked6x32bydPacked(mantissa, powerOf2, product); // product in buff_12x32
    Buffers.multBuffBy10(product);          // "Quasidecimals" are numbers divided by 10

    if (powerOf2[0] != -exp10)
      Buffers.multBuffBy10(product);        // For some combinations of exp2 and exp10, additional multiplication needed (see mant2_from_M_E_e.xls)

    exp2 += normalizeMant(product);         // compensate possible inaccuracy of logarithms used to compute exp2
    exp2 += EXPONENT_BIAS;                     // add bias

    // For subnormal values, exp2 <= 0
    if (exp2 <= 0) {                        // subnormal
      // Don't round subnormals up, makeSubnormal will round them,
      // unless bits 129..191 of the product >= 0xFFFF_FFFF_FFFF_FFE0L
      // (i.e. unless the fractional part of the mantissa >= (0.5 - 1.7e-18))

      if (product[4] == 0xFFFF_FFFFL        // 20.11.24 17:34:48 Max. deviation for subnormals seems to be 1e-18
          && (product[5] & 0xFFFF_FFE0L) == 0xFFFF_FFE0L) // && (product[5] & 0xFFFF_FF00L) == 0xFFFF_FF00L)
        exp2+= roundUp(product);            // round up, may require exponent correction

      fillOwnerMantissaFrom(product);       // 128 bits mantHi, mantLo from unpacked buffer
      if (exp2 <= 0)
        exp2 = MantissaOps.makeSubnormal(owner, exp2); // Shift to the right by exp2 bits, may correct exp2 in case of rounding up
    } else {
      exp2+= roundUp(product);              // round up, may require exponent correction
      fillOwnerMantissaFrom(product);
    }

    if (exp2 > EXPONENT_OF_MAX_VALUE) {     // Infinity (the exponent may be greater than that of Infinity,
      owner.exponent = EXPONENT_OF_INFINITY; // for values up to 1e646456994, and would wrap around as int)
      owner.mantHi = owner.mantLo = 0;
    } else
      owner.exponent = (int)exp2;
  } // private static void findMant2(int exp10, long exp2, long[] mantissa) {

  /**
   * 20.10.02 13:16:54 Was used for debugging
   * @param indent
   * @param exp2
   * @param product
   */
  @SuppressWarnings("unused")
  private static void logExpAndMant(boolean indent, long exp2, long[] product) {
//      final String prefix = indent? "\t\t\t\t\t\t" : "";
//      log_(prefix + "exp2:\t" + hexStr((int)exp2));
//      log("\tmant:\t" + hexStr((int)product[5]) + "\t = \t" + (int)product[5]);
//      say_("exp2:\t" + hexStr((int)exp2));
//      say("\tmant:\t" + hexStr((int)product[5]) + "\t = \t" + (int)product[5]);
  }

  /**
   * Multiplies unpacked 192-bit value by a packed 192-bit factor
   * <br>uses static arrays
   * <b><i>BUFFER_6x32_B</i></b>
   * @param factor1 a buffer containing unpacked quasidecimal mantissa (6 x 32 bits)
   * @param factor2 an array of 4 longs containing packed quasidecimal power of two
   * @param product a buffer of at least 12 longs to hold the product
   * @return an unpacked (with 32 bits used only) value of 384 bits of the product put in the {@code product}
   */
  private static long[] multUnpacked6x32bydPacked(long[] factor1, long[] factor2, long[] product) {
    final long[] buff6x32 = Quadruple.threadLocalBuffers.get().BUFFER_6x32_B;

    Arrays.fill(product, 0);
    Buffers.unpack_3x64_to_6x32(factor2, buff6x32); // It's the powerOf2, with exponent in 0'th word
    factor2 = buff6x32;

    final int maxFactIdx = factor1.length - 1;

    for (int i = maxFactIdx; i >= 0; i--) // compute partial 32-bit products
      for (int j = maxFactIdx; j >= 0; j--) {
        final long part = factor1[i] * factor2[j];
        product[j + i + 1] += part & LOWER_32_BITS;
        product[j + i] += part >>> 32;
      }

    for (int i = 11; i > 0; i--) { // Carry higher bits of the product to the lower bits of the next word
      product[i - 1] += product[i] >>> 32;
      product[i] &= LOWER_32_BITS;
    }

    return product;
  } // private static long[] multUnpacked6x32bydPacked(long[] factor1, long[] factor2, long[] product) {


  /**
   * Fills the mantissa of the owner with the higher 128 bits of the buffer
   * @param mantissa a buffer containing unpacked mantissa (n longs, where only lower 32 bits of each word are used)
   */
  private void fillOwnerMantissaFrom(long[] mantissa) {
    owner.mantHi = (mantissa[0]   << 32) + mantissa[1];
    owner.mantLo = (mantissa[2]   << 32) + mantissa[3];
  } // private static void fillOwnerMantissaFrom(long[] mantissa) {

  /***
   * Makes sure that the (unpacked) mantissa is normalized,
   * i.e. buff[0] contains 1 in bit 32 (the implied integer part) and higher 32 of mantissa in bits 31..0,
   * and buff[1]..buff[4] contain other 96 bits of mantissa in their lower halves:
   * <pre>0x0000_0001_XXXX_XXXXL, 0x0000_0000_XXXX_XXXXL...</pre>
   * If necessary, divides the mantissa by appropriate power of 2 to make it normal.
   * @param mantissa a buffer containing unpacked mantissa
   * @return if the mantissa was not normal initially, a correction that should be added to the result's exponent, or 0 otherwise
   */
  private static int normalizeMant(long[] mantissa) {
    final int expCorr = 31 - Long.numberOfLeadingZeros(mantissa[0]);
    if (expCorr != 0)
      divBuffByPower2(mantissa, expCorr);
    return expCorr;
  } // private static int normalizeMant(long[] mantissa) {

  /**
   * Rounds up the contents of the unpacked buffer to 128 bits
   * by adding unity one bit lower than the lowest of these 128 bits.
   * If carry propagates up to bit 33 of buff[0], shifts the buffer rightwards
   * to keep it normalized.
   * @param mantissa the buffer to get rounded
   * @return 1 if the buffer was shifted, 0 otherwise
   */
  private static int roundUp(long[] mantissa) {
    // due to the limited precision of the power of 2, a number with exactly half LSB in its mantissa
    // (i.e that would have 0x8000_0000_0000_0000L in bits 128..191 if it were computed precisely),
    // after multiplication by this power of 2, may get erroneous bits 185..191 (counting from the MSB),
    // taking a value from
    // 0xXXXX_XXXX_XXXX_XXXXL 0xXXXX_XXXX_XXXX_XXXXL 0x7FFF_FFFF_FFFF_FFD8L.
    // to
    // 0xXXXX_XXXX_XXXX_XXXXL 0xXXXX_XXXX_XXXX_XXXXL 0x8000_0000_0000_0014L, or something alike.
    // To round it up, we first add
    // 0x0000_0000_0000_0000L 0x0000_0000_0000_0000L 0x0000_0000_0000_0028L, to turn it into
    // 0xXXXX_XXXX_XXXX_XXXXL 0xXXXX_XXXX_XXXX_XXXXL 0x8000_0000_0000_00XXL,
    // and then add
    // 0x0000_0000_0000_0000L 0x0000_0000_0000_0000L 0x8000_0000_0000_0000L, to provide carry to higher bits.

  addToBuff(mantissa, 5, 100);               // to compensate possible inaccuracy
  addToBuff(mantissa, 4, 0x8000_0000L);               // round-up, if bits 128..159 >= 0x8000_0000L
  if ((mantissa[0] & (HIGHER_32_BITS << 1)) != 0) {   // carry's got propagated beyond the highest bit
    divBuffByPower2(mantissa, 1);
    return 1;
  }
  return 0;
  } // private static int roundUp(long[] mantissa) {

  /**
   * Divides the contents of the buffer by 2^exp2<br>
   * (shifts the buffer rightwards by exp2 if the exp2 is positive, and leftwards if it's negative),
   * keeping it unpacked (only lower 32 bits of each element are used, except the buff[0]
   * whose higher half is intended to contain integer part)
   * @param buffer the buffer to divide
   * @param exp2 the exponent of the power of two to divide by, expected to be
   */
  private static void divBuffByPower2(long[] buffer, int exp2) {
    final int maxIdx = buffer.length - 1;
    final int backShift = 32 - Math.abs(exp2);

    if (exp2 > 0) { // Shift to the right
      for (int i = maxIdx; i > 0; i--)
        buffer[i] =   (buffer[i] >>> exp2)
                      | ((buffer[i - 1] << backShift) & LOWER_32_BITS);
      buffer[0] = (buffer[0] >>> exp2) ;    // Preserve the high half of buff[0]
    } else if (exp2 < 0) { // Shift to the left
      exp2 = -exp2;
      buffer[0] =   (buffer[0] << exp2) | (buffer[1] >> backShift); // Preserve the high half of buff[0]
      for (int i = 1; i < maxIdx; i++)
        buffer[i] =   ((buffer[i] << exp2) & LOWER_32_BITS)
                      | (buffer[i + 1] >> backShift);
      buffer[maxIdx] = (buffer[maxIdx] << exp2) & LOWER_32_BITS;
    }
  } // private static void divBuffByPower2(long[] buffer, int exp2) {

  /**
   * Adds the summand to the idx'th word of the unpacked value stored in the buffer
   * and propagates carry as necessary
   * @param buff the buffer to add the summand to
   * @param idx  the index of the element to which the summand is to be added
   * @param summand the summand to add to the idx'th element of the buffer
   */
  private static void addToBuff(long[] buff, int idx, long summand) {
    final int maxIdx = idx;
    buff[maxIdx] += summand;                         // Big-endian, the lowest word
    for (int i = maxIdx; i > 0; i--) {              // from the lowest word upwards, except the highest
      if ((buff[i] & HIGHER_32_BITS) != 0) {
        buff[i] &= LOWER_32_BITS;
        buff[i-1]++;
      } else break;
    }
  } // private static void addToBuff(long[] buff, int idx, long summand) {

} // final class StringParser
