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
 * The higher 64 bits of products of 64-bit values, for Java 17 to 20: emulated with {@link Math#multiplyHigh(long, long)}.
 * <p>
 * The JAR of Quadruple is a multi-release one: for Java 21 and later, it contains another version of this class
 * (in {@code src/main/java21}), which uses {@code Math.unsignedMultiplyHigh(long, long)} (Java 18+),
 * an intrinsic of the JIT compiler, a single instruction on x86-64 and AArch64.
 * The other classes call these methods only, so that only this class differs between the versions.
 */
final class MultiplyHigh {

  private MultiplyHigh() {}

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of two unsigned 64-bit values
   * (the same as {@code Math.unsignedMultiplyHigh()} of Java 18+)
   */
  static long unsignedMultiplyHigh(long x, long y) {
    return Math.multiplyHigh(x, y) + ((x >> 63) & y) + ((y >> 63) & x);
  } // static long unsignedMultiplyHigh(long x, long y) {

  /**
   * Returns the higher 64 bits of the unsigned 128-bit product of a non-negative value and an unsigned 64-bit value
   * (a cheaper form of {@link #unsignedMultiplyHigh(long, long)} for {@code a < 2^63})
   */
  static long multiplyHighByNonNegative(long a, long x) {
    return Math.multiplyHigh(a, x) + (x >> 63 & a);
  } // static long multiplyHighByNonNegative(long a, long x) {

} // final class MultiplyHigh
