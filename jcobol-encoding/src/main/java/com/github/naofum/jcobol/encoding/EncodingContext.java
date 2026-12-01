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

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Character-set policy for a COBOL program or file.
 *
 * <p>The legacy profile reads CP932 data with the two-byte national codec. The modern profile uses
 * UTF-8 text and UTF-16BE national fields for fixed-length records.
 */
public final class EncodingContext {

    public static final Charset CP932 = Cp932FixedNationalCodec.CP932;

    private final Charset sourceCharset;
    private final Charset dataCharset;
    private final NationalCodec nationalCodec;
    private final Charset terminalCharset;
    private final Charset collationCharset;

    private EncodingContext(
            Charset sourceCharset,
            Charset dataCharset,
            NationalCodec nationalCodec,
            Charset terminalCharset,
            Charset collationCharset) {
        this.sourceCharset = Objects.requireNonNull(sourceCharset, "sourceCharset");
        this.dataCharset = Objects.requireNonNull(dataCharset, "dataCharset");
        this.nationalCodec = Objects.requireNonNull(nationalCodec, "nationalCodec");
        this.terminalCharset = Objects.requireNonNull(terminalCharset, "terminalCharset");
        this.collationCharset = Objects.requireNonNull(collationCharset, "collationCharset");
    }

    public static EncodingContext modernUtf8() {
        return new EncodingContext(
                StandardCharsets.UTF_8,
                StandardCharsets.UTF_8,
                new Utf16BeNationalCodec(),
                StandardCharsets.UTF_8,
                StandardCharsets.UTF_8);
    }

    public static EncodingContext legacyCp932() {
        return new EncodingContext(
                StandardCharsets.UTF_8,
                CP932,
                new Cp932FixedNationalCodec(),
                CP932,
                CP932);
    }

    public Charset sourceCharset() {
        return sourceCharset;
    }

    public Charset dataCharset() {
        return dataCharset;
    }

    public NationalCodec nationalCodec() {
        return nationalCodec;
    }

    public Charset terminalCharset() {
        return terminalCharset;
    }

    public Charset collationCharset() {
        return collationCharset;
    }

    public EncodingContext withSourceCharset(Charset value) {
        return new EncodingContext(value, dataCharset, nationalCodec, terminalCharset, collationCharset);
    }

    public EncodingContext withDataCharset(Charset value) {
        return new EncodingContext(sourceCharset, value, nationalCodec, terminalCharset, collationCharset);
    }

    public EncodingContext withNationalCodec(NationalCodec value) {
        return new EncodingContext(sourceCharset, dataCharset, value, terminalCharset, collationCharset);
    }

    public EncodingContext withTerminalCharset(Charset value) {
        return new EncodingContext(sourceCharset, dataCharset, nationalCodec, value, collationCharset);
    }

    public EncodingContext withCollationCharset(Charset value) {
        return new EncodingContext(sourceCharset, dataCharset, nationalCodec, terminalCharset, value);
    }
}
