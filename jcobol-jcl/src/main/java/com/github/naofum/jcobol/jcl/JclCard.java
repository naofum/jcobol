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
package com.github.naofum.jcobol.jcl;

import java.util.Objects;

/**
 * One JCL card (line) of at most 80 columns.
 *
 * @param source name of the file or member the card came from
 * @param line 1-based line number in the source
 * @param text card text, truncated to 80 columns
 */
public record JclCard(String source, int line, String text) {

    public static final int WIDTH = 80;

    public JclCard {
        Objects.requireNonNull(text, "text");
        if (text.length() > WIDTH) {
            text = text.substring(0, WIDTH);
        }
    }

    /** The character in a 1-based column, or a space beyond the end of the text. */
    public char column(int column) {
        int index = column - 1;
        return index >= 0 && index < text.length() ? text.charAt(index) : ' ';
    }

    /** Columns {@code from} through {@code to} (1-based, inclusive), padded with spaces. */
    public String columns(int from, int to) {
        StringBuilder result = new StringBuilder(to - from + 1);
        for (int column = from; column <= to; column++) {
            result.append(column(column));
        }
        return result.toString();
    }

    /** Columns 1-72 without trailing spaces, as shown in a job listing. */
    public String listingText() {
        return columns(1, 72).stripTrailing();
    }
}
