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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The parsed operand field of a JCL statement: positional and keyword parameters in order.
 *
 * <p>Values are kept as coded, including parentheses and apostrophes.
 */
public final class JclOperands {

    private static final Pattern KEY = Pattern.compile("[A-Z@#$][A-Z0-9@#$]*(\\.[A-Z@#$][A-Z0-9@#$]*)*");

    /**
     * One parameter. {@code key} is {@code null} for a positional parameter.
     *
     * @param key the keyword, or {@code null} for a positional parameter
     * @param value the value as coded
     */
    public record Parameter(String key, String value) {

        /** Validates the components. */
        public Parameter {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Whether this is a positional parameter.
         *
         * @return true when the parameter has no keyword
         */
        public boolean positional() {
            return key == null;
        }

        /**
         * The parameter as coded: {@code key=value}, or the value of a positional parameter.
         *
         * @return the parameter text
         */
        public String text() {
            return key == null ? value : key + "=" + value;
        }
    }

    private static final JclOperands EMPTY = new JclOperands(List.of());

    private final List<Parameter> parameters;

    private JclOperands(List<Parameter> parameters) {
        this.parameters = List.copyOf(parameters);
    }

    /**
     * An operand field without parameters.
     *
     * @return the empty operands
     */
    public static JclOperands empty() {
        return EMPTY;
    }

    /**
     * Parses an operand field. Parameters are separated by commas outside parentheses and
     * apostrophes; {@code KEY=value} is a keyword parameter, anything else is positional.
     *
     * @param text the operand field with continuations joined, or {@code null}
     * @return the parsed operands
     */
    public static JclOperands parse(String text) {
        if (text == null || text.isEmpty()) {
            return EMPTY;
        }
        List<Parameter> result = new ArrayList<>();
        for (String item : split(text)) {
            int equals = topLevelIndex(item, '=');
            if (equals > 0 && KEY.matcher(item.substring(0, equals)).matches()) {
                result.add(new Parameter(item.substring(0, equals), item.substring(equals + 1)));
            } else {
                result.add(new Parameter(null, item));
            }
        }
        return new JclOperands(result);
    }

    /**
     * All parameters, in order.
     *
     * @return the parameters
     */
    public List<Parameter> parameters() {
        return parameters;
    }

    /**
     * Whether there are no parameters.
     *
     * @return true when the operand field is empty
     */
    public boolean isEmpty() {
        return parameters.isEmpty();
    }

    /**
     * Positional parameters, in order.
     *
     * @return the values of the positional parameters
     */
    public List<String> positional() {
        List<String> result = new ArrayList<>();
        for (Parameter parameter : parameters) {
            if (parameter.positional()) {
                result.add(parameter.value());
            }
        }
        return result;
    }

    /**
     * The value of the first keyword parameter with this key.
     *
     * @param key the keyword
     * @return the value as coded, or empty when the keyword is absent
     */
    public Optional<String> value(String key) {
        for (Parameter parameter : parameters) {
            if (key.equals(parameter.key())) {
                return Optional.of(parameter.value());
            }
        }
        return Optional.empty();
    }

    /**
     * Whether a keyword parameter with this key is present.
     *
     * @param key the keyword
     * @return true when the keyword is coded
     */
    public boolean contains(String key) {
        return value(key).isPresent();
    }

    /**
     * A copy with the keyword set: the first occurrence is replaced, otherwise it is appended.
     * Later occurrences are removed.
     *
     * @param key the keyword
     * @param value the new value
     * @return the new operands
     */
    public JclOperands with(String key, String value) {
        List<Parameter> result = new ArrayList<>(parameters.size() + 1);
        boolean replaced = false;
        for (Parameter parameter : parameters) {
            if (key.equals(parameter.key())) {
                if (!replaced) {
                    result.add(new Parameter(key, value));
                    replaced = true;
                }
            } else {
                result.add(parameter);
            }
        }
        if (!replaced) {
            result.add(new Parameter(key, value));
        }
        return new JclOperands(result);
    }

