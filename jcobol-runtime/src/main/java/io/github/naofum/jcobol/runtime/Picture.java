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

import java.util.Locale;

/**
 * The subset of COBOL PICTURE clauses needed by the PoC.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public record Picture(
        Kind kind, int digits, int scale, boolean signed, SignPosition signPosition,
        String editPattern, int scaling, char currencySymbol, boolean decimalComma) {

    public enum Kind {
        ALPHANUMERIC,
        NATIONAL,
        NUMERIC
    }

    public enum SignPosition {
        EMBEDDED,
        LEADING,
        TRAILING,
        LEADING_EMBEDDED
    }

    public Picture {
        if (digits < 1 && !(digits == 0 && scale == 0
                && kind == Kind.NUMERIC && editPattern == null)) {
            throw new IllegalArgumentException("digits must be >= 1");
        }
        if (scale < 0 || scale > digits) {
            throw new IllegalArgumentException("scale must be between 0 and digits");
        }
        if (signPosition == null) {
            signPosition = SignPosition.EMBEDDED;
        }
        if (currencySymbol == '\0') {
            currencySymbol = '$';
        }
    }

    public Picture(
            Kind kind, int digits, int scale, boolean signed, SignPosition signPosition,
            String editPattern, int scaling) {
        this(kind, digits, scale, signed, signPosition, editPattern, scaling, '$', false);
    }

    public Picture(
            Kind kind, int digits, int scale, boolean signed, SignPosition signPosition,
            String editPattern) {
        this(kind, digits, scale, signed, signPosition, editPattern, 0);
    }

    public Picture(
            Kind kind, int digits, int scale, boolean signed, SignPosition signPosition) {
        this(kind, digits, scale, signed, signPosition, null, 0);
    }

    public Picture(Kind kind, int digits, int scale, boolean signed) {
        this(kind, digits, scale, signed, SignPosition.EMBEDDED, null, 0);
    }

    public static Picture x(int length) {
        return new Picture(Kind.ALPHANUMERIC, length, 0, false);
    }

    public static Picture n(int length) {
        return new Picture(Kind.NATIONAL, length, 0, false);
    }

    public static Picture numeric(int digits, int scale, boolean signed) {
        return new Picture(Kind.NUMERIC, digits, scale, signed);
    }

    public static Picture numeric(int digits, int scale, boolean signed, int scaling) {
        return new Picture(
                Kind.NUMERIC, digits, scale, signed, SignPosition.EMBEDDED, null, scaling);
    }

    public Picture withSignPosition(SignPosition position) {
        return new Picture(
                kind, digits, scale, signed, position, editPattern, scaling,
                currencySymbol, decimalComma);
    }

    public Picture withCurrencySettings(char symbol, boolean commaDecimal) {
        return new Picture(
                kind, digits, scale, signed, signPosition, editPattern, scaling,
                symbol, commaDecimal);
    }

    public boolean separateSign() {
        return signPosition == SignPosition.LEADING
                || signPosition == SignPosition.TRAILING;
    }

    /**
     * Returns true for numeric-edited pictures such as {@code Z(5)}, {@code $9(5).99}, or
     * {@code 9(3)-}.
     */
    public boolean edited() {
        return numericEdited();
    }

    public boolean numericEdited() {
        if (kind != Kind.ALPHANUMERIC || editPattern == null) {
            return false;
        }
        for (int index = 0; index < editPattern.length(); index++) {
            char symbol = editPattern.charAt(index);
            if (symbol == 'X' || symbol == 'A') {
                return false;
            }
        }
        return true;
    }

    public boolean alphanumericEdited() {
        return kind == Kind.ALPHANUMERIC && editPattern != null && !numericEdited();
    }

    public static Picture parse(String text) {
        return parse(text, '$', false);
    }

    public static Picture parse(String text, char currencySymbol, boolean decimalComma) {
        if (text == null) {
            throw new IllegalArgumentException("PICTURE must not be null");
        }
        String value = text.replace(" ", "").toUpperCase(Locale.ROOT);
        if (currencySymbol != '$' && value.indexOf(currencySymbol) >= 0) {
            value = value.replace(currencySymbol, '$');
        }
        if (decimalComma) {
            value = swapPunctuation(value);
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("PICTURE must not be empty");
        }
        if (value.startsWith("X")) {
            if (isRepeatedSymbolPicture(value, 'X')
                    || isAlphanumericPicture(value)) {
                return alphanumericPicture(value);
            }
        }
        if (value.startsWith("N")) {
            if (isRepeatedSymbolPicture(value, 'N')) {
                return n(alphanumericLength(value));
            }
            throw new IllegalArgumentException("Unsupported PICTURE: " + text);
        }
        if (isNumericPicture(value)) {
            boolean signed = value.startsWith("S");
            String numeric = signed ? value.substring(1) : value;
            int decimalPoint = numeric.indexOf('V');
            String integerPart = decimalPoint >= 0
                    ? numeric.substring(0, decimalPoint) : numeric;
            String fractionPart = decimalPoint >= 0
                    ? numeric.substring(decimalPoint + 1) : "";
            int digits = countNine(integerPart) + countNine(fractionPart);
            int scale = countNine(fractionPart);
            int scaling;
            int leading = leadingScaling(integerPart);
            if (leading > 0) {
                scaling = scale - (leading + digits);
            } else {
                int trailing = countScaling(integerPart) + countScaling(fractionPart);
                scaling = trailing;
            }
            if (digits == 0) {
                if (integerPart.chars().allMatch(c -> c == 'P')
                        && fractionPart.isEmpty()) {
                    return numeric(0, 0, signed, scaling);
                }
                throw new IllegalArgumentException("Unsupported PICTURE: " + text);
            }
            return numeric(digits, scale, signed, scaling);
        }
        if (isAlphanumericPicture(value)) {
            return alphanumericPicture(value);
        }
        if (value.startsWith("S")) {
            throw new IllegalArgumentException(
                    "S is not allowed in an edited PICTURE: " + text);
        }
        String pattern = expand(value);
        int scale = editedScale(pattern);
        boolean signed = pattern.startsWith("+")
                || pattern.startsWith("-")
                || pattern.endsWith("+")
                || pattern.endsWith("-")
                || pattern.endsWith("CR")
                || pattern.endsWith("DB");
        int length = pattern.length() - countSymbol(pattern, 'V')
                - countSymbol(pattern, 'P');
        return new Picture(
                Kind.ALPHANUMERIC, length, scale, signed,
                SignPosition.EMBEDDED, pattern, 0, currencySymbol, decimalComma);
    }

    private static String swapPunctuation(String value) {
        StringBuilder swapped = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            swapped.append(switch (character) {
                case '.' -> ',';
                case ',' -> '.';
                default -> character;
            });
        }
        return swapped.toString();
    }

    private static boolean isNumericPicture(String value) {
        int index = value.startsWith("S") ? 1 : 0;
        boolean foundDigit = false;
        boolean foundScaling = false;
        while (index < value.length()) {
            char character = value.charAt(index);
            if (character == '9') {
                foundDigit = true;
                index++;
                continue;
            }
            if (character == 'V') {
                index++;
                continue;
            }
            if (character == 'P') {
                foundScaling = true;
                index++;
                continue;
            }
            if (character == '(') {
                int end = value.indexOf(')', index);
                if (end < 0) {
                    return false;
                }
                index = end + 1;
                continue;
            }
            return false;
        }
        return foundDigit || foundScaling;
    }

    private static boolean isAlphanumericPicture(String value) {
        boolean alphanumeric = false;
        for (int index = 0; index < value.length();) {
            char symbol = value.charAt(index);
            if (symbol != 'A' && symbol != 'X' && symbol != '9'
                    && symbol != 'B' && symbol != '0' && symbol != '/') {
                return false;
            }
            if (symbol == 'A' || symbol == 'X') {
                alphanumeric = true;
            }
            index++;
            if (index < value.length() && value.charAt(index) == '(') {
                int end = value.indexOf(')', index);
                if (end < 0) {
                    throw new IllegalArgumentException(
                            "Missing ')' in PICTURE: " + value);
                }
                int count = Integer.parseInt(value.substring(index + 1, end));
                if (count < 1) {
                    throw new IllegalArgumentException(
                            "Invalid repeat count in PICTURE: " + value);
                }
                index = end + 1;
            }
        }
        return alphanumeric;
    }

    private static Picture alphanumericPicture(String value) {
        int length = alphanumericLength(value);
        String expanded = expandAlphanumeric(value);
        if (expanded.indexOf('B') >= 0 || expanded.indexOf('/') >= 0
                || expanded.indexOf('0') >= 0) {
            return new Picture(
                    Kind.ALPHANUMERIC, length, 0, false,
                    SignPosition.EMBEDDED, expanded);
        }
        return x(length);
    }

    private static String expandAlphanumeric(String value) {
        StringBuilder pattern = new StringBuilder();
        for (int index = 0; index < value.length();) {
            char symbol = value.charAt(index++);
            int repeat = 1;
            if (index < value.length() && value.charAt(index) == '(') {
                int end = value.indexOf(')', index);
                if (end < 0) {
                    throw new IllegalArgumentException(
                            "Missing ')' in PICTURE: " + value);
                }
                repeat = Integer.parseInt(value.substring(index + 1, end));
                index = end + 1;
            }
            pattern.append(String.valueOf(symbol).repeat(repeat));
        }
        return pattern.toString();
    }

    private static int alphanumericLength(String value) {
        int length = 0;
        for (int index = 0; index < value.length();) {
            index++;
            int count = 1;
            if (index < value.length() && value.charAt(index) == '(') {
                int end = value.indexOf(')', index);
                count = Integer.parseInt(value.substring(index + 1, end));
                index = end + 1;
            }
            length += count;
        }
        return length;
    }

    private static String expand(String value) {
        StringBuilder pattern = new StringBuilder();
        for (int index = 0; index < value.length();) {
            if (value.startsWith("CR", index) || value.startsWith("DB", index)) {
                pattern.append(value, index, index + 2);
                index += 2;
                continue;
            }
            char symbol = value.charAt(index);
            int repeat = 1;
            int next = index + 1;
            if (next < value.length() && value.charAt(next) == '(') {
                int end = value.indexOf(')', next);
                if (end < 0) {
                    throw new IllegalArgumentException(
                            "Missing ')' in PICTURE: " + value);
                }
                repeat = Integer.parseInt(value.substring(next + 1, end));
                next = end + 1;
            }
            for (int count = 0; count < repeat; count++) {
                pattern.append(symbol);
            }
            index = next;
        }
        return pattern.toString();
    }

    private static int editedScale(String pattern) {
        int dot = pattern.indexOf('.');
        if (dot < 0) {
            dot = pattern.indexOf('V');
        }
        if (dot < 0) {
            return 0;
        }
        int scale = 0;
        for (int index = dot + 1; index < pattern.length(); index++) {
            char character = pattern.charAt(index);
            if (character == '9' || character == 'Z' || character == '*'
                    || character == '$' || character == '+' || character == '-') {
                scale++;
            }
        }
        return scale;
    }

    public boolean isNumeric() {
        return kind == Kind.NUMERIC;
    }

    public boolean isNational() {
        return kind == Kind.NATIONAL;
    }

    public boolean isAlphanumeric() {
        return kind == Kind.ALPHANUMERIC;
    }

    public int characterLength() {
        return digits;
    }

    public int byteLength(Usage usage) {
        return switch (kind) {
            case ALPHANUMERIC -> digits;
            case NATIONAL -> digits * 2;
            case NUMERIC -> switch (usage) {
                case DISPLAY -> digits + (separateSign() ? 1 : 0);
                case COMP_1 -> 4;
                case COMP_2 -> 8;
                case COMP_3 -> digits / 2 + 1;
                case COMP, COMP_5 -> digits <= 4 ? 2 : digits <= 9 ? 4 : 8;
                case INDEX -> 4;
                case NATIONAL -> digits * 2;
            };
        };
    }

    private static boolean isRepeatedSymbolPicture(String value, char symbol) {
        for (int index = 0; index < value.length();) {
            if (value.charAt(index) != symbol) {
                return false;
            }
            index++;
            if (index < value.length() && value.charAt(index) == '(') {
                int end = value.indexOf(')', index);
                if (end < 0) {
                    throw new IllegalArgumentException(
                            "Missing ')' in PICTURE: " + value);
                }
                index = end + 1;
            }
        }
        return true;
    }

    private static int countSymbol(String value, char symbol) {
        int count = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == symbol) {
                count++;
            }
        }
        return count;
    }

    private static int leadingScaling(String integerPart) {
        int count = 0;
        for (int i = 0; i < integerPart.length(); ) {
            char symbol = integerPart.charAt(i);
            if (symbol == '9') {
                break;
            }
            if (symbol == 'P') {
                int repeat = 1;
                int next = i + 1;
                if (next < integerPart.length() && integerPart.charAt(next) == '(') {
                    int end = integerPart.indexOf(')', next);
                    if (end > next) {
                        repeat = Integer.parseInt(integerPart.substring(next + 1, end));
                        next = end + 1;
                    }
                }
                count += repeat;
                i = next;
                continue;
            }
            i++;
        }
        return count;
    }

    private static int countScaling(String value) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != 'P') {
                continue;
            }
            int repeat = 1;
            if (i + 1 < value.length() && value.charAt(i + 1) == '(') {
                int end = value.indexOf(')', i + 2);
                if (end > i) {
                    repeat = Integer.parseInt(value.substring(i + 2, end));
                    i = end;
                }
            }
            count += repeat;
        }
        return count;
    }

    private static int countNine(String value) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != '9') {
                continue;
            }
            int repeat = 1;
            if (i + 1 < value.length() && value.charAt(i + 1) == '(') {
                int end = value.indexOf(')', i + 2);
                if (end > i) {
                    repeat = Integer.parseInt(value.substring(i + 2, end));
                    i = end;
                }
            }
            count += repeat;
        }
        return count;
    }
}
