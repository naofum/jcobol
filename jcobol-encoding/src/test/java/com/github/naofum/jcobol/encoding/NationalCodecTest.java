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
package com.github.naofum.jcobol.encoding;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class NationalCodecTest {

    @Test
    void cp932FixedRoundTripsJapaneseText() {
        Cp932FixedNationalCodec codec = new Cp932FixedNationalCodec();
        byte[] storage = new byte[codec.byteLength(3)];

        codec.encode("日本語", storage, 0, storage.length);

        assertThat(storage).hasSize(6);
        assertThat(codec.decode(storage, 0, storage.length)).isEqualTo("日本語");
    }

    @Test
    void cp932FixedPadsSingleByteCharacters() {
        Cp932FixedNationalCodec codec = new Cp932FixedNationalCodec();
        byte[] storage = new byte[codec.byteLength(2)];

        codec.encode("A", storage, 0, storage.length);

        assertThat(storage).containsExactly((byte) 'A', (byte) ' ', (byte) ' ', (byte) ' ');
        assertThat(codec.decode(storage, 0, storage.length)).isEqualTo("A ");
    }

    @Test
    void utf16BeRoundTripsJapaneseText() {
        Utf16BeNationalCodec codec = new Utf16BeNationalCodec();
        byte[] storage = new byte[codec.byteLength(3)];

        codec.encode("日本語", storage, 0, storage.length);

        assertThat(codec.decode(storage, 0, storage.length)).isEqualTo("日本語");
    }

    @Test
    void utf16BePadsShortValues() {
        Utf16BeNationalCodec codec = new Utf16BeNationalCodec();
        byte[] storage = new byte[codec.byteLength(4)];

        codec.encode("A", storage, 0, storage.length);

        assertThat(codec.decode(storage, 0, storage.length)).isEqualTo("A   ");
    }

    @Test
    void displayWidthCountsFullWidthCharactersAsTwoColumns() {
        assertThat(CharacterWidth.of("ABC")).isEqualTo(3);
        assertThat(CharacterWidth.of("日本語")).isEqualTo(6);
    }
}
