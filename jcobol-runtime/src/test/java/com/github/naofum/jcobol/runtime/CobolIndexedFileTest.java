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
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class CobolIndexedFileTest {

    @TempDir
    Path tempDirectory;

    @Test
    void readsAndWritesIndexedRecords() {
        Path path = tempDirectory.resolve("indexed.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        assertThat(file.write("01AAA".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(file.write("02BBB".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(file.write("01CCC".getBytes(StandardCharsets.US_ASCII))).isFalse();
        file.close();

        file.openInput();
        assertThat(new String(file.read("02".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("02BBB");
        assertThat(file.read("99".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(file.start("02".getBytes(StandardCharsets.US_ASCII), true)).isTrue();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("02BBB");
        file.close();

        file.openInput();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("02BBB");
        assertThat(file.readNext()).isNull();
        file.close();
    }

    @Test
    void rewritesAndDeletesIndexedRecords() {
        Path path = tempDirectory.resolve("indexed-update.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.write("02BBB".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openIO();
        assertThat(file.rewrite("01XXX".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(file.delete("02".getBytes(StandardCharsets.US_ASCII))).isTrue();
        file.close();

        file.openInput();
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01XXX");
        assertThat(file.read("02".getBytes(StandardCharsets.US_ASCII))).isNull();
        file.close();
    }

    @Test
    void readsByUniqueAlternateKey() {
        Path path = tempDirectory.resolve("indexed-alt.dat");
        CobolIndexedFile file = new CobolIndexedFile(
                path.toString(), 7, 0, 2,
                new CobolIndexedFile.AlternateKey(2, 2, false));

        file.openOutput();
        assertThat(file.write("01AA001".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(file.write("02BB002".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(file.write("03AA003".getBytes(StandardCharsets.US_ASCII))).isFalse();
        file.close();

        assertThat(file.indexPaths()).hasSize(2);
        assertThat(file.indexPaths()).allMatch(java.nio.file.Files::isRegularFile);

        file.openInput();
        assertThat(new String(file.read(1, "AA".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AA001");
        assertThat(file.read(1, "ZZ".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(file.start(1, "AA".getBytes(StandardCharsets.US_ASCII), true)).isTrue();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("01AA001");
        assertThat(file.start(1, "ZZ".getBytes(StandardCharsets.US_ASCII), true)).isFalse();
        file.close();
    }

    @Test
    void readsByAlternateKeyWithDuplicates() {
        Path path = tempDirectory.resolve("indexed-alt-dup.dat");
        CobolIndexedFile file = new CobolIndexedFile(
                path.toString(), 7, 0, 2,
                new CobolIndexedFile.AlternateKey(2, 2, true));

        file.openOutput();
        file.write("01AA001".getBytes(StandardCharsets.US_ASCII));
        file.write("02AA002".getBytes(StandardCharsets.US_ASCII));
        file.write("03BB003".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read(1, "AA".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AA001");
        assertThat(file.start(1, "AA".getBytes(StandardCharsets.US_ASCII), true)).isTrue();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("01AA001");
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("02AA002");
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("03BB003");
        assertThat(file.readNext()).isNull();

        assertThat(file.start(1, "BB".getBytes(StandardCharsets.US_ASCII), true)).isTrue();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII)).isEqualTo("03BB003");
        file.close();
    }

    @Test
    void rollsBackPendingAppendJournal() throws Exception {
        Path path = tempDirectory.resolve("indexed-journal-write.dat");
        Files.write(path, "01XXX".getBytes(StandardCharsets.US_ASCII));
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        Path journalPath = IndexedFileJournal.pathFor(path);
        IndexedFileJournal journal = new IndexedFileJournal(journalPath, 5);
        journal.begin(0);
        journal.append(IndexedFileJournal.Operation.WRITE, 0, null);

        file.openInput();
        assertThat(file.read("01".getBytes(StandardCharsets.US_ASCII))).isNull();
        file.close();
        assertThat(journalPath).doesNotExist();
        assertThat(Files.size(path)).isZero();
    }

    @Test
    void rollsBackPendingDeleteJournal() throws Exception {
        Path path = tempDirectory.resolve("indexed-journal-delete.dat");
        byte[] records = new byte[10];
        Arrays.fill(records, (byte) ' ');
        System.arraycopy("02BBB".getBytes(StandardCharsets.US_ASCII), 0, records, 5, 5);
        Files.write(path, records);
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        Path journalPath = IndexedFileJournal.pathFor(path);
        IndexedFileJournal journal = new IndexedFileJournal(journalPath, 5);
        journal.begin(10);
        journal.append(
                IndexedFileJournal.Operation.DELETE,
                0,
                "01AAA".getBytes(StandardCharsets.US_ASCII));

        file.openInput();
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        assertThat(new String(file.read("02".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("02BBB");
        file.close();
        assertThat(journalPath).doesNotExist();
    }

    @Test
    void rollbackRestoresWritesRewritesAndDeletes() {
        Path path = tempDirectory.resolve("indexed-rollback.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.commit();
        file.write("02BBB".getBytes(StandardCharsets.US_ASCII));
        file.rollback();
        assertThat(file.read("02".getBytes(StandardCharsets.US_ASCII))).isNull();

        file.rewrite("01XXX".getBytes(StandardCharsets.US_ASCII));
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01XXX");
        file.rollback();
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AAA");

        assertThat(file.delete("01".getBytes(StandardCharsets.US_ASCII))).isTrue();
        assertThat(file.read("01".getBytes(StandardCharsets.US_ASCII))).isNull();
        file.rollback();
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        file.close();
    }

    @Test
    void rollbackRemovesAppendedRecordsInExtendMode() {
        Path path = tempDirectory.resolve("indexed-extend-rollback.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openExtend();
        file.write("02BBB".getBytes(StandardCharsets.US_ASCII));
        file.rollback();
        file.close();

        file.openInput();
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        assertThat(file.read("02".getBytes(StandardCharsets.US_ASCII))).isNull();
        file.close();
    }

    @Test
    void closeWithoutCommitRollsBackOnNextOpen() {
        Path path = tempDirectory.resolve("indexed-abort.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.close(false);
        assertThat(IndexedFileJournal.pathFor(path)).exists();

        file.openInput();
        assertThat(file.read("01".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(IndexedFileJournal.pathFor(path)).doesNotExist();
        file.close();
    }

    @Test
    void clearsJournalAfterSuccessfulWrite() {
        Path path = tempDirectory.resolve("indexed-journal-clear.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.close();

        assertThat(IndexedFileJournal.pathFor(path)).doesNotExist();
    }

    @Test
    void readsPreviousIndexedRecords() {
        Path path = tempDirectory.resolve("indexed-previous.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.write("02BBB".getBytes(StandardCharsets.US_ASCII));
        file.write("03CCC".getBytes(StandardCharsets.US_ASCII));
        file.close();

        file.openInput();
        assertThat(new String(file.read("03".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("03CCC");
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII))
                .isEqualTo("02BBB");
        assertThat(new String(file.readPrevious(), StandardCharsets.US_ASCII))
                .isEqualTo("01AAA");
        assertThat(file.readPrevious()).isNull();
        assertThat(new String(file.readNext(), StandardCharsets.US_ASCII))
                .isEqualTo("02BBB");
        file.close();
    }

    @Test
    void rebuildsCorruptPrimaryIndex() throws Exception {
        Path path = tempDirectory.resolve("indexed-corrupt.dat");
        CobolIndexedFile file = new CobolIndexedFile(path.toString(), 5, 0, 2);

        file.openOutput();
        file.write("01AAA".getBytes(StandardCharsets.US_ASCII));
        file.close();

        java.nio.file.Files.write(
                file.indexPaths().get(0), new byte[128]);

        file.openInput();
        assertThat(new String(file.read("01".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AAA");
        file.close();
    }

    @Test
    void rebuildsMissingAlternateIndex() throws Exception {
        Path path = tempDirectory.resolve("indexed-alt-rebuild.dat");
        CobolIndexedFile file = new CobolIndexedFile(
                path.toString(), 7, 0, 2,
                new CobolIndexedFile.AlternateKey(2, 2, false));

        file.openOutput();
        file.write("01AA001".getBytes(StandardCharsets.US_ASCII));
        file.close();

        java.nio.file.Files.delete(file.indexPaths().get(1));

        file.openInput();
        assertThat(new String(file.read(1, "AA".getBytes(StandardCharsets.US_ASCII)),
                StandardCharsets.US_ASCII)).isEqualTo("01AA001");
        file.close();
    }
}
