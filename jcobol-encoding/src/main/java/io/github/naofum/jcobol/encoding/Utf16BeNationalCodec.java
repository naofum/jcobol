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

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Modern national codec: two bytes per UTF-16 code unit, big endian.
 *
 * <p>This keeps fixed-length national records deterministic while the rest of the modern output
 * uses UTF-8.
 */
public final class Utf16BeNationalCodec implements NationalCodec {

    /** Creates a UTF-16BE national codec. */
    public Utf16BeNationalCodec() {
    }

    @Override
    public int byteLength(int charCount) {
        if (charCount < 0) {
            throw new IllegalArgumentException("charCount must be >= 0");
        }
        return charCount * 2;
    }

    @Override
    public String decode(byte[] data, int offset, int byteLength) {
        if (byteLength % 2 != 0) {
            throw new IllegalArgumentException("UTF-16BE national fields must have an even byte length");
        }
        return new String(data, offset, byteLength, StandardCharsets.UTF_16BE);
    }

    @Override
    public void encode(String value, byte[] target, int offset, int byteLength) {
        if (byteLength % 2 != 0) {
            throw new IllegalArgumentException("UTF-16BE national fields must have an even byte length");
        }
        int maxUnits = byteLength / 2;
        StringBuilder truncated = new StringBuilder();
        int units = 0;
        for (int i = 0; i < value.length(); ) {
            int codePoint = value.codePointAt(i);
            if (codePoint >= Character.MIN_SURROGATE
                    && codePoint <= Character.MAX_SURROGATE) {
                throw new CharacterConversionException(
                        "Unpaired UTF-16 surrogate in national value: U+"
                                + Integer.toHexString(codePoint).toUpperCase());
            }
            int codePointUnits = Character.charCount(codePoint);
            if (units + codePointUnits > maxUnits) {
                break;
            }
            truncated.appendCodePoint(codePoint);
            units += codePointUnits;
            i += codePointUnits;
        }

        byte[] encoded = truncated.toString().getBytes(StandardCharsets.UTF_16BE);
        Arrays.fill(target, offset, offset + byteLength, (byte) 0x00);
        for (int i = 0; i < byteLength; i += 2) {
            target[offset + i] = 0x00;
            target[offset + i + 1] = 0x20;
        }
        System.arraycopy(encoded, 0, target, offset, Math.min(encoded.length, byteLength));
    }
}
