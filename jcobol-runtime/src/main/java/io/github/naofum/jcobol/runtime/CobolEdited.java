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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.Objects;

/**
 * Formats and parses common COBOL numeric-edited pictures such as {@code Z(5)},
 * {@code ZZ,ZZ9.99}, {@code $9(5).99}, {@code **9(3)}, {@code +9(5)}, and
 * {@code 9(5)-}.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolEdited {

    private CobolEdited() {
    }

    public static String format(
            BigDecimal value, Picture picture, RoundingMode roundingMode) {
        if (value.scale() == 0
                && value.precision() <= 18
                && supportsLongFast(picture)) {
            try {
                return formatLong(value.longValueExact(), picture);
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        String formatted = formatCanonical(value, picture, roundingMode);
        if (picture.currencySymbol() != '$') {
            formatted = formatted.replace('$', picture.currencySymbol());
        }
        if (picture.decimalComma()) {
            formatted = swapPunctuation(formatted);
        }
        return formatted;
    }

    /** True when the edited picture can use the integer fast path. */
    public static boolean supportsLongFast(Picture picture) {
        if (!picture.edited() || picture.scale() != 0) {
            return false;
        }
        String pattern = picture.editPattern();
        for (int index = 0; index < pattern.length(); index++) {
            char symbol = pattern.charAt(index);
            if (symbol != '9' && symbol != 'Z' && symbol != '*'
                    && symbol != 'B' && symbol != ','
                    && symbol != '/' && symbol != '0') {
                return false;
            }
        }
        return true;
    }

    /** Formats a scale-0 integer edited picture without BigDecimal. */
    public static String formatLong(long value, Picture picture) {
        if (!supportsLongFast(picture)) {
            throw new IllegalArgumentException(
                    "Picture does not support the long fast path: " + picture);
        }
        String pattern = picture.editPattern();
        int capacity = numberPositions(pattern);
        long magnitude = Math.abs(value);
        String digits = Long.toString(magnitude);
        if (digits.length() > capacity) {
            digits = digits.substring(digits.length() - capacity);
        } else if (digits.length() < capacity) {
            char[] padded = new char[capacity];
            Arrays.fill(padded, '0');
            int offset = capacity - digits.length();
            digits.getChars(0, digits.length(), padded, offset);
            digits = new String(padded);
        }

        boolean checkProtection = pattern.indexOf('*') >= 0;
        int significant = capacity;
        int check = 0;
        for (int index = 0; index < pattern.length(); index++) {
            char symbol = pattern.charAt(index);
            if (!digitPosition(symbol)) {
                continue;
            }
            if (digits.charAt(check) != '0' || symbol == '9') {
                significant = check;
                break;
            }
            check++;
        }

        char[] output = new char[pattern.length()];
        int position = 0;
        for (int index = 0; index < pattern.length(); index++) {
            char symbol = pattern.charAt(index);
            if (digitPosition(symbol)) {
                output[index] = integerCharacter(
                        symbol, digits.charAt(position), position,
                        significant, value < 0, checkProtection);
                position++;
                continue;
            }
            output[index] = switch (symbol) {
                case ',' -> significant < position
                        ? ',' : checkProtection ? '*' : ' ';
                case 'B' -> checkProtection
                        && position > 0 && position < significant ? '*' : ' ';
                default -> symbol;
            };
        }
        return new String(output);
    }

    private static String formatCanonical(
            BigDecimal value, Picture picture, RoundingMode roundingMode) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(picture, "picture");
        Objects.requireNonNull(roundingMode, "roundingMode");
        if (!picture.edited()) {
            throw new IllegalArgumentException("Picture is not edited: " + picture);
        }

        String pattern = picture.editPattern();
        StringBuilder prefix = new StringBuilder();
        StringBuilder suffix = new StringBuilder();

        int scale = picture.scale();
        BigDecimal rounded = value.setScale(scale, roundingMode);
        boolean negative = rounded.signum() < 0;
        boolean allZero = rounded.signum() == 0;
        if (allZero && pattern.indexOf('*') >= 0
                && pattern.indexOf('9') < 0 && pattern.indexOf('Z') < 0) {
            StringBuilder filled = new StringBuilder(pattern.length());
            for (int index = 0; index < pattern.length(); index++) {
                char symbol = pattern.charAt(index);
                if (symbol == 'V' || symbol == 'P') {
                    continue;
                }
                filled.append(symbol == '.' ? '.' : '*');
            }
            return filled.toString();
        }

        pattern = stripLeadingFixed(pattern, prefix, negative);
        if (pattern.endsWith("CR") || pattern.endsWith("DB")) {
            String ending = pattern.substring(pattern.length() - 2);
            pattern = pattern.substring(0, pattern.length() - 2);
            if (ending.equals("CR")) {
                suffix.append(negative ? "CR" : "  ");
            } else {
                suffix.append(negative ? "DB" : "  ");
            }
        }
        if (pattern.endsWith("+") || pattern.endsWith("-")) {
            char sign = pattern.charAt(pattern.length() - 1);
            boolean single = pattern.length() == 1
                    || pattern.charAt(pattern.length() - 2) != sign;
            if (single) {
                pattern = pattern.substring(0, pattern.length() - 1);
                suffix.append(negative ? '-' : (sign == '+' ? '+' : ' '));
            }
        }

        int dot = pattern.indexOf('.');
        boolean printDot = dot >= 0;
        if (dot < 0) {
            dot = pattern.indexOf('V');
        }
        String integerPattern = dot >= 0 ? pattern.substring(0, dot) : pattern;
        String fractionPattern = dot >= 0 ? pattern.substring(dot + 1) : "";

        String unscaled = rounded.abs().movePointRight(scale).toBigInteger().toString();
        String integerDigits;
        String fractionDigits;
        if (scale > 0) {
            if (unscaled.length() > scale) {
                integerDigits = unscaled.substring(0, unscaled.length() - scale);
                fractionDigits = unscaled.substring(unscaled.length() - scale);
            } else {
                integerDigits = "0";
                fractionDigits = "0".repeat(scale - unscaled.length()) + unscaled;
            }
        } else {
            integerDigits = unscaled;
            fractionDigits = "";
        }

        int capacity = numberPositions(integerPattern);
        boolean checkProtection = integerPattern.indexOf('*') >= 0;
        if (capacity > 0) {
            if (integerDigits.length() > capacity) {
                integerDigits = integerDigits.substring(
                        integerDigits.length() - capacity);
            } else {
                integerDigits = "0".repeat(capacity - integerDigits.length())
                        + integerDigits;
            }
        } else {
            integerDigits = "";
        }

        int significant = capacity;
        if (checkProtection && capacity > 0) {
            significant = capacity;
            int check = 0;
            for (int index = 0; index < integerPattern.length(); index++) {
                char symbol = integerPattern.charAt(index);
                if (!digitPosition(symbol) && symbol != 'P') {
                    continue;
                }
                if (integerDigits.charAt(check) != '0' || symbol == '9') {
                    significant = check;
                    break;
                }
                check++;
            }
        } else {
            int check = 0;
            for (int index = 0; index < integerPattern.length(); index++) {
                char symbol = integerPattern.charAt(index);
                if (!digitPosition(symbol) && symbol != 'P') {
                    continue;
                }
                if (integerDigits.charAt(check) != '0' || symbol == '9') {
                    significant = check;
                    break;
                }
                check++;
            }
        }

        char floatingSymbol = 0;
        for (int index = 0; index < integerPattern.length(); index++) {
            char symbol = integerPattern.charAt(index);
            if (symbol == '$' || symbol == '+' || symbol == '-') {
                floatingSymbol = symbol;
                break;
            }
        }
        boolean floating = floatingSymbol != 0 && !checkProtection;
        int symbolChar = -1;
        if (floating) {
            if (significant >= capacity) {
                symbolChar = integerPattern.length() - 1;
            } else {
                int digitIndex = 0;
                for (int index = 0; index < integerPattern.length(); index++) {
                    if (digitPosition(integerPattern.charAt(index))) {
                        if (digitIndex == significant) {
                            symbolChar = Math.max(0, index - 1);
                            break;
                        }
                        digitIndex++;
                    }
                }
            }
            if (symbolChar < 0) {
                symbolChar = 0;
            }
        }

        boolean onlySigns = true;
        for (int index = 0; index < pattern.length(); index++) {
            char symbol = pattern.charAt(index);
            if (symbol != '+' && symbol != '-' && symbol != '.'
                    && symbol != 'V' && symbol != 'B' && symbol != '/'
                    && symbol != '0' && symbol != ',' && symbol != '$'
                    && symbol != 'Z') {
                onlySigns = false;
                break;
            }
        }
        if (allZero && onlySigns && pattern.indexOf('9') < 0) {
            return " ".repeat(prefix.length() + pattern.length() + suffix.length());
        }

        StringBuilder output = new StringBuilder(prefix);
        int position = 0;
        for (int index = 0; index < integerPattern.length(); index++) {
            char symbol = integerPattern.charAt(index);
            if (floating && index == symbolChar) {
                if (floatingSymbol == '$') {
                    output.append('$');
                } else if (floatingSymbol == '+') {
                    output.append(negative ? '-' : '+');
                } else {
                    output.append(negative ? '-' : ' ');
                }
                if (digitPosition(symbol)) {
                    position++;
                }
                continue;
            }
            if (floating && index < symbolChar) {
                if (digitPosition(symbol)) {
                    position++;
                    output.append(' ');
                } else if (symbol == 'P') {
                    position++;
                } else if (symbol == ',') {
                    output.append(' ');
                } else if (symbol == 'V') {
                    // implicit decimal point: no character
                } else {
                    output.append(symbol);
                }
                continue;
            }
            if (symbol == 'P') {
                position++;
                continue;
            }
            if (digitPosition(symbol)) {
                char digit = integerDigits.charAt(position);
                output.append(integerCharacter(
                        symbol, digit, position, significant, negative,
                        checkProtection));
                position++;
                continue;
            }
            switch (symbol) {
                case ',' -> output.append(significant < position
                        ? ',' : checkProtection ? '*' : ' ');
                case 'B' -> output.append(
                        checkProtection && position > 0 && position < significant
                                ? '*' : ' ');
                case '0' -> output.append('0');
                case '/' -> output.append('/');
                default -> output.append(symbol);
            }
        }

        if (printDot) {
            output.append('.');
        }
        position = 0;
        for (int index = 0; index < fractionPattern.length(); index++) {
            char symbol = fractionPattern.charAt(index);
            if (digitPosition(symbol)) {
                char digit = position < fractionDigits.length()
                        ? fractionDigits.charAt(position) : '0';
                char character;
                if (symbol == '*') {
                    character = allZero ? '*' : digit;
                } else if (symbol == 'Z') {
                    character = allZero ? ' ' : digit;
                } else if (symbol == '+' || symbol == '-' || symbol == '$') {
                    character = allZero ? ' ' : digit;
                } else {
                    character = digit;
                }
                output.append(character);
                position++;
                continue;
            }
            switch (symbol) {
                case ',' -> output.append(',');
                case 'B' -> output.append(' ');
                case '0' -> output.append('0');
                case '/' -> output.append('/');
                default -> output.append(symbol);
            }
        }

        output.append(suffix);
        return output.toString();
    }

    /**
     * Returns true when the value fits the integer digit positions of the edited picture.
     */
    public static boolean fits(
            BigDecimal value, Picture picture, RoundingMode roundingMode) {
        BigDecimal rounded = value.setScale(picture.scale(), roundingMode);
        String pattern = picture.editPattern();
        pattern = stripLeadingFixed(pattern, new StringBuilder(), rounded.signum() < 0);
        if (pattern.endsWith("CR") || pattern.endsWith("DB")) {
            pattern = pattern.substring(0, pattern.length() - 2);
        }
        if (pattern.endsWith("+") || pattern.endsWith("-")) {
            char sign = pattern.charAt(pattern.length() - 1);
            boolean single = pattern.length() == 1
                    || pattern.charAt(pattern.length() - 2) != sign;
            if (single) {
                pattern = pattern.substring(0, pattern.length() - 1);
            }
        }
        int dot = pattern.indexOf('.');
        if (dot < 0) {
            dot = pattern.indexOf('V');
        }
        String integerPattern = dot >= 0 ? pattern.substring(0, dot) : pattern;
        int capacity = numberPositions(integerPattern);
        if (rounded.abs().compareTo(BigDecimal.ONE) < 0) {
            return true;
        }
        String unscaled = rounded.abs().movePointRight(picture.scale())
                .toBigInteger().toString();
        int integerDigits = picture.scale() > 0
                ? Math.max(1, unscaled.length() - picture.scale())
                : unscaled.length();
        return integerDigits <= capacity;
    }

    public static BigDecimal parse(String text, Picture picture) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(picture, "picture");
        if (!picture.edited()) {
            throw new IllegalArgumentException("Picture is not edited: " + picture);
        }
        String value = text;
        if (picture.currencySymbol() != '$') {
            value = value.replace(picture.currencySymbol(), '$');
        }
        if (picture.decimalComma()) {
            value = swapPunctuation(value);
        }
        value = value.trim();
        boolean negative = false;
        String pattern = picture.editPattern();
        if (pattern.endsWith("CR") || pattern.endsWith("DB")) {
            String ending = pattern.substring(pattern.length() - 2);
            if (value.endsWith(ending)) {
                negative = true;
                value = value.substring(0, value.length() - 2).trim();
            }
        }
        if (value.startsWith("-")) {
            negative = true;
            value = value.substring(1);
        } else if (value.startsWith("+")) {
            value = value.substring(1);
        }
        if (value.endsWith("-")) {
            negative = true;
            value = value.substring(0, value.length() - 1);
        } else if (value.endsWith("+")) {
            value = value.substring(0, value.length() - 1);
        }

        StringBuilder digits = new StringBuilder();
        boolean decimal = false;
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character >= '0' && character <= '9') {
                digits.append(character);
            } else if (character == '.' && !decimal) {
                digits.append('.');
                decimal = true;
            } else if (character == '-' && digits.length() == 0) {
                negative = true;
            }
        }
        if (digits.length() == 0 || digits.toString().equals(".")) {
            return BigDecimal.ZERO;
        }
        String number = digits.toString();
        if (!decimal && pattern.indexOf('V') >= 0 && picture.scale() > 0) {
            int scale = picture.scale();
            if (number.length() <= scale) {
                number = "0." + "0".repeat(scale - number.length()) + number;
            } else {
                number = number.substring(0, number.length() - scale)
                        + "." + number.substring(number.length() - scale);
            }
        }
        BigDecimal result = new BigDecimal(number);
        return negative ? result.negate() : result;
    }

    private static String swapPunctuation(String text) {
        StringBuilder swapped = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            swapped.append(switch (character) {
                case '.' -> ',';
                case ',' -> '.';
                default -> character;
            });
        }
        return swapped.toString();
    }

    private static String stripLeadingFixed(
            String pattern, StringBuilder prefix, boolean negative) {
        String remaining = pattern;
        while (!remaining.isEmpty()) {
            char first = remaining.charAt(0);
            boolean singleSign = (first == '+' || first == '-')
                    && (remaining.length() == 1 || remaining.charAt(1) != first);
            boolean singleCurrency = first == '$'
                    && (remaining.length() == 1 || remaining.charAt(1) != '$');
            if (singleSign) {
                prefix.append(first == '-'
                        ? (negative ? '-' : ' ')
                        : (negative ? '-' : '+'));
                remaining = remaining.substring(1);
                continue;
            }
            if (singleCurrency) {
                prefix.append('$');
                remaining = remaining.substring(1);
                continue;
            }
            break;
        }
        return remaining;
    }

    /**
     * Formats an alphanumeric-edited item (X/A/9 with B, / and 0 insertion characters).
     */
    public static String formatAlphanumeric(String value, String pattern) {
        StringBuilder result = new StringBuilder(pattern.length());
        int input = 0;
        for (int index = 0; index < pattern.length(); index++) {
            char symbol = pattern.charAt(index);
            switch (symbol) {
                case 'B' -> result.append(' ');
                case '/' -> result.append('/');
                case '0' -> result.append('0');
                default -> {
                    if (input < value.length()) {
                        result.append(value.charAt(input++));
                    } else {
                        result.append(' ');
                    }
                }
            }
        }
        return result.toString();
    }

    private static boolean digitPosition(char symbol) {
        return symbol == '9' || symbol == 'Z' || symbol == '*'
                || symbol == '$' || symbol == '+' || symbol == '-';
    }

    private static int digitPositions(String pattern) {
        int count = 0;
        for (int index = 0; index < pattern.length(); index++) {
            if (digitPosition(pattern.charAt(index))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Counts character positions that take part in numeric alignment, including the
     * non-printing scaling positions ({@code P}).
     */
    private static int numberPositions(String pattern) {
        int count = 0;
        for (int index = 0; index < pattern.length(); index++) {
            char symbol = pattern.charAt(index);
            if (digitPosition(symbol) || symbol == 'P') {
                count++;
            }
        }
        return count;
    }

    private static char integerCharacter(
            char symbol, char digit, int position, int significant, boolean negative,
            boolean checkProtection) {
        if (symbol == '9') {
            return digit;
        }
        if (symbol == 'Z') {
            return position < significant ? ' ' : digit;
        }
        if (symbol == '*') {
            return position < significant ? '*' : digit;
        }
        if (significant == 0) {
            if (position == 0) {
                if (symbol == '$') {
                    return '$';
                }
                if (symbol == '+') {
                    return negative ? '-' : '+';
                }
                if (symbol == '-') {
                    return negative ? '-' : ' ';
                }
            }
            return digit;
        }
        int symbolPosition = significant - 1;
        if (position < symbolPosition) {
            return ' ';
        }
        if (position == symbolPosition) {
            if (symbol == '$') {
                return '$';
            }
            if (symbol == '+') {
                return negative ? '-' : '+';
            }
            return negative ? '-' : ' ';
        }
        return digit;
    }
}
