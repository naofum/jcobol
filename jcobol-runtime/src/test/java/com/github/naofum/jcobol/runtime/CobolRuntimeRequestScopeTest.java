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

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class CobolRuntimeRequestScopeTest {

    @Test
    void scopesStandardOutputPerRequest() throws Exception {
        PrintStream original = CobolRuntime.out();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<String> first = pool.submit(
                    () -> capture("one", start));
            Future<String> second = pool.submit(
                    () -> capture("two", start));
            start.countDown();

            assertThat(first.get(10, TimeUnit.SECONDS)).isEqualTo("one");
            assertThat(second.get(10, TimeUnit.SECONDS)).isEqualTo("two");
            assertThat(CobolRuntime.out()).isSameAs(original);
        } finally {
            pool.shutdownNow();
        }
    }

    private static String capture(String value, CountDownLatch start)
            throws Exception {
        CobolRuntime.beginRequest();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        CobolRuntime.setOut(new PrintStream(
                buffer, true, StandardCharsets.UTF_8));
        try {
            start.await();
            CobolRuntime.out().print(value);
            return buffer.toString(StandardCharsets.UTF_8);
        } finally {
            CobolRuntime.endRequest();
        }
    }
}
