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
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Objects;

/**
 * Sequential file support for fixed-length and line-sequential organizations.
 *
 * <p>Records are raw bytes; the charset is applied by the COBOL fields that view the record.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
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
    private static final int BUFFER_SIZE = 64 * 1024;

    private OutputStream output;
    private FileChannel update;
    private FileChannel reading;
    private boolean inputOpen;
    private final byte[] buffer = new byte[BUFFER_SIZE];
    private long bufferStart;
    private int bufferLimit;
    private long nextOffset;
    private long currentIndex = -1;
    private int lastRecordIndex = -1;
    private long lastOffset = -1;
    private int lastLength;
    private Offsets offsets;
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
                startReading(null);
                return CobolFileStatus.OPTIONAL_NOT_PRESENT;
            }
            startReading(FileChannel.open(path, StandardOpenOption.READ));
            return CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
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
            update = FileChannel.open(
                    path,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            startReading(update);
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
     * Starts reading records from the channel ({@code null} for an absent optional file). Records
     * are read through a buffer one at a time, so files of any size can be read.
     */
    private void startReading(FileChannel channel) {
        reading = channel;
        inputOpen = true;
        nextOffset = 0;
        currentIndex = -1;
        lastRecordIndex = -1;
        lastOffset = -1;
        lastLength = 0;
        offsets = null;
        bufferStart = 0;
        bufferLimit = 0;
    }

    /** A record read at a file position, with the position of its data and of the next record. */
    private record Item(byte[] record, long dataOffset, int dataLength, long end) {
    }

    /** Reads the record that starts at {@code start}, or returns {@code null} at the end of the file. */
    private Item readAt(long start) throws IOException {
        if (reading == null) {
            return null;
        }
        if (varying) {
            byte[] header = bytes(start, 2);
            if (header.length < 2) {
                return null;
            }
            int length = ((header[0] & 0xFF) << 8) | (header[1] & 0xFF);
            byte[] record = bytes(start + 2, length);
            if (record.length < length) {
                return null;
            }
            return new Item(record, start + 2, length, start + 2 + length);
        }
        if (lineSequential) {
            if (byteAt(start) < 0) {
                return null;
            }
            java.io.ByteArrayOutputStream line = new java.io.ByteArrayOutputStream();
            long position = start;
            int value = byteAt(position);
            while (value >= 0 && value != '\n') {
                line.write(value);
                position++;
                value = byteAt(position);
            }
            long end = value < 0 ? position : position + 1;
            byte[] bytes = line.toByteArray();
            int lineEnd = bytes.length > 0 && bytes[bytes.length - 1] == '\r' ? bytes.length - 1 : bytes.length;
            return new Item(lineRecord(bytes, 0, lineEnd), start, (int) (end - start), end);
        }
        if (recordLength == 0) {
            return null;
        }
        byte[] data = bytes(start, recordLength);
        if (data.length == 0) {
            return null;
        }
        byte[] record = new byte[recordLength];
        Arrays.fill(record, (byte) ' ');
        System.arraycopy(data, 0, record, 0, data.length);
        return new Item(record, start, recordLength, start + recordLength);
    }

    /** The byte at a file position, or -1 at the end of the file. */
    private int byteAt(long position) throws IOException {
        if (position < bufferStart || position >= bufferStart + bufferLimit) {
            if (!fill(position)) {
                return -1;
            }
        }
        return buffer[(int) (position - bufferStart)] & 0xFF;
    }

    /** Up to {@code length} bytes from a file position; fewer at the end of the file. */
    private byte[] bytes(long position, int length) throws IOException {
        byte[] result = new byte[length];
        int copied = 0;
        while (copied < length) {
            long at = position + copied;
            if (at < bufferStart || at >= bufferStart + bufferLimit) {
                if (!fill(at)) {
                    break;
                }
            }
            int offset = (int) (at - bufferStart);
            int count = Math.min(length - copied, bufferLimit - offset);
            System.arraycopy(buffer, offset, result, copied, count);
            copied += count;
        }
        return copied == length ? result : Arrays.copyOf(result, copied);
    }

    private boolean fill(long position) throws IOException {
        java.nio.ByteBuffer target = java.nio.ByteBuffer.wrap(buffer);
        bufferStart = position;
        bufferLimit = 0;
        while (target.hasRemaining()) {
            int count = reading.read(target, position + target.position());
            if (count < 0) {
                break;
            }
            if (count == 0 && target.position() > 0) {
                break;
            }
        }
        bufferLimit = target.position();
        return bufferLimit > 0;
    }

    /**
     * Reads one record. Returns {@code null} at end of file.
     */
    public byte[] read() {
        requireReading();
        try {
            Item item = readAt(nextOffset);
            if (item == null) {
                return null;
            }
            currentIndex++;
            if (offsets != null && currentIndex == offsets.size()) {
                offsets.add(nextOffset);
            }
            accept(item);
            return item.record();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read file: " + path, e);
        }
    }

    /**
     * Reads the record before the last record returned by {@link #read()}.
     */
    public byte[] readPrevious() {
        requireReading();
        if (currentIndex <= 0) {
            return null;
        }
        try {
            long target = currentIndex - 1;
            Item item = readAt(startOf(target));
            if (item == null) {
                return null;
            }
            currentIndex = target;
            accept(item);
            return item.record();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read file: " + path, e);
        }
    }

    private void accept(Item item) {
        lastRecordIndex = (int) Math.min(Integer.MAX_VALUE, currentIndex);
        lastOffset = item.dataOffset();
        lastLength = item.dataLength();
        nextOffset = item.end();
    }

    /**
     * The file position of record {@code index}. Fixed-length records are computed; for other
     * formats the record positions are collected the first time they are needed.
     */
    private long startOf(long index) throws IOException {
        if (!varying && !lineSequential) {
            return index * recordLength;
        }
        if (offsets == null) {
            offsets = new Offsets();
        }
        while (offsets.size() <= index) {
            long start = 0;
            if (offsets.size() > 0) {
                Item last = readAt(offsets.get(offsets.size() - 1));
                start = last == null ? nextOffset : last.end();
            }
            offsets.add(start);
        }
        return offsets.get(index);
    }

    private void requireReading() {
        if (!inputOpen) {
            throw new IllegalStateException("File is not open for input: " + path);
        }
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
        int length = varying ? lastLength : recordLength;
        byte[] buffer = new byte[length];
        Arrays.fill(buffer, (byte) ' ');
        System.arraycopy(record, 0, buffer, 0, Math.min(record.length, length));
        try {
            java.nio.ByteBuffer bytes = java.nio.ByteBuffer.wrap(buffer);
            while (bytes.hasRemaining()) {
                update.write(bytes, lastOffset + bytes.position());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot rewrite file: " + path, e);
        }
        bufferLimit = 0;
    }

    /** Record positions as a growable array of longs. */
    private static final class Offsets {
        private long[] values = new long[1024];
        private int size;

        int size() {
            return size;
        }

        long get(long index) {
            return values[(int) index];
        }

        void add(long value) {
            if (size == values.length) {
                values = Arrays.copyOf(values, values.length * 2);
            }
            values[size++] = value;
        }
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
     * Writes one line with BEFORE/AFTER ADVANCING spacing. AFTER ADVANCING moves the paper
     * first and then prints the record; BEFORE ADVANCING prints the record first. Every record
     * ends a line, so {@code n} lines of spacing add {@code n - 1} empty lines, and PAGE adds a
     * line with a form feed.
     *
     * @param record the record
     * @param lines the lines to advance
     * @param before true for BEFORE ADVANCING, false for AFTER ADVANCING
     * @param page true for ADVANCING PAGE
     */
    public void writeAdvancing(byte[] record, int lines, boolean before, boolean page) {
        Objects.requireNonNull(record, "record");
        if (lineSequential) {
            if (before) {
                writeLine(record);
                advance(lines, page);
            } else {
                advance(lines, page);
                writeLine(record);
            }
            return;
        }
        if (output == null) {
            throw new IllegalStateException("File is not open for output: " + path);
        }
        try {
            if (before) {
                writeFixed(record);
                advanceFixed(lines, page);
            } else {
                advanceFixed(lines, page);
                writeFixed(record);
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
        return output != null || update != null || inputOpen;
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
        closeQuietly(output);
        if (reading != update) {
            closeQuietly(reading);
        }
        closeQuietly(update);
        output = null;
        update = null;
        reading = null;
        inputOpen = false;
        offsets = null;
        bufferLimit = 0;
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
