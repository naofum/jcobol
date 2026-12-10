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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Sequential file support for fixed-length and line-sequential organizations.
 *
 * <p>Records are raw bytes; the charset is applied by the COBOL fields that view the record.
 */
public final class CobolSequentialFile implements AutoCloseable {

    private static final byte[] LINE_SEPARATOR =
            System.lineSeparator().getBytes(StandardCharsets.US_ASCII);

    private final Path path;
    private final int recordLength;
    private final boolean lineSequential;
    private final Charset charset;
    private final boolean varying;
    private final int varyingMin;
    private final int varyingMax;
    private boolean optional;
    private InputStream input;
    private OutputStream output;
    private FileChannel update;
    private List<byte[]> inputRecords;
    private int currentIndex = -1;
    private int lastRecordIndex = -1;
    private boolean locked;

    public CobolSequentialFile(String path, int recordLength) {
        this(path, recordLength, false, StandardCharsets.UTF_8);
    }

    public CobolSequentialFile(
            String path, int recordLength, boolean lineSequential, Charset charset) {
        this(path, recordLength, lineSequential, charset, false);
    }

    public CobolSequentialFile(
            String path, int recordLength, boolean lineSequential, Charset charset,
            boolean varying) {
        this(path, recordLength, lineSequential, charset, varying, 0, recordLength);
    }

    public CobolSequentialFile(
            String path, int recordLength, boolean lineSequential, Charset charset,
            boolean varying, int varyingMin, int varyingMax) {
        this.path = Path.of(Objects.requireNonNull(path, "path"));
        if (recordLength < 0) {
            throw new IllegalArgumentException("recordLength must be >= 0");
        }
        this.recordLength = recordLength;
        this.lineSequential = lineSequential;
        this.charset = Objects.requireNonNull(charset, "charset");
        this.varying = varying;
        this.varyingMin = varyingMin;
        this.varyingMax = varyingMax > 0 ? varyingMax : recordLength;
    }

    public CobolSequentialFile asOptional() {
        this.optional = true;
        return this;
    }

