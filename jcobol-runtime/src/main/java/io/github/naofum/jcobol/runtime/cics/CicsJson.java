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
package io.github.naofum.jcobol.runtime.cics;

import io.github.naofum.jcobol.runtime.Internal;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON reader/writer for the JSON container contract.
 *
 * <p>Top-level object members whose values are objects or arrays are kept as
 * {@link RawJson} text. Nested values can also be addressed with path
 * expressions such as {@code customer.id} or {@code items[0].sku}.</p>
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CicsJson {

    private CicsJson() {
    }

    /** A nested JSON object or array kept as raw text. */
    public record RawJson(String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    public static Map<String, Object> parseObject(String text) {
        if (text == null || text.isBlank()) {
            return Map.of();
        }
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        if (!parser.consume('{')) {
            throw new IllegalArgumentException("JSON object required");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        parser.skipWhitespace();
        if (parser.consume('}')) {
            parser.skipWhitespace();
            parser.requireEnd();
            return result;
        }
        while (true) {
            parser.skipWhitespace();
            String key = parser.readString();
            parser.skipWhitespace();
            parser.expect(':');
            parser.skipWhitespace();
            Object value = parser.readValue(false);
            result.put(key, value);
            parser.skipWhitespace();
            if (parser.consume('}')) {
                break;
            }
            parser.expect(',');
        }
        parser.skipWhitespace();
        parser.requireEnd();
        return result;
    }

    public static String writeObject(Map<String, Object> values) {
        return toJson(values);
    }

    /** Serializes a JSON value (map, list, scalar, or raw JSON). */
    public static String toJson(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof RawJson raw) {
            return raw.text();
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder json = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!first) {
                    json.append(',');
                }
                first = false;
                json.append(quote(String.valueOf(entry.getKey())))
                        .append(':')
                        .append(toJson(entry.getValue()));
            }
            return json.append('}').toString();
        }
        if (value instanceof List<?> list) {
            StringBuilder json = new StringBuilder("[");
            for (int index = 0; index < list.size(); index++) {
                if (index > 0) {
                    json.append(',');
                }
                json.append(toJson(list.get(index)));
            }
            return json.append(']').toString();
        }
        if (value instanceof Boolean
                || value instanceof BigDecimal
                || value instanceof Number) {
            return value.toString();
        }
        return quote(value.toString());
    }

    /** Parses any JSON value; objects / arrays become maps / lists. */
    public static Object parseStructured(String text) {
        Parser parser = new Parser(text);
        parser.skipWhitespace();
        Object value = parser.readValue(true);
        parser.skipWhitespace();
        parser.requireEnd();
        return value;
    }

    /** Resolves a path such as {@code customer.id} or {@code items[0].sku}. */
    public static Object resolve(Map<String, Object> root, String path) {
        List<String> segments = pathSegments(path);
        if (root == null || segments.isEmpty()) {
            return null;
        }
        Object current = root;
        for (String segment : segments) {
            if (current instanceof RawJson raw) {
                current = parseStructured(raw.text());
            }
            if (current instanceof Map<?, ?> map) {
                Object next = map.get(segment);
                if (next == null) {
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        if (String.valueOf(entry.getKey())
                                .equalsIgnoreCase(segment)) {
                            next = entry.getValue();
                            break;
                        }
                    }
                }
                current = next;
            } else if (current instanceof List<?> list) {
                int index = arrayIndex(segment);
                if (index < 0 || index >= list.size()) {
                    return null;
                }
                current = list.get(index);
            } else {
                return null;
            }
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /** True when a container name addresses a nested value. */
    public static boolean isPath(String name) {
        return pathSegments(name).size() > 1
                || (name != null && name.indexOf('[') >= 0);
    }

    /** Splits {@code a.b}, {@code a[0].b}, and {@code a.0.b} into segments. */
    public static List<String> pathSegments(String path) {
        List<String> segments = new ArrayList<>();
        if (path == null) {
            return segments;
        }
        StringBuilder current = new StringBuilder();
        for (int index = 0; index < path.length(); index++) {
            char character = path.charAt(index);
            if (character == '.' || character == '[' || character == ']') {
                if (current.length() > 0) {
                    segments.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(character);
            }
        }
        if (current.length() > 0) {
            segments.add(current.toString());
        }
        return segments;
    }

    /** Expands flat dotted container names into nested objects / arrays. */
    public static Map<String, Object> expandPaths(
            Map<String, Object> values) {
        Map<String, Object> root = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            List<String> segments = pathSegments(entry.getKey());
            if (segments.size() <= 1) {
                root.put(entry.getKey(), entry.getValue());
            } else {
                String first = segments.get(0);
                root.put(first, put(
                        root.get(first), segments, 1, entry.getValue()));
            }
        }
        return root;
    }

    private static Object put(
            Object existing, List<String> segments, int index, Object value) {
        String segment = segments.get(index);
        boolean last = index == segments.size() - 1;
        int position = arrayIndex(segment);
        if (position >= 0) {
            @SuppressWarnings("unchecked")
            List<Object> list = existing instanceof List<?>
                    ? (List<Object>) existing : new ArrayList<>();
            while (list.size() <= position) {
                list.add(null);
            }
            if (last) {
                list.set(position, value);
            } else {
                list.set(position, put(
                        list.get(position), segments, index + 1, value));
            }
            return list;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = existing instanceof Map<?, ?>
                ? (Map<String, Object>) existing : new LinkedHashMap<>();
        if (last) {
            map.put(segment, value);
        } else {
            map.put(segment, put(
                    map.get(segment), segments, index + 1, value));
        }
        return map;
    }

    private static int arrayIndex(String segment) {
        if (segment == null || segment.isEmpty()) {
            return -1;
        }
        for (int index = 0; index < segment.length(); index++) {
            if (!Character.isDigit(segment.charAt(index))) {
                return -1;
            }
        }
        try {
            return Integer.parseInt(segment);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static String quote(String text) {
        StringBuilder quoted = new StringBuilder("\"");
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\b' -> quoted.append("\\b");
                case '\f' -> quoted.append("\\f");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (character < 0x20) {
                        quoted.append(String.format("\\u%04x", (int) character));
                    } else {
                        quoted.append(character);
                    }
                }
            }
        }
        return quoted.append('"').toString();
    }

    private static final class Parser {
        private final String text;
        private int index;

        private Parser(String text) {
            this.text = text;
        }

        private void skipWhitespace() {
            while (index < text.length()
                    && Character.isWhitespace(text.charAt(index))) {
                index++;
            }
        }

        private boolean consume(char expected) {
            if (index < text.length() && text.charAt(index) == expected) {
                index++;
                return true;
            }
            return false;
        }

        private void expect(char expected) {
            if (!consume(expected)) {
                throw new IllegalArgumentException(
                        "Expected '" + expected + "' at " + index);
            }
        }

        private void requireEnd() {
            if (index != text.length()) {
                throw new IllegalArgumentException(
                        "Unexpected JSON content at " + index);
            }
        }

        private String readString() {
            expect('"');
            StringBuilder value = new StringBuilder();
            while (index < text.length()) {
                char character = text.charAt(index++);
                if (character == '"') {
                    return value.toString();
                }
                if (character != '\\') {
                    value.append(character);
                    continue;
                }
                if (index >= text.length()) {
                    break;
                }
                char escape = text.charAt(index++);
                switch (escape) {
                    case '"' -> value.append('"');
                    case '\\' -> value.append('\\');
                    case '/' -> value.append('/');
                    case 'b' -> value.append('\b');
                    case 'f' -> value.append('\f');
                    case 'n' -> value.append('\n');
                    case 'r' -> value.append('\r');
                    case 't' -> value.append('\t');
                    case 'u' -> {
                        if (index + 4 > text.length()) {
                            throw new IllegalArgumentException(
                                    "Invalid unicode escape");
                        }
                        value.append((char) Integer.parseInt(
                                text.substring(index, index + 4), 16));
                        index += 4;
                    }
                    default -> throw new IllegalArgumentException(
                            "Invalid JSON escape: " + escape);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Object readValue(boolean structured) {
            if (index >= text.length()) {
                throw new IllegalArgumentException("JSON value required");
            }
            char character = text.charAt(index);
            if (character == '"') {
                return readString();
            }
            if (character == '{' || character == '[') {
                if (structured) {
                    return character == '{' ? readObject() : readArray();
                }
                return new RawJson(readComposite());
            }
            if (text.startsWith("true", index)) {
                index += 4;
                return Boolean.TRUE;
            }
            if (text.startsWith("false", index)) {
                index += 5;
                return Boolean.FALSE;
            }
            if (text.startsWith("null", index)) {
                index += 4;
                return null;
            }
            int start = index;
            while (index < text.length()
                    && "-+.0123456789eE".indexOf(text.charAt(index)) >= 0) {
                index++;
            }
            if (start == index) {
                throw new IllegalArgumentException(
                        "Invalid JSON value at " + start);
            }
            return new BigDecimal(text.substring(start, index));
        }

        private Map<String, Object> readObject() {
            expect('{');
            Map<String, Object> result = new LinkedHashMap<>();
            skipWhitespace();
            if (consume('}')) {
                return result;
            }
            while (true) {
                skipWhitespace();
                String key = readString();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                result.put(key, readValue(true));
                skipWhitespace();
                if (consume('}')) {
                    return result;
                }
                expect(',');
            }
        }

        private List<Object> readArray() {
            expect('[');
            List<Object> result = new ArrayList<>();
            skipWhitespace();
            if (consume(']')) {
                return result;
            }
            while (true) {
                skipWhitespace();
                result.add(readValue(true));
                skipWhitespace();
                if (consume(']')) {
                    return result;
                }
                expect(',');
            }
        }

        private String readComposite() {
            int start = index;
            char open = text.charAt(index);
            char close = open == '{' ? '}' : ']';
            int depth = 0;
            boolean inString = false;
            boolean escaped = false;
            while (index < text.length()) {
                char character = text.charAt(index++);
                if (inString) {
                    if (escaped) {
                        escaped = false;
                    } else if (character == '\\') {
                        escaped = true;
                    } else if (character == '"') {
                        inString = false;
                    }
                    continue;
                }
                if (character == '"') {
                    inString = true;
                } else if (character == open) {
                    depth++;
                } else if (character == close) {
                    depth--;
                    if (depth == 0) {
                        return text.substring(start, index);
                    }
                }
            }
            throw new IllegalArgumentException("Unterminated JSON composite");
        }
    }
}
