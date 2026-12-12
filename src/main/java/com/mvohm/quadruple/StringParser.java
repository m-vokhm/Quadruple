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
import static com.mvohm.quadruple.Quadruple.EXPONENT_OF_MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.HIGH_BIT;
import static com.mvohm.quadruple.Quadruple.MAX_EXP10;
import static com.mvohm.quadruple.Quadruple.MAX_VALUE;
import static com.mvohm.quadruple.Quadruple.MIN_EXP10;
import static com.mvohm.quadruple.Quadruple.MIN_NORMAL;
import static com.mvohm.quadruple.Quadruple.MIN_VALUE;
import static com.mvohm.quadruple.Quadruple.NEGATIVE_INFINITY;
import static com.mvohm.quadruple.Quadruple.NaN;
import static com.mvohm.quadruple.Quadruple.POSITIVE_INFINITY;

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
   * Designations of special values without a sign (in lower case, compared ignoring case)
   * recognized by {@link StringParser#parse(String, Quadruple)}, and the respective values in {@link #CONST_VALUES}
   */
  private static final String[] CONST_NAMES = {
    "quadruple.min_value",          "min_value",
    "quadruple.max_value",          "max_value",
    "quadruple.min_normal",         "min_normal",
    "quadruple.nan",                "nan",
    "quadruple.negative_infinity",  "negative_infinity",
    "quadruple.positive_infinity",  "positive_infinity",  "infinity",
  };

  private static final Quadruple[] CONST_VALUES = {
    MIN_VALUE,                      MIN_VALUE,
    MAX_VALUE,                      MAX_VALUE,
    MIN_NORMAL,                     MIN_NORMAL,
    NaN,                            NaN,
    NEGATIVE_INFINITY,              NEGATIVE_INFINITY,
    POSITIVE_INFINITY,              POSITIVE_INFINITY,    POSITIVE_INFINITY,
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
   * @param source input string to parse
   * @param owner the Quadruple instance whose fields are to set so that it has the value presented by the <b>source</b>
   * @return the <b>owner</b> with the values of the fields modified to correspond to the value presented by the <b>source</b>
   */
  Quadruple parse(String source, Quadruple owner) {
    int start = 0, end = source.length();                         // NullPointerException for null, as declared
    while (start < end && source.charAt(start) <= ' ') start++;   // Skip leading and trailing whitespace
    while (end > start && source.charAt(end - 1) <= ' ') end--;   // the same way as String.trim() does

    if (assignConstant(source, start, end, owner))                // Is it one of the standard constants -- NaN, Infinity etc.?
      return owner;                                               // Yes, the respective value is assigned

    if (looksLikeHexFields(source, start, end))                   // The format of toHexString()
      return parseHexFields(source, start, end, owner);

    if (end > start && isTypeSuffix(source.charAt(end - 1))) end--;  // "1.5d", "1.5f": the suffix is ignored

    this.owner = owner;
    final int hexStart = decompose(source, start, end);           // Parse and set the owner's fields
    if (hexStart < 0)
      buildQuadruple();
    else                                                          // It starts with 0x
      parseHexLiteral(source, hexStart, end);
    return owner;
  } // Quadruple parse(String source, Quadruple owner) {

  /**
   * If the part of the source string between {@code start} and {@code end} is a designation of a special value
   * with an optional sign before it, assigns the respective value to the owner.
   * The minus negates the value, so that "-NEGATIVE_INFINITY" is the positive infinity; the sign of NaN is ignored.
   * @return {@code true} if the value is assigned, {@code false} if it's not a designation of a special value
   */
  private static boolean assignConstant(String source, int start, int end, Quadruple owner) {
    boolean minus = false;
    if (start < end && (source.charAt(start) == '+' || source.charAt(start) == '-'))
      minus = source.charAt(start++) == '-';
    if (start == end || source.charAt(start) <= '9')              // A digit or a point: the common case, a number
      return false;

    final Quadruple qConst = findConstant(source, start, end);
    if (qConst == null)
      return false;
    owner.assign(qConst);
    if (minus && qConst != NaN)
      owner.negate();
    return true;
  } // private static boolean assignConstant(String source, int start, int end, Quadruple owner) {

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
   * underscores ({@code '_'}) are allowed anywhere and ignored.<br>
   * If the number starts with {@code 0x} or {@code 0X} (after the sign), only {@link #negative} is set,
   * and the rest is to be parsed by {@link #parseHexLiteral}.
   * @param source the source string, also used in the message of the exception
   * @return -1 for a decimal number, or the position after {@code 0x} for a hexadecimal one
   * @throws NumberFormatException if the string does not contain a valid number
   */
  private int decompose(String source, int start, int end) {
    int pos = skipUnderscores(source, start, end);
    negative = false;
    if (pos < end && (source.charAt(pos) == '+' || source.charAt(pos) == '-'))
      negative = source.charAt(pos++) == '-';

    final int numberStart = pos;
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
      } else if ((c == 'x' || c == 'X') && pos == numberStart + 1 && source.charAt(numberStart) == '0') {
        return pos + 1;
      } else if (c != '_') {
        throw invalidNumber(source);
      }
    }

    if (!hasDigits)
      throw invalidNumber(source);
    exp10 = (long)intDigits - fractZeros - 1;   // 123.4 -> 2, 0.00123 -> -3 (at least one of the two is zero)
    if (pos < end)                              // pos points to 'e'
      exp10 += parseExponent(source, pos + 1, end);
    return -1;
  } // private int decompose(String source, int start, int end) {

  /** The number of significant hexadecimal digits that fit in {@link #mant} */
  private static final int MAX_HEX_DIGITS = 192 / 4;

  /**
   * Parses the part of a hexadecimal floating-point literal after {@code 0x} and sets the fields of the owner.
   * The sign is already in {@link #negative}.<br>
   * The syntax is {@code hexDigits [. [hexDigits]] p|P [+|-] digits}, or {@code . hexDigits p|P [+|-] digits},
   * where the exponent is a decimal number, the power of two; it is mandatory, like in {@code Double.parseDouble()}.
   * Underscores ({@code '_'}) are allowed anywhere and ignored.<br>
   * The digits that don't fit in {@link #mant} are discarded. It does not affect the result, since the rounding
   * (half-up) depends only on the first bit after the 128 bits of the mantissa.
   * @throws NumberFormatException if the string does not contain a valid number
   */
  private void parseHexLiteral(String source, int pos, int end) {
    long s2 = 0, s1 = 0, s0 = 0;  // The mantissa, the first significant digit is in the highest 4 bits of s2
    int sigDigits = 0;            // significant digits found (from the first non-zero one), may exceed MAX_HEX_DIGITS
    int intDigits = 0;            // significant digits before the point
    int fractZeros = 0;           // zeros after the point before the first significant digit
    boolean hasDigits = false, hasPoint = false;

    for (; pos < end; pos++) {
      final char c = source.charAt(pos);
      final int digit = hexDigit(c);
      if (digit >= 0) {
        hasDigits = true;
        if (sigDigits == 0 && digit == 0) {   // A leading zero
          if (hasPoint) fractZeros++;
          continue;
        }
        if (sigDigits < MAX_HEX_DIGITS) {
          final long bits = (long)digit << (60 - 4 * (sigDigits & 15));
          switch (sigDigits >>> 4) {
            case 0:  s2 |= bits; break;
            case 1:  s1 |= bits; break;
            default: s0 |= bits;
          }
        }
        sigDigits++;
        if (!hasPoint) intDigits++;
      } else if (c == '.' && !hasPoint) {
        hasPoint = true;
      } else if (c == 'p' || c == 'P') {
        break;
      } else if (c != '_') {
        throw invalidNumber(source);
      }
    }
    if (!hasDigits || pos >= end)             // No digits or no exponent
      throw invalidNumber(source);
    // The value is mant * 2^-192 * 16^(intDigits - fractZeros) * 2^exponent = mant * 2^(exp2 - 191)
    long exp2 = 4 * ((long)intDigits - fractZeros) - 1 + parseExponent(source, pos + 1, end);

    owner.negative = negative;
    if (sigDigits == 0) {
      owner.assignZero(false);                // Preserves the sign
      return;
    }

    final int lz = Long.numberOfLeadingZeros(s2);     // Normalize, lz is 0 to 3
    if (lz != 0) {
      s2 = s2 << lz | s1 >>> (64 - lz);
      s1 = s1 << lz | s0 >>> (64 - lz);
      s0 <<= lz;
    }
    mant[0] = s2; mant[1] = s1; mant[2] = s0;
    assignRounded(exp2 - lz + EXPONENT_BIAS, EXACT_HALF);
  } // private void parseHexLiteral(String source, int pos, int end) {

  /** The minimum length of a string in the format of {@code toHexString()}, without the sign and underscores */
  private static final int MIN_HEX_FIELDS_LENGTH = 16 + 1 + 16 + 2 + 8;

  /**
   * Checks whether the part of the source string may be in the format of {@link Quadruple#toHexString()}:
   * it's long enough and has a space after the first 16 digits, written with or without underscores.
   * No other valid number can have a space inside.
   */
  private static boolean looksLikeHexFields(String source, int start, int end) {
    if (end - start < MIN_HEX_FIELDS_LENGTH)
      return false;
    if (source.charAt(start) == '+' || source.charAt(start) == '-') start++;
    return source.charAt(start + 19) == ' ' || source.charAt(start + 16) == ' ';
  } // private static boolean looksLikeHexFields(String source, int start, int end) {

  /** The current position in the string being parsed by {@link #parseHexFields} */
  private int fieldPos;

  /**
   * Parses a string in the format of {@link Quadruple#toHexString()} and sets the fields of the owner as they are
   * in the string.<br>
   * The syntax is {@code [+|-] mantHi ' ' mantLo ' ' e|E [' '] exponent}, where {@code mantHi} and {@code mantLo}
   * consist of exactly 16 hexadecimal digits, and {@code exponent} of exactly 8. Underscores ({@code '_'})
   * are ignored. The space after {@code 'e'} was in the output of {@code toHexString()} before 1.3.0.
   * @return the owner
   * @throws NumberFormatException if the string does not have this format; the owner remains unchanged
   */
  private Quadruple parseHexFields(String source, int start, int end, Quadruple owner) {
    fieldPos = start;
    boolean negative = false;
    if (source.charAt(fieldPos) == '+' || source.charAt(fieldPos) == '-')
      negative = source.charAt(fieldPos++) == '-';

    final long mantHi = parseHexField(source, end, 16);
    if (!skipChar(source, end, ' ')) throw invalidNumber(source);
    final long mantLo = parseHexField(source, end, 16);
    if (!skipChar(source, end, ' ')) throw invalidNumber(source);
    if (!skipChar(source, end, 'e') && !skipChar(source, end, 'E')) throw invalidNumber(source);
    skipChar(source, end, ' ');
    final long exponent = parseHexField(source, end, 8);
    if (fieldPos != end) throw invalidNumber(source);

    owner.negative = negative;
    owner.exponent = (int)exponent;
    owner.mantHi = mantHi;
    owner.mantLo = mantLo;
    return owner;
  } // private Quadruple parseHexFields(String source, int start, int end, Quadruple owner) {

  /**
   * Parses exactly {@code digits} hexadecimal digits starting from {@link #fieldPos}, ignoring underscores
   * before, between, and after them, and moves {@link #fieldPos} to the next character
   */
  private long parseHexField(String source, int end, int digits) {
    long value = 0;
    for (int i = 0; i < digits; i++) {
      fieldPos = skipUnderscores(source, fieldPos, end);
      final int digit = fieldPos < end ? hexDigit(source.charAt(fieldPos++)) : -1;
      if (digit < 0)
        throw invalidNumber(source);
      value = value << 4 | digit;
    }
    fieldPos = skipUnderscores(source, fieldPos, end);
    return value;
  } // private long parseHexField(String source, int end, int digits) {

  /** If the character at {@link #fieldPos} is {@code c}, moves to the next one and returns {@code true} */
  private boolean skipChar(String source, int end, char c) {
    if (fieldPos >= end || source.charAt(fieldPos) != c)
      return false;
    fieldPos++;
    return true;
  } // private boolean skipChar(String source, int end, char c) {

  /** Returns the value of the hexadecimal digit, or -1 if the character is not a hexadecimal digit (ASCII only) */
  private static int hexDigit(char c) {
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    return -1;
  } // private static int hexDigit(char c) {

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

  /** Checks whether the character is a suffix of a floating-point literal, {@code d, D, f, F} */
  private static boolean isTypeSuffix(char c) {
    return c == 'd' || c == 'D' || c == 'f' || c == 'F';
  } // private static boolean isTypeSuffix(char c) {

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
   * Puts the value into the owner's fields.<br>
   * The value is {@code N * 10^k}, where {@code N} is the integer made of the significant digits (at most
   * {@code MAX_MANTISSA_LENGTH}, the rest are rounded off), and {@code k = exp10 - (number of digits - 1)}.
   * {@code N}, normalized to 192 bits, gets multiplied by {@code 10^k} taken from {@link PowersOfTen},
   * the higher 192 bits of the product are rounded to 128 bits of the mantissa
   * (or less, for subnormal values).
   */
  private void buildQuadruple() {
    owner.negative = negative;
    if (digitCount == 0) {                            // Mantissa == 0?
      owner.assignZero(false);                        // value = 0
      return;
    }

    int count = digitCount;
    long exp10 = this.exp10;
    if (count > MAX_MANTISSA_LENGTH) {                // Strip extra digits that can't affect the result
      count = MAX_MANTISSA_LENGTH;
      if (digits[count] >= 5)                         // The highest digit to be truncated
        exp10 += addCarry(count);                     // Round-up, may require exponent correction (99.9 -> 100)
    }

    if (exceedsAcceptableExponentRange(exp10)) return;  // exp10 < MIN_EXP10 or exp10 > MAX_EXP10. Assigns corresponding value to the owner in this case.

    long exp2 = findNormalizedMantissa(count);        // N ~= mant * 2^(exp2 - 191)
    exp2 += multiplyByPowerOfTen(exp10 - (count - 1)); // N * 10^k ~= mant * 2^(exp2 - 191)
    assignRounded(exp2 + EXPONENT_BIAS, ROUNDING_THRESHOLD);
  } // private void buildQuadruple() {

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
   * If {@code exp10 < MIN_EXP10}, assigns 0 to the owner and returns {@code true}.
   * If {@code exp10 > MAX_EXP10}, assigns Infinity to the owner and returns {@code true}.
   * Otherwise returns {@code false}.
   */
  private boolean exceedsAcceptableExponentRange(long exp10) {
    if (exp10 < MIN_EXP10) {              // exp < MIN_EXP10. Can be nothing but 0
      owner.assignZero(false);            // return 0.0 preserving sign
      return true;
    } else if (exp10 > MAX_EXP10) {        // exp > MAX_EXP10. Can be nothing but Infinity
      owner.assignInfinity(false);        // return Infinity preserving sign
      return true;
    }
    return false;
  }

  /** Powers of ten that fit in a long, 10^0 .. 10^18 */
  private static final long[] LONG_POWERS_OF_10 = {
    1L, 10L, 100L, 1_000L, 10_000L, 100_000L, 1_000_000L, 10_000_000L, 100_000_000L, 1_000_000_000L,
    10_000_000_000L, 100_000_000_000L, 1_000_000_000_000L, 10_000_000_000_000L, 100_000_000_000_000L,
    1_000_000_000_000_000L, 10_000_000_000_000_000L, 100_000_000_000_000_000L, 1_000_000_000_000_000_000L,
  };

  /** The number of decimal digits that are converted to a long at once */
  private static final int DIGITS_PER_CHUNK = 18;

  /**
   * The 192-bit mantissa being built, most significant word first; normalized (the highest bit is set).
   * Holds {@code N}, then the product {@code N * 10^k}
   */
  private final long[] mant = new long[3];
  /** A buffer for the product of powers of ten */
  private final long[] power = new long[3];

  /**
   * Converts the first {@code count} significant digits to an integer {@code N} (up to 196 bits)
   * and puts its higher 192 bits, normalized, into {@link #mant} (the lower bits are truncated).
   * @param count the number of digits to use, at most {@code MAX_MANTISSA_LENGTH}
   * @return the binary exponent of N, {@code floor(log2(N))}, so that {@code N ~= mant * 2^(exp - 191)}
   */
  private long findNormalizedMantissa(int count) {
    long n3 = 0, n2 = 0, n1 = 0, n0 = 0;  // N, 256 bits; n0 is the least significant word
    for (int i = 0; i < count; ) {
      final int end = Math.min(i + DIGITS_PER_CHUNK, count);
      long chunk = 0;
      for (int j = i; j < end; j++)
        chunk = chunk * 10 + digits[j];
      final long factor = LONG_POWERS_OF_10[end - i];

      long lo, hi, sum;                     // N = N * factor + chunk
      lo = n0 * factor; hi = UnsignedOps.unsignedMultiplyHigh(n0, factor);
      sum = lo + chunk; hi += UnsignedOps.carry(lo, chunk, sum);
      n0 = sum; long carry = hi;
      lo = n1 * factor; hi = UnsignedOps.unsignedMultiplyHigh(n1, factor);
      sum = lo + carry; hi += UnsignedOps.carry(lo, carry, sum);
      n1 = sum; carry = hi;
      lo = n2 * factor; hi = UnsignedOps.unsignedMultiplyHigh(n2, factor);
      sum = lo + carry; hi += UnsignedOps.carry(lo, carry, sum);
      n2 = sum; carry = hi;
      n3 = n3 * factor + carry;             // Can't overflow, N < 10^59 < 2^196
      i = end;
    }

    int shift = 0;                          // Normalize: shift left so that the highest bit gets set
    while (n3 == 0) {                       // N != 0, since its first digit is not 0
      n3 = n2; n2 = n1; n1 = n0; n0 = 0;
      shift += 64;
    }
    final int lz = Long.numberOfLeadingZeros(n3);
    if (lz != 0) {
      n3 = n3 << lz | n2 >>> (64 - lz);
      n2 = n2 << lz | n1 >>> (64 - lz);
      n1 = n1 << lz | n0 >>> (64 - lz);
    }
    mant[0] = n3; mant[1] = n2; mant[2] = n1;
    return 255 - (shift + lz);
  } // private long findNormalizedMantissa(int count) {

  /**
   * Multiplies the mantissa in {@link #mant} by {@code 10^k}, taken from {@link PowersOfTen}
   * as a product of at most 4 entries, for {@code |k| = a * 2^24 + b * 2^16 + c * 2^8 + d}.
   * The product, normalized, replaces the mantissa.
   * @param k the power of ten, {@code |k| < 39 * 2^24}
   * @return the increment of the binary exponent: if {@code mant * 2^-191 = x} before the call,
   * then after it {@code mant * 2^-191 * 2^result ~= x * 10^k}
   */
  private long multiplyByPowerOfTen(long k) {
    final long[] table = k >= 0 ? PowersOfTen.POS_POWERS_OF_10 : PowersOfTen.NEG_POWERS_OF_10;
    final long absK = Math.abs(k);

    long[] factor = null;                     // The power of ten: factor[factorIdx..+2] * 2^(exp - 191)
    int factorIdx = 0;
    long exp = 0;
    for (int level = 0; level < 4; level++) {
      final int i = (int)(absK >>> (8 * level)) & 0xFF;
      if (i == 0) continue;                   // 10^0, nothing to multiply by
      final int idx = (256 * level + i) * PowersOfTen.ENTRY_SIZE;  // The entry: exponent, mantissa (only the higher 3 words are used)
      if (factor == null) {                   // The first non-trivial entry
        factor = table;
        factorIdx = idx + 1;
        exp = table[idx];
      } else {
        exp += table[idx] + UnsignedOps.multiply192(factor, factorIdx, table, idx + 1, power);
        factor = power;
        factorIdx = 0;
      }
    }

    if (factor == null)                       // k == 0
      return 0;
    return exp + UnsignedOps.multiply192(mant, 0, factor, factorIdx, mant);
  } // private long multiplyByPowerOfTen(long k) {

  /*
   * Rounding. The error of the computed product comes from the truncation of N, of the table entries
   * (256-bit, rounded to the nearest, used truncated to 192 bits) and of the products (all downwards),
   * and from rounding the decimal digits to MAX_MANTISSA_LENGTH (either way, negligible); it's less than
   * 10 units of the least significant bit of the 192-bit product, i.e. less than 10 * 2^-63 = ~1.1e-18 ulp of the result.
   * The value gets rounded up if the discarded part is greater than or equal to (1/2 - DELTA) ulp,
   * where DELTA = 2^-58 ulp (~3.5e-18 ulp), so that exact halves are always rounded up,
   * while the values that are below halves by more than 1e-17 ulp (as the documentation of the assign(String) states)
   * are always rounded down (the values below halves by less than DELTA, ~3.5e-18 ulp, may get rounded up).
   * The rounding decision uses the higher ROUNDING_BITS bits of the discarded part:
   * the condition above is equivalent to (these bits) >= 2^57 - 1
   */
  private static final int ROUNDING_BITS = 58;
  private static final long ROUNDING_THRESHOLD = (1L << ROUNDING_BITS - 1) - 1;

  /** The threshold for exact values of {@link #mant} (hexadecimal literals): exactly 1/2 ulp */
  private static final long EXACT_HALF = 1L << ROUNDING_BITS - 1;

  /**
   * Assigns the value {@code mant * 2^(exp2 - EXPONENT_BIAS - 191)} to the owner, rounding it to a normal
   * or subnormal value, depending on the exponent
   * @param exp2 the biased binary exponent
   * @param threshold the minimum value of the higher {@link #ROUNDING_BITS} discarded bits that is rounded up
   */
  private void assignRounded(long exp2, long threshold) {
    if (exp2 > 0)
      assignNormal(exp2, threshold);
    else
      assignSubnormal(exp2, threshold);
  } // private void assignRounded(long exp2, long threshold) {

  /**
   * Assigns the value {@code mant * 2^(exp2 - EXPONENT_BIAS - 191)} to the owner, rounding the mantissa to 128 bits
   * (plus the implicit unity)
   * @param exp2 the biased binary exponent, positive
   * @param threshold see {@link #assignRounded}
   */
  private void assignNormal(long exp2, long threshold) {
    final long s2 = mant[0], s1 = mant[1], s0 = mant[2];
    long mantHi = s2 << 1 | s1 >>> 63;          // The highest bit of s2 is the implicit unity
    long mantLo = s1 << 1 | s0 >>> 63;
    final long roundingBits = (s0 & ~HIGH_BIT) >>> (63 - ROUNDING_BITS);  // 63 discarded bits
    if (roundingBits >= threshold && ++mantLo == 0 && ++mantHi == 0)
      exp2++;                                   // 1.11..11 got rounded up to 10.00..00

    if (exp2 > EXPONENT_OF_MAX_VALUE) {         // Infinity
      owner.assignInfinity(false);
      return;
    }
    owner.exponent = (int)exp2;
    owner.mantHi = mantHi;
    owner.mantLo = mantLo;
  } // private void assignNormal(long exp2, long threshold) {

  /**
   * Assigns the subnormal value {@code mant * 2^(exp2 - EXPONENT_BIAS - 191)} to the owner,
   * shifting the mantissa to the right as needed for a subnormal value and rounding it.
   * The result may be 0 or {@code MIN_NORMAL}, depending on the rounding.
   * @param exp2 the biased binary exponent, not positive
   * @param threshold see {@link #assignRounded}
   */
  private void assignSubnormal(long exp2, long threshold) {
    // A subnormal value is mantissa * 2^(1 - EXPONENT_BIAS - 128), so the mantissa is mant >> (64 - exp2)
    final long shift = 64 - exp2;
    if (shift >= 192 + ROUNDING_BITS) {         // Far below MIN_VALUE / 2
      owner.assignZero(false);
      return;
    }
    final int sh = (int)shift;
    long mantLo = bitsOfMant(sh);
    long mantHi = bitsOfMant(sh + 64);
    int exponent = 0;
    final long roundingBits = bitsOfMant(sh - ROUNDING_BITS) & ((1L << ROUNDING_BITS) - 1);
    if (roundingBits >= threshold && ++mantLo == 0 && ++mantHi == 0)
      exponent = 1;                             // Rounded up to MIN_NORMAL

    owner.exponent = exponent;
    owner.mantHi = mantHi;
    owner.mantLo = mantLo;
  } // private void assignSubnormal(long exp2, long threshold) {

  /**
   * Returns 64 bits of {@link #mant} (as a 192-bit number, padded with zeros above), starting from the given bit
   * @param lowBit the number of the lowest bit to return, {@code >= 0}
   */
  private long bitsOfMant(int lowBit) {
    final int wordIdx = lowBit >>> 6, shift = lowBit & 63;
    final long lower = wordOfMant(wordIdx);
    return shift == 0 ? lower : lower >>> shift | wordOfMant(wordIdx + 1) << (64 - shift);
  } // private long bitsOfMant(int lowBit) {

  /** Returns the given word of {@link #mant}, counting from the least significant (0), or 0 beyond the mantissa */
  private long wordOfMant(int wordIdx) {
    return wordIdx < 3 ? mant[2 - wordIdx] : 0;
  } // private long wordOfMant(int wordIdx) {

} // final class StringParser