    /**
     * A copy without any keyword parameter with this key.
     *
     * @param key the keyword
     * @return the new operands
     */
    public JclOperands without(String key) {
        List<Parameter> result = new ArrayList<>(parameters.size());
        for (Parameter parameter : parameters) {
            if (!key.equals(parameter.key())) {
                result.add(parameter);
            }
        }
        return new JclOperands(result);
    }

    /**
     * A copy without positional parameters.
     *
     * @return the new operands
     */
    public JclOperands withoutPositional() {
        List<Parameter> result = new ArrayList<>(parameters.size());
        for (Parameter parameter : parameters) {
            if (!parameter.positional()) {
                result.add(parameter);
            }
        }
        return new JclOperands(result);
    }

    /**
     * A copy with these positional parameters first, followed by the existing keywords.
     *
     * @param values the new positional parameters, replacing the existing ones
     * @return the new operands
     */
    public JclOperands withPositional(List<String> values) {
        List<Parameter> result = new ArrayList<>();
        for (String value : values) {
            result.add(new Parameter(null, value));
        }
        for (Parameter parameter : parameters) {
            if (!parameter.positional()) {
                result.add(parameter);
            }
        }
        return new JclOperands(result);
    }

    /**
     * The operand field text, with parameters separated by commas.
     *
     * @return the operand text
     */
    public String toText() {
        StringBuilder text = new StringBuilder();
        for (Parameter parameter : parameters) {
            if (text.length() > 0) {
                text.append(',');
            }
            text.append(parameter.text());
        }
        return text.toString();
    }

    @Override
    public String toString() {
        return toText();
    }

    /**
     * Splits a parenthesized value into its subparameters: {@code (A,(B,C))} gives {@code A} and
     * {@code (B,C)}. A value without parentheses is a single subparameter.
     *
     * @param value the parameter value as coded
     * @return the subparameters, as coded
     */
    public static List<String> subparameters(String value) {
        if (value.length() >= 2 && value.charAt(0) == '('
                && matchingParenthesis(value, 0) == value.length() - 1) {
            return split(value.substring(1, value.length() - 1));
        }
        return List.of(value);
    }

    /**
     * Removes enclosing apostrophes and turns doubled apostrophes into one.
     *
     * @param value the value as coded
     * @return the unquoted value, or {@code value} itself when it is not enclosed in apostrophes
     */
    public static String unquote(String value) {
        if (value.length() >= 2 && value.charAt(0) == '\''
                && value.charAt(value.length() - 1) == '\'') {
            return value.substring(1, value.length() - 1).replace("''", "'");
        }
        return value;
    }

    /** Splits at commas outside apostrophes and parentheses. */
    static List<String> split(String text) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        boolean quoted = false;
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\'') {
                quoted = !quoted;
            } else if (!quoted && character == '(') {
                depth++;
            } else if (!quoted && character == ')') {
                depth--;
            } else if (!quoted && depth == 0 && character == ',') {
                result.add(text.substring(start, index));
                start = index + 1;
            }
        }
        result.add(text.substring(start));
        return result;
    }

    private static int topLevelIndex(String text, char target) {
        int depth = 0;
        boolean quoted = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\'') {
                quoted = !quoted;
            } else if (!quoted && character == '(') {
                depth++;
            } else if (!quoted && character == ')') {
                depth--;
            } else if (!quoted && depth == 0 && character == target) {
                return index;
            }
        }
        return -1;
    }

    private static int matchingParenthesis(String text, int open) {
        int depth = 0;
        boolean quoted = false;
        for (int index = open; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\'') {
                quoted = !quoted;
            } else if (!quoted && character == '(') {
                depth++;
            } else if (!quoted && character == ')') {
                depth--;
                if (depth == 0) {
                    return index;
                }
            }
        }
        return -1;
    }
}
