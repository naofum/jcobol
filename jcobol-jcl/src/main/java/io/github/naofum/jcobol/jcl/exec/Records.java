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
package io.github.naofum.jcobol.jcl.exec;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Reads and writes records in the local forms of the MVS record formats.
 *
 * <ul>
 *   <li>{@code F}, {@code FB}: fixed-length records without separators.</li>
 *   <li>{@code V}, {@code VB}: records with a 2-byte big-endian length prefix (the JCOBOL
 *       variable format, not the MVS 4-byte RDW).</li>
 *   <li>No format: text lines.</li>
 * </ul>
 *
 * <p>{@link #open} and {@link #create} stream records one at a time, so datasets of any size
 * can be processed; {@link #read} and {@link #write} are for small data such as control
 * statements.
 */
public final class Records {

    private static final byte[] LINE_SEPARATOR =
            System.lineSeparator().getBytes(StandardCharsets.US_ASCII);
    private static final int BUFFER = 64 * 1024;
    private static final int MAX_VARIABLE = 0xFFFF;

    private Records() {
    }

    /** A source of records, read one at a time. */
    public interface Reader extends AutoCloseable {

        /**
         * The next record, or {@code null} at the end.
         *
         * @return the record bytes, or {@code null}
         * @throws IOException if the record cannot be read
         */
        byte[] next() throws IOException;

        @Override
        void close() throws IOException;
    }

    /** A destination of records, written one at a time. */
    public interface Writer extends AutoCloseable {

        /**
         * Writes one record.
         *
         * @param record the record bytes
         * @throws IOException if the record cannot be written
         */
        void write(byte[] record) throws IOException;

        @Override
        void close() throws IOException;
    }

    /**
     * The record format family: {@code 'F'}, {@code 'V'}, or {@code 'L'} for text lines.
     * A fixed format without a record length is read as text lines.
     *
     * @param recordFormat {@code RECFM}, or {@code null}
     * @param recordLength {@code LRECL}, or 0
     * @return the family
     */
    public static char family(String recordFormat, int recordLength) {
        if (recordFormat != null) {
            String format = recordFormat.toUpperCase(Locale.ROOT);
            if (format.startsWith("F") && recordLength > 0) {
                return 'F';
            }
            if (format.startsWith("V")) {
                return 'V';
            }
        }
        return 'L';
    }

    /**
     * Opens a file for reading records; a missing file has no records.
     *
     * @param path the file
     * @param recordFormat {@code RECFM}, or {@code null}
     * @param recordLength {@code LRECL}, or 0
     * @return the reader
     * @throws IOException if the file cannot be opened
     */
    public static Reader open(Path path, String recordFormat, int recordLength) throws IOException {
        if (!Files.exists(path)) {
            return empty();
        }
        InputStream in = new BufferedInputStream(Files.newInputStream(path), BUFFER);
        return switch (family(recordFormat, recordLength)) {
            case 'F' -> new FixedReader(in, recordLength);
            case 'V' -> new VariableReader(in);
            default -> new LineReader(in);
        };
    }

    /**
     * Opens the records of a DD statement: none for {@code DUMMY}.
     *
     * @param dd the allocated DD statement
     * @return the reader
     * @throws IOException if the file cannot be opened
     */
    public static Reader open(AllocatedDd dd) throws IOException {
        if (dd.dummy()) {
            return empty();
        }
        return open(dd.path(), dd.recordFormat(), dd.recordLength());
    }

    /**
     * A reader without records.
     *
     * @return the reader
     */
    public static Reader empty() {
        return new Reader() {
            @Override
            public byte[] next() {
                return null;
            }

            @Override
            public void close() {
            }
        };
    }

    /**
     * Creates (or, with {@code append}, extends) a file for writing records. Fixed-length records
     * are padded with spaces or truncated to the record length.
     *
     * @param path the file
     * @param recordFormat {@code RECFM}, or {@code null}
     * @param recordLength {@code LRECL}, or 0
     * @param append true to add records to the end of an existing file
     * @return the writer
     * @throws IOException if the file cannot be opened
     */
    public static Writer create(Path path, String recordFormat, int recordLength, boolean append)
            throws IOException {
        OutputStream out = new BufferedOutputStream(Files.newOutputStream(path,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING), BUFFER);
        char family = family(recordFormat, recordLength);
        return new Writer() {
            @Override
            public void write(byte[] record) throws IOException {
                switch (family) {
                    case 'F' -> out.write(fixed(record, recordLength));
                    case 'V' -> {
                        int length = Math.min(record.length, MAX_VARIABLE);
                        out.write(length >> 8);
                        out.write(length & 0xFF);
                        out.write(record, 0, length);
                    }
                    default -> {
                        out.write(record);
                        out.write(LINE_SEPARATOR);
                    }
                }
            }

            @Override
            public void close() throws IOException {
                out.close();
            }
        };
    }

    /**
     * Copies every record of a reader to a writer; returns the number of records.
     *
     * @param reader the source of records
     * @param writer the destination of records
     * @return the number of records copied
     * @throws IOException if a record cannot be read or written
     */
    public static long copy(Reader reader, Writer writer) throws IOException {
        long count = 0;
        for (byte[] record = reader.next(); record != null; record = reader.next()) {
            writer.write(record);
            count++;
        }
        return count;
    }

    /**
     * All records of a small file, such as control statements.
     *
     * @param path the file; a missing file has no records
     * @param recordFormat {@code RECFM}, or {@code null}
     * @param recordLength {@code LRECL}, or 0
     * @return the records
     * @throws IOException if the file cannot be read
     */
    public static List<byte[]> read(Path path, String recordFormat, int recordLength)
            throws IOException {
        List<byte[]> records = new ArrayList<>();
        try (Reader reader = open(path, recordFormat, recordLength)) {
            for (byte[] record = reader.next(); record != null; record = reader.next()) {
                records.add(record);
            }
        }
        return records;
    }

    /**
     * Writes all records of a small file.
     *
     * @param path the file
     * @param records the records
     * @param recordFormat {@code RECFM}, or {@code null}
     * @param recordLength {@code LRECL}, or 0
     * @param append true to add records to the end of an existing file
     * @throws IOException if the file cannot be written
     */
    public static void write(
            Path path, List<byte[]> records, String recordFormat, int recordLength, boolean append)
            throws IOException {
        try (Writer writer = create(path, recordFormat, recordLength, append)) {
            for (byte[] record : records) {
                writer.write(record);
            }
        }
    }

    /**
     * A record padded with spaces or truncated to {@code length} bytes.
     *
     * @param record the record bytes
     * @param length the record length
     * @return the record itself when it already has that length, otherwise a copy
     */
    public static byte[] fixed(byte[] record, int length) {
        if (record.length == length) {
            return record;
        }
        byte[] result = Arrays.copyOf(record, length);
        if (record.length < length) {
            Arrays.fill(result, record.length, length, (byte) ' ');
        }
        return result;
    }

    /**
     * A record without trailing spaces.
     *
     * @param record the record bytes
     * @return the record itself when it has no trailing spaces, otherwise a copy
     */
    public static byte[] stripTrailing(byte[] record) {
        int end = record.length;
        while (end > 0 && record[end - 1] == ' ') {
            end--;
        }
        return end == record.length ? record : Arrays.copyOf(record, end);
    }

    private static final class FixedReader implements Reader {
        private final InputStream in;
        private final int length;

        FixedReader(InputStream in, int length) {
            this.in = in;
            this.length = length;
        }

        @Override
        public byte[] next() throws IOException {
            byte[] record = in.readNBytes(length);
            if (record.length == 0) {
                return null;
            }
            return fixed(record, length);
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    private static final class VariableReader implements Reader {
        private final InputStream in;

        VariableReader(InputStream in) {
            this.in = in;
        }

        @Override
        public byte[] next() throws IOException {
            int high = in.read();
            int low = high < 0 ? -1 : in.read();
            if (low < 0) {
                return null;
            }
            return in.readNBytes((high << 8) | low);
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    private static final class LineReader implements Reader {
        private final InputStream in;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        LineReader(InputStream in) {
            this.in = in;
        }

        @Override
        public byte[] next() throws IOException {
            line.reset();
            int value = in.read();
            if (value < 0) {
                return null;
            }
            while (value >= 0 && value != '\n') {
                line.write(value);
                value = in.read();
            }
            byte[] bytes = line.toByteArray();
            if (bytes.length > 0 && bytes[bytes.length - 1] == '\r') {
                return Arrays.copyOf(bytes, bytes.length - 1);
            }
            return bytes;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
