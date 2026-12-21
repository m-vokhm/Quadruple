package com.mvohm.quadruple.testutil;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

import com.mvohm.quadruple.QuadMath;
import com.mvohm.quadruple.Quadruple;

/**
 * Reference values of transcendental functions of Quadruple arguments, computed with {@code BigDecimal}
 * with 200 decimal digits and returned as {@code ExactValue}s with 600-bit mantissas
 * (their relative error, ~1e-190, is negligible for the tests; they are marked as exact).
 * <p>
 * {@code exp(x)}: {@code x = k ln(2) + r}, {@code |r| <= ln(2)/2}; {@code exp(r) = exp(r / 2^20)^(2^20)},
 * the former by its series, the latter by 20 squarings. Arguments less than {@code 2^-200} by magnitude
 * are handled by the series {@code 1 + x + x^2/2}, which is exact enough for them
 * ({@code x^2/2} is omitted below {@code 2^-380}).
 * <p>
 * {@code log(x)}: {@code x = 2^e * m}, {@code 0.75 <= m < 1.5}, {@code ln(m) = 2 atanh((m - 1) / (m + 1))};
 * the series keeps the relative precision for {@code m} close to 1. {@code log1p(x)} is {@code log(1 + x)}, {@code 1 + x}
 * being exact; for tiny {@code x}, it's {@code x - x^2/2}, for huge ones, {@code log(x)}.
 */
public final class ReferenceFunctions {

  private ReferenceFunctions() {}

  private static final MathContext MC = new MathContext(200);
  private static final int BITS = 600;
  private static final int HALVINGS = 20;
  /** Arguments with smaller binary exponents are handled by short series */
  private static final long TINY_EXPONENT = -200;
  /** For arguments with smaller binary exponents, {@code x^2/2} is negligible ({@code < 2^-250} ulp) */
  private static final long NEGLIGIBLE_SQUARE_EXPONENT = -380;
  /** For {@code k} greater than this, {@code expm1(x)} is taken equal to {@code exp(x)}: the difference is negligible */
  private static final long EXPM1_MAX_K = 300;
  private static final BigDecimal LN2 = ln2();
  private static final ExactValue ONE = ExactValue.of(1), HALF = ExactValue.of(false, BigInteger.ONE, -1);

