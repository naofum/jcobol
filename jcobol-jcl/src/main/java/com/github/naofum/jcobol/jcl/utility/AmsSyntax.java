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
package com.github.naofum.jcobol.jcl.utility;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Access method services command syntax: keywords with optional parenthesized values, separated
 * by blanks or commas. Keywords are returned in their full form; known abbreviations are
 * expanded.
 */
final class AmsSyntax {

    private static final Map<String, String> ABBREVIATIONS = Map.ofEntries(
            Map.entry("DEL", "DELETE"),
            Map.entry("DEF", "DEFINE"),
            Map.entry("CL", "CLUSTER"),
            Map.entry("NVSAM", "NONVSAM"),
            Map.entry("PRG", "PURGE"),
            Map.entry("FRC", "FORCE"),
            Map.entry("IDS", "INDATASET"),
            Map.entry("ODS", "OUTDATASET"),
            Map.entry("IFILE", "INFILE"),
            Map.entry("OFILE", "OUTFILE"),
            Map.entry("CHAR", "CHARACTER"),
            Map.entry("RECSZ", "RECORDSIZE"),
            Map.entry("IXD", "INDEXED"),
            Map.entry("NIXD", "NONINDEXED"),
            Map.entry("NUMD", "NUMBERED"),
            Map.entry("SCR", "SCRATCH"),
            Map.entry("NSCR", "NOSCRATCH"),
            Map.entry("EMP", "EMPTY"),
            Map.entry("NEMP", "NOEMPTY"),
            Map.entry("FKEY", "FROMKEY"),
            Map.entry("REP", "REPLACE"),
            Map.entry("NREP", "NOREPLACE"),
            Map.entry("VOL", "VOLUMES"),
            Map.entry("TRK", "TRACKS"),
            Map.entry("TRACK", "TRACKS"),
            Map.entry("CYL", "CYLINDERS"),
            Map.entry("REC", "RECORDS"),
            Map.entry("LIM", "LIMIT"),
            Map.entry("ENT", "ENTRIES"),
            Map.entry("ENTRY", "ENTRIES"),
            Map.entry("CNT", "COUNT"));

    /** One parameter: a keyword and its value inside parentheses, or {@code null}. */
    record Parameter(String keyword, String value) {

        /** The value split into subparameters at blanks and commas outside parentheses. */
        List<String> values() {
            return value == null ? List.of() : split(value);
        }

        /** The parameters inside the value, as for {@code CLUSTER(NAME(X) INDEXED)}. */
        List<Parameter> parameters() {
            return value == null ? List.of() : parse(value);
        }
    }

    private AmsSyntax() {
    }

    static String keyword(String word) {
        String upper = word.toUpperCase(Locale.ROOT);
        return ABBREVIATIONS.getOrDefault(upper, upper);
    }

    static List<Parameter> parse(String text) {
        List<Parameter> result = new ArrayList<>();
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (character == ' ' || character == ',') {
                index++;
                continue;
            }
            int start = index;
            while (index < text.length() && text.charAt(index) != ' ' && text.charAt(index) != ','
                    && text.charAt(index) != '(') {
                if (text.charAt(index) == '\'') {
                    index = quotedEnd(text, index);
                } else {
                    index++;
                }
            }
            String word = text.substring(start, index);
            String value = null;
            int open = index;
            while (!word.isEmpty() && open < text.length() && text.charAt(open) == ' ') {
                open++;
            }
            if (open < text.length() && text.charAt(open) == '(') {
                int end = closing(text, open);
                value = text.substring(open + 1, end).trim();
                index = end + 1;
            }
            if (word.isEmpty()) {
                result.add(new Parameter("", value));
            } else {
                result.add(new Parameter(keyword(word), value));
            }
        }
        return result;
    }

    static List<String> split(String text) {
        List<String> result = new ArrayList<>();
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (character == ' ' || character == ',') {
                index++;
                continue;
            }
            int start = index;
            while (index < text.length() && text.charAt(index) != ' ' && text.charAt(index) != ',') {
                if (text.charAt(index) == '\'') {
                    index = quotedEnd(text, index);
                } else if (text.charAt(index) == '(') {
                    index = closing(text, index) + 1;
                } else {
                    index++;
                }
            }
            result.add(text.substring(start, index));
        }
        return result;
    }

    static Optional<Parameter> find(List<Parameter> parameters, String keyword) {
        for (Parameter parameter : parameters) {
            if (parameter.keyword().equals(keyword)) {
                return Optional.of(parameter);
            }
        }
        return Optional.empty();
    }

    static boolean has(List<Parameter> parameters, String keyword) {
        return find(parameters, keyword).isPresent();
    }

    /** A key or text value: {@code 'text'}, {@code X'hex'}, {@code C'text'}, or a plain word. */
    static byte[] bytes(String value, java.nio.charset.Charset charset) {
        String upper = value.toUpperCase(Locale.ROOT);
        if (upper.startsWith("X'") && value.endsWith("'")) {
            String hex = value.substring(2, value.length() - 1);
            byte[] result = new byte[hex.length() / 2];
            for (int index = 0; index < result.length; index++) {
                result[index] = (byte) Integer.parseInt(hex.substring(index * 2, index * 2 + 2), 16);
            }
            return result;
        }
        String text = value;
        if (upper.startsWith("C'") && value.endsWith("'")) {
            text = value.substring(2, value.length() - 1);
        } else if (value.length() >= 2 && value.startsWith("'") && value.endsWith("'")) {
            text = value.substring(1, value.length() - 1);
        }
        return text.replace("''", "'").getBytes(charset);
    }

    private static int closing(String text, int open) {
        int depth = 0;
        for (int index = open; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\'') {
                index = quotedEnd(text, index) - 1;
            } else if (character == '(') {
                depth++;
            } else if (character == ')') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        throw new IllegalArgumentException("Unbalanced parentheses");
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
