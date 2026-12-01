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
 * writes are visible on both sides.</p>
 */
public final class CobolExternalStorage {

    private static final Map<String, CobolRecord> RECORDS = new HashMap<>();
    private static final Map<String, CobolField> FIELDS = new HashMap<>();
    private static final Map<String, AutoCloseable> FILES = new HashMap<>();
    private static final Set<String> CLAIMS = new HashSet<>();

    private CobolExternalStorage() {
    }

    /** Returns the shared record for {@code key}, creating it on first use. */
    public static synchronized CobolRecord record(String key, int size) {
        return RECORDS.computeIfAbsent(key, unused -> new CobolRecord(size));
    }

    /** Returns the shared field for {@code key}, creating it on first use. */
    public static synchronized CobolField field(
            String key, Supplier<CobolField> factory) {
        return FIELDS.computeIfAbsent(key, unused -> factory.get());
    }

    /** Returns the shared file for {@code key}, creating it on first use. */
    public static synchronized <T extends AutoCloseable> T file(
            String key, Supplier<T> factory) {
        @SuppressWarnings("unchecked")
        T file = (T) FILES.computeIfAbsent(key, unused -> factory.get());
        return file;
    }

    /** True when the key already exists, used to avoid re-applying VALUE clauses. */
    public static synchronized boolean containsField(String key) {
        return FIELDS.containsKey(key);
    }

    /**
     * Claims a shared item's VALUE initialization. Only the first program in the run unit
     * applies the initial value.
     */
    public static synchronized boolean claim(String key) {
        return CLAIMS.add(key);
    }

    /** Drops every shared item. Used by tests that run several run units in one JVM. */
    public static synchronized void reset() {
        FIELDS.clear();
        RECORDS.clear();
        CLAIMS.clear();
        for (AutoCloseable file : FILES.values()) {
            try {
                file.close();
            } catch (Exception ignored) {
                // Best effort; the run unit is ending anyway.
            }
        }
        FILES.clear();
    }
}
