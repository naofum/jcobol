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
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * A one-dimensional COBOL OCCURS table.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolTableField {

    private final CobolField base;
    private final int occurs;
    private final int stride;
    private final IntSupplier limit;

    CobolTableField(CobolField base, int occurs) {
        this(base, occurs, base.length());
    }

    CobolTableField(CobolField base, int occurs, int stride) {
        this(base, occurs, stride, null);
    }

    CobolTableField(CobolField base, int occurs, int stride, IntSupplier limit) {
        this.base = Objects.requireNonNull(base, "base");
        if (occurs < 1) {
            throw new IllegalArgumentException("occurs must be >= 1");
        }
        if (stride < base.length()) {
            throw new IllegalArgumentException("stride must be >= element length");
        }
        this.occurs = occurs;
        this.stride = stride;
        this.limit = limit;
    }

    public CobolField at(int index) {
        int current = occurrences();
        if (index < 1 || index > current) {
            throw new IndexOutOfBoundsException(
                    "OCCURS index out of range: " + index + " (1.." + current + ")");
        }
        return base.view(base.offset() + (index - 1) * stride);
    }

    public CobolTableField asJustifiedRight() {
        base.asJustifiedRight();
        return this;
    }

    public CobolTableField asBlankWhenZero() {
        base.asBlankWhenZero();
        return this;
    }

    public int occurs() {
        return occurs;
    }

    public int occurrences() {
        if (limit == null) {
            return occurs;
        }
        return Math.max(0, Math.min(limit.getAsInt(), occurs));
    }

    public void initialize() {
        for (int i = 1; i <= occurrences(); i++) {
            at(i).initialize();
        }
    }

    public void setString(String value) {
        for (int i = 1; i <= occurrences(); i++) {
            at(i).setString(value);
        }
    }

    public void setDecimal(BigDecimal value) {
        for (int i = 1; i <= occurrences(); i++) {
            at(i).setDecimal(value);
        }
    }

    public void setDecimal(BigDecimal value, RoundingMode roundingMode) {
        for (int i = 1; i <= occurrences(); i++) {
            at(i).setDecimal(value, roundingMode);
        }
    }

    public String name() {
        return base.name();
    }

    public BigDecimal[] decimalValues() {
        BigDecimal[] values = new BigDecimal[occurrences()];
        for (int index = 1; index <= values.length; index++) {
            values[index - 1] = at(index).getDecimal();
        }
        return values;
    }

    public String[] textValues() {
        String[] values = new String[occurrences()];
        for (int index = 1; index <= values.length; index++) {
            values[index - 1] = at(index).getString();
        }
        return values;
    }
}
