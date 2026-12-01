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
}
