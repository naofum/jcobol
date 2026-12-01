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
package com.github.naofum.jcobol.benchmarks;

import com.github.naofum.jcobol.runtime.CobolEdited;
import com.github.naofum.jcobol.runtime.CobolField;
import com.github.naofum.jcobol.runtime.CobolRecord;
import com.github.naofum.jcobol.runtime.Picture;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Benchmarks for numeric-to-string and numeric-edited formatting. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(2)
@State(Scope.Thread)
public class FormattingBenchmark {

    private static final BigDecimal VALUE = new BigDecimal("123456789");

    private CobolField comp;
    private CobolField display;
    private CobolField edited;
    private Picture editedPicture;

    @Setup
    public void setup() {
        CobolRecord record = new CobolRecord(32);
        comp = record.addNumericBinary("COMP9", 0, 9, 0, true);
        display = record.addNumericDisplay("DISPLAY9", 4, 9, 0, true);
        edited = record.addEdited(
                "EDITED", 13, 10, "Z(9)9", StandardCharsets.US_ASCII);
        editedPicture = edited.picture();
    }

    @Benchmark
    public String displayComp() {
        return comp.getString();
    }

    @Benchmark
    public String displayDisplay() {
        return display.getString();
    }

    @Benchmark
    public void moveToEdited() {
        edited.setDecimal(VALUE);
    }

    @Benchmark
    public String formatEdited() {
        return CobolEdited.format(VALUE, editedPicture, RoundingMode.DOWN);
    }
}
