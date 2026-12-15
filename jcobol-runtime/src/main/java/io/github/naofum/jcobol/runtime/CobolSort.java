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

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.PriorityQueue;

/**
 * SORT and MERGE for fixed-length records.
 *
 * <p>Records are kept in memory up to a limit (system property {@code jcobol.sort.memory}, such
 * as {@code 256M}; default 64 MiB or a quarter of the maximum heap, whichever is smaller).
 * Beyond it, sorted runs are written to work files in {@code jcobol.sort.work} (default: the
 * system temporary directory) and merged into one sorted work file, so any number of records
 * can be sorted. The sort is stable: records with equal keys keep the order in which they were
 * released, which also gives MERGE its order for equal keys (the order of the USING files).
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolSort {

    /** System property with the memory for records in a sort. */
    public static final String MEMORY_PROPERTY = "jcobol.sort.memory";

    /** System property with the directory for sort work files. */
    public static final String WORK_PROPERTY = "jcobol.sort.work";

    private static final long DEFAULT_MEMORY = 64L * 1024 * 1024;
    private static final int RECORD_OVERHEAD = 32;
    private static final int FAN_IN = 64;
    private static final int BUFFER = 64 * 1024;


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
        Work work = work(input.recordLength(), keys);
        load(work, input);
        sort(work);
        store(work, output);
        work.discard();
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
        Work work = work(inputs.get(0).recordLength(), keys);
        mergeWork(work, inputs);
        sort(work);
        store(work, output);
        work.discard();
    }

    /**
     * Work area of a SORT or MERGE: records released by an input procedure or loaded from USING
     * files, returned in order to an output procedure or stored in GIVING files.
     */
    public static final class Work {

        private final int recordLength;
        private final Key[] keys;
        private final Comparator<byte[]> order;
        private final long memory;
        private List<byte[]> records = new ArrayList<>();
        private long used;
        private final List<Path> runs = new ArrayList<>();
        private Path sorted;
        private int cursor;
        private InputStream returning;

        private Work(int recordLength, Key[] keys) {
            this.recordLength = recordLength;
            this.keys = keys;
            this.order = comparator(keys);
            this.memory = memoryLimit();
        }

        private void add(byte[] record) {
            records.add(record);
            used += record.length + RECORD_OVERHEAD;
            if (used >= memory) {
                records.sort(order);
                runs.add(writeRun(records));
                records = new ArrayList<>();
                used = 0;
            }
        }

        private void sort() {
            records.sort(order);
            cursor = 0;
            closeReturning();
            if (runs.isEmpty()) {
                return;
            }
            if (!records.isEmpty()) {
                runs.add(writeRun(records));
            }
            records = new ArrayList<>();
            used = 0;
            List<Path> current = new ArrayList<>(runs);
            runs.clear();
            while (current.size() > FAN_IN) {
                List<Path> next = new ArrayList<>();
                for (int start = 0; start < current.size(); start += FAN_IN) {
                    List<Path> group = current.subList(start, Math.min(current.size(), start + FAN_IN));
                    next.add(mergeRuns(group));
                }
                current = next;
            }
            sorted = mergeRuns(current);
        }

        private byte[] next() {
            if (sorted == null) {
                return cursor < records.size() ? records.get(cursor++) : null;
            }
            try {
                if (returning == null) {
                    returning = new BufferedInputStream(Files.newInputStream(sorted), BUFFER);
                }
                byte[] record = returning.readNBytes(recordLength);
                return record.length == recordLength ? record : null;
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read sort work file: " + sorted, e);
            }
        }

        /** Every sorted record from the start, for GIVING files. */
        private void forEach(java.util.function.Consumer<byte[]> action) {
            if (sorted == null) {
                records.forEach(action);
                return;
            }
            try (InputStream in = new BufferedInputStream(Files.newInputStream(sorted), BUFFER)) {
                for (byte[] record = in.readNBytes(recordLength); record.length == recordLength;
                        record = in.readNBytes(recordLength)) {
                    action.accept(record);
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read sort work file: " + sorted, e);
            }
        }

        private Path writeRun(List<byte[]> chunk) {
            Path run = createWorkFile();
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(run), BUFFER)) {
                for (byte[] record : chunk) {
                    out.write(record);
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot write sort work file: " + run, e);
            }
            return run;
        }

        /** Merges sorted runs into one; equal records come from the earlier run first. */
        private Path mergeRuns(List<Path> group) {
            record Head(byte[] record, int index) {
            }
            Path merged = createWorkFile();
            List<InputStream> inputs = new ArrayList<>();
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(merged), BUFFER)) {
                PriorityQueue<Head> heads = new PriorityQueue<>(Math.max(1, group.size()),
                        Comparator.<Head, byte[]>comparing(Head::record, order).thenComparingInt(Head::index));
                for (int index = 0; index < group.size(); index++) {
                    InputStream in = new BufferedInputStream(Files.newInputStream(group.get(index)), BUFFER);
                    inputs.add(in);
                    byte[] record = in.readNBytes(recordLength);
                    if (record.length == recordLength) {
                        heads.add(new Head(record, index));
                    }
                }
                for (Head head = heads.poll(); head != null; head = heads.poll()) {
                    out.write(head.record());
                    byte[] record = inputs.get(head.index()).readNBytes(recordLength);
                    if (record.length == recordLength) {
                        heads.add(new Head(record, head.index()));
                    }
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot merge sort work files", e);
            } finally {
                for (InputStream in : inputs) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                        // The work file is deleted next.
                    }
                }
                for (Path run : group) {
                    deleteQuietly(run);
                }
            }
            return merged;
        }

        private void closeReturning() {
            if (returning != null) {
                try {
                    returning.close();
                } catch (IOException ignored) {
                    // Only a read stream.
                }
                returning = null;
            }
        }

        /** Deletes the work files. */
        private void discard() {
            closeReturning();
            for (Path run : runs) {
                deleteQuietly(run);
            }
            runs.clear();
            if (sorted != null) {
                deleteQuietly(sorted);
                sorted = null;
            }
            records = new ArrayList<>();
        }
    }

    public static Work work(int recordLength, Key... keys) {
        if (recordLength < 1) {
            throw new IllegalArgumentException("SORT record length must be positive");
        }
        validateKeys(recordLength, keys);
        return new Work(recordLength, Arrays.copyOf(keys, keys.length));
    }

    /**
     * Ends a SORT or MERGE: deletes its work files. Work files left by a statement that did not
     * reach its end (for example STOP RUN in an output procedure) are deleted at JVM exit.
     */
    public static void end(Work work) {
        if (work != null) {
            work.discard();
        }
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
        work.add(fixed);
    }

    public static void sort(Work work) {
        Objects.requireNonNull(work, "work");
        work.sort();
    }

    public static byte[] next(Work work) {
        if (work == null) {
            throw new IllegalStateException(
                    "RETURN is only valid during a SORT output procedure");
        }
        return work.next();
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
            work.forEach(output::write);
        } finally {
            output.close();
        }
    }

    /** The memory for records in a sort. */
    static long memoryLimit() {
        String value = System.getProperty(MEMORY_PROPERTY, "").strip().toUpperCase(Locale.ROOT);
        long fallback = Math.min(DEFAULT_MEMORY, Runtime.getRuntime().maxMemory() / 4);
        if (value.isEmpty()) {
            return fallback;
        }
        long unit = switch (value.charAt(value.length() - 1)) {
            case 'K' -> 1024L;
            case 'M' -> 1024L * 1024;
            case 'G' -> 1024L * 1024 * 1024;
            default -> 1;
        };
        String digits = unit == 1 ? value : value.substring(0, value.length() - 1);
        try {
            return Math.max(1, Long.parseLong(digits.strip()) * unit);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static Path createWorkFile() {
        try {
            String directory = System.getProperty(WORK_PROPERTY);
            Path file;
            if (directory == null || directory.isBlank()) {
                file = Files.createTempFile("jcobol-sort", ".tmp");
            } else {
                Files.createDirectories(Path.of(directory));
                file = Files.createTempFile(Path.of(directory), "jcobol-sort", ".tmp");
            }
            file.toFile().deleteOnExit();
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create sort work file", e);
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // Removed at JVM exit.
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
