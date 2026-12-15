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

/** Stores CICS session state for pseudo-conversational transactions. */
public interface CicsSessionStore {

    /**
     * Returns the session for the given identifier.
     *
     * @param sessionId session identifier; may be {@code null} or blank
     * @return the stored session, or a new empty session when none is stored
     */
    CicsSession get(String sessionId);

    /**
     * Stores the session under the given identifier.
     *
     * @param sessionId session identifier; implementations ignore {@code null} or blank values
     * @param session session to store
     */
    void save(String sessionId, CicsSession session);
}
