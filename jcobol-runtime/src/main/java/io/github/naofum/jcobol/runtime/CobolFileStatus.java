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

import java.io.FileNotFoundException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.NoSuchFileException;

/**
 * FILE STATUS values used when a COBOL file cannot be opened.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolFileStatus {

    /** Successful completion. */
    public static final String OK = "00";

    /** Successful OPEN of an OPTIONAL file that is not present. */
    public static final String OPTIONAL_NOT_PRESENT = "05";

    /** Permanent I/O error. */
    public static final String PERMANENT_ERROR = "30";

    /** File not found when the file must exist. */
    public static final String FILE_NOT_FOUND = "35";

    /** Permission denied. */
    public static final String PERMISSION_DENIED = "37";

    private CobolFileStatus() {
    }

    /**
     * Maps an exception raised while opening a file to a COBOL FILE STATUS value.
     */
    public static String forOpenException(Throwable error) {
        Throwable cause = error;
        if (cause instanceof UncheckedIOException unchecked) {
            cause = unchecked.getCause();
        }
        if (cause instanceof NoSuchFileException || cause instanceof FileNotFoundException) {
            return FILE_NOT_FOUND;
        }
        if (cause instanceof AccessDeniedException
                || cause instanceof SecurityException) {
            return PERMISSION_DENIED;
        }
        return PERMANENT_ERROR;
    }
}
