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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CobolRunUnitTest {

    @AfterEach
    void tearDown() {
        CobolRuntime.clearFileNames();
        CobolRuntime.setSwitch(1, false);
    }

    @Test
    void isolatesStateOfRunUnitsOnDifferentThreads() throws Exception {
        CobolRuntime.setFileName("SHARED", "/jvm/shared");
        CyclicBarrier barrier = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = executor.submit(() -> unit("ONE", barrier));
            Future<String> second = executor.submit(() -> unit("TWO", barrier));
            assertThat(first.get(30, TimeUnit.SECONDS)).isEqualTo("/data/ONE|ONE|true|ONE|/jvm/shared|true");
            assertThat(second.get(30, TimeUnit.SECONDS)).isEqualTo("/data/TWO|TWO|false|TWO|/jvm/shared|false");
        } finally {
            executor.shutdownNow();
        }
        assertThat(CobolRuntime.resolveFileName("INFILE")).isEqualTo("INFILE");
        assertThat(CobolRuntime.switchState(1)).isFalse();
        assertThat(CobolExternalStorage.record("VALUE", 3).readBytes(0, 3)).containsOnly((byte) 0x20);
    }

    private static String unit(String name, CyclicBarrier barrier) throws Exception {
        try (CobolRunUnit unit = CobolRunUnit.begin()) {
            CobolRuntime.setFileName("INFILE", "/data/" + name);
            CobolRuntime.setAppendOutput(Path.of(name + ".log"));
            CobolRuntime.setSwitch(1, name.equals("ONE"));
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            CobolRuntime.setOut(new PrintStream(output, true, StandardCharsets.UTF_8));
            CobolRuntime.setIn(new ByteArrayInputStream((name + "\n").getBytes(StandardCharsets.UTF_8)));
            CobolExternalStorage.record("VALUE", 3).writeBytes(0, 3, name.getBytes(StandardCharsets.US_ASCII));
            barrier.await(30, TimeUnit.SECONDS);
            CobolRuntime.out().print(CobolRuntime.readLine());
            String external = new String(CobolExternalStorage.record("VALUE", 3).readBytes(0, 3),
                    StandardCharsets.US_ASCII);
            barrier.await(30, TimeUnit.SECONDS);
            return String.join("|",
                    CobolRuntime.resolveFileName("UT-S-INFILE"),
                    output.toString(StandardCharsets.UTF_8),
                    Boolean.toString(CobolRuntime.switchState(1)),
                    external,
                    CobolRuntime.resolveFileName("SHARED"),
                    Boolean.toString(CobolRuntime.appendsOutput(Path.of("ONE.log"))));
        }
    }

    @Test
    void rejectsNestedRunUnits() {
        try (CobolRunUnit unit = CobolRunUnit.begin()) {
            assertThat(CobolRunUnit.current()).isSameAs(unit);
            assertThatThrownBy(CobolRunUnit::begin).isInstanceOf(IllegalStateException.class);
        }
        assertThat(CobolRunUnit.current()).isNull();
    }
}
