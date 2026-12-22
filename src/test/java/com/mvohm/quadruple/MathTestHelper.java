package com.mvohm.quadruple;

import static com.mvohm.quadruple.testutil.QuadAssert.assertSameFields;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigInteger;
import java.util.function.Function;

import com.mvohm.quadruple.testutil.ExactValue;

/** Checks shared by the tests of the functions of {@code QuadMath} */
final class MathTestHelper {

  private MathTestHelper() {}

  /** The allowed distance from a midpoint for almost correctly rounded functions, in ulps, as stated in the javadoc */
  static final double EPSILON = 1e-15;
  /** The binary logarithm of the maximum allowed internal error of almost correctly rounded functions, in ulps */
  static final int MAX_LOG2_ERROR = -50;

  /**
   * Applies both versions of the function, checks that the argument isn't changed and both results are the same
   * @return the result for {@code Quadruple}
   */
  static Quadruple checkBothVersions(Quadruple x, Function<Quadruple, Quadruple> function,
                                     Function<QuadValue, QuadValue> valueFunction, String context) {
    final Quadruple x0 = new Quadruple(x);
    final Quadruple result = function.apply(x);
    assertSameFields(x, x0, context + ": the argument");
    assertSameFields(new Quadruple(valueFunction.apply(new QuadValue(x))), result, context + " for QuadValue");
    return result;
  }

  /**
   * The difference between the value before the rounding and the reference must be less than
   * {@code 2^MAX_LOG2_ERROR} ulp of the rounded result (not checked for infinite and zero results
   * and inexact references)
   */
  static void checkInternalError(WideInt.Wide wide, ExactValue exact, Quadruple rounded, String context) {
    checkInternalError(wide, exact, rounded, MAX_LOG2_ERROR, context);
  }

  /** The same with the given threshold, {@code 2^maxLog2Error} ulp */
  static void checkInternalError(WideInt.Wide wide, ExactValue exact, Quadruple rounded, int maxLog2Error, String context) {
    if (rounded.isInfinite() || rounded.isZero() || !exact.isExact()) return;
    final ExactValue difference = value(wide).subtract(exact);
    if (difference.isZero()) return;
    final long ulpExponent = ExactValue.of(QuadMath.ulp(rounded)).binaryExponent();
    assertThat(difference.binaryExponent() - ulpExponent).as(context + ": log2 of the internal error in ulps")
      .isLessThan(maxLog2Error);
  }

  /** @return the exact value of {@code wide} */
  static ExactValue value(WideInt.Wide wide) {
    BigInteger m = BigInteger.ZERO;
    for (int i = wide.words().length - 1; i >= 0; i--)
      m = m.shiftLeft(64).or(new BigInteger(Long.toUnsignedString(wide.words()[i])));
    return ExactValue.of(wide.negative(), m, wide.lsbExponent());
  }

}
