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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Symbolic parameter substitution in procedure statements.
 *
 * <p>{@code &NAME} is replaced by its value; a period directly after the name is a delimiter and
 * is removed. {@code &&NAME} (a temporary dataset name) and text inside apostrophes are left
 * unchanged. A name without a value is left as written.
 */
public final class JclSymbols {

    /** The substituted text and the symbolic names that had a value. */
    public record Result(String text, Set<String> used) {
    }

    private JclSymbols() {
    }

    public static Result substitute(String text, Map<String, String> values) {
        StringBuilder result = new StringBuilder(text.length());
        Set<String> used = new LinkedHashSet<>();
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (character == '\'') {
                int end = quotedEnd(text, index);
                result.append(text, index, end);
                index = end;
                continue;
            }
            if (character != '&') {
                result.append(character);
                index++;
                continue;
            }
            if (index + 1 < text.length() && text.charAt(index + 1) == '&') {
                int end = nameEnd(text, index + 2);
                result.append(text, index, end);
                index = end;
                continue;
            }
            int end = nameEnd(text, index + 1);
            if (end == index + 1) {
                result.append(character);
                index++;
                continue;
            }
            String name = text.substring(index + 1, end);
            String value = values.get(name);
            if (value == null) {
                result.append(text, index, end);
                index = end;
                continue;
            }
            result.append(value);
            used.add(name);
            index = end;
            if (index < text.length() && text.charAt(index) == '.') {
                index++;
            }
        }
        return new Result(result.toString(), used);
    }

    /**
     * Symbolic references ({@code &NAME}, not {@code &&NAME}) left in a value outside
     * apostrophes.
     */
    public static List<String> references(String text) {
        List<String> names = new ArrayList<>();
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (character == '\'') {
                index = quotedEnd(text, index);
                continue;
            }
            if (character == '&') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '&') {
                    index = nameEnd(text, index + 2);
                    continue;
                }
                int end = nameEnd(text, index + 1);
                if (end > index + 1) {
                    names.add(text.substring(index + 1, end));
                }
                index = Math.max(end, index + 1);
                continue;
            }
            index++;
        }
        return names;
    }

    private static int nameEnd(String text, int start) {
        int index = start;
        while (index < text.length() && isNameCharacter(text.charAt(index), index == start)) {
            index++;
        }
        return index;
    }

    private static boolean isNameCharacter(char character, boolean first) {
        boolean letter = (character >= 'A' && character <= 'Z')
                || character == '$' || character == '#' || character == '@';
        return letter || (!first && character >= '0' && character <= '9');
    }

    private static int quotedEnd(String text, int start) {
        int index = start + 1;
        while (index < text.length()) {
            if (text.charAt(index) == '\'') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '\'') {
                    index += 2;
                    continue;
                }
                return index + 1;
            }
            index++;
        }
        return text.length();
    }
}
