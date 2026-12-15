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
 * Raised when a COBOL {@code CALL} target cannot be resolved or invoked. Generated code maps this
 * exception to {@code ON EXCEPTION}.
 */
public final class CobolCallException extends RuntimeException {

    /**
     * Creates an exception.
     *
     * @param message detail message
     */
    public CobolCallException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a cause.
     *
     * @param message detail message
     * @param cause underlying cause
     */
    public CobolCallException(String message, Throwable cause) {
        super(message, cause);
    }
}
