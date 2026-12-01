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

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PersistentBPlusTreeTest {

    @TempDir
    Path tempDirectory;

    @Test
    void persistsKeysAcrossSplitsAndReopen() {
        Path path = tempDirectory.resolve("keys.idx");
        int count = 300;

        try (PersistentBPlusTree tree = new PersistentBPlusTree(path, Integer.BYTES)) {
            for (int i = 0; i < count; i++) {
                int value = (i * 97) % count;
                assertThat(tree.put(key(value), value)).isTrue();
            }
            assertThat(tree.size()).isEqualTo(count);
            for (int i = 0; i < count; i++) {
                assertThat(tree.get(key(i))).isEqualTo((long) i);
            }
        }

        try (PersistentBPlusTree tree = new PersistentBPlusTree(path, Integer.BYTES)) {
            assertThat(tree.size()).isEqualTo(count);
            assertThat(tree.get(key(123))).isEqualTo(123L);
            assertThat(tree.get(key(999))).isNull();

            List<Integer> keys = new ArrayList<>();
            try (PersistentBPlusTree.Cursor cursor = tree.cursorFromStart()) {
                PersistentBPlusTree.Entry entry;
                while ((entry = cursor.next()) != null) {
                    keys.add(ByteBuffer.wrap(entry.key()).getInt());
                }
            }
            assertThat(keys).hasSize(count);
            assertThat(keys).isSorted();
        }
    }

    @Test
    void removesKeysAndKeepsRemainingEntriesPersisted() {
        Path path = tempDirectory.resolve("delete.idx");
        int count = 200;

        try (PersistentBPlusTree tree = new PersistentBPlusTree(path, Integer.BYTES)) {
            for (int i = 0; i < count; i++) {
                tree.put(key(i), i);
            }
            for (int i = 0; i < count; i += 2) {
                assertThat(tree.remove(key(i))).isTrue();
            }
            assertThat(tree.remove(key(0))).isFalse();
            assertThat(tree.size()).isEqualTo(count / 2);
        }

        try (PersistentBPlusTree tree = new PersistentBPlusTree(path, Integer.BYTES)) {
            assertThat(tree.size()).isEqualTo(count / 2);
            for (int i = 0; i < count; i++) {
                if (i % 2 == 0) {
                    assertThat(tree.get(key(i))).isNull();
                } else {
                    assertThat(tree.get(key(i))).isEqualTo((long) i);
                }
            }
        }
    }

    @Test
    void seeksByPrefix() {
        Path path = tempDirectory.resolve("prefix.idx");

        try (PersistentBPlusTree tree = new PersistentBPlusTree(path, Integer.BYTES)) {
            tree.put(key(0x0102), 1);
            tree.put(key(0x0103), 2);
            tree.put(key(0x0201), 3);

            byte[] prefix = {0x00, 0x00, 0x01};
            try (PersistentBPlusTree.Cursor cursor = tree.cursor(prefix)) {
                assertThat(ByteBuffer.wrap(cursor.next().key()).getInt()).isEqualTo(0x0102);
            }
            byte[] between = key(0x0103);
            assertThat(ByteBuffer.wrap(tree.seek(between).key()).getInt()).isEqualTo(0x0103);
        }
    }

    @Test
    void iteratesBackwardsAcrossLeaves() {
        Path path = tempDirectory.resolve("reverse.idx");
        int count = 200;

        try (PersistentBPlusTree tree = new PersistentBPlusTree(path, Integer.BYTES)) {
            for (int i = 0; i < count; i++) {
                tree.put(key(i), i);
            }
            List<Integer> values = new ArrayList<>();
            try (PersistentBPlusTree.ReverseCursor cursor = tree.reverseCursor(key(120))) {
                PersistentBPlusTree.Entry entry;
                while ((entry = cursor.previous()) != null) {
                    values.add(ByteBuffer.wrap(entry.key()).getInt());
                }
            }
            assertThat(values).hasSize(120);
            assertThat(values).isSortedAccordingTo((left, right) -> Integer.compare(right, left));
            assertThat(values.get(0)).isEqualTo(119);
            assertThat(values.get(values.size() - 1)).isEqualTo(0);

            try (PersistentBPlusTree.ReverseCursor cursor = tree.reverseCursor(key(0))) {
                assertThat(cursor.previous()).isNull();
            }
        }
    }

    private static byte[] key(int value) {
        return ByteBuffer.allocate(Integer.BYTES).putInt(value).array();
    }
}
