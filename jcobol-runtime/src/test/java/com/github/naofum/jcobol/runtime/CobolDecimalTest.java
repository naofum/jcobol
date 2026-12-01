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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CobolDecimalTest {

    @Test
    void computesIntegerPowers() {
        assertThat(CobolDecimal.pow(BigDecimal.valueOf(2), BigDecimal.valueOf(10)))
                .isEqualByComparingTo("1024");
        assertThat(CobolDecimal.pow(BigDecimal.valueOf(2), BigDecimal.valueOf(0)))
                .isEqualByComparingTo("1");
    }

    @Test
    void computesNegativePowers() {
        assertThat(CobolDecimal.pow(BigDecimal.valueOf(2), BigDecimal.valueOf(-2)))
                .isEqualByComparingTo("0.25");
    }

    @Test
    void rejectsFractionalExponents() {
        assertThatThrownBy(() -> CobolDecimal.pow(
                BigDecimal.valueOf(2), new BigDecimal("1.5")))
                .isInstanceOf(ArithmeticException.class);
    }
}
