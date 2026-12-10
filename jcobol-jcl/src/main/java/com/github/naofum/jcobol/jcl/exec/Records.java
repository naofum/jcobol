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
package com.github.naofum.jcobol.jcl.exec;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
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
 */
public final class Records {

    private static final byte[] LINE_SEPARATOR =
            System.lineSeparator().getBytes(StandardCharsets.US_ASCII);

    private Records() {
    }

    /** The record format family: {@code 'F'}, {@code 'V'}, or {@code 'L'} for text lines. */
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

    public static List<byte[]> read(Path path, String recordFormat, int recordLength)
            throws IOException {
        byte[] data = Files.exists(path) ? Files.readAllBytes(path) : new byte[0];
        List<byte[]> records = new ArrayList<>();
        switch (family(recordFormat, recordLength)) {
            case 'F' -> {
                for (int offset = 0; offset < data.length; offset += recordLength) {
                    records.add(fixed(
                            Arrays.copyOfRange(data, offset,
                                    Math.min(data.length, offset + recordLength)),
                            recordLength));
                }
            }
            case 'V' -> {
                int offset = 0;
                while (offset + 2 <= data.length) {
                    int length = ((data[offset] & 0xFF) << 8) | (data[offset + 1] & 0xFF);
                    offset += 2;
                    int end = Math.min(data.length, offset + length);
                    records.add(Arrays.copyOfRange(data, offset, end));
                    offset = end;
                }
            }
            default -> {
                int start = 0;
                while (start < data.length) {
                    int end = start;
                    while (end < data.length && data[end] != '\n') {
                        end++;
                    }
                    int lineEnd = end > start && data[end - 1] == '\r' ? end - 1 : end;
                    records.add(Arrays.copyOfRange(data, start, lineEnd));
                    start = end + 1;
                }
            }
        }
        return records;
    }

    public static void write(
            Path path, List<byte[]> records, String recordFormat, int recordLength, boolean append)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        char family = family(recordFormat, recordLength);
        for (byte[] record : records) {
            switch (family) {
                case 'F' -> out.write(fixed(record, recordLength));
                case 'V' -> {
                    int length = Math.min(record.length, 0xFFFF);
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
        Files.write(path, out.toByteArray(),
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
                append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING);
    }

    /** A record padded with spaces or truncated to {@code length} bytes. */
    public static byte[] fixed(byte[] record, int length) {
        byte[] result = Arrays.copyOf(record, length);
        if (record.length < length) {
            Arrays.fill(result, record.length, length, (byte) ' ');
        }
        return result;
    }

    /** A record without trailing spaces. */
    public static byte[] stripTrailing(byte[] record) {
        int end = record.length;
        while (end > 0 && record[end - 1] == ' ') {
            end--;
        }
        return end == record.length ? record : Arrays.copyOf(record, end);
    }
}
