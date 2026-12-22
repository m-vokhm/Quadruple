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

package com.mvohm.quadruple;

/**
 * The higher 64 bits of products of 64-bit values, for Java 21 and later: {@link Math#unsignedMultiplyHigh(long, long)},
 * an intrinsic of the JIT compiler.
 * <p>
 * This is the version of the class for {@code META-INF/versions/21} of the multi-release JAR;
 * the version for Java 17 is in {@code src/main/java}. Both must have the same methods with the same results.
 */
final class MultiplyHigh {

  private MultiplyHigh() {}

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of two unsigned 64-bit values
   * (the same as the emulation in the version for Java 17)
   */
  static long unsignedMultiplyHigh(long x, long y) {
    return Math.unsignedMultiplyHigh(x, y);
  } // static long unsignedMultiplyHigh(long x, long y) {

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of a non-negative value and an unsigned 64-bit value
   * (in the version for Java 17, a cheaper form of {@link #unsignedMultiplyHigh(long, long)} for {@code a < 2^63})
   */
  static long multiplyHighByNonNegative(long a, long x) {
    return Math.unsignedMultiplyHigh(a, x);
  } // static long multiplyHighByNonNegative(long a, long x) {

} // final class MultiplyHigh
