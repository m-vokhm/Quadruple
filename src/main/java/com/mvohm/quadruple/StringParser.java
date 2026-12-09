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

/**
 * A class that parses a string containing a numeric value and sets the fields of its {@code Quadruple} owner accordingly.
 * Contains involved static methods, constants, and interim variables
 */
final class StringParser {

  static final ThreadLocal<StringParser> parser = ThreadLocal.withInitial(StringParser::new);

  /** The maximum number of digits in the mantissa that are taken into account */
  private static final int MAX_MANTISSA_LENGTH  = 59;  // 2^192 = 6.277e57, so the 58-th digit after point may affect the result

  /**
   * The explicit decimal exponent is not accumulated beyond this value. It's far beyond the range of exponents,
   * and still can't overflow when the position of the decimal point (an {@code int}) is added to it.
   */
  private static final long EXP10_SATURATION = 1_000_000_000_000L;

  /**
   * Designations of special values (in lower case, compared ignoring case)
   * recognized by {@link StringParser#parse(String, Quadruple)}, and the respective values in {@link #CONST_VALUES}
   */
  private static final String[] CONST_NAMES = {
    "quadruple.min_value",          "min_value",
    "quadruple.max_value",          "max_value",
    "quadruple.min_normal",         "min_normal",
    "quadruple.nan",                "nan",
    "quadruple.negative_infinity",  "negative_infinity",  "-infinity",
    "quadruple.positive_infinity",  "positive_infinity",  "infinity",   "+infinity",
  };

  private static final Quadruple[] CONST_VALUES = {
    MIN_VALUE,                      MIN_VALUE,
    MAX_VALUE,                      MAX_VALUE,
    MIN_NORMAL,                     MIN_NORMAL,
    NaN,                            NaN,
    NEGATIVE_INFINITY,              NEGATIVE_INFINITY,    NEGATIVE_INFINITY,
    POSITIVE_INFINITY,              POSITIVE_INFINITY,    POSITIVE_INFINITY, POSITIVE_INFINITY,
  };

  Quadruple owner;

  // The parts of the number being parsed, set by decompose()

  /** Sign flag ({@code true} for negatives) */
  private boolean negative;
  /**
   * Significant digits of the mantissa (values 0..9), starting from the first non-zero one.
   * Only the first {@code MAX_MANTISSA_LENGTH + 1} digits are stored, the last of them is used for rounding only
   */
  private final byte[] digits = new byte[MAX_MANTISSA_LENGTH + 1];
  /** The number of the stored significant digits without trailing zeros, 0 if the mantissa is zero */
  private int digitCount;
  /** The decimal exponent of the first significant digit, e.g. 2 for 123.4e0 and -3 for 0.00123e0 */
  private long exp10;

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
    int start = 0, end = source.length();                         // NullPointerException for null, as declared
    while (start < end && source.charAt(start) <= ' ') start++;   // Skip leading and trailing whitespace
    while (end > start && source.charAt(end - 1) <= ' ') end--;   // the same way as String.trim() does

    final Quadruple qConst = findConstant(source, start, end);    // Is it one of the standard constants -- NaN, Infinity etc.?
    if (qConst != null)                                           // Yes
      return owner.assign(qConst);                                // respective Quadruple value

