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

class PictureTest {

    @Test
    void parsesAlphabeticPictureAsAlphanumeric() {
        Picture picture = Picture.parse("A(5)");

        assertThat(picture.kind()).isEqualTo(Picture.Kind.ALPHANUMERIC);
        assertThat(picture.characterLength()).isEqualTo(5);
        assertThat(picture.edited()).isFalse();
    }

    @Test
    void countsEverySymbolInMixedAlphanumericPicture() {
        Picture picture = Picture.parse("X(3)9(2)");

        assertThat(picture.kind()).isEqualTo(Picture.Kind.ALPHANUMERIC);
        assertThat(picture.characterLength()).isEqualTo(5);
        assertThat(picture.edited()).isFalse();
    }

    @Test
    void impliedDecimalDoesNotOccupyStorage() {
        Picture picture = Picture.parse("Z(3)V99");

        assertThat(picture.kind()).isEqualTo(Picture.Kind.ALPHANUMERIC);
        assertThat(picture.characterLength()).isEqualTo(5);
        assertThat(picture.scale()).isEqualTo(2);
        assertThat(picture.edited()).isTrue();
    }

    @Test
    void keepsNumericEditedPicture() {
        Picture picture = Picture.parse("9(3)B");

        assertThat(picture.kind()).isEqualTo(Picture.Kind.ALPHANUMERIC);
        assertThat(picture.characterLength()).isEqualTo(4);
        assertThat(picture.edited()).isTrue();
    }

    @Test
    void scalingPositionsDoNotOccupyStorage() {
        Picture picture = Picture.parse("Z(3)PP");

        assertThat(picture.kind()).isEqualTo(Picture.Kind.ALPHANUMERIC);
        assertThat(picture.characterLength()).isEqualTo(3);
        assertThat(picture.edited()).isTrue();
    }

    @Test
    void parsesNationalPicture() {
        Picture picture = Picture.parse("N(4)");

        assertThat(picture.kind()).isEqualTo(Picture.Kind.NATIONAL);
        assertThat(picture.characterLength()).isEqualTo(4);
        assertThat(picture.byteLength(Usage.NATIONAL)).isEqualTo(8);
    }
}
