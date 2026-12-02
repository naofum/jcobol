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
package com.github.naofum.jcobol.runtime;

import com.github.naofum.jcobol.encoding.CharacterConversionException;
import com.github.naofum.jcobol.encoding.Cp932FixedNationalCodec;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CobolFieldTest {

    @Test
    void alphanumericFieldPadsAndTruncates() {
        CobolRecord record = new CobolRecord(5);
        CobolField field = record.addAlphanumeric("NAME", 0, 5);

        field.setString("AB");

        assertThat(field.getString()).isEqualTo("AB   ");
        assertThat(field.getBytes()).containsExactly((byte) 'A', (byte) 'B', (byte) ' ', (byte) ' ', (byte) ' ');
    }

    @Test
    void numericDisplayFieldUsesZeroPadding() {
        CobolRecord record = new CobolRecord(3);
        CobolField field = record.addNumericDisplay("N", 0, 3, 0, false);

        field.setDecimal(new BigDecimal("42"));

        assertThat(field.getString()).isEqualTo("042");
        assertThat(field.getDecimal()).isEqualByComparingTo("42");
    }

    @Test
    void separateSignRoundTrips() {
        CobolRecord record = new CobolRecord(8);
        CobolField leading = record.addNumericDisplay(
                "L", 0, 3, 0, true, Picture.SignPosition.LEADING);
        CobolField trailing = record.addNumericDisplay(
                "T", 4, 3, 0, true, Picture.SignPosition.TRAILING);

        leading.setDecimal(new BigDecimal("-42"));
        trailing.setDecimal(new BigDecimal("8"));

        assertThat(record.readBytes(0, 4)).containsExactly(
                (byte) '-', (byte) '0', (byte) '4', (byte) '2');
        assertThat(record.readBytes(4, 4)).containsExactly(
                (byte) '0', (byte) '0', (byte) '8', (byte) '+');
        assertThat(leading.getDecimal()).isEqualByComparingTo("-42");
        assertThat(trailing.getDecimal()).isEqualByComparingTo("8");
    }

    @Test
    void longFastPathRoundTripsIntegerFields() {
        CobolRecord record = new CobolRecord(40);
        CobolField comp = record.addNumericBinary("C", 0, 9, 0, true);
        CobolField packed = record.addNumericPacked("P", 4, 9, 0, true);
        CobolField display = record.addNumericDisplay("D", 9, 9, 0, true);
        CobolField unsigned = record.addNumericBinary("U", 18, 9, 0, false);

        for (long value : new long[] {0, 1, -1, 42, -42, 999_999_999, -999_999_999}) {
            comp.setLongFast(value);
            assertThat(comp.getLongFast()).isEqualTo(value);
            assertThat(comp.getDecimal()).isEqualByComparingTo(
                    BigDecimal.valueOf(value));

            packed.setLongFast(value);
            assertThat(packed.getLongFast()).isEqualTo(value);
            assertThat(packed.getDecimal()).isEqualByComparingTo(
                    BigDecimal.valueOf(value));

            display.setLongFast(value);
            assertThat(display.getLongFast()).isEqualTo(value);
            assertThat(display.getDecimal()).isEqualByComparingTo(
                    BigDecimal.valueOf(value));
        }

        unsigned.setLongFast(123);
        assertThat(unsigned.getLongFast()).isEqualTo(123);
        assertThat(unsigned.getDecimal()).isEqualByComparingTo("123");
    }

    @Test
    void longFastPathMatchesArbitraryPrecisionForRandomValues() {
        CobolRecord record = new CobolRecord(64);
        CobolField comp18 = record.addNumericBinary("C18", 0, 18, 0, true);
        CobolField packed18 = record.addNumericPacked("P18", 8, 18, 0, true);
        CobolField display18 = record.addNumericDisplay("D18", 18, 18, 0, true);

        java.util.Random random = new java.util.Random(42);
        long limit = 1_000_000_000_000_000_000L;
        for (int index = 0; index < 2_000; index++) {
            long value = (long) (random.nextDouble() * limit);
            if (random.nextBoolean()) {
                value = -value;
            }
            comp18.setDecimal(BigDecimal.valueOf(value));
            assertThat(comp18.getLongFast()).isEqualTo(value);

            packed18.setLongFast(value);
            assertThat(packed18.getDecimal()).isEqualByComparingTo(
                    BigDecimal.valueOf(value));

            display18.setLongFast(value);
            assertThat(display18.getDecimal()).isEqualByComparingTo(
                    BigDecimal.valueOf(value));
        }
    }

    @Test
    void longFastPathRejectsScaledAndEditedFields() {
        CobolRecord record = new CobolRecord(32);
        CobolField scaled = record.addNumericBinary("S", 0, 9, 2, true);
        CobolField edited = record.addEdited(
                "E", 4, 10, "Z(9)9", java.nio.charset.StandardCharsets.US_ASCII);
        CobolField floating = record.addNumericFloat("F", 20);

        assertThat(scaled.supportsLongFast()).isFalse();
        assertThat(edited.supportsLongFast()).isFalse();
        assertThat(floating.supportsLongFast()).isFalse();
    }

    @Test
    void multiTableHonorsDependingOnLimits() {
        CobolRecord record = new CobolRecord(20);
        CobolField base = record.addAlphanumeric("V", 0, 1);
        CobolMultiTableField table = record.addMultiTable(
                base,
                new int[] {3, 2},
                new int[] {2, 1},
                new java.util.function.IntSupplier[] {() -> 2, null});

        table.at(2, 2).setString("X");
        assertThat(table.at(2, 2).getString()).isEqualTo("X");
        assertThatThrownBy(() -> table.at(3, 1))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    void fillsFieldBytes() {
        CobolRecord record = new CobolRecord(3);
        CobolField field = record.addAlphanumeric("H", 0, 3);

        field.fill((byte) 0xFF);

        assertThat(record.readBytes(0, 3)).containsExactly(
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF);
    }

    @Test
    void packedDecimalRoundTrips() {
        CobolRecord record = new CobolRecord(4);
        CobolField field = record.addNumericPacked("P", 0, 7, 2, true);

        field.setDecimal(new BigDecimal("-12345.67"));

        assertThat(field.getDecimal()).isEqualByComparingTo("-12345.67");
        assertThat(field.getString()).isEqualTo("-1234567");
    }

    @Test
    void nationalFieldRoundTripsJapaneseText() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNationalUtf16Be("J", 0, 3);

        field.setString("日本語");

        assertThat(field.getString()).isEqualTo("日本語");
        assertThat(field.displayString()).isEqualTo("日本語");
    }

    @Test
    void cp932AlphanumericTruncatesAtCharacterBoundary() {
        CobolRecord record = new CobolRecord(3);
        CobolField field = record.addAlphanumeric(
                "X", 0, 3, Cp932FixedNationalCodec.CP932);

        field.setString("あいう");

        assertThat(record.readBytes(0, 3)).containsExactly(
                (byte) 0x82, (byte) 0xA0, (byte) ' ');
        assertThat(field.getString()).isEqualTo("あ ");
    }

    @Test
    void cp932AlphanumericRejectsUnmappableCharacters() {
        CobolRecord record = new CobolRecord(3);
        CobolField field = record.addAlphanumeric(
                "X", 0, 3, Cp932FixedNationalCodec.CP932);

        assertThatThrownBy(() -> field.setString("\uD83D\uDE00"))
                .isInstanceOf(CharacterConversionException.class)
                .hasMessageContaining("windows-31j");
    }

    @Test
    void cp932MoveKeepsHighValueBytes() {
        CobolRecord record = new CobolRecord(4);
        CobolField source = record.addAlphanumeric(
                "S", 0, 2, Cp932FixedNationalCodec.CP932);
        CobolField target = record.addAlphanumeric(
                "T", 2, 2, Cp932FixedNationalCodec.CP932);
        source.fill((byte) 0xFF);

        target.setFrom(source);

        assertThat(record.readBytes(2, 2)).containsExactly((byte) 0xFF, (byte) 0xFF);
    }

    @Test
    void cp932StoresUndecodableReplacementAsHighValue() {
        CobolRecord record = new CobolRecord(2);
        CobolField field = record.addAlphanumeric(
                "X", 0, 2, Cp932FixedNationalCodec.CP932);

        field.setString("\uFFFD\uFFFD");

        assertThat(record.readBytes(0, 2)).containsExactly((byte) 0xFF, (byte) 0xFF);
    }

    @Test
    void alphanumericMovePadsAndJustifiesBytes() {
        CobolRecord record = new CobolRecord(12);
        CobolField source = record.addAlphanumeric("S", 0, 3);
        CobolField left = record.addAlphanumeric("L", 3, 4);
        CobolField right = record.addAlphanumeric("R", 7, 5).asJustifiedRight();
        source.setString("AB");

        left.setFrom(source);
        right.setFrom(source);

        assertThat(left.getString()).isEqualTo("AB  ");
        assertThat(right.getString()).isEqualTo("  AB ");
    }

    @Test
    void nationalFieldTruncatesWithoutSplittingSurrogatePair() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNationalUtf16Be("N", 0, 3);

        field.setString("\uD83D\uDE00\uD83D\uDE00");

        assertThat(field.getString()).isEqualTo("\uD83D\uDE00 ");
        assertThat(record.readBytes(0, 6)).containsExactly(
                (byte) 0xD8, (byte) 0x3D, (byte) 0xDE, (byte) 0x00,
                (byte) 0x00, (byte) 0x20);
    }

    @Test
    void nationalFieldRejectsUnpairedSurrogate() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNationalUtf16Be("N", 0, 3);

        assertThatThrownBy(() -> field.setString("\uD83D"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("surrogate");
    }

    @Test
    void nationalSetBytesPadsWithNationalSpaces() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNationalUtf16Be("N", 0, 3);

        field.setBytes(new byte[] {0, 65});

        assertThat(record.readBytes(0, 6)).containsExactly(
                (byte) 0x00, (byte) 0x41, (byte) 0x00, (byte) 0x20,
                (byte) 0x00, (byte) 0x20);
        assertThat(field.getString()).isEqualTo("A  ");
    }

    @Test
    void nationalJustifiedRightTruncatesAtCodePointBoundary() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNationalUtf16Be("N", 0, 3)
                .asJustifiedRight();

        field.setString("AB\uD83D\uDE00");

        assertThat(field.getString()).isEqualTo("B\uD83D\uDE00");
    }

    @Test
    void nationalSliceRejectsSurrogateSplit() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNationalUtf16Be("N", 0, 3);
        field.setString("\uD83D\uDE00A");

        assertThatThrownBy(() -> field.slice(1, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("surrogate");
        assertThatThrownBy(() -> field.slice(2, 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("surrogate");
        assertThat(field.slice(3, 1).getString()).isEqualTo("A");
    }

    @Test
    void cp932NationalTableUsesTwoByteSlots() {
        CobolRecord record = new CobolRecord(8);
        CobolTableField table = record.addNationalTableCp932("N", 0, 2, 2);

        table.at(1).setString("日本");

        assertThat(record.readBytes(0, 4)).containsExactly(
                (byte) 0x93, (byte) 0xFA, (byte) 0x96, (byte) 0x7B);
        assertThat(table.at(1).getString()).isEqualTo("日本");
    }

    @Test
    void alphanumericTableUsesRequestedCharset() {
        CobolRecord record = new CobolRecord(4);
        CobolTableField table = record.addAlphanumericTable(
                "X", 0, 2, 2, Cp932FixedNationalCodec.CP932);

        table.at(1).setString("あ");

        assertThat(record.readBytes(0, 2)).containsExactly(
                (byte) 0x82, (byte) 0xA0);
        assertThat(table.at(1).getString()).isEqualTo("あ");
    }

    @Test
    void arithmeticTruncatesToTargetScale() {
        CobolRecord record = new CobolRecord(6);
        CobolField field = record.addNumericDisplay("N", 0, 3, 2, false);

        field.setDecimal(new BigDecimal("1.239"));
        assertThat(field.getDecimal()).isEqualByComparingTo("1.23");

        field.add(new BigDecimal("0.011"));
        assertThat(field.getDecimal()).isEqualByComparingTo("1.24");
    }
}
