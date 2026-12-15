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

/**
 * Java-facing contract implemented by every generated COBOL program.
 */
public interface CobolProgram extends AutoCloseable {

    /** Runs the program from the start of its PROCEDURE DIVISION. */
    void run();

    /**
     * The value of the program's RETURN-CODE special register after a call.
     *
     * @return the RETURN-CODE value; 0 by default
     */
    default int returnCode() {
        return 0;
    }

    /**
     * Runs this program as a CALL target. Subprograms with a LINKAGE SECTION override this method
     * to bind arguments to their linkage storage.
     *
     * @param call the CALL invocation with its arguments
     */
    default void run(CobolCall call) {
        run();
    }

    /**
     * Runs a GLOBAL declarative owned by this program on behalf of a contained program.
     * Returns true when a matching declarative was found.
     *
     * <p>Internal: used by generated programs (see {@link Internal}).
     *
     * @param file the COBOL file name whose operation failed
     * @param mode the file's open mode name, such as {@code INPUT}, or an empty string
     * @return {@code true} when a matching declarative was found and run
     */
    @Internal
    default boolean invokeGlobalDeclarative(String file, String mode) {
        return false;
    }

    /**
     * Sets a data item from a Java value.
     *
     * @param fieldName COBOL data name
     * @param value new value, converted to the item's format
     */
    void set(String fieldName, Object value);

    /**
     * Returns a data item as a Java value.
     *
     * @param fieldName COBOL data name
     * @return the item's value converted to a Java object
     */
    Object get(String fieldName);

    /**
     * Returns the raw storage bytes of a data item.
     *
     * @param fieldName COBOL data name
     * @return the item's bytes
     */
    byte[] getBytes(String fieldName);

    /**
     * Sets the raw storage bytes of a data item.
     *
     * @param fieldName COBOL data name
     * @param value new bytes of the item
     */
    void setBytes(String fieldName, byte[] value);

    /**
     * Calls an entry point of this program with Java arguments.
     *
     * @param <T> the result type
     * @param entryPoint entry point name
     * @param args call arguments
     * @return the result of the call
     * @throws UnsupportedOperationException if the program does not support this kind of call
     */
    <T> T call(String entryPoint, Object... args);

    /** Releases resources held by the program, such as open files. Does nothing by default. */
    @Override
    default void close() {
    }
}
