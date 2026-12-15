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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * INDEXED file support backed by a slot data file and persistent B+tree indexes.
 *
 * <p>Every record occupies a fixed-size slot. The primary key and each alternate key have a
 * separate B+tree whose values are slot numbers. Alternate keys with duplicates store
 * {@code key || slot} so that equal keys keep insertion order. Indexes are rebuilt from the data
 * file when they are missing or their stamp does not match the data file length.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolIndexedFile implements AutoCloseable {

    public record AlternateKey(int offset, int length, boolean duplicates) {

        public AlternateKey {
            if (offset < 0 || length < 1) {
                throw new IllegalArgumentException("Invalid alternate key range");
            }
        }
    }

    private record KeyInfo(
            int offset, int length, boolean duplicates, int treeKeyLength, Path indexPath) {
    }

    private final Path path;
    private final int recordLength;
    private final List<KeyInfo> keys = new ArrayList<>();
    private final List<PersistentBPlusTree> trees = new ArrayList<>();
    private final IndexedFileJournal journal;

    private FileChannel data;
    private long dataLength;
    private int activeKey;
    private PersistentBPlusTree.Cursor activeCursor;
    private PersistentBPlusTree.ReverseCursor reverseCursor;
    private boolean open;
    private boolean optional;
    private boolean locked;
    private boolean transactionOpen;
    private byte[] lastReadPrimary;
    private byte[] lastWrittenPrimary;
    private byte[] resumePrimary;
    private boolean resumeSkip;
    private long duplicateSequence;
    private final Map<String, Long> duplicateKeys = new HashMap<>();

    public CobolIndexedFile(
            String path, int recordLength, int keyOffset, int keyLength) {
        this(path, recordLength, keyOffset, keyLength, new AlternateKey[0]);
    }

    public CobolIndexedFile(
            String path,
            int recordLength,
            int keyOffset,
            int keyLength,
            AlternateKey... alternates) {
        this.path = Path.of(Objects.requireNonNull(path, "path"));
        if (recordLength < 1) {
            throw new IllegalArgumentException("recordLength must be >= 1");
        }
        validateKey(keyOffset, keyLength, recordLength, "primary");
        keys.add(new KeyInfo(
                keyOffset, keyLength, false, keyLength, Path.of(path + ".idx")));
        Objects.requireNonNull(alternates, "alternates");
        for (int i = 0; i < alternates.length; i++) {
            AlternateKey alternate = Objects.requireNonNull(alternates[i], "alternate");
            validateKey(alternate.offset(), alternate.length(), recordLength, "alternate");
            int treeKeyLength = alternate.length() + (alternate.duplicates() ? Long.BYTES : 0);
            keys.add(new KeyInfo(
                    alternate.offset(),
                    alternate.length(),
                    alternate.duplicates(),
                    treeKeyLength,
                    Path.of(path + ".alt" + (i + 1) + ".idx")));
        }
        this.recordLength = recordLength;
        this.journal = new IndexedFileJournal(
                IndexedFileJournal.pathFor(this.path), recordLength);
    }

    public CobolIndexedFile asOptional() {
        this.optional = true;
        return this;
    }

    public boolean isOpen() {
        return open;
    }

    public String openInput() {
        return openExisting(true);
    }

    public String openOutput() {
        if (locked) {
            return "38";
        }
        try {
            close();
            lastReadPrimary = null;
            lastWrittenPrimary = null;
            resumePrimary = null;
            resumeSkip = false;
            createParentDirectories();
            data = FileChannel.open(
                    path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING);
            dataLength = 0;
            journal.clear();
            transactionOpen = false;
            trees.clear();
            duplicateKeys.clear();
            duplicateSequence = 0;
            for (KeyInfo key : keys) {
                try {
                    Files.deleteIfExists(key.indexPath());
                } catch (IOException e) {
                    throw new UncheckedIOException(
                            "Cannot remove indexed tree: " + key.indexPath(), e);
                }
                PersistentBPlusTree tree = new PersistentBPlusTree(
                        key.indexPath(), key.treeKeyLength());
                tree.clear();
                tree.setStamp(0);
                trees.add(tree);
            }
            activeKey = 0;
            activeCursor = null;
            reverseCursor = null;
            open = true;
            return CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    public String openExtend() {
        return openExisting(false);
    }

    public String openIO() {
        return openExisting(true);
    }

    private void closeAfterFailure() {
        try {
            close();
        } catch (RuntimeException ignored) {
            // Keep the status from the failed open.
        }
    }

    /**
     * Reads the first record with the supplied primary key, or {@code null} when absent.
     */
    public byte[] read(byte[] keyBytes) {
        return read(0, keyBytes);
    }

    /**
     * Reads the first record with the supplied key using key index 0 (primary) or an alternate
     * index. A subsequent {@link #readNext()} continues in the same key order.
     */
    public byte[] read(int keyIndex, byte[] keyBytes) {
        requireOpen();
        KeyInfo key = keyInfo(keyIndex);
        PersistentBPlusTree tree = trees.get(keyIndex);
        PersistentBPlusTree.Cursor cursor = tree.cursor(keyBytes);
        PersistentBPlusTree.Entry entry = cursor.next();
        activeKey = keyIndex;
        activeCursor = cursor;
        if (entry == null || !prefixMatches(entry.key(), keyBytes)) {
            reverseCursor = null;
            return null;
        }
        reverseCursor = tree.reverseCursor(entry.key());
        byte[] record = readSlot(entry.value());
        if (record != null) {
            lastReadPrimary = keyBytes(record, 0);
        }
        return record;
    }

    public byte[] readNext() {
        requireOpen();
        if (activeCursor == null) {
            if (resumePrimary != null) {
                activeCursor = trees.get(activeKey).cursor(resumePrimary);
                if (resumeSkip) {
                    activeCursor.next();
                }
                resumePrimary = null;
                resumeSkip = false;
            } else {
                activeCursor = trees.get(activeKey).cursorFromStart();
            }
        }
        while (true) {
            PersistentBPlusTree.Entry entry = activeCursor.next();
            if (entry == null) {
                return null;
            }
            byte[] record = readSlot(entry.value());
            if (record != null) {
                reverseCursor = trees.get(activeKey).reverseCursor(entry.key());
                lastReadPrimary = keyBytes(record, 0);
                return record;
            }
        }
    }

    public byte[] readPrevious() {
        requireOpen();
        if (reverseCursor == null) {
            return null;
        }
        while (true) {
            PersistentBPlusTree.Entry entry = reverseCursor.previous();
            if (entry == null) {
                return null;
            }
            byte[] record = readSlot(entry.value());
            if (record != null) {
                activeCursor = trees.get(activeKey).cursor(entry.key());
                activeCursor.next();
                lastReadPrimary = keyBytes(record, 0);
                return record;
            }
        }
    }

    public enum StartComparison {
        EQUAL,
        GREATER,
        GREATER_OR_EQUAL,
        LESS,
        LESS_OR_EQUAL
    }

    public boolean start(byte[] keyBytes, boolean exact) {
        return start(0, keyBytes, exact ? StartComparison.EQUAL : StartComparison.GREATER_OR_EQUAL);
    }

    public boolean start(int keyIndex, byte[] keyBytes, boolean exact) {
        return start(keyIndex, keyBytes,
                exact ? StartComparison.EQUAL : StartComparison.GREATER_OR_EQUAL);
    }

    public boolean start(int keyIndex, byte[] keyBytes, StartComparison comparison) {
        requireOpen();
        keyInfo(keyIndex);
        PersistentBPlusTree tree = trees.get(keyIndex);
        PersistentBPlusTree.Entry best = null;
        boolean done = false;
        try (PersistentBPlusTree.Cursor scan = tree.cursorFromStart()) {
            PersistentBPlusTree.Entry entry;
            while (!done && (entry = scan.next()) != null) {
                int cmp = comparePrefix(entry.key(), keyBytes);
                switch (comparison) {
                    case EQUAL -> {
                        if (cmp == 0 && best == null) {
                            best = entry;
                        } else if (cmp > 0) {
                            done = true;
                        }
                    }
                    case GREATER -> {
                        if (cmp > 0) {
                            best = entry;
                            done = true;
                        }
                    }
                    case GREATER_OR_EQUAL -> {
                        if (cmp >= 0) {
                            best = entry;
                            done = true;
                        }
                    }
                    case LESS -> {
                        if (cmp >= 0) {
                            done = true;
                        } else {
                            best = entry;
                        }
                    }
                    case LESS_OR_EQUAL -> {
                        if (cmp > 0) {
                            done = true;
                        } else {
                            best = entry;
                        }
                    }
                }
            }
        }
        if (best == null) {
            return false;
        }
        activeKey = keyIndex;
        resumePrimary = best.key();
        resumeSkip = false;
        activeCursor = null;
        reverseCursor = tree.reverseCursor(best.key());
        return true;
    }

    private static int comparePrefix(byte[] key, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (i >= key.length) {
                return -1;
            }
            int difference = (key[i] & 0xFF) - (prefix[i] & 0xFF);
            if (difference != 0) {
                return difference;
            }
        }
        return 0;
    }

    public boolean write(byte[] record) {
        requireOpen();
        record = normalizeRecord(record);
        byte[] primary = keyBytes(record, 0);
        if (trees.get(0).get(primary) != null) {
            return false;
        }
        for (int i = 1; i < keys.size(); i++) {
            KeyInfo key = keys.get(i);
            if (!key.duplicates() && trees.get(i).get(keyBytes(record, i)) != null) {
                return false;
            }
        }
        long slot = dataLength / recordLength;
        beginTransaction();
        journal.append(IndexedFileJournal.Operation.WRITE, slot, null);
        writeSlot(slot, record);
        dataLength += recordLength;
        indexRecord(slot, record);
        updateStamps();
        resumePrimary = keyBytes(record, activeKey);
        resumeSkip = true;
        activeCursor = null;
        reverseCursor = null;
        return true;
    }

    /** Writes in ascending primary-key order for sequential access. */
    public String writeSequential(byte[] record) {
        requireOpen();
        record = normalizeRecord(record);
        byte[] primary = keyBytes(record, 0);
        if (lastWrittenPrimary != null && compareBytes(primary, lastWrittenPrimary) <= 0) {
            return "21";
        }
        if (!write(record)) {
            return "22";
        }
        lastWrittenPrimary = primary;
        return "00";
    }

    /** Rewrites the last record read; the primary key must not change. */
    public String rewriteSequential(byte[] record) {
        requireOpen();
        record = normalizeRecord(record);
        if (lastReadPrimary == null
                || !java.util.Arrays.equals(keyBytes(record, 0), lastReadPrimary)) {
            return "21";
        }
        return rewrite(record) ? "00" : "22";
    }

    private static int compareBytes(byte[] left, byte[] right) {
        int length = Math.min(left.length, right.length);
        for (int index = 0; index < length; index++) {
            int difference = (left[index] & 0xFF) - (right[index] & 0xFF);
            if (difference != 0) {
                return difference;
            }
        }
        return left.length - right.length;
    }

    public boolean rewrite(byte[] record) {
        requireOpen();
        record = normalizeRecord(record);
        byte[] primary = keyBytes(record, 0);
        Long slot = trees.get(0).get(primary);
        if (slot == null) {
            return false;
        }
        byte[] previous = readSlot(slot);
        if (previous == null) {
            return false;
        }
        for (int i = 1; i < keys.size(); i++) {
            KeyInfo key = keys.get(i);
            if (!key.duplicates()) {
                Long existing = trees.get(i).get(keyBytes(record, i));
                if (existing != null && existing != slot) {
                    return false;
                }
            }
        }
        beginTransaction();
        journal.append(IndexedFileJournal.Operation.WRITE, slot, previous);
        writeSlot(slot, record);
        for (int i = 1; i < keys.size(); i++) {
            removeIndexEntry(i, previous, slot);
            addIndexEntry(i, record, slot);
        }
        byte[] previousActiveKey = keyBytes(previous, activeKey);
        byte[] currentActiveKey = keyBytes(record, activeKey);
        resumePrimary = previousActiveKey;
        resumeSkip = java.util.Arrays.equals(previousActiveKey, currentActiveKey);
        activeCursor = null;
        reverseCursor = null;
        return true;
    }

    public boolean delete(byte[] keyBytes) {
        requireOpen();
        Long slot = trees.get(0).get(keyBytes);
        if (slot == null) {
            return false;
        }
        byte[] record = readSlot(slot);
        if (record == null) {
            return false;
        }
        beginTransaction();
        journal.append(IndexedFileJournal.Operation.DELETE, slot, record);
        for (int i = 1; i < keys.size(); i++) {
            removeIndexEntry(i, record, slot);
        }
        trees.get(0).remove(keyBytes);
        blankSlot(slot);
        resumePrimary = keyBytes(record, activeKey);
        resumeSkip = false;
        activeCursor = null;
        reverseCursor = null;
        return true;
    }

    /**
     * Commits all mutations since the previous commit and removes the journal.
     */
    public void commit() {
        if (!transactionOpen) {
            return;
        }
        journal.clear();
        transactionOpen = false;
    }

    /**
     * Restores all records changed since the transaction began and rebuilds the indexes.
     */
    public void rollback() {
        if (!open) {
            return;
        }
        if (!transactionOpen && journal.exists()) {
            if (recoverJournal()) {
                rebuildIndexes();
            }
            return;
        }
        if (!transactionOpen) {
            return;
        }
        IndexedFileJournal.Transaction transaction = journal.readTransaction();
        if (transaction != null) {
            restoreTransaction(transaction);
        }
        journal.clear();
        transactionOpen = false;
        activeCursor = null;
        reverseCursor = null;
        rebuildIndexes();
    }

    private void beginTransaction() {
        if (transactionOpen) {
            return;
        }
        if (journal.exists()) {
            if (recoverJournal()) {
                rebuildIndexes();
            }
        }
        journal.begin(dataLength);
        transactionOpen = true;
    }

    private void restoreTransaction(IndexedFileJournal.Transaction transaction) {
        List<IndexedFileJournal.Entry> entries = transaction.entries();
        for (int i = entries.size() - 1; i >= 0; i--) {
            IndexedFileJournal.Entry entry = entries.get(i);
            if (entry.previousRecord() != null) {
                writeSlot(entry.slot(), entry.previousRecord());
            } else {
                blankSlot(entry.slot());
            }
        }
        long initialLength = transaction.initialDataLength();
        if (initialLength < dataLength) {
            try {
                data.truncate(initialLength);
                data.force(false);
            } catch (IOException e) {
                throw new UncheckedIOException(
                        "Cannot truncate indexed file during rollback: " + path, e);
            }
        }
        dataLength = initialLength;
    }

    @Override
    public void close() {
        close(true);
    }

    /**
     * Closes the file. When {@code commit} is false, an open transaction is left in the journal so
     * that the next open rolls it back.
     */
    public void close(boolean commit) {
        if (!open) {
            return;
        }
        if (commit) {
            commit();
        } else {
            transactionOpen = false;
        }
        RuntimeException failure = null;
        for (PersistentBPlusTree tree : trees) {
            try {
                tree.close();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        trees.clear();
        try {
            data.force(false);
        } catch (IOException e) {
            UncheckedIOException wrapped =
                    new UncheckedIOException("Cannot close indexed file: " + path, e);
            if (failure == null) {
                failure = wrapped;
            } else {
                failure.addSuppressed(wrapped);
            }
        }
        try {
            data.close();
        } catch (IOException e) {
            UncheckedIOException wrapped =
                    new UncheckedIOException("Cannot close indexed file: " + path, e);
            if (failure == null) {
                failure = wrapped;
            } else {
                failure.addSuppressed(wrapped);
            }
        }
        open = false;
        activeCursor = null;
        reverseCursor = null;
        if (failure != null) {
            throw failure;
        }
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

    public List<Path> indexPaths() {
        List<Path> paths = new ArrayList<>();
        for (KeyInfo key : keys) {
            paths.add(key.indexPath());
        }
        return List.copyOf(paths);
    }

    private String openExisting(boolean requireExisting) {
        if (locked) {
            return "38";
        }
        if (requireExisting && !Files.exists(path) && !optional) {
            return CobolFileStatus.FILE_NOT_FOUND;
        }
        boolean missing = optional && !Files.exists(path);
        try {
            close();
            lastReadPrimary = null;
            lastWrittenPrimary = null;
            resumePrimary = null;
            resumeSkip = false;
            createParentDirectories();
            data = FileChannel.open(
                    path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            long length = data.size();
            dataLength = length - (length % recordLength);
            if (dataLength != length) {
                data.truncate(dataLength);
            }

            boolean replayed = recoverJournal();
            transactionOpen = false;
            boolean rebuild = replayed;
            trees.clear();
            duplicateKeys.clear();
            duplicateSequence = 0;
            for (KeyInfo key : keys) {
                PersistentBPlusTree tree;
                try {
                    tree = new PersistentBPlusTree(key.indexPath(), key.treeKeyLength());
                } catch (IllegalStateException e) {
                    deleteIndexFile(key.indexPath());
                    tree = new PersistentBPlusTree(key.indexPath(), key.treeKeyLength());
                    tree.clear();
                    rebuild = true;
                }
                if (tree.stamp() != dataLength) {
                    rebuild = true;
                }
                trees.add(tree);
            }
            if (rebuild) {
                rebuildIndexes();
            } else {
                loadDuplicateSequences();
            }
            activeKey = 0;
            activeCursor = null;
            reverseCursor = null;
            open = true;
            return missing ? CobolFileStatus.OPTIONAL_NOT_PRESENT : CobolFileStatus.OK;
        } catch (IOException | RuntimeException e) {
            closeAfterFailure();
            return CobolFileStatus.forOpenException(e);
        }
    }

    private boolean recoverJournal() {
        IndexedFileJournal.Transaction transaction = journal.readTransaction();
        if (transaction == null) {
            if (journal.exists()) {
                journal.clear();
            }
            return false;
        }
        restoreTransaction(transaction);
        journal.clear();
        return true;
    }

    private void rebuildIndexes() {
        for (PersistentBPlusTree tree : trees) {
            tree.clear();
        }
        long slots = dataLength / recordLength;
        for (long slot = 0; slot < slots; slot++) {
            byte[] record = readSlot(slot);
            if (record != null) {
                indexRecord(slot, record);
            }
        }
        updateStamps();
    }

    private void indexRecord(long slot, byte[] record) {
        for (int i = 0; i < keys.size(); i++) {
            addIndexEntry(i, record, slot);
        }
    }

    private void addIndexEntry(int keyIndex, byte[] record, long slot) {
        KeyInfo key = keys.get(keyIndex);
        byte[] value = keyBytes(record, keyIndex);
        if (key.duplicates()) {
            long sequence = duplicateSequence++;
            byte[] treeKey = withSequence(value, sequence);
            trees.get(keyIndex).put(treeKey, slot);
            duplicateKeys.put(duplicateKey(keyIndex, slot), sequence);
        } else {
            trees.get(keyIndex).put(value, slot);
        }
    }

    private void removeIndexEntry(int keyIndex, byte[] record, long slot) {
        KeyInfo key = keys.get(keyIndex);
        byte[] value = keyBytes(record, keyIndex);
        if (key.duplicates()) {
            Long sequence = duplicateKeys.remove(duplicateKey(keyIndex, slot));
            if (sequence != null) {
                trees.get(keyIndex).remove(withSequence(value, sequence));
            } else {
                removeDuplicateEntry(keyIndex, value, slot);
            }
        } else {
            trees.get(keyIndex).remove(value);
        }
    }

    private void removeDuplicateEntry(int keyIndex, byte[] value, long slot) {
        PersistentBPlusTree tree = trees.get(keyIndex);
        try (PersistentBPlusTree.Cursor cursor = tree.cursorFromStart()) {
            PersistentBPlusTree.Entry entry;
            while ((entry = cursor.next()) != null) {
                if (entry.value() == slot && prefixMatches(entry.key(), value)) {
                    tree.remove(entry.key());
                    return;
                }
            }
        }
    }

    private static String duplicateKey(int keyIndex, long slot) {
        return keyIndex + ":" + slot;
    }

    private void loadDuplicateSequences() {
        duplicateKeys.clear();
        duplicateSequence = 0;
        for (int keyIndex = 0; keyIndex < keys.size(); keyIndex++) {
            if (!keys.get(keyIndex).duplicates()) {
                continue;
            }
            try (PersistentBPlusTree.Cursor cursor =
                         trees.get(keyIndex).cursorFromStart()) {
                PersistentBPlusTree.Entry entry;
                while ((entry = cursor.next()) != null) {
                    byte[] treeKey = entry.key();
                    if (treeKey.length < Long.BYTES) {
                        continue;
                    }
                    long sequence = ByteBuffer.wrap(
                            treeKey, treeKey.length - Long.BYTES, Long.BYTES).getLong();
                    duplicateKeys.put(duplicateKey(keyIndex, entry.value()), sequence);
                    duplicateSequence = Math.max(duplicateSequence, sequence + 1);
                }
            }
        }
    }

    private byte[] keyBytes(byte[] record, int keyIndex) {
        KeyInfo key = keys.get(keyIndex);
        return Arrays.copyOfRange(record, key.offset(), key.offset() + key.length());
    }

    private static byte[] withSequence(byte[] key, long sequence) {
        byte[] result = Arrays.copyOf(key, key.length + Long.BYTES);
        ByteBuffer.wrap(result, key.length, Long.BYTES).putLong(sequence);
        return result;
    }

    private static boolean prefixMatches(byte[] entryKey, byte[] key) {
        if (entryKey.length < key.length) {
            return false;
        }
        for (int i = 0; i < key.length; i++) {
            if (entryKey[i] != key[i]) {
                return false;
            }
        }
        return true;
    }

    private byte[] readSlot(long slot) {
        long position = slot * recordLength;
        if (position + recordLength > dataLength) {
            return null;
        }
        ByteBuffer buffer = ByteBuffer.allocate(recordLength);
        try {
            while (buffer.hasRemaining()) {
                int read = data.read(buffer, position + buffer.position());
                if (read < 0) {
                    return null;
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read indexed file: " + path, e);
        }
        byte[] record = buffer.array();
        return isBlankRecord(record) ? null : record;
    }

    private void writeSlot(long slot, byte[] record) {
        ByteBuffer buffer = ByteBuffer.allocate(recordLength);
        Arrays.fill(buffer.array(), (byte) ' ');
        buffer.put(record, 0, Math.min(record.length, recordLength));
        writeFully(buffer, slot * recordLength);
    }

    private void blankSlot(long slot) {
        ByteBuffer buffer = ByteBuffer.allocate(recordLength);
        Arrays.fill(buffer.array(), (byte) ' ');
        buffer.position(recordLength);
        writeFully(buffer, slot * recordLength);
    }

    private void writeFully(ByteBuffer buffer, long position) {
        buffer.flip();
        try {
            while (buffer.hasRemaining()) {
                data.write(buffer, position + buffer.position());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write indexed file: " + path, e);
        }
    }

    private void updateStamps() {
        for (PersistentBPlusTree tree : trees) {
            tree.setStamp(dataLength);
        }
    }

    private KeyInfo keyInfo(int keyIndex) {
        if (keyIndex < 0 || keyIndex >= keys.size()) {
            throw new IllegalArgumentException("Unknown key index: " + keyIndex);
        }
        return keys.get(keyIndex);
    }

    private byte[] normalizeRecord(byte[] record) {
        if (record.length == recordLength) {
            return record;
        }
        byte[] buffer = new byte[recordLength];
        Arrays.fill(buffer, (byte) ' ');
        System.arraycopy(record, 0, buffer, 0, Math.min(record.length, recordLength));
        return buffer;
    }

    private boolean isBlankRecord(byte[] record) {
        for (byte value : record) {
            if (value != 0 && value != ' ') {
                return false;
            }
        }
        return true;
    }

    private void requireOpen() {
        if (!open) {
            throw new IllegalStateException("Indexed file is not open: " + path);
        }
    }

    private static void validateKey(int offset, int length, int recordLength, String kind) {
        if (offset < 0 || length < 1 || offset + length > recordLength) {
            throw new IllegalArgumentException("Invalid " + kind + " key range");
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

    private static void deleteIndexFile(Path indexPath) {
        try {
            Files.deleteIfExists(indexPath);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot delete index: " + indexPath, e);
        }
    }
}
