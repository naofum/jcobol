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

import static org.assertj.core.api.Assertions.assertThat;

class CobolRelativeFileTest {

    @TempDir
    Path tempDirectory;

    @Test
    void readsAndWritesRelativeRecords() {
        Path path = tempDirectory.resolve("relative.dat");
        CobolRelativeFile file = new CobolRelativeFile(path.toString(), 5);

        file.openOutput();
        file.write(1, "ONE  ".getBytes(StandardCharsets.US_ASCII));
        file.write(2, "TWO  ".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read(2), StandardCharsets.US_ASCII)).isEqualTo("TWO  ");
        assertThat(file.read(9)).isNull();
        file.close();
    }

    @Test
    void readsPreviousRelativeRecords() {
        Path path = tempDirectory.resolve("relative-previous.dat");
        CobolRelativeFile file = new CobolRelativeFile(path.toString(), 5);

        file.openOutput();
        file.write(1, "ONE  ".getBytes(StandardCharsets.US_ASCII));
        file.write(2, "TWO  ".getBytes(StandardCharsets.US_ASCII));
        file.write(3, "THREE".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read(3), StandardCharsets.US_ASCII)).isEqualTo("THREE");
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII))
                .isEqualTo("TWO  ");
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII))
                .isEqualTo("ONE  ");
        assertThat(file.readPrevious()).isNull();
        file.close();
    }

    @Test
    void readNextSkipsDeletedRecords() {
        Path path = tempDirectory.resolve("relative-next.dat");
        CobolRelativeFile file = new CobolRelativeFile(path.toString(), 5);

        file.openOutput();
        file.write(1, "ONE  ".getBytes(StandardCharsets.US_ASCII));
        file.write(2, "TWO  ".getBytes(StandardCharsets.US_ASCII));
        file.write(3, "THR  ".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openIO();
        file.delete(2);
        file.close();

        file.openInput();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("ONE  ");
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("THR  ");
        assertThat(file.readNext()).isNull();
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII))
                .isEqualTo("ONE  ");
        file.close();
    }

    @Test
    void deletesRelativeRecords() {
        Path path = tempDirectory.resolve("relative-delete.dat");
        CobolRelativeFile file = new CobolRelativeFile(path.toString(), 3);

        file.openOutput();
        file.write(1, "ABC".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openIO();
        file.delete(1);
        file.close();

        file.openInput();
        assertThat(file.read(1)).isNull();
        file.close();
    }
}
