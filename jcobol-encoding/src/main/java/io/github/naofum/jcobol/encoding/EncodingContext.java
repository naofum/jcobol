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

    /** The CP932 ({@code windows-31j}) charset. */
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

    /**
     * Returns the modern profile: UTF-8 for source, data, terminal, and collation, and UTF-16BE for
     * national fields.
     *
     * @return the modern UTF-8 encoding context
     */
    public static EncodingContext modernUtf8() {
        return new EncodingContext(
                StandardCharsets.UTF_8,
                StandardCharsets.UTF_8,
                new Utf16BeNationalCodec(),
                StandardCharsets.UTF_8,
                StandardCharsets.UTF_8);
    }

    /**
     * Returns the legacy profile: UTF-8 source, CP932 data, terminal, and collation, and the CP932
     * two-byte national codec.
     *
     * @return the legacy CP932 encoding context
     */
    public static EncodingContext legacyCp932() {
        return new EncodingContext(
                StandardCharsets.UTF_8,
                CP932,
                new Cp932FixedNationalCodec(),
                CP932,
                CP932);
    }

    /**
     * Returns the charset of COBOL source and copybook files.
     *
     * @return the source charset
     */
    public Charset sourceCharset() {
        return sourceCharset;
    }

    /**
     * Returns the charset of alphanumeric data items and line-sequential file text.
     *
     * @return the data charset
     */
    public Charset dataCharset() {
        return dataCharset;
    }

    /**
     * Returns the codec for national ({@code PIC N}) data items.
     *
     * @return the national codec
     */
    public NationalCodec nationalCodec() {
        return nationalCodec;
    }

    /**
     * Returns the charset for terminal input and output.
     *
     * @return the terminal charset
     */
    public Charset terminalCharset() {
        return terminalCharset;
    }

    /**
     * Returns the charset associated with collation.
     *
     * @return the collation charset
     */
    public Charset collationCharset() {
        return collationCharset;
    }

    /**
     * Returns a copy of this context with a different source charset.
     *
     * @param value the new source charset
     * @return a new encoding context
     */
    public EncodingContext withSourceCharset(Charset value) {
        return new EncodingContext(value, dataCharset, nationalCodec, terminalCharset, collationCharset);
    }

    /**
     * Returns a copy of this context with a different data charset.
     *
     * @param value the new data charset
     * @return a new encoding context
     */
    public EncodingContext withDataCharset(Charset value) {
        return new EncodingContext(sourceCharset, value, nationalCodec, terminalCharset, collationCharset);
    }

    /**
     * Returns a copy of this context with a different national codec.
     *
     * @param value the new national codec
     * @return a new encoding context
     */
    public EncodingContext withNationalCodec(NationalCodec value) {
        return new EncodingContext(sourceCharset, dataCharset, value, terminalCharset, collationCharset);
    }

    /**
     * Returns a copy of this context with a different terminal charset.
     *
     * @param value the new terminal charset
     * @return a new encoding context
     */
    public EncodingContext withTerminalCharset(Charset value) {
        return new EncodingContext(sourceCharset, dataCharset, nationalCodec, value, collationCharset);
    }

    /**
     * Returns a copy of this context with a different collation charset.
     *
     * @param value the new collation charset
     * @return a new encoding context
     */
    public EncodingContext withCollationCharset(Charset value) {
        return new EncodingContext(sourceCharset, dataCharset, nationalCodec, terminalCharset, value);
    }
}