    this.owner = owner;
    decompose(source, start, end);                                // Parse and set the owner's fields
    buildQuadruple();
    return owner;
  } // Quadruple parse(String source, Quadruple owner) {

  /**
   * Checks whether the part of the source string between {@code start} and {@code end}
   * is one of the designations of special values, ignoring case (only ASCII letters are considered)
   * @return the respective value, or {@code null} if it's not a designation of a special value
   */
  private static Quadruple findConstant(String source, int start, int end) {
    for (int i = 0; i < CONST_NAMES.length; i++)
      if (equalsIgnoringCase(CONST_NAMES[i], source, start, end))
        return CONST_VALUES[i];
    return null;
  } // private static Quadruple findConstant(String source, int start, int end) {

  /**
   * Compares the part of the source string with a lower-case name, converting ASCII upper-case letters to lower case
   * (unlike {@code String.toLowerCase()}, independent of the default locale)
   */
  private static boolean equalsIgnoringCase(String lowerCaseName, String source, int start, int end) {
    if (lowerCaseName.length() != end - start)
      return false;
    for (int i = start; i < end; i++) {
      char c = source.charAt(i);
      if (c >= 'A' && c <= 'Z')
        c += 'a' - 'A';
      if (c != lowerCaseName.charAt(i - start))
        return false;
    }
    return true;
  } // private static boolean equalsIgnoringCase(String lowerCaseName, String source, int start, int end) {

  /**
   * Decomposes the part of the source string between {@code start} and {@code end},
   * containing a floating-point number, into parts, and sets the fields
   * {@link #negative}, {@link #digits}, {@link #digitCount}, and {@link #exp10}.<br>
   * The syntax is {@code [+|-] digits [. [digits]] [e|E [+|-] digits]}, or {@code [+|-] . digits [e|E [+|-] digits]};
   * underscores ({@code '_'}) are allowed anywhere and ignored.
   * @param source the source string, also used in the message of the exception
   * @throws NumberFormatException if the string does not contain a valid number
   */
  private void decompose(String source, int start, int end) {
    int pos = skipUnderscores(source, start, end);
    negative = false;
    if (pos < end && (source.charAt(pos) == '+' || source.charAt(pos) == '-'))
      negative = source.charAt(pos++) == '-';

    digitCount = 0;
    int sigDigits = 0;            // significant digits found (from the first non-zero one), may exceed digits.length
    int intDigits = 0;            // significant digits before the point
    int fractZeros = 0;           // zeros after the point before the first significant digit
    boolean hasDigits = false, hasPoint = false;

    for (; pos < end; pos++) {
      final char c = source.charAt(pos);
      if (c >= '0' && c <= '9') {
        hasDigits = true;
        if (sigDigits == 0 && c == '0') {     // A leading zero
          if (hasPoint) fractZeros++;
          continue;
        }
        if (sigDigits < digits.length) {
          digits[sigDigits] = (byte)(c - '0');
          if (c != '0') digitCount = sigDigits + 1;  // Trailing zeros are not counted
        }
        sigDigits++;
        if (!hasPoint) intDigits++;
      } else if (c == '.' && !hasPoint) {
        hasPoint = true;
      } else if (c == 'e' || c == 'E') {
        break;
      } else if (c != '_') {
        throw invalidNumber(source);
      }
    }

    if (!hasDigits)
      throw invalidNumber(source);
    exp10 = (long)intDigits - fractZeros - 1;   // 123.4 -> 2, 0.00123 -> -3 (at least one of the two is zero)
    if (pos < end)                              // pos points to 'e'
      exp10 += parseExponent(source, pos + 1, end);
  } // private void decompose(String source, int start, int end) {

  /**
   * Parses the exponent of the number (the part after 'e'), with optional sign.
   * The magnitude is not accumulated beyond {@link #EXP10_SATURATION}, which is far beyond the range of exponents.
   * @return the value of the exponent
   * @throws NumberFormatException if the exponent is not a valid integer number
   */
  private static long parseExponent(String source, int pos, int end) {
    pos = skipUnderscores(source, pos, end);
    boolean negativeExp = false;
    if (pos < end && (source.charAt(pos) == '+' || source.charAt(pos) == '-'))
      negativeExp = source.charAt(pos++) == '-';

    long exp = 0;
    boolean hasDigits = false;
    for (; pos < end; pos++) {
      final char c = source.charAt(pos);
      if (c >= '0' && c <= '9') {
        hasDigits = true;
        if (exp < EXP10_SATURATION)
          exp = exp * 10 + (c - '0');
      } else if (c != '_') {
        throw invalidNumber(source);
      }
    }

    if (!hasDigits)
      throw invalidNumber(source);
    return negativeExp ? -exp : exp;
  } // private static long parseExponent(String source, int pos, int end) {

  /** Returns the position of the first character other than '_', starting from {@code pos}, or {@code end} */
  private static int skipUnderscores(String source, int pos, int end) {
    while (pos < end && source.charAt(pos) == '_') pos++;
    return pos;
  } // private static int skipUnderscores(String source, int pos, int end) {

  private static NumberFormatException invalidNumber(String source) {
    return new NumberFormatException("Invalid number: '" + source + "'");
  } // private static NumberFormatException invalidNumber(String source) {

  /**
   * Builds a quadruple value based on the parts of the decimal floating-point number found by {@link #decompose}.
   * Puts the value into the owner's fields
   * <br>uses static arrays
   * <b><i>BUFFER_4x64_B, BUFFER_6x32_A, BUFFER_6x32_B, BUFFER_6x32_C, BUFFER_12x32</i></b>,
   */
  private void buildQuadruple() {
    owner.negative = negative;
    if (digitCount == 0) {                            // Mantissa == 0?
      owner.assignZero(false);                        // value = 0
      return;
    }

    final long[] buff6x32c = Buffers.threadLocalBuffers.get().BUFFER_6x32_C;
    final long exp10 = this.exp10 + parseMantissa(buff6x32c);  // Finds numeric value of the decimal mantissa and puts it
                                                               // into buff_6x32_C. Rounding may require exponent correction
                                                               // (like 9.99e1 -> 1.0e2)

    if (exceedsAcceptableExponentRange(exp10)) return;  // exp10 < MIN_EXP10 or exp10 > MAX_EXP10. Assigns corresponding value to the owner in this case.

    final long exp2 = findBinaryExponent(exp10, buff6x32c);
    findBinaryMantissa((int)exp10, exp2, buff6x32c);  // Finds binary mantissa and possible exponent correction. Fills the owner's fields.
  } // private void buildQuadruple() {

  /**
   * Finds the numeric value of the normalized decimal mantissa
   * in "quasidecimal" format ( M * 2^192 / 10, so that 1.0 becomes 0x19..99, and 9.99..99 becomes 0xFF..FF)
   * and puts it into the given buffer.
   * The digits beyond {@code MAX_MANTISSA_LENGTH} are rounded off (half-up, by the first digit dropped).
   * @param buffer a buffer to put the numeric value to
   * @return exponent correction to be added to the number's exponent:
   * 1 if 99..99 got rounded up to 100..00, 0 otherwise
   */
  private int parseMantissa(long[] buffer) {
    int count = digitCount;
    int expCorr = 0;
    if (count > MAX_MANTISSA_LENGTH) {    // Strip extra digits that can't affect the result
      count = MAX_MANTISSA_LENGTH;
      if (digits[count] >= 5)             // The highest digit to be truncated
        expCorr = addCarry(count);        // Round-up
    }

    Arrays.fill(buffer, 0);
    for (int i = count - 1; i >= 0; i--) { // digits, starting from the last
      buffer[0] |= (long)digits[i] << 32;
      Buffers.divBuffBy10(buffer);
    }
    return expCorr;
  } // private int parseMantissa(long[] buffer) {

  /**
   * Adds 1 to the lowest of the first {@code count} digits, propagating carry as needed
   * @return 1 if all the digits were 9s and the result became 100..00 (with the same number of digits), 0 otherwise
   */
  private int addCarry(int count) {
    for (int i = count - 1; i >= 0; i--) {  // starting with the lowest digit
      if (digits[i] < 9) {
        digits[i]++;
        return 0;
      }
      digits[i] = 0;                        // 9 turns to 0, carry goes to the next higher digit
    }
    digits[0] = 1;                          // 99..99 -> 100..00
    return 1;
  } // private int addCarry(int count) {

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
    long[] product = Buffers.threadLocalBuffers.get().BUFFER_12x32;   // use it for the product (M * 10^E / 2^e)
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
   * Multiplies unpacked 192-bit value by a packed 192-bit factor
   * <br>uses static arrays
   * <b><i>BUFFER_6x32_B</i></b>
   * @param factor1 a buffer containing unpacked quasidecimal mantissa (6 x 32 bits)
   * @param factor2 an array of 4 longs containing packed quasidecimal power of two
   * @param product a buffer of at least 12 longs to hold the product
   * @return an unpacked (with 32 bits used only) value of 384 bits of the product put in the {@code product}
   */
  private static long[] multUnpacked6x32bydPacked(long[] factor1, long[] factor2, long[] product) {
    final long[] buff6x32 = Buffers.threadLocalBuffers.get().BUFFER_6x32_B;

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
