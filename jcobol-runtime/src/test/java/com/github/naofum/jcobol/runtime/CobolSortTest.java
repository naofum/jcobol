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
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CobolSortTest {

    @TempDir
    Path tempDirectory;

    @Test
    void sortsRecordsByKey() {
        Path input = tempDirectory.resolve("sort-in.dat");
        Path output = tempDirectory.resolve("sort-out.dat");
        CobolSequentialFile inputFile = new CobolSequentialFile(input.toString(), 5);
        CobolSequentialFile outputFile = new CobolSequentialFile(output.toString(), 5);

        inputFile.openOutput();
        inputFile.write("03CCC".getBytes(StandardCharsets.US_ASCII));
        inputFile.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        inputFile.write("02BBB".getBytes(StandardCharsets.US_ASCII));
        inputFile.close();

        CobolSort.sort(
                inputFile, outputFile, new CobolSort.Key(0, 2, true));

        outputFile.openInput();
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("02BBB");
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("03CCC");
        outputFile.close();
    }

    @Test
    void mergesRecordsFromMultipleInputs() {
        Path first = tempDirectory.resolve("merge-1.dat");
        Path second = tempDirectory.resolve("merge-2.dat");
        Path output = tempDirectory.resolve("merge-out.dat");
        CobolSequentialFile firstFile = new CobolSequentialFile(first.toString(), 5);
        CobolSequentialFile secondFile = new CobolSequentialFile(second.toString(), 5);
        CobolSequentialFile outputFile = new CobolSequentialFile(output.toString(), 5);

        firstFile.openOutput();
        firstFile.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        firstFile.write("03CCC".getBytes(StandardCharsets.US_ASCII));
        firstFile.close();

        secondFile.openOutput();
        secondFile.write("02BBB".getBytes(StandardCharsets.US_ASCII));
        secondFile.write("04DDD".getBytes(StandardCharsets.US_ASCII));
        secondFile.close();

        CobolSort.merge(
                List.of(firstFile, secondFile), outputFile, new CobolSort.Key(0, 2, true));

        outputFile.openInput();
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("02BBB");
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("03CCC");
        assertThat(new String(outputFile.read(), StandardCharsets.US_ASCII)).isEqualTo("04DDD");
        outputFile.close();
    }

    @Test
    void sortsThroughWorkFilesWhenRecordsExceedTheMemoryLimit() throws Exception {
        Path work = tempDirectory.resolve("work");
        String memory = System.getProperty(CobolSort.MEMORY_PROPERTY);
        String directory = System.getProperty(CobolSort.WORK_PROPERTY);
        System.setProperty(CobolSort.MEMORY_PROPERTY, "100");
        System.setProperty(CobolSort.WORK_PROPERTY, work.toString());
        try {
            int count = 1000;
            CobolSort.Work sort = CobolSort.work(10, new CobolSort.Key(0, 2, false));
            List<String> expected = new java.util.ArrayList<>();
            for (int index = 0; index < count; index++) {
                String record = String.format("%02d%08d", (index * 7) % 13, index);
                CobolSort.release(sort, record.getBytes(StandardCharsets.US_ASCII));
                expected.add(record);
            }
            try (var files = java.nio.file.Files.list(work)) {
                assertThat(files.count()).isGreaterThan(64);
            }
            expected.sort(java.util.Comparator.comparing((String record) -> record.substring(0, 2)).reversed());
            CobolSort.sort(sort);

            List<String> returned = new java.util.ArrayList<>();
            for (byte[] record = CobolSort.next(sort); record != null; record = CobolSort.next(sort)) {
                returned.add(new String(record, StandardCharsets.US_ASCII));
            }
            assertThat(returned).containsExactlyElementsOf(expected);

            Path output = tempDirectory.resolve("sorted.dat");
            CobolSequentialFile giving = new CobolSequentialFile(output.toString(), 10);
            CobolSort.store(sort, giving);
            assertThat(java.nio.file.Files.size(output)).isEqualTo(10L * count);
            CobolSort.end(sort);
            try (var files = java.nio.file.Files.list(work)) {
                assertThat(files).isEmpty();
            }
        } finally {
            restore(CobolSort.MEMORY_PROPERTY, memory);
            restore(CobolSort.WORK_PROPERTY, directory);
        }
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }
}
