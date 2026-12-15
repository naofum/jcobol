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
package io.github.naofum.jcobol.jcl.exec;

import java.util.regex.Pattern;

/**
 * Abnormal end of a step with a system ({@code Sxxx}) or user ({@code Unnnn}) completion code.
 */
public final class StepAbendException extends RuntimeException {

    private static final long serialVersionUID = 1L;
    private static final Pattern CODE = Pattern.compile("S[0-9A-F]{3}|U[0-9]{4}");

    /** Completion code of a JCOBOL runtime error. */
    public static final String COBOL_ERROR = "U4038";

    /** Completion code of a program that was not found. */
    public static final String PROGRAM_NOT_FOUND = "S806";

    /** The completion code. */
    private final String code;

    /**
     * Creates an abnormal end.
     *
     * @param code the completion code, {@code Sxxx} (hexadecimal) or {@code Unnnn} (decimal)
     * @param message the reason, written to the job log
     * @throws IllegalArgumentException if the completion code is invalid
     */
    public StepAbendException(String code, String message) {
        this(code, message, null);
    }

    /**
     * Creates an abnormal end caused by another exception.
     *
     * @param code the completion code, {@code Sxxx} (hexadecimal) or {@code Unnnn} (decimal)
     * @param message the reason, written to the job log
     * @param cause the cause, or {@code null}
     * @throws IllegalArgumentException if the completion code is invalid
     */
    public StepAbendException(String code, String message, Throwable cause) {
        super(message, cause);
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Invalid completion code: " + code);
        }
        this.code = code;
    }

    /**
     * The completion code, such as {@code S806} or {@code U4038}.
     *
     * @return the completion code
     */
    public String code() {
        return code;
    }
}
