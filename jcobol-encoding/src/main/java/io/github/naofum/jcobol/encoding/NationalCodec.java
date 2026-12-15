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

/**
 * Converts between a COBOL national item ({@code PIC N}) and its file representation.
 */
public interface NationalCodec {

    /**
     * Returns the number of bytes used by the given number of national characters.
     *
     * @param charCount the number of national characters, as declared by {@code PIC N}
     * @return the field length in bytes
     */
    int byteLength(int charCount);

    /**
     * Returns whether this codec can represent supplementary Unicode code points.
     *
     * @return {@code true} if supplementary code points can be encoded
     */
    default boolean supportsSupplementaryCodePoints() {
        return true;
    }

    /**
     * Decodes a fixed-length national field.
     *
     * @param data the buffer containing the field
     * @param offset the offset of the field in {@code data}
     * @param byteLength the field length in bytes
     * @return the decoded text
     */
    String decode(byte[] data, int offset, int byteLength);

    /**
     * Encodes a national field, padding or truncating to the supplied byte length.
     *
     * @param value the text to encode
     * @param target the buffer receiving the field
     * @param offset the offset of the field in {@code target}
     * @param byteLength the field length in bytes
     */
    void encode(String value, byte[] target, int offset, int byteLength);
}
