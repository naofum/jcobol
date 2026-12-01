/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.github.naofum.jcobol.runtime;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;

import static org.assertj.core.api.Assertions.assertThat;

class CobolEditedTest {

    @Test
    void formatsSimpleIntegerPatterns() {
        Picture picture = Picture.parse("Z(9)9");

        assertThat(CobolEdited.format(
                new BigDecimal("0"), picture, RoundingMode.DOWN))
                .isEqualTo("         0");
        assertThat(CobolEdited.format(
                new BigDecimal("42"), picture, RoundingMode.DOWN))
                .isEqualTo("        42");
        assertThat(CobolEdited.format(
                new BigDecimal("123456789"), picture, RoundingMode.DOWN))
                .isEqualTo(" 123456789");
        assertThat(CobolEdited.format(
                new BigDecimal("-42"), picture, RoundingMode.DOWN))
                .isEqualTo("        42");
    }

    @Test
    void formatsCheckProtectionAndComma() {
        Picture check = Picture.parse("**9");
        assertThat(CobolEdited.format(
                new BigDecimal("0"), check, RoundingMode.DOWN))
                .isEqualTo("**0");
        assertThat(CobolEdited.format(
                new BigDecimal("5"), check, RoundingMode.DOWN))
                .isEqualTo("**5");

        Picture comma = Picture.parse("ZZ,ZZ9");
        assertThat(CobolEdited.format(
                new BigDecimal("12345"), comma, RoundingMode.DOWN))
                .isEqualTo("12,345");
        assertThat(CobolEdited.format(
                new BigDecimal("123"), comma, RoundingMode.DOWN))
                .isEqualTo("   123");
    }

    @Test
    void fastPathIsLimitedToSimpleIntegerPictures() {
        assertThat(CobolEdited.supportsLongFast(Picture.parse("Z(9)9")))
                .isTrue();
        assertThat(CobolEdited.supportsLongFast(Picture.parse("ZZ,ZZ9")))
                .isTrue();
        assertThat(CobolEdited.supportsLongFast(Picture.parse("$9(5).99")))
                .isFalse();
        assertThat(CobolEdited.supportsLongFast(Picture.parse("+9(5)")))
                .isFalse();
        assertThat(CobolEdited.supportsLongFast(Picture.parse("9(5)-")))
                .isFalse();
    }
}
