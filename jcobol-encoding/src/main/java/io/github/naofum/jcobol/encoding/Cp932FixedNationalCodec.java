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
package io.github.naofum.jcobol.encoding;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.util.Arrays;

/**
 * Legacy CP932 national codec: one character occupies a two-byte slot.
 *
 * <p>This is a PoC implementation of the layout used by the target legacy files. Single-byte
 * characters are padded with a space. The exact padding rule must be confirmed against real
 * files before production use (risk R11 in PLAN.md).
 */
public final class Cp932FixedNationalCodec implements NationalCodec {

    /** The CP932 ({@code windows-31j}) charset. */
    public static final Charset CP932 = Charset.forName("windows-31j");

    /** Creates a CP932 fixed two-byte national codec. */
    public Cp932FixedNationalCodec() {
    }

    @Override
    public int byteLength(int charCount) {
        if (charCount < 0) {
            throw new IllegalArgumentException("charCount must be >= 0");
        }
        return charCount * 2;
    }

    @Override
    public boolean supportsSupplementaryCodePoints() {
        return false;
    }

    @Override
    public String decode(byte[] data, int offset, int byteLength) {
        if (byteLength % 2 != 0) {
            throw new IllegalArgumentException("CP932 fixed national fields must have an even byte length");
        }
        StringBuilder result = new StringBuilder(byteLength / 2);
        for (int i = 0; i < byteLength; i += 2) {
            int first = data[offset + i] & 0xFF;
            int second = data[offset + i + 1] & 0xFF;
            if (first == 0x00 || (first == 0x20 && second == 0x20)) {
                result.append(' ');
                continue;
            }
            if (isLeadByte(first)) {
                result.append(decodeOne(first, second));
            } else {
                result.append(decodeOne(first, -1));
                if (second != 0x00 && second != 0x20) {
                    result.append(decodeOne(second, -1));
                }
            }
        }
        return result.toString();
    }

    @Override
    public void encode(String value, byte[] target, int offset, int byteLength) {
        if (byteLength % 2 != 0) {
            throw new IllegalArgumentException("CP932 fixed national fields must have an even byte length");
        }
        Arrays.fill(target, offset, offset + byteLength, (byte) 0x20);
        int slot = offset;
        int end = offset + byteLength;
        for (int i = 0; i < value.length() && slot + 1 < end; ) {
            int codePoint = value.codePointAt(i);
            if (Character.isSupplementaryCodePoint(codePoint)) {
                throw new CharacterConversionException(
                        "Supplementary code points are not supported by the CP932 national codec: U+"
                                + Integer.toHexString(codePoint).toUpperCase());
            }
            byte[] encoded = encodeCp932(codePoint);
            if (encoded.length == 1) {
                target[slot] = encoded[0];
                target[slot + 1] = 0x20;
            } else if (encoded.length == 2) {
                target[slot] = encoded[0];
                target[slot + 1] = encoded[1];
            } else {
                throw new IllegalArgumentException(
                        "CP932 encoded a character to an unexpected byte length: " + encoded.length);
            }
            slot += 2;
            i += Character.charCount(codePoint);
        }
    }

    private static boolean isLeadByte(int value) {
        return (value >= 0x81 && value <= 0x9F) || (value >= 0xE0 && value <= 0xFC);
    }

    private static String decodeOne(int first, int second) {
        if (second < 0) {
            return new String(new byte[] {(byte) first}, CP932);
        }
        return new String(new byte[] {(byte) first, (byte) second}, CP932);
    }

    private static byte[] encodeCp932(int codePoint) {
        CharsetEncoder encoder = CP932.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            ByteBuffer buffer = encoder.encode(CharBuffer.wrap(Character.toChars(codePoint)));
            byte[] result = new byte[buffer.remaining()];
            buffer.get(result);
            return result;
        } catch (CharacterCodingException e) {
            throw new CharacterConversionException(
                    "Character cannot be encoded as CP932: U+"
                            + Integer.toHexString(codePoint).toUpperCase(),
                    e);
        }
    }
}
