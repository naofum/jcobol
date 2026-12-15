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
package io.github.naofum.jcobol.runtime.cics;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/** In-memory session store for tests and single-JVM deployments. */
public final class InMemoryCicsSessionStore implements CicsSessionStore {

    private final ConcurrentMap<String, CicsSession> sessions =
            new ConcurrentHashMap<>();

    /** Creates an empty store. */
    public InMemoryCicsSessionStore() {
    }

    @Override
    public CicsSession get(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return new CicsSession();
        }
        return sessions.computeIfAbsent(sessionId, key -> new CicsSession());
    }

    @Override
    public void save(String sessionId, CicsSession session) {
        if (sessionId != null && !sessionId.isBlank() && session != null) {
            sessions.put(sessionId, session);
        }
    }

    /** Removes all stored sessions. */
    public void clear() {
        sessions.clear();
    }
}
