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
package io.github.naofum.jcobol.runtime;

import io.github.naofum.jcobol.encoding.Cp932FixedNationalCodec;
import io.github.naofum.jcobol.encoding.NationalCodec;
import io.github.naofum.jcobol.encoding.Utf16BeNationalCodec;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * A COBOL working-storage area backed by one byte array.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolRecord {

    private final byte[] storage;
    private final Map<String, CobolField> fields = new LinkedHashMap<>();

    public CobolRecord(int size) {
        if (size < 0) {
            throw new IllegalArgumentException("size must be >= 0");
        }
        this.storage = new byte[size];
        java.util.Arrays.fill(storage, (byte) ' ');
    }

    /**
     * Clears the first {@code length} bytes and removes the field views. Used to reinitialize an
     * INITIAL program without touching LINKAGE storage.
     */
    public void reset(int length) {
        if (length < 0 || length > storage.length) {
            throw new IllegalArgumentException("length is outside the record");
        }
        java.util.Arrays.fill(storage, 0, length, (byte) ' ');
        fields.clear();
    }

    public CobolField addAlphanumeric(String name, int offset, int length) {
        return addAlphanumeric(name, offset, length, StandardCharsets.UTF_8);
    }

    public CobolField addAlphanumeric(String name, int offset, int length, Charset charset) {
        Picture picture = Picture.x(length);
        return add(new CobolField(
                this, name, offset, length, picture, Usage.DISPLAY, charset, null));
    }

    /**
     * Adds a numeric-edited DISPLAY field. The picture text is the expanded edit pattern.
     */
    public CobolField addEdited(
            String name, int offset, int length, String editPattern, Charset charset) {
        return addEdited(name, offset, length, editPattern, charset, "$", false);
    }

    /**
     * Adds a numeric-edited DISPLAY field with a custom currency symbol or comma decimal
     * point.
     */
    public CobolField addEdited(
            String name,
            int offset,
            int length,
            String editPattern,
            Charset charset,
            String currencySymbol,
            boolean decimalComma) {
        Objects.requireNonNull(editPattern, "editPattern");
        Objects.requireNonNull(currencySymbol, "currencySymbol");
        Picture picture = Picture.parse(editPattern)
                .withCurrencySettings(
                        currencySymbol.isEmpty() ? '$' : currencySymbol.charAt(0),
                        decimalComma);
        return add(new CobolField(
                this, name, offset, length, picture, Usage.DISPLAY, charset, null));
    }

    public CobolField addGroup(
            String name, int offset, int length, Charset charset) {
        Picture picture = Picture.x(length);
        return add(new CobolField(
                this, name, offset, length, picture, Usage.DISPLAY,
                charset, null));
    }

    public CobolField addNationalUtf16Be(String name, int offset, int charCount) {
        NationalCodec codec = new Utf16BeNationalCodec();
        Picture picture = Picture.n(charCount);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.NATIONAL), picture, Usage.NATIONAL,
                StandardCharsets.UTF_16BE, codec));
    }

    public CobolField addNationalCp932(String name, int offset, int charCount) {
        NationalCodec codec = new Cp932FixedNationalCodec();
        Picture picture = Picture.n(charCount);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.NATIONAL), picture, Usage.NATIONAL,
                Cp932FixedNationalCodec.CP932, codec));
    }

    public CobolTableField addAlphanumericTable(
            String name, int offset, int elementLength, int occurs) {
        return addAlphanumericTable(
                name, offset, elementLength, occurs, StandardCharsets.UTF_8);
    }

    public CobolTableField addAlphanumericTable(
            String name, int offset, int elementLength, int occurs, Charset charset) {
        return addAlphanumericTable(
                name, offset, elementLength, occurs, elementLength, null, charset);
    }

    public CobolTableField addAlphanumericTable(
            String name, int offset, int elementLength, int occurs, int stride) {
        return addAlphanumericTable(
                name, offset, elementLength, occurs, stride, null, StandardCharsets.UTF_8);
    }

    public CobolTableField addAlphanumericTable(
            String name, int offset, int elementLength, int occurs, int stride,
            Charset charset) {
        return addAlphanumericTable(
                name, offset, elementLength, occurs, stride, null, charset);
    }

    public CobolTableField addAlphanumericTable(
            String name,
            int offset,
            int elementLength,
            int occurs,
            int stride,
            IntSupplier limit) {
        return addAlphanumericTable(
                name, offset, elementLength, occurs, stride, limit,
                StandardCharsets.UTF_8);
    }

    public CobolTableField addAlphanumericTable(
            String name,
            int offset,
            int elementLength,
            int occurs,
            int stride,
            IntSupplier limit,
            Charset charset) {
        Picture picture = Picture.x(elementLength);
        CobolField base = new CobolField(
                this, name, offset, elementLength, picture, Usage.DISPLAY,
                charset, null);
        return addTable(base, occurs, stride, limit);
    }

    public CobolTableField addNationalTableUtf16Be(
            String name, int offset, int charCount, int occurs) {
        Picture picture = Picture.n(charCount);
        return addNationalTableUtf16Be(
                name, offset, charCount, occurs, picture.byteLength(Usage.NATIONAL));
    }

    public CobolTableField addNationalTableUtf16Be(
            String name, int offset, int charCount, int occurs, int stride) {
        return addNationalTableUtf16Be(name, offset, charCount, occurs, stride, null);
    }

    public CobolTableField addNationalTableUtf16Be(
            String name,
            int offset,
            int charCount,
            int occurs,
            int stride,
            IntSupplier limit) {
        Picture picture = Picture.n(charCount);
        CobolField base = new CobolField(
                this, name, offset, picture.byteLength(Usage.NATIONAL), picture, Usage.NATIONAL,
                StandardCharsets.UTF_16BE, new Utf16BeNationalCodec());
        return addTable(base, occurs, stride, limit);
    }

    public CobolTableField addNationalTableCp932(
            String name, int offset, int charCount, int occurs) {
        Picture picture = Picture.n(charCount);
        return addNationalTableCp932(
                name, offset, charCount, occurs, picture.byteLength(Usage.NATIONAL));
    }

    public CobolTableField addNationalTableCp932(
            String name, int offset, int charCount, int occurs, int stride) {
        return addNationalTableCp932(name, offset, charCount, occurs, stride, null);
    }

    public CobolTableField addNationalTableCp932(
            String name,
            int offset,
            int charCount,
            int occurs,
            int stride,
            IntSupplier limit) {
        Picture picture = Picture.n(charCount);
        CobolField base = new CobolField(
                this, name, offset, picture.byteLength(Usage.NATIONAL), picture, Usage.NATIONAL,
                Cp932FixedNationalCodec.CP932, new Cp932FixedNationalCodec());
        return addTable(base, occurs, stride, limit);
    }

    public CobolTableField addNumericDisplayTable(
            String name, int offset, int digits, int scale, boolean signed, int occurs) {
        Picture picture = Picture.numeric(digits, scale, signed);
        return addNumericDisplayTable(
                name, offset, digits, scale, signed, occurs,
                picture.byteLength(Usage.DISPLAY));
    }

    public CobolTableField addNumericDisplayTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride) {
        return addNumericDisplayTable(
                name, offset, digits, scale, signed, occurs, stride, (IntSupplier) null);
    }

    public CobolTableField addNumericDisplayTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride,
            IntSupplier limit) {
        return addNumericDisplayTable(
                name, offset, digits, scale, signed, occurs, stride, limit,
                Picture.SignPosition.EMBEDDED);
    }

    public CobolTableField addNumericDisplayTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride,
            Picture.SignPosition signPosition) {
        return addNumericDisplayTable(
                name, offset, digits, scale, signed, occurs, stride, null, signPosition);
    }

    public CobolTableField addNumericDisplayTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride,
            IntSupplier limit,
            Picture.SignPosition signPosition) {
        Picture picture = Picture.numeric(digits, scale, signed).withSignPosition(signPosition);
        CobolField base = new CobolField(
                this, name, offset, picture.byteLength(Usage.DISPLAY), picture, Usage.DISPLAY,
                StandardCharsets.US_ASCII, null);
        return addTable(base, occurs, stride, limit);
    }

    public CobolTableField addNumericBinaryTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride) {
        return addNumericBinaryTable(
                name, offset, digits, scale, signed, occurs, stride, null);
    }

    public CobolTableField addNumericBinaryTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride,
            IntSupplier limit) {
        Picture picture = Picture.numeric(digits, scale, signed);
        CobolField base = new CobolField(
                this, name, offset, picture.byteLength(Usage.COMP), picture, Usage.COMP,
                StandardCharsets.US_ASCII, null);
        return addTable(base, occurs, stride, limit);
    }

    public CobolTableField addNumericBinary5Table(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride) {
        return addNumericBinary5Table(
                name, offset, digits, scale, signed, occurs, stride, null);
    }

    public CobolTableField addNumericBinary5Table(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride,
            IntSupplier limit) {
        Picture picture = Picture.numeric(digits, scale, signed);
        CobolField base = new CobolField(
                this, name, offset, picture.byteLength(Usage.COMP_5), picture, Usage.COMP_5,
                StandardCharsets.US_ASCII, null);
        return addTable(base, occurs, stride, limit);
    }

    public CobolTableField addNumericPackedTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride) {
        return addNumericPackedTable(
                name, offset, digits, scale, signed, occurs, stride, null);
    }

    public CobolTableField addNumericPackedTable(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            int occurs,
            int stride,
            IntSupplier limit) {
        Picture picture = Picture.numeric(digits, scale, signed);
        CobolField base = new CobolField(
                this, name, offset, picture.byteLength(Usage.COMP_3), picture, Usage.COMP_3,
                StandardCharsets.US_ASCII, null);
        return addTable(base, occurs, stride, limit);
    }

    public CobolMultiTableField addMultiTable(
            CobolField base, int[] occurs, int[] strides) {
        return new CobolMultiTableField(base, occurs, strides);
    }

    public CobolMultiTableField addMultiTable(
            CobolField base, int[] occurs, int[] strides,
            java.util.function.IntSupplier[] limits) {
        return new CobolMultiTableField(base, occurs, strides, limits);
    }

    private CobolTableField addTable(CobolField base, int occurs) {
        return addTable(base, occurs, base.length());
    }

    private CobolTableField addTable(CobolField base, int occurs, int stride) {
        return addTable(base, occurs, stride, null);
    }

    private CobolTableField addTable(
            CobolField base, int occurs, int stride, IntSupplier limit) {
        if (occurs < 1 || stride < base.length()) {
            throw new IllegalArgumentException("Invalid table geometry: " + base.name());
        }
        if (base.offset() + (occurs - 1) * stride + base.length() > storage.length) {
            throw new IllegalArgumentException("Table is outside the record: " + base.name());
        }
        for (int i = 0; i < occurs; i++) {
            base.view(base.offset() + i * stride).initialize();
        }
        return new CobolTableField(base, occurs, stride, limit);
    }

    public CobolField addNumericDisplay(
            String name, int offset, int digits, int scale, boolean signed) {
        return addNumericDisplay(
                name, offset, digits, scale, signed, Picture.SignPosition.EMBEDDED);
    }

    public CobolField addNumericDisplay(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            Picture.SignPosition signPosition) {
        Picture picture = Picture.numeric(digits, scale, signed).withSignPosition(signPosition);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.DISPLAY), picture, Usage.DISPLAY,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField addNumericDisplay(
            String name,
            int offset,
            int digits,
            int scale,
            boolean signed,
            Picture.SignPosition signPosition,
            int scaling) {
        Picture picture = Picture.numeric(digits, scale, signed, scaling)
                .withSignPosition(signPosition);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.DISPLAY), picture, Usage.DISPLAY,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField addNumericPacked(
            String name, int offset, int digits, int scale, boolean signed) {
        return addNumericPacked(name, offset, digits, scale, signed, 0);
    }

    public CobolField addNumericPacked(
            String name, int offset, int digits, int scale, boolean signed, int scaling) {
        Picture picture = Picture.numeric(digits, scale, signed, scaling);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.COMP_3), picture, Usage.COMP_3,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField addNumericBinary(
            String name, int offset, int digits, int scale, boolean signed) {
        return addNumericBinary(name, offset, digits, scale, signed, 0);
    }

    public CobolField addNumericBinary(
            String name, int offset, int digits, int scale, boolean signed, int scaling) {
        Picture picture = Picture.numeric(digits, scale, signed, scaling);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.COMP), picture, Usage.COMP,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField addNumericBinary5(
            String name, int offset, int digits, int scale, boolean signed) {
        return addNumericBinary5(name, offset, digits, scale, signed, 0);
    }

    public CobolField addNumericBinary5(
            String name, int offset, int digits, int scale, boolean signed, int scaling) {
        Picture picture = Picture.numeric(digits, scale, signed, scaling);
        return add(new CobolField(
                this, name, offset, picture.byteLength(Usage.COMP_5), picture, Usage.COMP_5,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField addNumericFloat(String name, int offset) {
        Picture picture = Picture.numeric(7, 0, true);
        return add(new CobolField(
                this, name, offset, 4, picture, Usage.COMP_1,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField addNumericDouble(String name, int offset) {
        Picture picture = Picture.numeric(15, 0, true);
        return add(new CobolField(
                this, name, offset, 8, picture, Usage.COMP_2,
                StandardCharsets.US_ASCII, null));
    }

    public CobolField field(String name) {
        Objects.requireNonNull(name, "name");
        String key = name.toUpperCase(Locale.ROOT);
        int qualifier = key.lastIndexOf('.');
        if (qualifier >= 0) {
            key = key.substring(qualifier + 1);
        }
        CobolField field = fields.get(key);
        if (field == null) {
            throw new IllegalArgumentException("Unknown COBOL field: " + name);
        }
        return field;
    }

    public Collection<CobolField> fields() {
        return Collections.unmodifiableCollection(fields.values());
    }

    public byte[] storage() {
        return storage;
    }

    /**
     * Copies a byte range out of the record. Used for fixed-length file records.
     */
    public byte[] readBytes(int offset, int length) {
        if (offset < 0 || length < 0 || offset + length > storage.length) {
            throw new IllegalArgumentException("Record range is out of bounds");
        }
        return java.util.Arrays.copyOfRange(storage, offset, offset + length);
    }

    /**
     * Copies a byte range into the record and pads the remaining range with spaces.
     */
    public void writeBytes(int offset, byte[] value) {
        Objects.requireNonNull(value, "value");
        writeBytes(offset, value.length, value);
    }

    /**
     * Copies a byte range into the record and pads the whole range with spaces.
     */
    public void writeBytes(int offset, int length, byte[] value) {
        Objects.requireNonNull(value, "value");
        if (offset < 0 || length < 0 || offset + length > storage.length) {
            throw new IllegalArgumentException("Record range is out of bounds");
        }
        java.util.Arrays.fill(storage, offset, offset + length, (byte) ' ');
        System.arraycopy(value, 0, storage, offset, Math.min(value.length, length));
    }

    /**
     * Fills a byte range with a single value. Used for group moves of figurative constants.
     */
    public void fill(int offset, int length, byte value) {
        if (offset < 0 || length < 0 || offset + length > storage.length) {
            throw new IllegalArgumentException("Record range is out of bounds");
        }
        java.util.Arrays.fill(storage, offset, offset + length, value);
    }

    public int size() {
        return storage.length;
    }

    private CobolField add(CobolField field) {
        String key = field.name().toUpperCase(Locale.ROOT);
        if (fields.putIfAbsent(key, field) != null) {
            throw new IllegalArgumentException("Duplicate COBOL field: " + field.name());
        }
        if (field.offset() + field.length() > storage.length) {
            throw new IllegalArgumentException("Field is outside the record: " + field.name());
        }
        field.initialize();
        return field;
    }
}
