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
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Objects;

/**
 * Fixed-length RELATIVE file support for the PoC.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolRelativeFile implements AutoCloseable {

    private final Path path;
    private final int recordLength;
    private boolean optional;
    private boolean locked;
    private boolean varying;
    private int varyingMin;
    private int relativeKeyLimit = Integer.MAX_VALUE;
    private String lastReadStatus = "00";
    private RandomAccessFile file;
    private int currentKey;
    public CobolRelativeFile(String path, int recordLength) {
        this.path = Path.of(Objects.requireNonNull(path, "path"));
        if (recordLength < 1) {
            throw new IllegalArgumentException("recordLength must be >= 1");
        }
        this.recordLength = recordLength;
    }

    public CobolRelativeFile(
            String path, int recordLength, boolean varying, int varyingMin) {
        this(path, recordLength);
        this.varying = varying;
        this.varyingMin = varyingMin > 0 ? varyingMin : recordLength;
    }

    public CobolRelativeFile asOptional() {
        this.optional = true;
        return this;
    }

    public CobolRelativeFile withRelativeKeyLimit(int limit) {
        if (limit > 0) {
            this.relativeKeyLimit = limit;
        }
        return this;
    }

    public String lastReadStatus() {
        return lastReadStatus;
    }

    public boolean isOpen() {
        return file != null;
    }

    public String openInput() {
        if (locked) {
            return "38";
        }
        try {
            close();
            boolean missing = optional && !Files.exists(path);
            if (missing) {
                createParentDirectories();
                Files.createFile(path);
            }
            file = new RandomAccessFile(path.toFile(), "r");
            currentKey = 0;
            return missing ? CobolFileStatus.OPTIONAL_NOT_PRESENT : CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    public String openOutput() {
        if (locked) {
            return "38";
        }
        try {
            close();
            createParentDirectories();
            file = new RandomAccessFile(path.toFile(), "rw");
            file.setLength(0);
            currentKey = 0;
            return CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    public String openExtend() {
        if (locked) {
            return "38";
        }
        try {
            close();
            createParentDirectories();
            file = new RandomAccessFile(path.toFile(), "rw");
            currentKey = recordCount();
            return CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    public String openIO() {
        if (locked) {
            return "38";
        }
        boolean missing = !Files.exists(path);
        if (missing) {
            if (!optional) {
                return CobolFileStatus.FILE_NOT_FOUND;
            }
            try {
                createParentDirectories();
                Files.createFile(path);
            } catch (IOException | RuntimeException e) {
                return CobolFileStatus.forOpenException(e);
            }
        }
        try {
            close();
            file = new RandomAccessFile(path.toFile(), "rw");
            currentKey = 0;
            return missing ? CobolFileStatus.OPTIONAL_NOT_PRESENT : CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    private void closeAfterFailure() {
        try {
            close();
        } catch (RuntimeException ignored) {
            // Keep the status from the failed open.
        }
    }

    /**
     * Reads the 1-based relative record. Returns {@code null} when it does not exist.
     */
    public byte[] read(int relativeKey) {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        if (relativeKey < 1) {
            return null;
        }
        long position = slotPosition(relativeKey);
        try {
            if (position >= file.length()) {
                return null;
            }
            file.seek(position);
            if (varying) {
                byte[] header = new byte[8];
                if (readFully(header) < header.length) {
                    return null;
                }
                int length = readLittleEndian(header);
                if (length <= 0) {
                    return null;
                }
                int actual = Math.min(length, recordLength);
                byte[] buffer = new byte[actual];
                int total = readFully(buffer);
                if (total < actual) {
                    Arrays.fill(buffer, total, actual, (byte) ' ');
                }
                currentKey = relativeKey;
                return buffer;
            }
            byte[] buffer = new byte[recordLength];
            int total = readFully(buffer);
            if (total == 0) {
                return null;
            }
            if (total < recordLength) {
                Arrays.fill(buffer, total, recordLength, (byte) ' ');
            }
            if (isBlank(buffer)) {
                return null;
            }
            currentKey = relativeKey;
            return buffer;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read relative file: " + path, e);
        }
    }

    private int readFully(byte[] buffer) throws IOException {
        int total = 0;
        while (total < buffer.length) {
            int read = file.read(buffer, total, buffer.length - total);
            if (read < 0) {
                break;
            }
            total += read;
        }
        return total;
    }

    private int slotSize() {
        return varying ? 8 + recordLength : recordLength;
    }

    private long slotPosition(int relativeKey) {
        return (long) (relativeKey - 1) * slotSize();
    }

    private int recordCount() throws IOException {
        return (int) ((file.length() + slotSize() - 1) / slotSize());
    }

    private static int readLittleEndian(byte[] buffer) {
        long value = 0;
        for (int index = 7; index >= 0; index--) {
            value = (value << 8) | (buffer[index] & 0xFF);
        }
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    private static void writeLittleEndian(byte[] buffer, int value) {
        long length = value;
        for (int index = 0; index < 8; index++) {
            buffer[index] = (byte) (length >>> (index * 8));
        }
    }

    public int currentKey() {
        return currentKey;
    }

    public byte[] readPrevious() {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        for (int key = currentKey - 1; key >= 1; key--) {
            byte[] record = read(key);
            if (record != null && (varying || !isBlank(record))) {
                return record;
            }
        }
        return null;
    }

    public enum StartComparison {
        EQUAL,
        GREATER,
        GREATER_OR_EQUAL,
        LESS,
        LESS_OR_EQUAL
    }

    public boolean start(int relativeKey, StartComparison comparison) {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        int last;
        try {
            last = recordCount();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read relative file: " + path, e);
        }
        int found = -1;
        switch (comparison) {
            case EQUAL -> {
                if (relativeKey >= 1 && relativeKey <= last
                        && hasRecord(relativeKey)) {
                    found = relativeKey;
                }
            }
            case GREATER -> {
                for (int key = Math.max(relativeKey + 1, 1); key <= last; key++) {
                    if (hasRecord(key)) {
                        found = key;
                        break;
                    }
                }
            }
            case GREATER_OR_EQUAL -> {
                for (int key = Math.max(relativeKey, 1); key <= last; key++) {
                    if (hasRecord(key)) {
                        found = key;
                        break;
                    }
                }
            }
            case LESS -> {
                for (int key = Math.min(relativeKey - 1, last); key >= 1; key--) {
                    if (hasRecord(key)) {
                        found = key;
                        break;
                    }
                }
            }
            case LESS_OR_EQUAL -> {
                for (int key = Math.min(relativeKey, last); key >= 1; key--) {
                    if (hasRecord(key)) {
                        found = key;
                        break;
                    }
                }
            }
        }
        if (found < 0) {
            return false;
        }
        currentKey = found - 1;
        return true;
    }

    public byte[] readNext() {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        int last;
        try {
            last = recordCount();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read relative file: " + path, e);
        }
        for (int key = Math.max(currentKey + 1, 1); key <= last; key++) {
            if (key > relativeKeyLimit) {
                lastReadStatus = "14";
                return null;
            }
            byte[] record = read(key);
            if (record != null && (varying || !isBlank(record))) {
                lastReadStatus = "00";
                return record;
            }
        }
        lastReadStatus = "10";
        return null;
    }

    private boolean hasRecord(int relativeKey) {
        byte[] record = read(relativeKey);
        return record != null && (varying || !isBlank(record));
    }

    private static boolean isBlank(byte[] record) {
        for (byte value : record) {
            if (value != ' ' && value != 0) {
                return false;
            }
        }
        return true;
    }

    public boolean write(int relativeKey, byte[] record) {
        if (hasRecord(relativeKey)) {
            return false;
        }
        writeExistingOrNew(relativeKey, record);
        currentKey = relativeKey;
        return true;
    }

    /** Writes at the next relative record number for sequential access. */
    public boolean writeSequential(byte[] record) {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        int relativeKey = currentKey + 1;
        if (relativeKey > relativeKeyLimit) {
            return false;
        }
        if (hasRecord(relativeKey)) {
            return false;
        }
        writeExistingOrNew(relativeKey, record);
        currentKey = relativeKey;
        return true;
    }

    /** Rewrites the record most recently read or written. */
    public boolean rewriteSequential(byte[] record) {
        if (currentKey < 1) {
            return false;
        }
        return rewrite(currentKey, record);
    }

    /** Deletes the record most recently read or written. */
    public boolean deleteSequential() {
        if (currentKey < 1) {
            return false;
        }
        return delete(currentKey);
    }

    public boolean rewrite(int relativeKey, byte[] record) {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        if (relativeKey < 1) {
            return false;
        }
        long position = slotPosition(relativeKey);
        try {
            if (position >= file.length()) {
                return false;
            }
            if (varying) {
                if (!hasRecord(relativeKey)) {
                    return false;
                }
            } else {
                file.seek(position);
                byte[] existing = new byte[recordLength];
                int total = readFully(existing);
                if (total == 0 || isBlank(existing)) {
                    return false;
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read relative file: " + path, e);
        }
        writeExistingOrNew(relativeKey, record);
        return true;
    }

    private void writeExistingOrNew(int relativeKey, byte[] record) {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        if (relativeKey < 1) {
            throw new IllegalArgumentException("Relative key must be >= 1");
        }
        if (varying && (record.length < varyingMin || record.length > recordLength)) {
            throw new IllegalArgumentException(
                    "Relative record length is out of range: " + record.length);
        }
        byte[] buffer = new byte[recordLength];
        Arrays.fill(buffer, (byte) ' ');
        System.arraycopy(record, 0, buffer, 0, Math.min(record.length, recordLength));
        long position = slotPosition(relativeKey);
        try {
            file.seek(position);
            if (varying) {
                byte[] header = new byte[8];
                writeLittleEndian(header, Math.min(record.length, recordLength));
                file.write(header);
            }
            file.write(buffer);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write relative file: " + path, e);
        }
    }

    public boolean delete(int relativeKey) {
        if (file == null) {
            throw new IllegalStateException("File is not open: " + path);
        }
        if (relativeKey < 1) {
            return false;
        }
        if (!hasRecord(relativeKey)) {
            return false;
        }
        try {
            file.seek(slotPosition(relativeKey));
            if (varying) {
                file.write(new byte[8]);
            } else {
                byte[] blank = new byte[recordLength];
                Arrays.fill(blank, (byte) ' ');
                file.write(blank);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write relative file: " + path, e);
        }
        return true;
    }

    public Path path() {
        return path;
    }

    public void lock() {
        this.locked = true;
    }

    public boolean locked() {
        return locked;
    }

    public int recordLength() {
        return recordLength;
    }

    @Override
    public void close() {
        if (file == null) {
            return;
        }
        try {
            file.close();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot close relative file: " + path, e);
        } finally {
            file = null;
        }
    }

    private void createParentDirectories() {
        Path parent = path.toAbsolutePath().getParent();
        if (parent == null) {
            return;
        }
        try {
            Files.createDirectories(parent);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create directory: " + parent, e);
        }
    }
}
