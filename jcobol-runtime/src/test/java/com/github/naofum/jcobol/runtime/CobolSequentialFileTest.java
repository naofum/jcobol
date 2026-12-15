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
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class CobolSequentialFileTest {

    @TempDir
    Path tempDirectory;

    @Test
    void lineSequentialCp932KeepsBytesAndTrimsTrailingSpaces() throws Exception {
        Path path = tempDirectory.resolve("cp932.txt");
        java.nio.charset.Charset cp932 = java.nio.charset.Charset.forName("windows-31j");
        CobolSequentialFile file = new CobolSequentialFile(
                path.toString(), 6, true, cp932);
        byte[] japanese = java.util.Arrays.copyOf("あい".getBytes(cp932), 6);
        japanese[4] = ' ';
        japanese[5] = ' ';

        file.openOutput();
        file.write(japanese);
        file.write(new byte[] {(byte) 0xFF, 'A', ' ', ' ', ' ', ' '});
        file.close();

        String separator = System.lineSeparator();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        bytes.write("あい".getBytes(cp932));
        bytes.write(separator.getBytes(StandardCharsets.US_ASCII));
        bytes.write(new byte[] {(byte) 0xFF, 'A'});
        bytes.write(separator.getBytes(StandardCharsets.US_ASCII));
        assertThat(Files.readAllBytes(path)).containsExactly(bytes.toByteArray());

        file.openInput();
        assertThat(file.read()).containsExactly(japanese);
        assertThat(file.read()).containsExactly(
                (byte) 0xFF, (byte) 'A', (byte) ' ', (byte) ' ', (byte) ' ', (byte) ' ');
        assertThat(file.read()).isNull();
        file.close();
    }

    @Test
    void lineSequentialReadTruncatesLongLinesAtCharacterBoundary() throws Exception {
        Path path = tempDirectory.resolve("long.txt");
        Files.write(path, "あいう\r\nAB\n".getBytes(StandardCharsets.UTF_8));
        CobolSequentialFile file = new CobolSequentialFile(
                path.toString(), 7, true, StandardCharsets.UTF_8);

        file.openInput();
        assertThat(new String(file.read(), StandardCharsets.UTF_8)).isEqualTo("あい ");
        assertThat(new String(file.read(), StandardCharsets.UTF_8)).isEqualTo("AB     ");
        assertThat(file.read()).isNull();
        file.close();
    }

    @Test
    void writesAndReadsFixedLengthRecords() {
        Path path = tempDirectory.resolve("data.dat");
        CobolSequentialFile file = new CobolSequentialFile(path.toString(), 5);

        file.openOutput();
        file.write("AAAAA".getBytes(StandardCharsets.US_ASCII));
        file.write("BBBBB".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("AAAAA");
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("BBBBB");
        assertThat(file.read()).isNull();
        file.close();
    }

    @Test
    void readsPreviousFixedLengthRecords() {
        Path path = tempDirectory.resolve("previous.dat");
        CobolSequentialFile file = new CobolSequentialFile(path.toString(), 5);

        file.openOutput();
        file.write("AAAAA".getBytes(StandardCharsets.US_ASCII));
        file.write("BBBBB".getBytes(StandardCharsets.US_ASCII));
        file.write("CCCCC".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("AAAAA");
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("BBBBB");
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII)).isEqualTo("AAAAA");
        assertThat(file.readPrevious()).isNull();
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("BBBBB");
        file.close();
    }

    @Test
    void rewritesRecordsInInputOutputMode() {
        Path path = tempDirectory.resolve("io.dat");
        CobolSequentialFile file = new CobolSequentialFile(path.toString(), 5);

        file.openOutput();
        file.write("AAAAA".getBytes(StandardCharsets.US_ASCII));
        file.write("BBBBB".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInputOutput();
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("AAAAA");
        file.rewrite("XXXXX".getBytes(StandardCharsets.US_ASCII));
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("BBBBB");
        file.close();

        file.openInput();
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("XXXXX");
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("BBBBB");
        file.close();
    }

    @Test
    void padsShortRecordsWithSpaces() {
        Path path = tempDirectory.resolve("short.dat");
        CobolSequentialFile file = new CobolSequentialFile(path.toString(), 5);

        file.openOutput();
        file.write("AB".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read(), StandardCharsets.US_ASCII)).isEqualTo("AB   ");
        file.close();
    }

    @Test
    void writesAndReadsLineSequentialRecords() throws Exception {
        Path path = tempDirectory.resolve("lines.txt");
        CobolSequentialFile file = new CobolSequentialFile(
                path.toString(), 5, true, StandardCharsets.UTF_8);

        file.openOutput();
        file.write("AB".getBytes(StandardCharsets.UTF_8));
        file.write("CDE".getBytes(StandardCharsets.UTF_8));
        file.close();

        assertThat(Files.readString(path, StandardCharsets.UTF_8).replace("\r\n", "\n"))
                .isEqualTo("AB\nCDE\n");

        file.openInput();
        assertThat(new String(file.read(), StandardCharsets.UTF_8)).isEqualTo("AB   ");
        assertThat(new String(file.read(), StandardCharsets.UTF_8)).isEqualTo("CDE  ");
        assertThat(file.read()).isNull();
        file.close();
    }

    @Test
    void extendsAnExistingFile() throws Exception {
        Path path = tempDirectory.resolve("extend.dat");
        CobolSequentialFile file = new CobolSequentialFile(path.toString(), 3);

        file.openOutput();
        file.write("AAA".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openExtend();
        file.write("BBB".getBytes(StandardCharsets.US_ASCII));
        file.close();

        assertThat(Files.readAllBytes(path)).isEqualTo("AAABBB".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void readsLargeFilesRecordByRecordAcrossBufferBoundaries() throws Exception {
        Path path = tempDirectory.resolve("large.dat");
        int count = 50_000;
        CobolSequentialFile file = new CobolSequentialFile(path.toString(), 13);
        file.openOutput();
        for (int index = 0; index < count; index++) {
            file.write(String.format("REC%010d", index).getBytes(StandardCharsets.US_ASCII));
        }
        file.close();

        file.openInput();
        int read = 0;
        for (byte[] record = file.read(); record != null; record = file.read()) {
            assertThat(new String(record, StandardCharsets.US_ASCII)).isEqualTo(String.format("REC%010d", read));
            read++;
        }
        assertThat(read).isEqualTo(count);
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII))
                .isEqualTo(String.format("REC%010d", count - 2));
        file.close();
    }

    @Test
    void readsPreviousVaryingAndLineSequentialRecords() throws Exception {
        Path varying = tempDirectory.resolve("varying.dat");
        CobolSequentialFile file = new CobolSequentialFile(
                varying.toString(), 10, false, StandardCharsets.US_ASCII, true, 1, 10);
        file.openOutput();
        for (String text : new String[] {"A", "BBB", "CCCCC", "DD"}) {
            file.write(text.getBytes(StandardCharsets.US_ASCII));
        }
        file.close();
        file.openInput();
        assertThat(text(file.read())).isEqualTo("A");
        assertThat(text(file.read())).isEqualTo("BBB");
        assertThat(text(file.read())).isEqualTo("CCCCC");
        assertThat(text(file.readPrevious())).isEqualTo("BBB");
        assertThat(text(file.readPrevious())).isEqualTo("A");
        assertThat(file.readPrevious()).isNull();
        assertThat(text(file.read())).isEqualTo("BBB");
        assertThat(text(file.read())).isEqualTo("CCCCC");
        assertThat(text(file.read())).isEqualTo("DD");
        assertThat(file.read()).isNull();
        file.close();

        Path lines = tempDirectory.resolve("lines.txt");
        String longLine = "L".repeat(100_000);
        Files.writeString(lines, "ONE\r\nTWO\n" + longLine + "\nLAST", StandardCharsets.US_ASCII);
        CobolSequentialFile text = new CobolSequentialFile(lines.toString(), 5, true, StandardCharsets.US_ASCII);
        text.openInput();
        assertThat(text(text.read())).isEqualTo("ONE  ");
        assertThat(text(text.read())).isEqualTo("TWO  ");
        assertThat(text(text.read())).isEqualTo("LLLLL");
        assertThat(text(text.read())).isEqualTo("LAST ");
        assertThat(text.read()).isNull();
        assertThat(text(text.readPrevious())).isEqualTo("LLLLL");
        assertThat(text(text.readPrevious())).isEqualTo("TWO  ");
        text.close();
    }

    @Test
    void rewritesVaryingRecordsInPlace() throws Exception {
        Path path = tempDirectory.resolve("rewrite-varying.dat");
        CobolSequentialFile file = new CobolSequentialFile(
                path.toString(), 10, false, StandardCharsets.US_ASCII, true, 1, 10);
        file.openOutput();
        file.write("AAAA".getBytes(StandardCharsets.US_ASCII));
        file.write("BB".getBytes(StandardCharsets.US_ASCII));
        file.close();
        file.openInputOutput();
        file.read();
        file.read();
        file.rewrite("XY".getBytes(StandardCharsets.US_ASCII));
        file.close();
        file.openInput();
        assertThat(text(file.read())).isEqualTo("AAAA");
        assertThat(text(file.read())).isEqualTo("XY");
        file.close();
    }

    private static String text(byte[] record) {
        return new String(record, StandardCharsets.US_ASCII);
    }
}
