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
package com.github.naofum.jcobol.compiler.sql;

import com.github.naofum.jcobol.compiler.CompilerException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Subscript expression used by an SQL host variable such as {@code :WS-NAME (WS-I + 1)}.
 *
 * <p>The expression is parsed only enough to resolve COBOL data items and to emit
 * element access; the SQL text itself stays opaque.
 */
public final class SqlHostExpression {

    private SqlHostExpression() {
    }

    public sealed interface Expression permits Literal, Field, Binary {
    }

    public record Literal(long value) implements Expression {
    }

    public record Field(String name, List<String> qualifiers) implements Expression {

        public Field {
            name = name.toUpperCase(Locale.ROOT);
            qualifiers = qualifiers.stream()
                    .map(qualifier -> qualifier.toUpperCase(Locale.ROOT))
                    .toList();
        }
    }

    public record Binary(char operator, Expression left, Expression right)
            implements Expression {
    }

    /**
     * Parses one subscript expression per table dimension.
     *
     * @param text subscript text without the enclosing parentheses
     * @return parsed expressions, in dimension order
     */
    public static List<Expression> parse(String text) {
        List<Expression> expressions = new ArrayList<>();
        for (String part : splitDimensions(text)) {
            Parser parser = new Parser(part);
            Expression expression = parser.parseExpression();
            parser.skipWhitespace();
            if (!parser.atEnd()) {
                throw new CompilerException(
                        "Invalid SQL host variable subscript: " + text);
            }
            expressions.add(expression);
        }
        if (expressions.isEmpty()) {
            throw new CompilerException(
                    "Empty SQL host variable subscript: " + text);
        }
        return List.copyOf(expressions);
    }

    private static List<String> splitDimensions(String text) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '(') {
                depth++;
            } else if (character == ')') {
                depth--;
            } else if (character == ',' && depth == 0) {
                parts.add(text.substring(start, index));
                start = index + 1;
            }
        }
        parts.add(text.substring(start));
        return parts;
    }

    private static final class Parser {
        private final String text;
        private int index;

        private Parser(String text) {
            this.text = text;
        }

        private Expression parseExpression() {
            Expression left = parseTerm();
            while (true) {
                skipWhitespace();
                if (peek() != '+' && peek() != '-') {
                    return left;
                }
                char operator = text.charAt(index++);
                left = new Binary(operator, left, parseTerm());
            }
        }

        private Expression parseTerm() {
            Expression left = parsePrimary();
            while (true) {
                skipWhitespace();
                if (peek() != '*' && peek() != '/') {
                    return left;
                }
                char operator = text.charAt(index++);
                left = new Binary(operator, left, parsePrimary());
            }
        }

        private Expression parsePrimary() {
            skipWhitespace();
            char character = peek();
            if (character == '+') {
                index++;
                return parsePrimary();
            }
            if (character == '-') {
                index++;
                return new Binary('-', new Literal(0), parsePrimary());
            }
            if (character == '(') {
                index++;
                Expression expression = parseExpression();
                skipWhitespace();
                expect(')');
                return expression;
            }
            if (Character.isDigit(character)) {
                int start = index;
                while (index < text.length()
                        && Character.isDigit(text.charAt(index))) {
                    index++;
                }
                return new Literal(Long.parseLong(text.substring(start, index)));
            }
            String name = readName();
            if (name.isEmpty()) {
                throw new CompilerException(
                        "Invalid SQL host variable subscript: " + text);
            }
            List<String> qualifiers = new ArrayList<>();
            while (true) {
                int saved = index;
                skipWhitespace();
                String word = readName();
                if (!word.equalsIgnoreCase("OF") && !word.equalsIgnoreCase("IN")) {
                    index = saved;
                    break;
                }
                skipWhitespace();
                String qualifier = readName();
                if (qualifier.isEmpty()) {
                    throw new CompilerException(
                            "Invalid SQL host variable subscript: " + text);
                }
                qualifiers.add(qualifier);
            }
            return new Field(name, qualifiers);
        }

        private String readName() {
            int start = index;
            while (index < text.length() && isNameCharacter(text.charAt(index))) {
                index++;
            }
            return text.substring(start, index);
        }

        private void expect(char expected) {
            if (index >= text.length() || text.charAt(index) != expected) {
                throw new CompilerException(
                        "Invalid SQL host variable subscript: " + text);
            }
            index++;
        }

        private char peek() {
            return index < text.length() ? text.charAt(index) : '\0';
        }

        private boolean atEnd() {
            return index >= text.length();
        }

        private void skipWhitespace() {
            while (index < text.length()
                    && Character.isWhitespace(text.charAt(index))) {
                index++;
            }
        }

        private static boolean isNameCharacter(char character) {
            return Character.isLetterOrDigit(character)
                    || character == '-' || character == '_';
        }
    }
}
