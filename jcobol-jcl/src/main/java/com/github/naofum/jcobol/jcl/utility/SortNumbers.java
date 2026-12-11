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

import java.math.BigInteger;
import java.util.Arrays;

/**
 * Numeric field formats of sort control statements: {@code ZD} (zoned decimal with an
 * overpunched sign in the last byte, as JCOBOL writes it), {@code PD} (packed decimal),
 * {@code BI} (unsigned binary), and {@code FI} (signed binary).
 */
final class SortNumbers {

    private SortNumbers() {
    }

    static boolean numeric(String format) {
        return switch (format) {
            case "ZD", "PD", "BI", "FI" -> true;
            default -> false;
        };
    }

    static BigInteger decode(byte[] field, String format) {
        return switch (format) {
            case "ZD" -> zoned(field);
            case "PD" -> packed(field);
            case "BI" -> new BigInteger(1, field);
            case "FI" -> field.length == 0 ? BigInteger.ZERO : new BigInteger(field);
            default -> throw new IllegalArgumentException("Not a numeric format: " + format);
        };
    }

    static byte[] encode(BigInteger value, int length, String format) {
        return switch (format) {
            case "ZD" -> encodeZoned(value, length);
            case "PD" -> encodePacked(value, length);
            case "BI", "FI" -> binary(value, length, format.equals("FI"));
            default -> throw new IllegalArgumentException("Not a numeric format: " + format);
        };
    }

    private static BigInteger zoned(byte[] field) {
        BigInteger result = BigInteger.ZERO;
        boolean negative = false;
        for (int index = 0; index < field.length; index++) {
            int character = field[index] & 0xFF;
            int digit;
            if (character >= '0' && character <= '9') {
                digit = character - '0';
            } else if (index == field.length - 1 && character == '{') {
                digit = 0;
            } else if (index == field.length - 1 && character >= 'A' && character <= 'I') {
                digit = character - 'A' + 1;
            } else if (index == field.length - 1 && character == '}') {
                digit = 0;
                negative = true;
            } else if (index == field.length - 1 && character >= 'J' && character <= 'R') {
                digit = character - 'J' + 1;
                negative = true;
            } else if (index == field.length - 1 && character >= 'p' && character <= 'y') {
                digit = character - 'p';
                negative = true;
            } else if (character == '-') {
                negative = true;
                continue;
            } else {
                digit = 0;
            }
            result = result.multiply(BigInteger.TEN).add(BigInteger.valueOf(digit));
        }
        return negative ? result.negate() : result;
    }

    private static byte[] encodeZoned(BigInteger value, int length) {
        String digits = value.abs().toString();
        if (digits.length() > length) {
            digits = digits.substring(digits.length() - length);
        }
        byte[] result = new byte[length];
        Arrays.fill(result, (byte) '0');
        for (int index = 0; index < digits.length(); index++) {
            result[length - digits.length() + index] = (byte) digits.charAt(index);
        }
        if (value.signum() < 0 && length > 0) {
            int digit = result[length - 1] - '0';
            result[length - 1] = (byte) (digit == 0 ? '}' : 'J' + digit - 1);
        }
        return result;
    }

    private static BigInteger packed(byte[] field) {
        BigInteger result = BigInteger.ZERO;
        boolean negative = false;
        for (int index = 0; index < field.length; index++) {
            int high = (field[index] >> 4) & 0x0F;
            int low = field[index] & 0x0F;
            result = result.multiply(BigInteger.TEN).add(BigInteger.valueOf(Math.min(high, 9)));
            if (index == field.length - 1) {
                negative = low == 0x0D || low == 0x0B;
            } else {
                result = result.multiply(BigInteger.TEN).add(BigInteger.valueOf(Math.min(low, 9)));
            }
        }
        return negative ? result.negate() : result;
    }

    private static byte[] encodePacked(BigInteger value, int length) {
        String digits = value.abs().toString();
        int capacity = length * 2 - 1;
        if (digits.length() > capacity) {
            digits = digits.substring(digits.length() - capacity);
        }
        StringBuilder nibbles = new StringBuilder();
        nibbles.append("0".repeat(capacity - digits.length())).append(digits);
        byte[] result = new byte[length];
        for (int index = 0; index < length; index++) {
            int high = nibbles.charAt(index * 2) - '0';
            int low = index == length - 1 ? (value.signum() < 0 ? 0x0D : 0x0C) : nibbles.charAt(index * 2 + 1) - '0';
            result[index] = (byte) ((high << 4) | low);
        }
        return result;
    }

    private static byte[] binary(BigInteger value, int length, boolean signed) {
        byte[] bytes = value.toByteArray();
        byte[] result = new byte[length];
        byte fill = signed && value.signum() < 0 ? (byte) 0xFF : 0;
        Arrays.fill(result, fill);
        int copy = Math.min(length, bytes.length);
        System.arraycopy(bytes, bytes.length - copy, result, length - copy, copy);
        return result;
    }
}
