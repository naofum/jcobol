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
package io.github.naofum.jcobol.runtime;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Temporary decimal helper for the PoC.
 *
 * <p>The production runtime will use a fixed-point type with COBOL truncation and SIZE ERROR
 * semantics. For now all arithmetic goes through {@link BigDecimal} with explicit truncation.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolDecimal {

    private CobolDecimal() {
    }

    public static BigDecimal truncate(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.DOWN);
    }

    public static BigDecimal of(long value) {
        return BigDecimal.valueOf(value);
    }

    public static BigDecimal divide(BigDecimal dividend, BigDecimal divisor) {
        if (divisor.signum() == 0) {
            throw new CobolSizeErrorException();
        }
        return dividend.divide(divisor, 10, RoundingMode.DOWN);
    }

    public static BigDecimal pow(BigDecimal base, BigDecimal exponent) {
        int power;
        try {
            power = exponent.intValueExact();
        } catch (ArithmeticException e) {
            throw new ArithmeticException("Exponent must be an integer: " + exponent);
        }
        if (power >= 0) {
            return base.pow(power);
        }
        if (base.signum() == 0) {
            throw new ArithmeticException("Zero cannot be raised to a negative power");
        }
        return BigDecimal.ONE.divide(base.pow(-power), 10, RoundingMode.DOWN);
    }
}
