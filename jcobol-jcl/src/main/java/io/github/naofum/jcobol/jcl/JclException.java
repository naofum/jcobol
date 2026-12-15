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
package io.github.naofum.jcobol.jcl;

/**
 * A JCL error: the job cannot be read or expanded.
 */
public final class JclException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Source name of the card in error, or {@code null}. */
    private final String source;
    /** 1-based line of the card in error, or 0. */
    private final int line;

    /**
     * Creates an exception without a source position.
     *
     * @param message the error message
     */
    public JclException(String message) {
        this(message, null, 0);
    }

    /**
     * Creates an exception for a source position. The message is prefixed with
     * {@code source:line:} when both are known.
     *
     * @param message the error message
     * @param source the source name of the card in error, or {@code null}
     * @param line the 1-based line of the card in error, or 0
     */
    public JclException(String message, String source, int line) {
        super(format(message, source, line));
        this.source = source;
        this.line = line;
    }

    /**
     * Creates an exception for the position of a card.
     *
     * @param message the error message
     * @param card the card in error
     */
    public JclException(String message, JclCard card) {
        this(message, card.source(), card.line());
    }

    /**
     * Creates an exception for the position of the first card of a statement.
     *
     * @param message the error message
     * @param statement the statement in error
     */
    public JclException(String message, JclStatement statement) {
        this(message, statement.source(), statement.line());
    }

    /**
     * Source name of the card in error, or {@code null}.
     *
     * @return the source name, or {@code null}
     */
    public String source() {
        return source;
    }

    /**
     * 1-based line of the card in error, or 0.
     *
     * @return the line number, or 0
     */
    public int line() {
        return line;
    }

    private static String format(String message, String source, int line) {
        if (source == null || line <= 0) {
            return message;
        }
        return source + ":" + line + ": " + message;
    }
}
