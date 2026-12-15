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
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A small persistent B+tree with fixed-length byte keys and long values.
 *
 * <p>The tree is stored in a single file. Pages are written through on mutation and the header is
 * updated whenever the root or entry count changes. There is no journal and no crash recovery;
 * callers should be able to rebuild the tree from their data file when it is missing or stale.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class PersistentBPlusTree implements AutoCloseable {

    public record Entry(byte[] key, long value) {

        public Entry {
            Objects.requireNonNull(key, "key");
            key = Arrays.copyOf(key, key.length);
        }
    }

    private static final int MAGIC = 0x4A434254; // JCBT
    private static final int VERSION = 1;
    private static final int HEADER_SIZE = 64;
    private static final int PAGE_HEADER_SIZE = 16;
    private static final int ORDER = 64;

    private final Path path;
    private final int keyLength;
    private final int pageSize;
    private final Map<Long, Page> cache = new HashMap<>();

    private FileChannel channel;
    private long root = -1;
    private long firstLeaf = -1;
    private long nextPageId;
    private long size;
    private long stamp;

    public PersistentBPlusTree(Path path, int keyLength) {
        this.path = Objects.requireNonNull(path, "path");
        if (keyLength < 1 || keyLength > 255) {
            throw new IllegalArgumentException("keyLength must be between 1 and 255");
        }
        this.keyLength = keyLength;
        this.pageSize = PAGE_HEADER_SIZE
                + (ORDER + 1) * keyLength
                + (ORDER + 2) * Long.BYTES;
        try {
            createParentDirectories();
            channel = FileChannel.open(
                    path,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
            if (channel.size() < HEADER_SIZE) {
                initialize();
            } else {
                readHeader();
            }
        } catch (IOException e) {
            closeQuietly();
            throw new UncheckedIOException("Cannot open B+tree: " + path, e);
        } catch (RuntimeException e) {
            closeQuietly();
            throw e;
        }
    }

    public Path path() {
        return path;
    }

    public int keyLength() {
        return keyLength;
    }

    public long size() {
        return size;
    }

    public long stamp() {
        return stamp;
    }

    public void setStamp(long stamp) {
        this.stamp = stamp;
        writeHeader();
    }

    public void clear() {
        cache.clear();
        root = -1;
        firstLeaf = -1;
        nextPageId = 0;
        size = 0;
        stamp = 0;
        try {
            channel.truncate(0);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot truncate B+tree: " + path, e);
        }
        initialize();
    }

    /**
     * Inserts a key. Returns {@code false} when the key already exists.
     */
    public boolean put(byte[] key, long value) {
        checkExactKey(key);
        if (value < 0) {
            throw new IllegalArgumentException("value must be >= 0");
        }
        if (get(key) != null) {
            return false;
        }
        if (root < 0) {
            Page leaf = allocate(true);
            leaf.count = 1;
            leaf.keys[0] = copy(key);
            leaf.values[0] = value;
            writePage(leaf);
            root = leaf.id;
            firstLeaf = leaf.id;
        } else {
            Split split = insert(root, key, value);
            if (split != null) {
                Page newRoot = allocate(false);
                newRoot.count = 1;
                newRoot.keys[0] = split.key();
                newRoot.children[0] = root;
                newRoot.children[1] = split.right();
                writePage(newRoot);
                root = newRoot.id;
            }
        }
        size++;
        writeHeader();
        return true;
    }

    public Long get(byte[] key) {
        checkExactKey(key);
        try (Cursor cursor = cursor(key)) {
            Entry entry = cursor.next();
            if (entry != null && Arrays.equals(entry.key(), key)) {
                return entry.value();
            }
            return null;
        }
    }

    public boolean remove(byte[] key) {
        checkExactKey(key);
        if (root < 0) {
            return false;
        }
        if (!remove(root, key)) {
            return false;
        }
        size--;
        if (size == 0) {
            root = -1;
            firstLeaf = -1;
        }
        writeHeader();
        return true;
    }

    public Entry seek(byte[] key) {
        try (Cursor cursor = cursor(key)) {
            return cursor.next();
        }
    }

    /**
     * Creates a cursor positioned at the first key greater than or equal to {@code from}. The
     * argument may be shorter than the tree key length, in which case it acts as a prefix.
     */
    public Cursor cursor(byte[] from) {
        Objects.requireNonNull(from, "from");
        if (from.length > keyLength) {
            throw new IllegalArgumentException("Cursor key is longer than the tree key");
        }
        if (root < 0) {
            return new Cursor(-1, 0);
        }
        long leafId = findLeaf(from);
        Page leaf = loadPage(leafId);
        return new Cursor(leafId, lowerBound(leaf, from));
    }

    public Cursor cursorFromStart() {
        return cursor(new byte[0]);
    }

    /**
     * Creates a cursor positioned immediately before the first key greater than or equal to
     * {@code from}. {@link ReverseCursor#previous()} returns entries strictly below that point.
     */
    public ReverseCursor reverseCursor(byte[] from) {
        Objects.requireNonNull(from, "from");
        if (from.length > keyLength) {
            throw new IllegalArgumentException("Cursor key is longer than the tree key");
        }
        if (root < 0) {
            return new ReverseCursor(-1, 0, new ArrayDeque<>());
        }
        Deque<PathStep> path = new ArrayDeque<>();
        long pageId = root;
        while (true) {
            Page page = loadPage(pageId);
            if (page.leaf) {
                return new ReverseCursor(pageId, lowerBound(page, from), path);
            }
            int child = 0;
            while (child < page.count && compare(from, page.keys[child]) >= 0) {
                child++;
            }
            path.push(new PathStep(pageId, child));
            pageId = page.children[child];
        }
    }

    @Override
    public void close() {
        if (channel == null || !channel.isOpen()) {
            return;
        }
        try {
            try {
                writeHeader();
                channel.force(false);
            } finally {
                channel.close();
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot close B+tree: " + path, e);
        }
    }

    private void closeQuietly() {
        if (channel == null) {
            return;
        }
        try {
            channel.close();
        } catch (IOException ignored) {
            // The original failure is more useful than a close failure.
        }
    }

    private void initialize() {
        root = -1;
        firstLeaf = -1;
        nextPageId = 0;
        size = 0;
        stamp = 0;
        writeHeader();
    }

    private Split insert(long pageId, byte[] key, long value) {
        Page page = loadPage(pageId);
        if (page.leaf) {
            int position = lowerBound(page, key);
            for (int i = page.count; i > position; i--) {
                page.keys[i] = page.keys[i - 1];
                page.values[i] = page.values[i - 1];
            }
            page.keys[position] = copy(key);
            page.values[position] = value;
            page.count++;
            writePage(page);
            if (page.count <= ORDER) {
                return null;
            }
            return splitLeaf(page);
        }

        int child = 0;
        while (child < page.count && compare(key, page.keys[child]) >= 0) {
            child++;
        }
        Split split = insert(page.children[child], key, value);
        if (split == null) {
            return null;
        }
        for (int i = page.count; i > child; i--) {
            page.keys[i] = page.keys[i - 1];
        }
        for (int i = page.count + 1; i > child + 1; i--) {
            page.children[i] = page.children[i - 1];
        }
        page.keys[child] = split.key();
        page.children[child + 1] = split.right();
        page.count++;
        writePage(page);
        if (page.count <= ORDER) {
            return null;
        }
        return splitInternal(page);
    }

    private Split splitLeaf(Page page) {
        int total = page.count;
        int middle = total / 2;
        Page right = allocate(true);
        right.count = total - middle;
        for (int i = middle; i < total; i++) {
            right.keys[i - middle] = page.keys[i];
            right.values[i - middle] = page.values[i];
        }
        right.next = page.next;
        page.count = middle;
        page.next = right.id;
        writePage(page);
        writePage(right);
        return new Split(copy(right.keys[0]), right.id);
    }

    private Split splitInternal(Page page) {
        int total = page.count;
        int middle = total / 2;
        byte[] promoted = page.keys[middle];
        Page right = allocate(false);
        right.count = total - middle - 1;
        for (int i = middle + 1; i < total; i++) {
            right.keys[i - middle - 1] = page.keys[i];
        }
        for (int i = middle + 1; i <= total; i++) {
            right.children[i - middle - 1] = page.children[i];
        }
        page.count = middle;
        writePage(page);
        writePage(right);
        return new Split(promoted, right.id);
    }

    private boolean remove(long pageId, byte[] key) {
        Page page = loadPage(pageId);
        if (page.leaf) {
            int position = lowerBound(page, key);
            if (position >= page.count || compare(page.keys[position], key) != 0) {
                return false;
            }
            for (int i = position; i < page.count - 1; i++) {
                page.keys[i] = page.keys[i + 1];
                page.values[i] = page.values[i + 1];
            }
            page.keys[page.count - 1] = null;
            page.count--;
            writePage(page);
            return true;
        }
        int child = 0;
        while (child < page.count && compare(key, page.keys[child]) >= 0) {
            child++;
        }
        return remove(page.children[child], key);
    }

    private long findLeaf(byte[] key) {
        long pageId = root;
        while (true) {
            Page page = loadPage(pageId);
            if (page.leaf) {
                return pageId;
            }
            int child = 0;
            while (child < page.count && compare(key, page.keys[child]) >= 0) {
                child++;
            }
            pageId = page.children[child];
        }
    }

    private int lowerBound(Page page, byte[] key) {
        int low = 0;
        int high = page.count;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (compare(page.keys[middle], key) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    private Page allocate(boolean leaf) {
        Page page = new Page(nextPageId++, leaf);
        page.next = -1;
        writePage(page);
        return page;
    }

    private Page loadPage(long pageId) {
        Page cached = cache.get(pageId);
        if (cached != null) {
            return cached;
        }
        ByteBuffer buffer = ByteBuffer.allocate(pageSize);
        readFully(buffer, HEADER_SIZE + pageId * pageSize);
        buffer.flip();
        boolean leaf = buffer.get() == 1;
        int count = buffer.getInt();
        long next = buffer.getLong();
        buffer.position(PAGE_HEADER_SIZE);
        Page page = new Page(pageId, leaf);
        page.count = count;
        page.next = next;
        for (int i = 0; i < count; i++) {
            byte[] key = new byte[keyLength];
            buffer.get(key);
            page.keys[i] = key;
        }
        for (int i = 0; i < count; i++) {
            if (leaf) {
                page.values[i] = buffer.getLong();
            } else {
                page.children[i] = buffer.getLong();
            }
        }
        if (!leaf) {
            page.children[count] = buffer.getLong();
        }
        cache.put(pageId, page);
        return page;
    }

    private void writePage(Page page) {
        ByteBuffer buffer = ByteBuffer.allocate(pageSize);
        buffer.put((byte) (page.leaf ? 1 : 0));
        buffer.putInt(page.count);
        buffer.putLong(page.next);
        buffer.position(PAGE_HEADER_SIZE);
        for (int i = 0; i < page.count; i++) {
            buffer.put(page.keys[i]);
        }
        for (int i = 0; i < page.count; i++) {
            if (page.leaf) {
                buffer.putLong(page.values[i]);
            } else {
                buffer.putLong(page.children[i]);
            }
        }
        if (!page.leaf) {
            buffer.putLong(page.children[page.count]);
        }
        buffer.flip();
        buffer.limit(pageSize);
        writeFully(buffer, HEADER_SIZE + page.id * pageSize);
        cache.put(page.id, page);
    }

    private void readHeader() {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_SIZE);
        readFully(buffer, 0);
        buffer.flip();
        int magic = buffer.getInt();
        int version = buffer.getInt();
        int storedKeyLength = buffer.getInt();
        buffer.getInt(); // order, reserved for future format changes
        if (magic != MAGIC || version != VERSION) {
            throw new IllegalStateException("Not a JCOBOL B+tree index: " + path);
        }
        if (storedKeyLength != keyLength) {
            throw new IllegalStateException(
                    "B+tree key length mismatch: " + path + " (expected " + keyLength
                            + ", found " + storedKeyLength + ")");
        }
        root = buffer.getLong();
        firstLeaf = buffer.getLong();
        nextPageId = buffer.getLong();
        size = buffer.getLong();
        stamp = buffer.getLong();
    }

    private void writeHeader() {
        ByteBuffer buffer = ByteBuffer.allocate(HEADER_SIZE);
        buffer.putInt(MAGIC);
        buffer.putInt(VERSION);
        buffer.putInt(keyLength);
        buffer.putInt(ORDER);
        buffer.putLong(root);
        buffer.putLong(firstLeaf);
        buffer.putLong(nextPageId);
        buffer.putLong(size);
        buffer.putLong(stamp);
        buffer.flip();
        writeFully(buffer, 0);
    }

    private void readFully(ByteBuffer buffer, long position) {
        try {
            while (buffer.hasRemaining()) {
                int read = channel.read(buffer, position + buffer.position());
                if (read < 0) {
                    throw new IOException("Unexpected end of B+tree file");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read B+tree: " + path, e);
        }
    }

    private void writeFully(ByteBuffer buffer, long position) {
        try {
            while (buffer.hasRemaining()) {
                int written = channel.write(buffer, position + buffer.position());
                if (written < 0) {
                    throw new IOException("Cannot write B+tree file");
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write B+tree: " + path, e);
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

    private void checkExactKey(byte[] key) {
        Objects.requireNonNull(key, "key");
        if (key.length != keyLength) {
            throw new IllegalArgumentException(
                    "Key length must be " + keyLength + ": " + key.length);
        }
    }

    private static byte[] copy(byte[] value) {
        return Arrays.copyOf(value, value.length);
    }

    private static int compare(byte[] left, byte[] right) {
        int limit = Math.min(left.length, right.length);
        for (int i = 0; i < limit; i++) {
            int comparison = Integer.compare(left[i] & 0xFF, right[i] & 0xFF);
            if (comparison != 0) {
                return comparison;
            }
        }
        return Integer.compare(left.length, right.length);
    }

    private record Split(byte[] key, long right) {
    }

    private record PathStep(long pageId, int childIndex) {
    }

    private static final class Page {

        private final long id;
        private final boolean leaf;
        private int count;
        private long next;
        private final byte[][] keys = new byte[ORDER + 1][];
        private final long[] values = new long[ORDER + 1];
        private final long[] children = new long[ORDER + 2];

        private Page(long id, boolean leaf) {
            this.id = id;
            this.leaf = leaf;
        }
    }

    /**
     * A forward cursor over the tree. It is not invalidated by tree mutations; callers should
     * create a new cursor after modifying the tree.
     */
    public final class Cursor implements AutoCloseable {

        private long pageId;
        private int index;

        private Cursor(long pageId, int index) {
            this.pageId = pageId;
            this.index = index;
        }

        public Entry next() {
            if (pageId < 0) {
                return null;
            }
            Page page = loadPage(pageId);
            while (true) {
                if (index < page.count) {
                    Entry entry = new Entry(page.keys[index], page.values[index]);
                    index++;
                    return entry;
                }
                if (page.next < 0) {
                    pageId = -1;
                    return null;
                }
                pageId = page.next;
                page = loadPage(pageId);
                index = 0;
            }
        }

        @Override
        public void close() {
            pageId = -1;
        }
    }

    /**
     * A backward cursor. Tree mutations invalidate the cursor; callers should recreate it.
     */
    public final class ReverseCursor implements AutoCloseable {

        private long pageId;
        private int index;
        private final Deque<PathStep> path;

        private ReverseCursor(long pageId, int index, Deque<PathStep> path) {
            this.pageId = pageId;
            this.index = index;
            this.path = path;
        }

        public Entry previous() {
            while (pageId >= 0) {
                Page page = loadPage(pageId);
                if (index > 0) {
                    index--;
                    return new Entry(page.keys[index], page.values[index]);
                }
                if (path.isEmpty()) {
                    pageId = -1;
                    return null;
                }
                PathStep step = path.pop();
                if (step.childIndex() <= 0) {
                    continue;
                }
                Page parent = loadPage(step.pageId());
                int child = step.childIndex() - 1;
                if (child > 0) {
                    path.push(new PathStep(step.pageId(), child));
                }
                pageId = parent.children[child];
                while (true) {
                    Page current = loadPage(pageId);
                    if (current.leaf) {
                        index = current.count;
                        break;
                    }
                    path.push(new PathStep(pageId, current.count));
                    pageId = current.children[current.count];
                }
            }
            return null;
        }

        @Override
        public void close() {
            pageId = -1;
            path.clear();
        }
    }
}
