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

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Run-unit storage shared by EXTERNAL and GLOBAL data items.
 *
 * <p>Every generated field handle first asks this registry for its storage. The first program
 * that refers to an external item creates the field; later programs reuse the same handle, so
 * writes are visible on both sides. Inside a {@link CobolRunUnit} the storage belongs to the run
 * unit; otherwise one JVM-wide storage is used.</p>
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolExternalStorage {

    /** One storage area. */
    static final class Store {
        private final Map<String, CobolRecord> records = new HashMap<>();
        private final Map<String, CobolField> fields = new HashMap<>();
        private final Map<String, AutoCloseable> files = new HashMap<>();
        private final Set<String> claims = new HashSet<>();

        synchronized void reset() {
            fields.clear();
            records.clear();
            claims.clear();
            for (AutoCloseable file : files.values()) {
                try {
                    file.close();
                } catch (Exception ignored) {
                    // Best effort; the run unit is ending anyway.
                }
            }
            files.clear();
        }
    }

    private static final Store GLOBAL = new Store();

    private CobolExternalStorage() {
    }

    private static Store store() {
        CobolRunUnit unit = CobolRunUnit.current();
        return unit != null ? unit.external : GLOBAL;
    }

    /** Returns the shared record for {@code key}, creating it on first use. */
    public static CobolRecord record(String key, int size) {
        Store store = store();
        synchronized (store) {
            return store.records.computeIfAbsent(key, unused -> new CobolRecord(size));
        }
    }

    /** Returns the shared field for {@code key}, creating it on first use. */
    public static CobolField field(String key, Supplier<CobolField> factory) {
        Store store = store();
        synchronized (store) {
            return store.fields.computeIfAbsent(key, unused -> factory.get());
        }
    }

    /** Returns the shared file for {@code key}, creating it on first use. */
    public static <T extends AutoCloseable> T file(String key, Supplier<T> factory) {
        Store store = store();
        synchronized (store) {
            @SuppressWarnings("unchecked")
            T file = (T) store.files.computeIfAbsent(key, unused -> factory.get());
            return file;
        }
    }

    /** True when the key already exists, used to avoid re-applying VALUE clauses. */
    public static boolean containsField(String key) {
        Store store = store();
        synchronized (store) {
            return store.fields.containsKey(key);
        }
    }

    /**
     * Claims a shared item's VALUE initialization. Only the first program in the run unit
     * applies the initial value.
     */
    public static boolean claim(String key) {
        Store store = store();
        synchronized (store) {
            return store.claims.add(key);
        }
    }

    /** Drops every shared item of the current run unit (or the JVM-wide storage). */
    public static void reset() {
        store().reset();
    }
}
