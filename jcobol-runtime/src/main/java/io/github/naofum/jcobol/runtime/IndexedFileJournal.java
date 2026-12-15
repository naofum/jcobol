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
package io.github.naofum.jcobol.runtime;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * A multi-operation undo journal for an indexed file.
 *
 * <p>A transaction is started before the first mutation and records the previous contents of each
 * affected slot. {@code COMMIT} deletes the journal. {@code ROLLBACK}, or recovery after a crash,
 * restores the previous records in reverse order, truncates records appended during the
 * transaction, and rebuilds the indexes.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class IndexedFileJournal {

    public enum Operation {
        WRITE,
        DELETE
    }

    public record Entry(Operation operation, long slot, byte[] previousRecord) {

        public Entry {
            Objects.requireNonNull(operation, "operation");
            if (slot < 0) {
                throw new IllegalArgumentException("slot must be >= 0");
            }
        }
    }

    public record Transaction(long initialDataLength, List<Entry> entries) {

        public Transaction {
            if (initialDataLength < 0) {
                throw new IllegalArgumentException("initialDataLength must be >= 0");
            }
            entries = List.copyOf(entries);
        }
    }

    private static final int MAGIC = 0x4A434A32; // JCJ2
    private static final int VERSION = 2;
    private static final int HEADER_SIZE = 20;
    private static final int ENTRY_HEADER_SIZE = 10;

    private final Path path;
    private final int recordLength;

    public IndexedFileJournal(Path path, int recordLength) {
        this.path = Objects.requireNonNull(path, "path");
        if (recordLength < 1) {
            throw new IllegalArgumentException("recordLength must be >= 1");
        }
        this.recordLength = recordLength;
    }

    public static Path pathFor(Path dataPath) {
        return Path.of(dataPath.toString() + ".journal");
    }

    public Path path() {
        return path;
    }

    public boolean exists() {
        return Files.isRegularFile(path);
    }

    /**
     * Starts a new transaction. Any previous journal is replaced.
     */
    public void begin(long initialDataLength) {
        if (initialDataLength < 0) {
            throw new IllegalArgumentException("initialDataLength must be >= 0");
        }
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_SIZE);
        buffer.putInt(MAGIC);
        buffer.putInt(VERSION);
        buffer.putInt(recordLength);
        buffer.putLong(initialDataLength);
        buffer.flip();
        writeFile(buffer, true);
    }

    /**
     * Appends an undo entry. {@code previousRecord} is {@code null} for an appended record.
     */
    public void append(Operation operation, long slot, byte[] previousRecord) {
        Objects.requireNonNull(operation, "operation");
        if (slot < 0) {
            throw new IllegalArgumentException("slot must be >= 0");
        }
        if (previousRecord != null && previousRecord.length < recordLength) {
            throw new IllegalArgumentException("Journal record is too short");
        }
        boolean hasPrevious = previousRecord != null;
        int size = ENTRY_HEADER_SIZE + (hasPrevious ? recordLength : 0);
        ByteBuffer buffer = ByteBuffer.allocate(size);
        buffer.put((byte) (operation == Operation.WRITE ? 1 : 2));
        buffer.put((byte) (hasPrevious ? 1 : 0));
        buffer.putLong(slot);
        if (hasPrevious) {
            buffer.put(previousRecord, 0, recordLength);
        }
        buffer.flip();
        writeFile(buffer, false);
    }

    private void writeFile(ByteBuffer buffer, boolean truncate) {
        Path parent = path.toAbsolutePath().getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            StandardOpenOption[] options = truncate
                    ? new StandardOpenOption[] {
                            StandardOpenOption.CREATE,
                            StandardOpenOption.TRUNCATE_EXISTING,
                            StandardOpenOption.WRITE}
                    : new StandardOpenOption[] {
                            StandardOpenOption.CREATE,
                            StandardOpenOption.WRITE,
                            StandardOpenOption.APPEND};
            try (FileChannel channel = FileChannel.open(path, options)) {
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }
                channel.force(true);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write indexed file journal: " + path, e);
        }
    }

    public Transaction readTransaction() {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            byte[] data = Files.readAllBytes(path);
            if (data.length < HEADER_SIZE) {
                return null;
            }
            ByteBuffer header = ByteBuffer.wrap(data);
            if (header.getInt() != MAGIC || header.getInt() != VERSION) {
                return null;
            }
            if (header.getInt() != recordLength) {
                return null;
            }
            long initialDataLength = header.getLong();
            List<Entry> entries = new ArrayList<>();
            int offset = HEADER_SIZE;
            while (offset + ENTRY_HEADER_SIZE <= data.length) {
                int operation = data[offset] & 0xFF;
                boolean hasPrevious = (data[offset + 1] & 0xFF) != 0;
                long slot = ByteBuffer.wrap(data, offset + 2, Long.BYTES).getLong();
                offset += ENTRY_HEADER_SIZE;
                byte[] previous = null;
                if (hasPrevious) {
                    if (offset + recordLength > data.length) {
                        break;
                    }
                    previous = Arrays.copyOfRange(
                            data, offset, offset + recordLength);
                    offset += recordLength;
                }
                if (operation != 1 && operation != 2) {
                    break;
                }
                entries.add(new Entry(
                        operation == 1 ? Operation.WRITE : Operation.DELETE,
                        slot,
                        previous));
            }
            return new Transaction(initialDataLength, entries);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read indexed file journal: " + path, e);
        }
    }

    public void clear() {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot delete indexed file journal: " + path, e);
        }
    }
}
