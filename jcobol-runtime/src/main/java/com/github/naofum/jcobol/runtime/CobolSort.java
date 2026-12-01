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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * In-memory SORT/MERGE for fixed-length sequential files.
 */
public final class CobolSort {

    public record Key(int offset, int length, boolean ascending, CobolField field) {

        public Key {
            if (offset < 0 || length < 1) {
                throw new IllegalArgumentException("Invalid sort key range");
            }
        }

        public Key(int offset, int length, boolean ascending) {
            this(offset, length, ascending, null);
        }
    }

    private CobolSort() {
    }

    public static void sort(
            CobolSequentialFile input, CobolSequentialFile output, Key... keys) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(output, "output");
        validateKeys(input.recordLength(), keys);
        List<byte[]> records = readAll(List.of(input));
        records.sort(comparator(keys));
        writeAll(output, records);
    }

    public static void merge(
            List<CobolSequentialFile> inputs, CobolSequentialFile output, Key... keys) {
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(output, "output");
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("MERGE requires at least one input file");
        }
        for (CobolSequentialFile input : inputs) {
            validateKeys(input.recordLength(), keys);
        }
        List<byte[]> records = readAll(inputs);
        records.sort(comparator(keys));
        writeAll(output, records);
    }

    private static List<byte[]> readAll(List<CobolSequentialFile> inputs) {
        List<byte[]> records = new ArrayList<>();
        for (CobolSequentialFile input : inputs) {
            input.openInput();
            try {
                byte[] record;
                while ((record = input.read()) != null) {
                    records.add(record);
                }
            } finally {
                input.close();
            }
        }
        return records;
    }

    private static void writeAll(CobolSequentialFile output, List<byte[]> records) {
        output.openOutput();
        try {
            for (byte[] record : records) {
                output.write(record);
            }
        } finally {
            output.close();
        }
    }

    /**
     * In-memory work area used by SORT INPUT/OUTPUT PROCEDURE with RELEASE / RETURN.
     */
    public static final class Work {

        private final int recordLength;
        private final Key[] keys;
        private final List<byte[]> records = new ArrayList<>();
        private int cursor;

        private Work(int recordLength, Key[] keys) {
            this.recordLength = recordLength;
            this.keys = keys;
        }
    }

    public static Work work(int recordLength, Key... keys) {
        if (recordLength < 1) {
            throw new IllegalArgumentException("SORT record length must be positive");
        }
        validateKeys(recordLength, keys);
        return new Work(recordLength, Arrays.copyOf(keys, keys.length));
    }

    public static void release(Work work, byte[] record) {
        if (work == null) {
            throw new IllegalStateException(
                    "RELEASE is only valid during a SORT input procedure");
        }
        Objects.requireNonNull(record, "record");
        byte[] fixed = new byte[work.recordLength];
        Arrays.fill(fixed, (byte) ' ');
        System.arraycopy(record, 0, fixed, 0, Math.min(record.length, fixed.length));
        work.records.add(fixed);
    }

    public static void sort(Work work) {
        Objects.requireNonNull(work, "work");
        work.records.sort(comparator(work.keys));
        work.cursor = 0;
    }

    public static byte[] next(Work work) {
        if (work == null) {
            throw new IllegalStateException(
                    "RETURN is only valid during a SORT output procedure");
        }
        if (work.cursor >= work.records.size()) {
            return null;
        }
        return work.records.get(work.cursor++);
    }

    public static void load(Work work, CobolSequentialFile input) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(input, "input");
        String status = input.openInput();
        if (!status.startsWith("0")) {
            throw new CobolFileException(input.path().toString(), status);
        }
        try {
            byte[] record;
            while ((record = input.read()) != null) {
                release(work, record);
            }
        } finally {
            input.close();
        }
    }

    public static void mergeWork(Work work, List<CobolSequentialFile> inputs) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(inputs, "inputs");
        for (CobolSequentialFile input : inputs) {
            load(work, input);
        }
    }

    public static void store(Work work, CobolSequentialFile output) {
        Objects.requireNonNull(work, "work");
        Objects.requireNonNull(output, "output");
        String status = output.openOutput();
        if (!status.startsWith("0")) {
            throw new CobolFileException(output.path().toString(), status);
        }
        try {
            for (byte[] record : work.records) {
                output.write(record);
            }
        } finally {
            output.close();
        }
    }

    private static Comparator<byte[]> comparator(Key[] keys) {
        return (left, right) -> {
            for (Key key : keys) {
                int comparison;
                if (key.field() != null && key.field().isNumeric()) {
                    comparison = key.field()
                            .decodeDecimal(left, key.offset(), key.length())
                            .compareTo(key.field()
                                    .decodeDecimal(right, key.offset(), key.length()));
                } else {
                    comparison = compareBytes(
                            left, right, key.offset(), key.length());
                }
                if (comparison != 0) {
                    return key.ascending() ? comparison : -comparison;
                }
            }
            return 0;
        };
    }

    private static int compareBytes(byte[] left, byte[] right, int offset, int length) {
        for (int i = 0; i < length; i++) {
            int leftByte = left[offset + i] & 0xFF;
            int rightByte = right[offset + i] & 0xFF;
            if (leftByte != rightByte) {
                return Integer.compare(leftByte, rightByte);
            }
        }
        return 0;
    }

    private static void validateKeys(int recordLength, Key[] keys) {
        if (keys.length == 0) {
            throw new IllegalArgumentException("At least one sort key is required");
        }
        for (Key key : keys) {
            if (key.offset() + key.length() > recordLength) {
                throw new IllegalArgumentException("Sort key is outside the record: " + key);
            }
        }
    }
}
