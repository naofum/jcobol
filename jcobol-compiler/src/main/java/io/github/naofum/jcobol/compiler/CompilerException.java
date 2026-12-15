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
package io.github.naofum.jcobol.compiler;

/**
 * Compilation error with an optional COBOL source position.
 */
public class CompilerException extends RuntimeException {

    /** The COBOL source line, or {@code -1} if unknown. */
    private final int line;
    /** The COBOL source column, or {@code -1} if unknown. */
    private final int column;

    /**
     * Creates an exception without a source position.
     *
     * @param message the error message
     */
    public CompilerException(String message) {
        this(message, -1, -1);
    }

    /**
     * Creates an exception at a source position. A non-negative line is appended to the message.
     *
     * @param message the error message
     * @param line the COBOL source line, or a negative value if unknown
     * @param column the COBOL source column
     */
    public CompilerException(String message, int line, int column) {
        super(format(message, line, column));
        this.line = line;
        this.column = column;
    }

    /**
     * Creates an exception without a source position, caused by another exception.
     *
     * @param message the error message
     * @param cause the underlying cause
     */
    public CompilerException(String message, Throwable cause) {
        super(message, cause);
        this.line = -1;
        this.column = -1;
    }

    /**
     * Returns the COBOL source line.
     *
     * @return the line, or {@code -1} if unknown
     */
    public int line() {
        return line;
    }

    /**
     * Returns the COBOL source column.
     *
     * @return the column, or {@code -1} if unknown
     */
    public int column() {
        return column;
    }

    private static String format(String message, int line, int column) {
        if (line < 0) {
            return message;
        }
        return message + " (line " + line + ", column " + column + ")";
    }
}
