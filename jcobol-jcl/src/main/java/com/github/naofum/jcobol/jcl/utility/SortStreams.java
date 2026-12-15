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
package com.github.naofum.jcobol.jcl.utility;

import com.github.naofum.jcobol.jcl.exec.Records;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * Record streams for SORT: an external merge sort that keeps at most a given number of bytes
 * of records in memory and writes sorted runs to work files, and a stable k-way merge.
 */
final class SortStreams {

    /** Estimated memory per record in addition to its bytes (array header and list slot). */
    static final int RECORD_OVERHEAD = 32;

    /** Runs merged in one pass; more runs are merged in several passes. */
    static final int FAN_IN = 64;

    private static final int BUFFER = 64 * 1024;

    private SortStreams() {
    }

    /** A stream of records. */
    interface Source extends Records.Reader {
    }

    /** Records held in memory. */
    static Source of(List<byte[]> records) {
        Iterator<byte[]> iterator = records.iterator();
        return new Source() {
            @Override
            public byte[] next() {
                return iterator.hasNext() ? iterator.next() : null;
            }

            @Override
            public void close() {
            }
        };
    }

    /** The result of a sort: the sorted records and the number of work files used. */
    record Sorted(Source source, int workFiles) {
    }

    /**
     * Sorts a stream stably. Records are collected until {@code memory} bytes are used, then
     * sorted and written to a work file in {@code work}; the work files are merged at the end.
     * The work files are deleted when the returned source is closed.
     */
    static Sorted sort(Source input, Comparator<byte[]> order, long memory, Path work) throws IOException {
        List<byte[]> chunk = new ArrayList<>();
        List<Path> runs = new ArrayList<>();
        long used = 0;
        try (input) {
            for (byte[] record = input.next(); record != null; record = input.next()) {
                chunk.add(record);
                used += record.length + RECORD_OVERHEAD;
                if (used >= memory) {
                    runs.add(spill(chunk, order, work));
                    chunk = new ArrayList<>();
                    used = 0;
                }
            }
        } catch (IOException | RuntimeException e) {
            delete(runs);
            throw e;
        }
        chunk.sort(order);
        if (runs.isEmpty()) {
            return new Sorted(of(chunk), 0);
        }
        if (!chunk.isEmpty()) {
            runs.add(write(chunk, work));
        }
        int workFiles = runs.size();
        List<Path> all = new ArrayList<>(runs);
        while (runs.size() > FAN_IN) {
            List<Path> next = new ArrayList<>();
            for (int start = 0; start < runs.size(); start += FAN_IN) {
                List<Path> group = runs.subList(start, Math.min(runs.size(), start + FAN_IN));
                Path merged = Files.createTempFile(work, "sortrun", ".tmp");
                all.add(merged);
                try (Source source = merge(open(group), order);
                        DataOutputStream out = output(merged)) {
                    for (byte[] record = source.next(); record != null; record = source.next()) {
                        out.writeInt(record.length);
                        out.write(record);
                    }
                }
                next.add(merged);
                workFiles++;
            }
            runs = next;
        }
        Source merged = merge(open(runs), order);
        return new Sorted(new Source() {
            @Override
            public byte[] next() throws IOException {
                return merged.next();
            }

            @Override
            public void close() throws IOException {
                try {
                    merged.close();
                } finally {
                    delete(all);
                }
            }
        }, workFiles);
    }

    /**
     * Merges sorted sources. Equal records come from the earlier source first, so the merge of
     * stable runs is stable. The sources are closed with the result.
     */
    static Source merge(List<Source> sources, Comparator<byte[]> order) throws IOException {
        record Head(byte[] record, int index) {
        }
        PriorityQueue<Head> heads = new PriorityQueue<>(Math.max(1, sources.size()),
                Comparator.<Head, byte[]>comparing(Head::record, order).thenComparingInt(Head::index));
        try {
            for (int index = 0; index < sources.size(); index++) {
                byte[] record = sources.get(index).next();
                if (record != null) {
                    heads.add(new Head(record, index));
                }
            }
        } catch (IOException | RuntimeException e) {
            closeAll(sources);
            throw e;
        }
        return new Source() {
            @Override
            public byte[] next() throws IOException {
                Head head = heads.poll();
                if (head == null) {
                    return null;
                }
                byte[] following = sources.get(head.index()).next();
                if (following != null) {
                    heads.add(new Head(following, head.index()));
                }
                return head.record();
            }

            @Override
            public void close() throws IOException {
                closeAll(sources);
            }
        };
    }

    private static Path spill(List<byte[]> chunk, Comparator<byte[]> order, Path work) throws IOException {
        chunk.sort(order);
        return write(chunk, work);
    }

    private static Path write(List<byte[]> records, Path work) throws IOException {
        Path run = Files.createTempFile(work, "sortrun", ".tmp");
        try (DataOutputStream out = output(run)) {
            for (byte[] record : records) {
                out.writeInt(record.length);
                out.write(record);
            }
        }
        return run;
    }

    private static DataOutputStream output(Path path) throws IOException {
        return new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(path), BUFFER));
    }

    private static List<Source> open(List<Path> runs) throws IOException {
        List<Source> sources = new ArrayList<>();
        try {
            for (Path run : runs) {
                DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(run), BUFFER));
                sources.add(new Source() {
                    @Override
                    public byte[] next() throws IOException {
                        int length;
                        try {
                            length = in.readInt();
                        } catch (EOFException e) {
                            return null;
                        }
                        return in.readNBytes(length);
                    }

                    @Override
                    public void close() throws IOException {
                        in.close();
                    }
                });
            }
        } catch (IOException | RuntimeException e) {
            closeAll(sources);
            throw e;
        }
        return sources;
    }

    private static void closeAll(List<Source> sources) throws IOException {
        IOException failure = null;
        for (Source source : sources) {
            try {
                source.close();
            } catch (IOException e) {
                failure = e;
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static void delete(List<Path> files) throws IOException {
        for (Path file : files) {
            Files.deleteIfExists(file);
        }
    }
}
