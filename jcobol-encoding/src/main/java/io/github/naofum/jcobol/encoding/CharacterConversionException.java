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
package io.github.naofum.jcobol.encoding;

/**
 * A character value cannot be stored in a data item: it is not representable in the item's
 * charset, or it contains an unpaired UTF-16 surrogate.
 *
 * <p>Runtime boundaries convert this into a COBOL condition where one exists: SQLCODE for
 * {@code EXEC SQL}, {@code CODEPAGEERR} for {@code EXEC CICS}. Elsewhere it ends the run unit.
 */
public class CharacterConversionException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with the given detail message.
     *
     * @param message the detail message
     */
    public CharacterConversionException(String message) {
        super(message);
    }

    /**
     * Creates an exception with the given detail message and cause.
     *
     * @param message the detail message
     * @param cause the underlying charset coding failure
     */
    public CharacterConversionException(String message, Throwable cause) {
        super(message, cause);
    }
}
