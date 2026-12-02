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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    void combiningMarksDoNotAddColumns() {
        assertThat(CharacterWidth.of("か\u3099")).isEqualTo(2);
        assertThat(CharacterWidth.of("\u3099")).isZero();
    }

    @Test
    void formatAndSurrogateCodeUnitsDoNotAddColumns() {
        assertThat(CharacterWidth.of("\u200D")).isZero();
        assertThat(CharacterWidth.of("\uFE0F")).isZero();
        assertThat(CharacterWidth.of("\uD83D")).isZero();
        assertThat(CharacterWidth.of("\uD83D\uDE00")).isEqualTo(2);
    }

    @Test
    void utf16BeRejectsUnpairedSurrogate() {
        Utf16BeNationalCodec codec = new Utf16BeNationalCodec();
        byte[] storage = new byte[4];

        assertThatThrownBy(() -> codec.encode("\uD83D", storage, 0, storage.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("surrogate");
    }

    @Test
    void utf16BeRoundTripsSupplementaryCharacter() {
        Utf16BeNationalCodec codec = new Utf16BeNationalCodec();
        byte[] storage = new byte[4];

        codec.encode("\uD83D\uDE00", storage, 0, storage.length);

        assertThat(codec.decode(storage, 0, storage.length))
                .isEqualTo("\uD83D\uDE00");
    }

    @Test
    void cp932RejectsSupplementaryCodePoints() {
        Cp932FixedNationalCodec codec = new Cp932FixedNationalCodec();
        byte[] storage = new byte[4];

        assertThatThrownBy(() -> codec.encode("\uD83D\uDE00", storage, 0, storage.length))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Supplementary");
    }
}