  /** @return {@code exp(x)} for a finite {@code x} */
  public static ExactValue exp(Quadruple x) {
    if (x.isZero()) return ONE;
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < NEGLIGIBLE_SQUARE_EXPONENT)
      return ONE.add(ex);
    if (ex.binaryExponent() < TINY_EXPONENT)
      return ONE.add(ex.add(ex.multiply(ex).multiply(HALF)));
    final Reduced r = reduce(ex.toBigDecimal());
    return toExact(expOfReduced(r.r)).multiply(ExactValue.of(false, BigInteger.ONE, r.k));
  }

  /** @return {@code exp(x) - 1} for a finite {@code x} */
  public static ExactValue expm1(Quadruple x) {
    if (x.isZero()) return ExactValue.of(x);
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < NEGLIGIBLE_SQUARE_EXPONENT)
      return ex;
    if (ex.binaryExponent() < TINY_EXPONENT)
      return ex.add(ex.multiply(ex).multiply(HALF));
    final Reduced r = reduce(ex.toBigDecimal());
    final BigDecimal e = expOfReduced(r.r);
    if (r.k == 0)
      return toExact(e.subtract(BigDecimal.ONE, MC));
    final ExactValue result = toExact(e).multiply(ExactValue.of(false, BigInteger.ONE, r.k));
    return r.k > EXPM1_MAX_K ? result : result.subtract(ONE);
  }

  /** @return the natural logarithm of a finite positive {@code x} */
  public static ExactValue log(Quadruple x) {
    return toExact(ln(ExactValue.of(x)));
  }

  /** @return the binary logarithm of a finite positive {@code x} */
  public static ExactValue log2(Quadruple x) {
    return toExact(ln(ExactValue.of(x)).divide(LN2, MC));
  }

  /** @return the decimal logarithm of a finite positive {@code x} */
  public static ExactValue log10(Quadruple x) {
    return toExact(ln(ExactValue.of(x)).divide(LN10, MC));
  }

  /** @return {@code log(1 + x)} for a finite {@code x > -1} */
  public static ExactValue log1p(Quadruple x) {
    if (x.isZero()) return ExactValue.of(x);
    final ExactValue ex = ExactValue.of(x);
    final long exponent = ex.binaryExponent();
    if (exponent < NEGLIGIBLE_SQUARE_EXPONENT)
      return ex;
    if (exponent < TINY_EXPONENT)
      return ex.subtract(ex.multiply(ex).multiply(HALF));
    if (exponent > LOG1P_NEGLIGIBLE_ONE_EXPONENT)         // 1/x is negligible
      return toExact(ln(ex));
    return toExact(ln(ONE.add(ex)));
  }

  /**
   * @return {@code x^y} for finite non-zero {@code x} and {@code y}, {@code x > 0} or an integer {@code y},
   * {@code |y ln|x|| < 2.2e9}; exact if {@link #powExactly(Quadruple, Quadruple)} gives it
   */
  public static ExactValue pow(Quadruple x, Quadruple y) {
    final ExactValue exact = powExactly(x, y);
    if (exact != null) return exact;
    final boolean negative = x.isNegative() && isOddInteger(y);
    final BigDecimal lnX = ln(ExactValue.of(abs(x)));
    final ExactValue ey = ExactValue.of(y);
    final ExactValue result;
    if (ey.binaryExponent() < -400)                           // |z| < 2^-368, exp(z) = 1 + z
      result = ONE.add(toExact(lnX).multiply(ey));
    else if (ey.binaryExponent() > 400)
      throw new IllegalArgumentException("pow(" + x + ", " + y + ") is too large");
    else {
      final BigDecimal z = lnX.multiply(ey.toBigDecimal(), MC);
      if (z.abs().compareTo(new BigDecimal("1e-60")) < 0)     // exp(z) = 1 + z, z^2/2 < 2^-270 ulp
        result = ONE.add(toExact(z));
      else {
        final Reduced r = reduce(z);
        result = toExact(expOfReduced(r.r)).multiply(ExactValue.of(false, BigInteger.ONE, r.k));
      }
    }
    return negative ? result.negate() : result;
  }

  /**
   * @return {@code x^y}, computed exactly, for an integer {@code y}, if {@code |x|} is a power of two,
   * or if {@code y > 0} and the result has no more than ~3000 bits; otherwise null
   */
  public static ExactValue powExactly(Quadruple x, Quadruple y) {
    final BigInteger n = integerValue(y);
    if (n == null) return null;
    final boolean negative = x.isNegative() && n.testBit(0);
    final BigInteger m = significand(x);
    final int zeros = m.getLowestSetBit();
    final BigInteger odd = m.shiftRight(zeros);
    final long e = ExactValue.of(abs(x)).binaryExponent() - (m.bitLength() - 1) + zeros;    // |x| = odd * 2^e
    ExactValue result;
    if (odd.equals(BigInteger.ONE)) {
      if (e == 0)
        result = ONE;
      else if (n.bitLength() > 40)
        return null;
      else
        result = ExactValue.of(false, BigInteger.ONE, n.longValueExact() * e);
    } else {
      if (n.signum() < 0 || n.bitLength() > 12 || n.intValue() * (long)odd.bitLength() > 3000) return null;
      result = ExactValue.of(false, odd.pow(n.intValue()), n.intValue() * e);
    }
    return negative ? result.negate() : result;
  }

  /**
   * @return the value of a finite non-zero integer {@code y}, or null if it's not an integer;
   * values greater than {@code 2^328} are replaced with even numbers greater than {@code 2^328}
   */
  private static BigInteger integerValue(Quadruple y) {
    final BigInteger m = significand(y);
    final long lsbExponent = ExactValue.of(y).binaryExponent() - (m.bitLength() - 1);
    final BigInteger n;
    if (lsbExponent >= 0)
      n = m.shiftLeft((int)Math.min(lsbExponent, 200));
    else if (m.getLowestSetBit() >= -lsbExponent)
      n = m.shiftRight((int)-lsbExponent);
    else
      return null;
    return y.isNegative() ? n.negate() : n;
  }

  private static boolean isOddInteger(Quadruple y) {
    final BigInteger n = integerValue(y);
    return n != null && n.testBit(0);
  }

  /** @return the significand of a finite non-zero {@code x} as an integer (129 bits for normal values) */
  private static BigInteger significand(Quadruple x) {
    final BigInteger m = new BigInteger(Long.toUnsignedString(x.mantHi())).shiftLeft(64)
                         .or(new BigInteger(Long.toUnsignedString(x.mantLo())));
    return x.exponent() == 0 ? m : m.setBit(128);
  }

  private static Quadruple abs(Quadruple x) {
    return x.isNegative() ? new Quadruple(x).negate() : x;
  }

  /** For greater exponents, {@code log1p(x)} is taken equal to {@code log(x)}: the difference, {@code ~1/x}, is negligible */
  private static final long LOG1P_NEGLIGIBLE_ONE_EXPONENT = 400;
  private static final BigDecimal LN10 = LN2.multiply(BigDecimal.valueOf(3)).add(lnOfReduced(new BigDecimal("1.25")), MC);

  /** @return {@code ln(v)} for an exact positive {@code v}: {@code e ln(2) + ln(m)}, {@code 0.75 <= m < 1.5} */
  private static BigDecimal ln(ExactValue v) {
    long e = v.binaryExponent();
    BigDecimal m = v.multiply(ExactValue.of(false, BigInteger.ONE, -e)).toBigDecimal();   // [1, 2), exact
    if (m.compareTo(new BigDecimal("1.5")) >= 0) {
      m = m.divide(BigDecimal.valueOf(2));
      e++;
    }
    return LN2.multiply(BigDecimal.valueOf(e), MC).add(lnOfReduced(m), MC);
  }

  /** @return {@code ln(m) = 2 atanh((m - 1) / (m + 1))} for {@code 0.75 <= m < 1.5}, with the relative precision of MC */
  private static BigDecimal lnOfReduced(BigDecimal m) {
    final BigDecimal u = m.subtract(BigDecimal.ONE).divide(m.add(BigDecimal.ONE), MC), u2 = u.multiply(u, MC);
    if (u.signum() == 0) return BigDecimal.ZERO;
    final BigDecimal limit = u.abs().multiply(new BigDecimal("1e-210"));
    BigDecimal sum = BigDecimal.ZERO, power = u;
    for (int i = 0; power.abs().compareTo(limit) > 0; i++) {
      sum = sum.add(power.divide(BigDecimal.valueOf(2 * i + 1), MC), MC);
      power = power.multiply(u2, MC);
    }
    return sum.multiply(BigDecimal.valueOf(2), MC);
  }

  /** The precision for the trigonometric argument reduction: 600 digits, ~1990 bits, enough for {@code |x| < 2^1024} */
  private static final MathContext TRIG_MC = new MathContext(600);
  private static final BigDecimal PI = piGaussLegendre();

  /**
   * The reduced argument of the trigonometric functions: {@code x = k pi/2 + r}, {@code |r| <= pi/4}
   * @param quadrant {@code k} modulo 4
   * @param r {@code r} with the relative precision of about 200 decimal digits (more than 400 for small |x|)
   */
  public record ReducedArgument(int quadrant, BigDecimal r) {}

  /** @return {@code k} modulo 4 and {@code r}, {@code x = k pi/2 + r}, for a finite {@code |x| < 2^1024} */
  public static ReducedArgument reduceModHalfPi(Quadruple x) {
    final BigDecimal bx = exactBigDecimal(x);
    final BigDecimal halfPi = PI.divide(BigDecimal.valueOf(2), TRIG_MC);
    final BigInteger k = bx.divide(halfPi, TRIG_MC).setScale(0, RoundingMode.HALF_EVEN).toBigIntegerExact();
    final BigDecimal r = bx.subtract(halfPi.multiply(new BigDecimal(k), TRIG_MC), TRIG_MC);
    return new ReducedArgument(k.mod(BigInteger.valueOf(4)).intValue(), r);
  }

  /** For {@code |x|} below {@code 2^TINY_TRIG_EXPONENT}, the trigonometric functions are computed by two terms of their series */
  private static final long TINY_TRIG_EXPONENT = -200;
  private static final MathContext SERIES_MC = new MathContext(260);

  /** @return {@code {sin(x), cos(x), tan(x)}} for a finite non-zero {@code |x| < 2^1024} */
  public static ExactValue[] sinCosTan(Quadruple x) {
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < TINY_TRIG_EXPONENT) {          // sin x = x - x^3/6..., cos x = 1 - x^2/2..., tan x = x + x^3/3...:
      final ExactValue d = ex.multiply(ExactValue.of(false, BigInteger.ONE, -800));   // only the side matters, the terms
      return new ExactValue[] {ex.subtract(d), ONE.subtract(d.isNegative() ? d.negate() : d), ex.add(d)};       // are below 2^-270 ulp
    }
    final ReducedArgument reduced = reduceModHalfPi(x);
    final BigDecimal r = reduced.r();
    BigDecimal sin = BigDecimal.ZERO, cos = BigDecimal.ZERO, term = BigDecimal.ONE;
    final BigDecimal limit = new BigDecimal("1e-280");
    for (int n = 0; n < 4 || term.abs().compareTo(limit) > 0; n++) {   // |r| <= pi/4
      final BigDecimal signed = (n & 2) == 0 ? term : term.negate();
      if ((n & 1) == 0) cos = cos.add(signed, SERIES_MC);
      else              sin = sin.add(signed, SERIES_MC);
      term = term.multiply(r, SERIES_MC).divide(BigDecimal.valueOf(n + 1), SERIES_MC);
    }
    final int q = reduced.quadrant();
    final BigDecimal sinX = q == 0 ? sin : q == 1 ? cos : q == 2 ? sin.negate() : cos.negate();
    final BigDecimal cosX = q == 0 ? cos : q == 1 ? sin.negate() : q == 2 ? cos.negate() : sin;
    return new ExactValue[] {toExact(sinX), toExact(cosX), toExact(sinX.divide(cosX, SERIES_MC))};
  }

  /** @return the exact value of a finite {@code x} with a moderate exponent */
  private static final BigDecimal HALF_PI = PI.divide(BigDecimal.valueOf(2), TRIG_MC);
  /** Added to or subtracted from a result to show only on which side of it the exact value is */
  private static final BigDecimal NUDGE = new BigDecimal("1e-300");
  /** For ratios (or arguments) below {@code 2^-TINY_RATIO}, atan and asin are close enough to their argument */
  private static final long TINY_RATIO = 300;

  /** @return {@code pi} with 600 digits */
  public static BigDecimal pi() {
    return PI;
  }

  /** @return {@code atan(x)} for a finite non-zero {@code x} */
  public static ExactValue atan(Quadruple x) {
    return atan2(x, new Quadruple(1));
  }

  /** @return {@code asin(x)} for a non-zero {@code |x| < 1} */
  public static ExactValue asin(Quadruple x) {
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < -TINY_RATIO)                    // x + x^3/6: only the side matters
      return ex.add(ex.multiply(ExactValue.of(false, BigInteger.ONE, -800)));
    return toExact(asinBig(exactBigDecimal(x)));
  }

  /** @return {@code acos(x)} for a non-zero {@code |x| < 1} */
  public static ExactValue acos(Quadruple x) {
    if (ExactValue.of(x).binaryExponent() < -TINY_RATIO)       // pi/2 - x
      return toExact(x.isNegative() ? HALF_PI.add(NUDGE) : HALF_PI.subtract(NUDGE));
    return toExact(HALF_PI.subtract(asinBig(exactBigDecimal(x)), TRIG_MC));
  }

  /** @return {@code atan2(y, x)} for finite non-zero {@code y} and {@code x} */
  public static ExactValue atan2(Quadruple y, Quadruple x) {
    final ExactValue ey = ExactValue.of(y), ex = ExactValue.of(x);
    final long e = ey.binaryExponent() - ex.binaryExponent();
    final BigDecimal pi = y.isNegative() ? PI.negate() : PI, halfPi = y.isNegative() ? HALF_PI.negate() : HALF_PI;
    final BigDecimal nudge = y.isNegative() == x.isNegative() ? NUDGE.negate() : NUDGE;    // -y/x
    if (e < -TINY_RATIO) {                                     // atan(y/x) = y/x - (y/x)^3/3, or pi - |y/x| with the sign of y
      if (x.isNegative())
        return toExact(y.isNegative() ? PI.negate().add(NUDGE) : PI.subtract(NUDGE));
      final ExactValue q = ey.divide(ex);                      // Inexact values are not near a midpoint, only the side matters
      return q.isExact() ? q.subtract(q.multiply(ExactValue.of(false, BigInteger.ONE, -800))) : q;
    }
    if (e > TINY_RATIO)                                        // ±pi/2 - x/y
      return toExact(halfPi.add(nudge));
    final long shift = -ex.binaryExponent();                   // Up to 2^31 + 126 for subnormal x: scaled in two steps
    final BigDecimal ratio = exactBigDecimal(scaled(y, shift)).divide(exactBigDecimal(scaled(x, shift)), TRIG_MC);
    final BigDecimal angle = atanBig(ratio);
    return toExact(x.isNegative() ? angle.add(pi, TRIG_MC) : angle);
  }

  private static Quadruple scaled(Quadruple q, long shift) {
    return QuadMath.scalb(QuadMath.scalb(q, (int)(shift / 2)), (int)(shift - shift / 2));
  }

  /** @return {@code asin(x)} for {@code |x| < 1}, as {@code atan(x / sqrt(1 - x^2))}; {@code 1 - x^2} is exact */
  private static BigDecimal asinBig(BigDecimal x) {
    return atanBig(x.divide(BigDecimal.ONE.subtract(x.multiply(x)).sqrt(TRIG_MC), TRIG_MC));
  }

  /** @return {@code atan(v)}: Taylor's series after halving the argument 4 times, {@code atan v = 2 atan(v / (1 + sqrt(1 + v^2)))} */
  private static BigDecimal atanBig(BigDecimal v) {
    if (v.abs().compareTo(BigDecimal.ONE) > 0)
      return (v.signum() > 0 ? HALF_PI : HALF_PI.negate()).subtract(atanBig(BigDecimal.ONE.divide(v, TRIG_MC)), TRIG_MC);
    BigDecimal x = v;
    for (int i = 0; i < 4; i++)
      x = x.divide(BigDecimal.ONE.add(BigDecimal.ONE.add(x.multiply(x, SERIES_MC)).sqrt(SERIES_MC)), SERIES_MC);
    final BigDecimal x2 = x.multiply(x, SERIES_MC), limit = x.abs().movePointLeft(270);
    BigDecimal sum = BigDecimal.ZERO, power = x;
    for (int k = 1; power.abs().compareTo(limit) > 0; k += 2) {
      final BigDecimal term = power.divide(BigDecimal.valueOf(k), SERIES_MC);
      sum = (k & 2) == 0 ? sum.add(term, SERIES_MC) : sum.subtract(term, SERIES_MC);
      power = power.multiply(x2, SERIES_MC);
    }
    return sum.multiply(BigDecimal.valueOf(16));
  }

  private static final ExactValue TINY_FACTOR = ExactValue.of(false, BigInteger.ONE, -800);
  /** For greater {@code |x|}, {@code e^-|x|} is negligible in {@code sinh} and {@code cosh} */
  private static final double HYPERBOLIC_LARGE = 200;

  /** @return {@code {sinh(x), cosh(x), tanh(x)}} for a finite non-zero {@code x} */
  public static ExactValue[] sinhCoshTanh(Quadruple x) {
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < -TINY_RATIO) {                  // x + x^3/6, 1 + x^2/2, x - x^3/3
      final ExactValue d = ex.multiply(TINY_FACTOR);
      return new ExactValue[] {ex.add(d), ONE.add(ex.multiply(ex).multiply(HALF)), ex.subtract(d)};
    }
    if (Math.abs(x.doubleValue()) > HYPERBOLIC_LARGE) {      // e^|x| / 2, tanh = ±(1 - 2e^-2|x|)
      final ExactValue half = exp(abs(x)).multiply(HALF);
      final ExactValue tanh = ONE.subtract(ExactValue.of(false, BigInteger.ONE, -500));
      return new ExactValue[] {x.isNegative() ? half.negate() : half, half, x.isNegative() ? tanh.negate() : tanh};
    }
    final BigDecimal e = expBig(exactBigDecimal(x)), inverse = BigDecimal.ONE.divide(e, TRIG_MC);
    final BigDecimal sinh = e.subtract(inverse, TRIG_MC), cosh = e.add(inverse, TRIG_MC);
    return new ExactValue[] {toExact(sinh.divide(BigDecimal.valueOf(2))), toExact(cosh.divide(BigDecimal.valueOf(2))),
                             toExact(sinh.divide(cosh, TRIG_MC))};
  }

  /** @return {@code asinh(x)} for a finite non-zero {@code x} */
  public static ExactValue asinh(Quadruple x) {
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < -TINY_RATIO)                    // x - x^3/6
      return ex.subtract(ex.multiply(TINY_FACTOR));
    final ExactValue result;
    if (ex.binaryExponent() > TINY_RATIO)                     // log(2|x|) + 1/(4x^2)
      result = toExact(ln(abs(ex).multiply(ExactValue.of(2))).add(NUDGE));
    else {
      final BigDecimal y = exactBigDecimal(x).abs();
      result = toExact(ln(toExact(y.add(y.multiply(y).add(BigDecimal.ONE).sqrt(TRIG_MC)))));
    }
    return x.isNegative() ? result.negate() : result;
  }

  /** @return {@code acosh(x)} for a finite {@code x > 1} */
  public static ExactValue acosh(Quadruple x) {
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() > TINY_RATIO)                     // log(2x) - 1/(4x^2)
      return toExact(ln(ex.multiply(ExactValue.of(2))).subtract(NUDGE));
    final BigDecimal y = exactBigDecimal(x);
    return toExact(ln(toExact(y.add(y.multiply(y).subtract(BigDecimal.ONE).sqrt(TRIG_MC)))));
  }

  /** @return {@code atanh(x)} for a non-zero {@code |x| < 1} */
  public static ExactValue atanh(Quadruple x) {
    final ExactValue ex = ExactValue.of(x);
    if (ex.binaryExponent() < -TINY_RATIO)                    // x + x^3/3
      return ex.add(ex.multiply(TINY_FACTOR));
    final BigDecimal y = exactBigDecimal(x);
    final BigDecimal ratio = BigDecimal.ONE.add(y).divide(BigDecimal.ONE.subtract(y), TRIG_MC);
    return toExact(ln(toExact(ratio)).divide(BigDecimal.valueOf(2)));
  }

  private static ExactValue abs(ExactValue v) {
    return v.isNegative() ? v.negate() : v;
  }

  /** @return {@code exp(v)} for {@code |v| <= 200} with 600 digits: Taylor's series of {@code v/2^12}, squared 12 times */
  private static BigDecimal expBig(BigDecimal v) {
    final BigDecimal r = v.divide(BigDecimal.valueOf(4096));
    BigDecimal sum = BigDecimal.ONE, term = BigDecimal.ONE;
    for (int n = 1; term.abs().compareTo(new BigDecimal("1e-640")) > 0; n++) {
      term = term.multiply(r, TRIG_MC).divide(BigDecimal.valueOf(n), TRIG_MC);
      sum = sum.add(term, TRIG_MC);
    }
    for (int i = 0; i < 12; i++)
      sum = sum.multiply(sum, TRIG_MC);
    return sum;
  }

  private static BigDecimal exactBigDecimal(Quadruple x) {
    return ExactValue.of(x).toBigDecimal();
  }

  /** @return {@code pi} by the Gauss-Legendre algorithm, with the precision {@code TRIG_MC} */
  private static BigDecimal piGaussLegendre() {
    final MathContext mc = new MathContext(TRIG_MC.getPrecision() + 20);
    BigDecimal a = BigDecimal.ONE, b = BigDecimal.ONE.divide(BigDecimal.valueOf(2).sqrt(mc), mc);
    BigDecimal t = new BigDecimal("0.25"), p = BigDecimal.ONE;
    for (int i = 0; i < 12; i++) {
      final BigDecimal an = a.add(b).divide(BigDecimal.valueOf(2), mc);
      b = a.multiply(b, mc).sqrt(mc);
      t = t.subtract(p.multiply(a.subtract(an).pow(2), mc), mc);
      a = an;
      p = p.multiply(BigDecimal.valueOf(2));
    }
    return a.add(b).pow(2).divide(t.multiply(BigDecimal.valueOf(4)), TRIG_MC);
  }

  private record Reduced(long k, BigDecimal r) {}

  /** @return {@code k, r}: {@code x = k ln(2) + r}, {@code |r| <= ~ln(2)/2} */
  private static Reduced reduce(BigDecimal x) {
    final long k = x.divide(LN2, MC).setScale(0, RoundingMode.HALF_EVEN).longValueExact();
    return new Reduced(k, x.subtract(LN2.multiply(BigDecimal.valueOf(k), MC), MC));
  }

  /** @return {@code exp(r)} for {@code |r| < 1} */
  private static BigDecimal expOfReduced(BigDecimal r) {
    final BigDecimal small = r.divide(new BigDecimal(BigInteger.ONE.shiftLeft(HALVINGS)), MC);
    BigDecimal sum = BigDecimal.ONE, term = BigDecimal.ONE;
    final BigDecimal limit = new BigDecimal("1e-215");
    for (int n = 1; term.abs().compareTo(limit) > 0; n++) {
      term = term.multiply(small, MC).divide(BigDecimal.valueOf(n), MC);
      sum = sum.add(term, MC);
    }
    for (int i = 0; i < HALVINGS; i++)
      sum = sum.multiply(sum, MC);
    return sum;
  }

  /** @return the value with a mantissa of {@code BITS} bits (rounded) */
  public static ExactValue toExact(BigDecimal v) {
    if (v.signum() == 0) return ExactValue.of(0);
    final boolean negative = v.signum() < 0;
    v = v.abs();
    final long e2 = (long)Math.floor(v.unscaledValue().bitLength() - v.scale() * 3.321928094887362);   // ~ log2(v)
    final long shift = BITS - e2;
    final BigDecimal scaled = shift >= 0 ? v.multiply(new BigDecimal(BigInteger.ONE.shiftLeft((int)shift)))
                                         : v.divide(new BigDecimal(BigInteger.ONE.shiftLeft((int)-shift)), MC);
    return ExactValue.of(negative, scaled.setScale(0, RoundingMode.HALF_EVEN).toBigInteger(), -shift);
  }

  /** ln 2 = 2 atanh(1/3) */
  private static BigDecimal ln2() {
    final MathContext mc = new MathContext(220);
    final BigDecimal third = BigDecimal.ONE.divide(BigDecimal.valueOf(3), mc), ninth = third.multiply(third, mc);
    BigDecimal sum = BigDecimal.ZERO, power = third;
    for (int i = 0; i < 240; i++) {
      sum = sum.add(power.divide(BigDecimal.valueOf(2 * i + 1), mc), mc);
      power = power.multiply(ninth, mc);
    }
    return sum.multiply(BigDecimal.valueOf(2), MC);
  }

}
