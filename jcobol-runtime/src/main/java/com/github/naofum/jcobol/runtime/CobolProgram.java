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

/**
 * Java-facing contract implemented by every generated COBOL program.
 */
public interface CobolProgram extends AutoCloseable {

    void run();

    /**
     * The value of the program's RETURN-CODE special register after a call.
     */
    default int returnCode() {
        return 0;
    }

    /**
     * Runs this program as a CALL target. Subprograms with a LINKAGE SECTION override this method
     * to bind arguments to their linkage storage.
     */
    default void run(CobolCall call) {
        run();
    }

    /**
     * Runs a GLOBAL declarative owned by this program on behalf of a contained program.
     * Returns true when a matching declarative was found.
     */
    default boolean invokeGlobalDeclarative(String file, String mode) {
        return false;
    }

    void set(String fieldName, Object value);

    Object get(String fieldName);

    byte[] getBytes(String fieldName);

    void setBytes(String fieldName, byte[] value);

    <T> T call(String entryPoint, Object... args);

    @Override
    default void close() {
    }
}
