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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CobolStringTest {

    @Test
    void delimitedReturnsPrefixBeforeDelimiter() {
        assertThat(CobolString.delimited("ABC   ", " ")).isEqualTo("ABC");
        assertThat(CobolString.delimited("ABC", null)).isEqualTo("ABC");
    }

    @Test
    void stringIntoCopiesAtPointer() {
        CobolRecord record = new CobolRecord(12);
        CobolField target = record.addAlphanumeric("T", 0, 10);
        CobolField pointer = record.addNumericDisplay("P", 10, 2, 0, false);

        target.setString("1234567890");
        pointer.setLong(2);
        CobolString.stringInto(target, pointer, "ABC");

        assertThat(target.getString()).isEqualTo("1ABC567890");
        assertThat(pointer.getLong()).isEqualTo(5);
    }

    @Test
    void stringIntoReportsOverflow() {
        CobolRecord record = new CobolRecord(5);
        CobolField target = record.addAlphanumeric("T", 0, 3);
        CobolField pointer = record.addNumericDisplay("P", 3, 2, 0, false);

        pointer.setLong(1);
        assertThat(CobolString.stringInto(target, pointer, "ABCD")).isTrue();
        assertThat(target.getString()).isEqualTo("ABC");
        assertThat(pointer.getLong()).isEqualTo(4);

        target.setString("   ");
        pointer.setLong(1);
        assertThat(CobolString.stringInto(target, pointer, "XY")).isFalse();
        assertThat(target.getString()).isEqualTo("XY ");
        assertThat(pointer.getLong()).isEqualTo(3);
    }

    @Test
    void stringIntoDoesNotSplitSurrogatePair() {
        CobolRecord record = new CobolRecord(6);
        CobolField target = record.addNationalUtf16Be("T", 0, 3);

        assertThat(CobolString.stringInto(target, null, "\uD83D\uDE00\uD83D\uDE00"))
                .isTrue();
        assertThat(target.getString()).isEqualTo("\uD83D\uDE00 ");
    }

    @Test
    void stringIntoReplacesWholeTargetSurrogatePair() {
        CobolRecord record = new CobolRecord(6);
        CobolField target = record.addNationalUtf16Be("T", 0, 3);
        target.setString("\uD83D\uDE00A");

        assertThat(CobolString.stringInto(target, null, "B")).isFalse();
        assertThat(target.getString()).isEqualTo("B A");
    }

    @Test
    void stringIntoAlphanumericCountsBytes() {
        CobolRecord record = new CobolRecord(8);
        CobolField target = record.addAlphanumeric("T", 0, 6);
        CobolField pointer = record.addNumericDisplay("P", 6, 2, 0, false);
        pointer.setLong(1);

        assertThat(CobolString.stringInto(target, pointer, "あいう")).isTrue();
        assertThat(target.getString()).isEqualTo("あい");
        assertThat(pointer.getLong()).isEqualTo(7);
    }

    @Test
    void unstringBySizeFillsAlphanumericTargetsByBytes() {
        CobolRecord record = new CobolRecord(12);
        CobolField first = record.addAlphanumeric("A", 0, 6);
        CobolField second = record.addAlphanumeric("B", 6, 6);

        CobolString.unstringTallying(
                "あいうえ", new String[0], false, null, null,
                new CobolString.Target(first, null, null),
                new CobolString.Target(second, null, null));

        assertThat(first.getString()).isEqualTo("あい");
        assertThat(second.getString()).isEqualTo("うえ");
    }

    @Test
    void fillDoesNotSplitSurrogatePair() {
        CobolRecord record = new CobolRecord(6);
        CobolField target = record.addNationalUtf16Be("T", 0, 3);

        target.setString(CobolString.fill(target, "\uD83D\uDE00"));

        assertThat(target.getString()).isEqualTo("\uD83D\uDE00 ");
    }

    @Test
    void unstringSplitsIntoTargets() {
        CobolRecord record = new CobolRecord(3);
        CobolField first = record.addAlphanumeric("A", 0, 1);
        CobolField second = record.addAlphanumeric("B", 1, 1);
        CobolField third = record.addAlphanumeric("C", 2, 1);

        CobolString.unstring("X,Y,Z", ",", first, second, third);

        assertThat(first.getString()).isEqualTo("X");
        assertThat(second.getString()).isEqualTo("Y");
        assertThat(third.getString()).isEqualTo("Z");
    }

    @Test
    void unstringCanReturnDelimiterCountAndPointer() {
        CobolRecord record = new CobolRecord(12);
        CobolField first = record.addAlphanumeric("A", 0, 1);
        CobolField second = record.addAlphanumeric("B", 1, 1);
        CobolField delimiter = record.addAlphanumeric("D", 2, 1);
        CobolField count = record.addNumericDisplay("C", 3, 1, 0, false);
        CobolField pointer = record.addNumericDisplay("P", 4, 1, 0, false);
        pointer.setLong(1);

        CobolString.unstring(
                "A,B,C",
                ",",
                pointer,
                new CobolString.Target(first, delimiter, count),
                new CobolString.Target(second, null, null));

        assertThat(first.getString()).isEqualTo("A");
        assertThat(delimiter.getString()).isEqualTo(",");
        assertThat(count.getLong()).isEqualTo(1);
        assertThat(second.getString()).isEqualTo("B");
        assertThat(pointer.getLong()).isEqualTo(5);
    }

    @Test
    void convertingMapsCharacters() {
        assertThat(CobolString.converting("ABCABC", "AC", "XY")).isEqualTo("XBYXBY");
        assertThat(CobolString.converting("abc", "abc", "xyz")).isEqualTo("xyz");
    }

    @Test
    void unstringSupportsMultipleDelimitersAndOverflow() {
        CobolRecord record = new CobolRecord(3);
        CobolField first = record.addAlphanumeric("A", 0, 1);
        CobolField second = record.addAlphanumeric("B", 1, 1);
        CobolField third = record.addAlphanumeric("C", 2, 1);

        boolean overflow = CobolString.unstring(
                "A,B;C",
                new String[] {",", ";"},
                false,
                null,
                new CobolString.Target(first, null, null),
                new CobolString.Target(second, null, null),
                new CobolString.Target(third, null, null));

        assertThat(overflow).isFalse();
        assertThat(first.getString()).isEqualTo("A");
        assertThat(second.getString()).isEqualTo("B");
        assertThat(third.getString()).isEqualTo("C");
    }

    @Test
    void unstringReportsOverflow() {
        CobolRecord record = new CobolRecord(2);
        CobolField first = record.addAlphanumeric("A", 0, 1);
        CobolField second = record.addAlphanumeric("B", 1, 1);

        boolean overflow = CobolString.unstring(
                "X",
                new String[] {","},
                false,
                null,
                new CobolString.Target(first, null, null),
                new CobolString.Target(second, null, null));

        assertThat(overflow).isFalse();
        assertThat(first.getString()).isEqualTo("X");
        assertThat(second.getString()).isEqualTo(" ");

        overflow = CobolString.unstring(
                "X,Y,Z",
                new String[] {","},
                false,
                null,
                new CobolString.Target(first, null, null),
                new CobolString.Target(second, null, null));

        assertThat(overflow).isTrue();
        assertThat(first.getString()).isEqualTo("X");
        assertThat(second.getString()).isEqualTo("Y");

        CobolField pointer = new CobolRecord(1).addNumericDisplay("P", 0, 1, 0, false);
        overflow = CobolString.unstring(
                "X",
                new String[] {","},
                false,
                pointer,
                new CobolString.Target(first, null, null));

        assertThat(overflow).isTrue();
    }

    @Test
    void unstringAllCollapsesConsecutiveDelimiters() {
        CobolRecord record = new CobolRecord(2);
        CobolField first = record.addAlphanumeric("A", 0, 1);
        CobolField second = record.addAlphanumeric("B", 1, 1);

        boolean overflow = CobolString.unstring(
                "X,,Y",
                new String[] {","},
                true,
                null,
                new CobolString.Target(first, null, null),
                new CobolString.Target(second, null, null));

        assertThat(overflow).isFalse();
        assertThat(first.getString()).isEqualTo("X");
        assertThat(second.getString()).isEqualTo("Y");
    }

    @Test
    void tallyAndReplace() {
        assertThat(CobolString.tally("ABACA", "A", CobolString.Mode.ALL)).isEqualTo(3);
        assertThat(CobolString.tally("AAAB", "A", CobolString.Mode.LEADING)).isEqualTo(3);
        assertThat(CobolString.tally("ABACA", null, CobolString.Mode.CHARACTERS)).isEqualTo(5);

        assertThat(CobolString.replace("ABACA", "A", "X", CobolString.ReplaceMode.ALL))
                .isEqualTo("XBXCX");
        assertThat(CobolString.replace("ABACA", "A", "X", CobolString.ReplaceMode.FIRST))
                .isEqualTo("XBACA");
        assertThat(CobolString.replace("ABABA", "AB", "X", CobolString.ReplaceMode.LEADING))
                .isEqualTo("XXA");
        assertThat(CobolString.replace("ABAAB", "AB", "X", CobolString.ReplaceMode.TRAILING))
                .isEqualTo("ABAX");
        assertThat(CobolString.tally("A1A2A3A4", "A", CobolString.Mode.ALL, "3", false))
                .isEqualTo(3);
        assertThat(CobolString.tally("A1A2A3A4", "A", CobolString.Mode.ALL, "3", true))
                .isEqualTo(1);
        assertThat(CobolString.replace(
                "A1A2A3A4", "A", "X", CobolString.ReplaceMode.ALL, "3", true))
                .isEqualTo("A1A2A3X4");
        assertThat(CobolString.converting("A1A2A3A4", "1234", "ABCD", "3", false))
                .isEqualTo("AAABA3A4");
    }
}
