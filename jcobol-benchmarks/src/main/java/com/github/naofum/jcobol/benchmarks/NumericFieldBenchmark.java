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

import com.github.naofum.jcobol.runtime.CobolField;
import com.github.naofum.jcobol.runtime.CobolRecord;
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
import java.util.concurrent.TimeUnit;

/** Microbenchmarks for numeric field decoding and encoding. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 10, time = 1)
@Fork(2)
@State(Scope.Thread)
public class NumericFieldBenchmark {

    private static final BigDecimal VALUE = new BigDecimal("123456789");

    private CobolField comp9;
    private CobolField comp18;
    private CobolField packed9;
    private CobolField display9;

    @Setup
    public void setup() {
        CobolRecord record = new CobolRecord(32);
        comp9 = record.addNumericBinary("COMP9", 0, 9, 0, true);
        comp18 = record.addNumericBinary("COMP18", 4, 18, 0, true);
        packed9 = record.addNumericPacked("PACKED9", 12, 9, 0, true);
        display9 = record.addNumericDisplay("DISPLAY9", 17, 9, 0, true);
    }

    @Benchmark
    public BigDecimal readComp9() {
        return comp9.getDecimal();
    }

    @Benchmark
    public void writeComp9() {
        comp9.setDecimal(VALUE);
    }

    @Benchmark
    public long readComp9Long() {
        return comp9.getLong();
    }

    @Benchmark
    public void writeComp9Long() {
        comp9.setLong(VALUE.longValue());
    }

    @Benchmark
    public BigDecimal readComp18() {
        return comp18.getDecimal();
    }

    @Benchmark
    public void writeComp18() {
        comp18.setDecimal(VALUE);
    }

    @Benchmark
    public BigDecimal readPacked9() {
        return packed9.getDecimal();
    }

    @Benchmark
    public void writePacked9() {
        packed9.setDecimal(VALUE);
    }

    @Benchmark
    public BigDecimal readDisplay9() {
        return display9.getDecimal();
    }

    @Benchmark
    public void writeDisplay9() {
        display9.setDecimal(VALUE);
    }
}