    public String openInput() {
        if (locked) {
            return "38";
        }
        try {
            close();
            if (optional && !Files.exists(path)) {
                inputRecords = new ArrayList<>();
                currentIndex = -1;
                lastRecordIndex = -1;
                return CobolFileStatus.OPTIONAL_NOT_PRESENT;
            }
            loadInputRecords();
            currentIndex = -1;
            lastRecordIndex = -1;
            return CobolFileStatus.OK;
        } catch (RuntimeException e) {
            closeQuietlyAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    public String openInputOutput() {
        if (locked) {
            return "38";
        }
        if (lineSequential) {
            throw new IllegalStateException(
                    "OPEN I-O requires a fixed-length sequential file: " + path);
        }
        try {
            close();
            boolean missing = optional && !Files.exists(path);
            if (missing) {
                createParentDirectories();
                Files.createFile(path);
            }
            loadInputRecords();
            update = FileChannel.open(
                    path,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            currentIndex = -1;
            lastRecordIndex = -1;
            return missing ? CobolFileStatus.OPTIONAL_NOT_PRESENT : CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeQuietlyAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    private void closeQuietlyAfterFailure() {
        try {
            close();
        } catch (RuntimeException ignored) {
            // Keep the status from the failed open.
        }
    }

    private void loadInputRecords() {
        try {
            inputRecords = new ArrayList<>();
            if (lineSequential) {
                byte[] data = Files.readAllBytes(path);
                int start = 0;
                while (start < data.length) {
                    int end = start;
                    while (end < data.length && data[end] != '\n') {
                        end++;
                    }
                    int lineEnd = end > start && data[end - 1] == '\r' ? end - 1 : end;
                    inputRecords.add(lineRecord(data, start, lineEnd));
                    start = end + 1;
                }
            } else {
                byte[] data = Files.readAllBytes(path);
                if (varying) {
                    int offset = 0;
                    while (offset + 2 <= data.length) {
                        int length = ((data[offset] & 0xFF) << 8)
                                | (data[offset + 1] & 0xFF);
                        offset += 2;
                        if (length < 0 || offset + length > data.length) {
                            break;
                        }
                        byte[] record = new byte[length];
                        System.arraycopy(data, offset, record, 0, length);
                        inputRecords.add(record);
                        offset += length;
                    }
                } else {
                    for (int offset = 0; offset < data.length; offset += recordLength) {
                        byte[] record = new byte[recordLength];
                        Arrays.fill(record, (byte) ' ');
                        int length = Math.min(recordLength, data.length - offset);
                        System.arraycopy(data, offset, record, 0, length);
                        inputRecords.add(record);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot open input file: " + path, e);
        }
    }

    public String openOutput() {
        if (locked) {
            return "38";
        }
        try {
            close();
            createParentDirectories();
            output = new java.io.BufferedOutputStream(Files.newOutputStream(
                    path,
                    StandardOpenOption.CREATE,
                    CobolRuntime.appendsOutput(path)
                            ? StandardOpenOption.APPEND
                            : StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE));
            return CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeQuietlyAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    public String openExtend() {
        if (locked) {
            return "38";
        }
        try {
            close();
            if (!optional && !Files.exists(path)) {
                return CobolFileStatus.FILE_NOT_FOUND;
            }
            boolean missing = optional && !Files.exists(path);
            createParentDirectories();
            output = new java.io.BufferedOutputStream(Files.newOutputStream(
                    path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND,
                    StandardOpenOption.WRITE));
            return missing ? CobolFileStatus.OPTIONAL_NOT_PRESENT : CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeQuietlyAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    /**
     * Reads one fixed-length record. Returns {@code null} at end of file.
     */
    public byte[] read() {
        if (inputRecords == null) {
            throw new IllegalStateException("File is not open for input: " + path);
        }
        if (currentIndex + 1 >= inputRecords.size()) {
            return null;
        }
        currentIndex++;
        lastRecordIndex = currentIndex;
        return inputRecords.get(currentIndex);
    }

    /**
     * Reads the record before the last record returned by {@link #read()}.
     */
    public byte[] readPrevious() {
        if (inputRecords == null) {
            throw new IllegalStateException("File is not open for input: " + path);
        }
        if (currentIndex <= 0) {
            return null;
        }
        currentIndex--;
        lastRecordIndex = currentIndex;
        return inputRecords.get(currentIndex);
    }

    /**
     * Rewrites the record last returned by {@link #read()} or {@link #readPrevious()}.
     */
    public void rewrite(byte[] record) {
        Objects.requireNonNull(record, "record");
        if (update == null) {
            throw new IllegalStateException("File is not open for I-O: " + path);
        }
        if (lastRecordIndex < 0) {
            throw new IllegalStateException("REWRITE requires a preceding READ: " + path);
        }
        byte[] buffer = new byte[recordLength];
        Arrays.fill(buffer, (byte) ' ');
        System.arraycopy(record, 0, buffer, 0, Math.min(record.length, recordLength));
        try {
            java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(buffer);
            long position = (long) lastRecordIndex * recordLength;
            while (bytes.hasRemaining()) {
                update.write(bytes, position + bytes.position());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot rewrite file: " + path, e);
        }
        inputRecords.set(lastRecordIndex, buffer);
    }

    /**
     * Builds a fixed-length record from one line's bytes. The bytes are kept as is so that
     * undecodable data survives a read; an over-long line is truncated at a character boundary.
     */
    private byte[] lineRecord(byte[] data, int start, int end) {
        int lineLength = end - start;
        if (lineLength <= recordLength) {
            byte[] buffer = new byte[recordLength];
            Arrays.fill(buffer, (byte) ' ');
            System.arraycopy(data, start, buffer, 0, lineLength);
            return buffer;
        }
        return encodeLine(new String(data, start, lineLength, charset));
    }

    private byte[] encodeLine(String line) {
        byte[] buffer = new byte[recordLength];
        Arrays.fill(buffer, (byte) ' ');
        byte[] encoded = encodeUpTo(line, recordLength);
        System.arraycopy(encoded, 0, buffer, 0, Math.min(encoded.length, recordLength));
        return buffer;
    }

    private byte[] encodeUpTo(String value, int maxBytes) {
        StringBuilder accepted = new StringBuilder();
        int used = 0;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            byte[] bytes = new String(Character.toChars(codePoint)).getBytes(charset);
            if (used + bytes.length > maxBytes) {
                break;
            }
            accepted.appendCodePoint(codePoint);
            used += bytes.length;
            i += Character.charCount(codePoint);
        }
        return accepted.toString().getBytes(charset);
    }

    /** Writes with a boundary check for RECORD VARYING files. */
    public String writeChecked(byte[] record) {
        Objects.requireNonNull(record, "record");
        if (varying && (record.length < varyingMin || record.length > varyingMax)) {
            return "44";
        }
        write(record);
        return "00";
    }

    /**
     * Writes one fixed-length record, padding or truncating to the record length.
     */
    public void write(byte[] record) {
        Objects.requireNonNull(record, "record");
        if (lineSequential) {
            writeLine(record);
            return;
        }
        if (output == null) {
            throw new IllegalStateException("File is not open for output: " + path);
        }
        if (varying) {
            int length = Math.min(record.length, recordLength);
            try {
                output.write((length >> 8) & 0xFF);
                output.write(length & 0xFF);
                output.write(record, 0, length);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot write file: " + path, e);
            }
            return;
        }
        byte[] buffer = new byte[recordLength];
        Arrays.fill(buffer, (byte) ' ');
        System.arraycopy(record, 0, buffer, 0, Math.min(record.length, recordLength));
        try {
            output.write(buffer);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write file: " + path, e);
        }
    }

    /**
     * Writes one line with BEFORE/AFTER ADVANCING spacing.
     */
    public void writeAdvancing(byte[] record, int lines, boolean before, boolean page) {
        Objects.requireNonNull(record, "record");
        if (lineSequential) {
            if (before) {
                advance(lines, page);
                writeLine(record);
            } else {
                writeLine(record);
                advance(lines, page);
            }
            return;
        }
        if (output == null) {
            throw new IllegalStateException("File is not open for output: " + path);
        }
        try {
            if (before) {
                advanceFixed(lines, page);
                writeFixed(record);
            } else {
                writeFixed(record);
                advanceFixed(lines, page);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write file: " + path, e);
        }
    }

    private void advanceFixed(int lines, boolean page) throws IOException {
        if (page) {
            output.write('\f');
            output.write('\n');
            return;
        }
        for (int i = 1; i < lines; i++) {
            output.write('\n');
        }
    }

    private void writeFixed(byte[] record) throws IOException {
        int length = Math.min(record.length, recordLength);
        output.write(record, 0, length);
        for (int i = length; i < recordLength; i++) {
            output.write(' ');
        }
        output.write('\n');
    }

    private void advance(int lines, boolean page) {
        if (output == null) {
            throw new IllegalStateException("File is not open for output: " + path);
        }
        try {
            if (page) {
                output.write('\f');
                output.write(LINE_SEPARATOR);
                return;
            }
            for (int i = 1; i < lines; i++) {
                output.write(LINE_SEPARATOR);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write file: " + path, e);
        }
    }

    /**
     * Writes one line-sequential record: the record bytes without trailing spaces, then the
     * platform line separator. Bytes are written unchanged in the file charset.
     */
    private void writeLine(byte[] record) {
        if (output == null) {
            throw new IllegalStateException("File is not open for output: " + path);
        }
        int end = Math.min(record.length, recordLength);
        while (end > 0 && record[end - 1] == ' ') {
            end--;
        }
        try {
            output.write(record, 0, end);
            output.write(LINE_SEPARATOR);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write file: " + path, e);
        }
    }

    public boolean isOpen() {
        return input != null || output != null
                || update != null || inputRecords != null;
    }

    /** CLOSE WITH LOCK prevents any subsequent OPEN of this file. */
    public void lock() {
        this.locked = true;
    }

    public boolean isLocked() {
        return locked;
    }

    public Path path() {
        return path;
    }

    public int recordLength() {
        return recordLength;
    }

    @Override
    public void close() {
        closeQuietly(input);
        closeQuietly(output);
        closeQuietly(update);
        input = null;
        output = null;
        update = null;
        inputRecords = null;
        currentIndex = -1;
        lastRecordIndex = -1;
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

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Exception e) {
            throw new UncheckedIOException(
                    new IOException("Cannot close COBOL file", e));
        }
    }
}
