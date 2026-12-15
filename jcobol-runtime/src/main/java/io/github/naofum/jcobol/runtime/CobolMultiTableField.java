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
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * A multi-dimensional COBOL OCCURS table.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolMultiTableField {

    private final CobolField base;
    private final int[] occurs;
    private final int[] strides;
    private final IntSupplier[] limits;

    public CobolMultiTableField(CobolField base, int[] occurs, int[] strides) {
        this(base, occurs, strides, null);
    }

    public CobolMultiTableField(
            CobolField base, int[] occurs, int[] strides, IntSupplier[] limits) {
        this.base = Objects.requireNonNull(base, "base");
        this.occurs = Arrays.copyOf(occurs, occurs.length);
        this.strides = Arrays.copyOf(strides, strides.length);
        this.limits = limits == null ? new IntSupplier[this.occurs.length] : limits.clone();
        if (this.occurs.length == 0 || this.occurs.length != this.strides.length) {
            throw new IllegalArgumentException("Invalid table dimensions for " + base.name());
        }
        if (this.limits.length != this.occurs.length) {
            throw new IllegalArgumentException("Invalid table limits for " + base.name());
        }
        for (int i = 0; i < this.occurs.length; i++) {
            if (this.occurs[i] < 1 || this.strides[i] < base.length()) {
                throw new IllegalArgumentException("Invalid table geometry: " + base.name());
            }
        }
        int total = 1;
        for (int count : this.occurs) {
            total *= count;
        }
        int[] indexes = new int[this.occurs.length];
        for (int n = 0; n < total; n++) {
            base.view(position(indexes)).initialize();
            increment(indexes);
        }
    }

    public int dimensions() {
        return occurs.length;
    }

    public void initialize() {
        forEach(CobolField::initialize);
    }

    public void setString(String value) {
        Objects.requireNonNull(value, "value");
        forEach(field -> field.setString(value));
    }

    public void setDecimal(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        forEach(field -> field.setDecimal(value));
    }

    public void setDecimal(BigDecimal value, RoundingMode roundingMode) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(roundingMode, "roundingMode");
        forEach(field -> field.setDecimal(value, roundingMode));
    }

    private void forEach(Consumer<CobolField> action) {
        int total = 1;
        for (int count : occurs) {
            total *= count;
        }
        int[] indexes = new int[occurs.length];
        for (int n = 0; n < total; n++) {
            action.accept(base.view(position(indexes)));
            increment(indexes);
        }
    }

    public CobolMultiTableField asJustifiedRight() {
        base.asJustifiedRight();
        return this;
    }

    public CobolMultiTableField asBlankWhenZero() {
        base.asBlankWhenZero();
        return this;
    }

    public CobolField at(int... indices) {
        Objects.requireNonNull(indices, "indices");
        if (indices.length != occurs.length) {
            throw new IllegalArgumentException(
                    "Subscript count mismatch for " + base.name());
        }
        for (int i = 0; i < indices.length; i++) {
            int maximum = occurs[i];
            if (limits[i] != null) {
                maximum = Math.min(maximum, Math.max(limits[i].getAsInt(), 0));
            }
            if (indices[i] < 1 || indices[i] > maximum) {
                throw new IndexOutOfBoundsException(
                        "Subscript " + indices[i] + " is outside " + base.name());
            }
        }
        int[] zeroBased = new int[indices.length];
        for (int i = 0; i < indices.length; i++) {
            zeroBased[i] = indices[i] - 1;
        }
        return base.view(position(zeroBased));
    }

    private int position(int[] indexes) {
        int position = base.offset();
        for (int i = 0; i < indexes.length; i++) {
            position += indexes[i] * strides[i];
        }
        return position;
    }

    private void increment(int[] indexes) {
        for (int i = indexes.length - 1; i >= 0; i--) {
            indexes[i]++;
            if (indexes[i] < occurs[i]) {
                return;
            }
            indexes[i] = 0;
        }
    }
}
