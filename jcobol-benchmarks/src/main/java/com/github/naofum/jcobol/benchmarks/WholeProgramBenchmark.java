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

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OperationsPerInvocation;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.util.concurrent.TimeUnit;

/** Whole generated program benchmarks for batch aggregation and reports. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(1)
@State(Scope.Thread)
public class WholeProgramBenchmark {

    private static final int AGGREGATE_ROWS = 200_000;
    private static final int REPORT_ROWS = 100_000;

    private static final String AGGREGATE_SOURCE = """
            IDENTIFICATION DIVISION.
            PROGRAM-ID. BENCHAGG.
            DATA DIVISION.
            WORKING-STORAGE SECTION.
            01 WS-I PIC 9(9) COMP.
            01 WS-COUNT PIC 9(9) COMP VALUE 200000.
            01 WS-A PIC S9(9) COMP VALUE 0.
            01 WS-B PIC S9(9) COMP VALUE 0.
            01 WS-SUM PIC S9(18) COMP VALUE 0.
            PROCEDURE DIVISION.
            MAIN.
                MOVE 0 TO WS-SUM.
                PERFORM VARYING WS-I FROM 1 BY 1
                    UNTIL WS-I > WS-COUNT
                    COMPUTE WS-A = WS-I * 3 + 1
                    COMPUTE WS-B = WS-A - WS-I
                    ADD WS-A TO WS-SUM
                    ADD WS-B TO WS-SUM
                END-PERFORM.
                STOP RUN.
            """;

    private static final String REPORT_SOURCE = """
            IDENTIFICATION DIVISION.
            PROGRAM-ID. BENCHREP.
            DATA DIVISION.
            WORKING-STORAGE SECTION.
            01 WS-I PIC 9(9) COMP.
            01 WS-COUNT PIC 9(9) COMP VALUE 100000.
            01 WS-NUM PIC S9(9) COMP VALUE 0.
            01 WS-EDITED PIC Z(9)9.
            01 WS-LINE PIC X(80).
            PROCEDURE DIVISION.
            MAIN.
                PERFORM VARYING WS-I FROM 1 BY 1
                    UNTIL WS-I > WS-COUNT
                    COMPUTE WS-NUM = WS-I * 17
                    MOVE WS-NUM TO WS-EDITED
                    STRING WS-EDITED DELIMITED BY SIZE
                           " " DELIMITED BY SIZE
                           WS-I DELIMITED BY SIZE
                        INTO WS-LINE
                    END-STRING
                END-PERFORM.
                STOP RUN.
            """;

    private CompiledProgram aggregate;
    private CompiledProgram report;

    @Setup(Level.Trial)
    public void setup() {
        aggregate = CompiledProgram.compile("BENCHAGG", AGGREGATE_SOURCE);
        report = CompiledProgram.compile("BENCHREP", REPORT_SOURCE);
    }

    @Benchmark
    @OperationsPerInvocation(AGGREGATE_ROWS)
    public void aggregate() {
        aggregate.newInstance().run();
    }

    @Benchmark
    @OperationsPerInvocation(REPORT_ROWS)
    public void report() {
        report.newInstance().run();
    }
}
