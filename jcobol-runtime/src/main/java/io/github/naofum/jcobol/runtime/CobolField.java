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

import io.github.naofum.jcobol.encoding.CharacterConversionException;
import io.github.naofum.jcobol.encoding.NationalCodec;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * A view over a COBOL field inside a {@link CobolRecord}.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolField {

    private static final byte[][] SINGLE_BYTES = new byte[128][];
    private static final ThreadLocal<java.util.Map<Charset, CharsetEncoder>> ENCODERS =
            ThreadLocal.withInitial(java.util.HashMap::new);

    static {
        for (int index = 0; index < SINGLE_BYTES.length; index++) {
            SINGLE_BYTES[index] = new byte[] {(byte) index};
        }
    }

    private final CobolRecord record;
    private final String name;
    private final int offset;
    private final int length;
    private final Picture picture;
    private final Usage usage;
    private final Charset charset;
    private final NationalCodec nationalCodec;
    private boolean justifiedRight;
    private boolean blankWhenZero;
    private IntSupplier activeLengthSupplier;

    CobolField(
            CobolRecord record,
            String name,
            int offset,
            int length,
            Picture picture,
            Usage usage,
            Charset charset,
            NationalCodec nationalCodec) {
        this.record = Objects.requireNonNull(record, "record");
        this.name = Objects.requireNonNull(name, "name");
        this.offset = offset;
        this.length = length;
        this.picture = Objects.requireNonNull(picture, "picture");
        this.usage = Objects.requireNonNull(usage, "usage");
        this.charset = Objects.requireNonNull(charset, "charset");
        this.nationalCodec = nationalCodec;
        if (offset < 0 || length < 0 || offset + length > record.size()) {
            throw new IllegalArgumentException("Field " + name + " is outside the record");
        }
        if (picture.isNational() && nationalCodec == null) {
            throw new IllegalArgumentException("PIC N field requires a national codec: " + name);
        }
        if (picture.isNumeric() && usage == Usage.NATIONAL) {
            throw new IllegalArgumentException("Numeric field cannot use NATIONAL usage: " + name);
        }
    }

    CobolField view(int newOffset) {
        CobolField view = new CobolField(
                record, name, newOffset, length, picture, usage, charset, nationalCodec);
        view.justifiedRight = justifiedRight;
        view.blankWhenZero = blankWhenZero;
        view.activeLengthSupplier = activeLengthSupplier;
        return view;
    }

    public CobolField asJustifiedRight() {
        justifiedRight = true;
        return this;
    }

    public CobolField asBlankWhenZero() {
        blankWhenZero = true;
        return this;
    }

    public CobolField withActiveLength(IntSupplier supplier) {
        this.activeLengthSupplier = supplier;
        return this;
    }

    private int activeLength() {
        if (activeLengthSupplier == null) {
            return length;
        }
        return Math.max(0, Math.min(activeLengthSupplier.getAsInt(), length));
    }

    public String name() {
        return name;
    }

    public int offset() {
        return offset;
    }

    public int length() {
        return length;
    }

    public Picture picture() {
        return picture;
    }

    public Usage usage() {
        return usage;
    }

    public void initialize() {
        if (picture.alphanumericEdited()) {
            writeText(CobolEdited.formatAlphanumeric("", picture.editPattern()));
            return;
        }
        if (picture.edited()) {
            setDecimal(BigDecimal.ZERO);
            return;
        }
        switch (picture.kind()) {
            case ALPHANUMERIC -> Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
            case NATIONAL -> nationalCodec.encode(
                    " ".repeat(picture.characterLength()), record.storage(), offset, length);
            case NUMERIC -> setDecimal(BigDecimal.ZERO);
        }
    }

    /**
     * Fills an alphanumeric-edited item with a raw byte, preserving B, / and 0 insertion
     * characters from the PICTURE.
     */
    public void fillAlphanumericEdited(byte value) {
        if (!picture.alphanumericEdited()) {
            fill(value);
            return;
        }
        String pattern = picture.editPattern();
        for (int index = 0; index < length; index++) {
            char symbol = index < pattern.length() ? pattern.charAt(index) : ' ';
            byte character = switch (symbol) {
                case 'B' -> (byte) ' ';
                case '0' -> (byte) '0';
                case '/' -> (byte) '/';
                default -> value;
            };
            record.storage()[offset + index] = character;
        }
    }

    public void fill(byte value) {
        Arrays.fill(record.storage(), offset, offset + length, value);
    }

    public String getString() {
        return switch (picture.kind()) {
            case ALPHANUMERIC -> new String(
                    record.storage(), offset, activeLength(), charset);
            case NATIONAL -> nationalCodec.decode(record.storage(), offset, length);
            case NUMERIC -> usage == Usage.COMP_1 || usage == Usage.COMP_2
                    ? formatFloating()
                    : formatNumeric();
        };
    }

    public String displayString() {
        return getString();
    }

    /**
     * Returns the character representation used by INSPECT. Numeric DISPLAY items expose
     * their digit characters without an embedded overpunched sign.
     */
    public String inspectString() {
        if (picture.kind() == Picture.Kind.NUMERIC && usage == Usage.DISPLAY) {
            String text = formatNumeric();
            if (!picture.separateSign() && text.startsWith("-")) {
                return text.substring(1);
            }
            return text;
        }
        return getString();
    }

    /**
     * Returns a numeric value without its operational sign, as used when moving to an
     * alphanumeric item.
     */
    public String unsignedString() {
        String text = getString();
        if (picture.kind() != Picture.Kind.NUMERIC) {
            return text;
        }
        if (text.startsWith("-") || text.startsWith("+")) {
            return text.substring(1);
        }
        if (text.endsWith("-") || text.endsWith("+")) {
            return text.substring(0, text.length() - 1);
        }
        return text;
    }

    /**
     * Returns the underlying characters without interpreting a numeric picture.
     * Used by class conditions, which must not fail on invalid numeric data.
     */
    public String rawString() {
        if (picture.kind() == Picture.Kind.NATIONAL) {
            return nationalCodec.decode(record.storage(), offset, length);
        }
        int size = picture.kind() == Picture.Kind.ALPHANUMERIC ? activeLength() : length;
        return new String(record.storage(), offset, size, charset);
    }

    /**
     * Returns a class-test string. Numeric DISPLAY data that can be formatted is returned in
     * its numeric form (so a signed value is "-1"); invalid data falls back to raw bytes.
     */
    public String classString() {
        if (picture.kind() == Picture.Kind.NUMERIC
                && usage != Usage.COMP_1 && usage != Usage.COMP_2) {
            try {
                return unsignedString();
            } catch (RuntimeException e) {
                return rawString();
            }
        }
        return rawString();
    }

    /**
     * Stores an initial VALUE without applying JUSTIFIED RIGHT. COBOL initialization is
     * independent of the JUSTIFIED clause.
     */
    public void initializeString(String value) {
        Objects.requireNonNull(value, "value");
        if (picture.kind() == Picture.Kind.NATIONAL) {
            String prepared = prepareNationalValue(
                    value, picture.characterLength(), false);
            nationalCodec.encode(prepared, record.storage(), offset, length);
            return;
        }
        byte[] encoded = encodeAtCharacterBoundary(value, length);
        Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        System.arraycopy(encoded, 0, record.storage(), offset, encoded.length);
    }

    public void initializeDecimal(BigDecimal value) {
        boolean saved = blankWhenZero;
        blankWhenZero = false;
        try {
            setDecimal(value);
        } finally {
            blankWhenZero = saved;
        }
    }

    public void initializeEdited(String value) {
        boolean saved = blankWhenZero;
        blankWhenZero = false;
        try {
            setString(value);
        } finally {
            blankWhenZero = saved;
        }
    }

    public void setStringRaw(String value) {
        Objects.requireNonNull(value, "value");
        writeText(value);
    }

    public void setString(String value) {
        Objects.requireNonNull(value, "value");
        if (picture.alphanumericEdited()) {
            writeText(CobolEdited.formatAlphanumeric(value, picture.editPattern()));
            return;
        }
        if (picture.edited()) {
            if (value.trim().isEmpty()) {
                writeAlphanumeric(value);
                return;
            }
            try {
                setDecimal(CobolEdited.parse(value, picture));
            } catch (RuntimeException e) {
                writeAlphanumeric(value);
            }
            return;
        }
        switch (picture.kind()) {
            case ALPHANUMERIC -> writeAlphanumeric(value);
            case NATIONAL -> writeNational(value);
            case NUMERIC -> {
                String trimmed = value.trim();
                setDecimal(trimmed.isEmpty() ? BigDecimal.ZERO : new BigDecimal(trimmed));
            }
        }
    }

    private void writeText(String value) {
        byte[] encoded = encodeAtCharacterBoundary(value, length);
        Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        System.arraycopy(encoded, 0, record.storage(), offset, encoded.length);
    }

    private void writeNational(String value) {
        String prepared = prepareNationalValue(
                value, picture.characterLength(), justifiedRight);
        nationalCodec.encode(prepared, record.storage(), offset, length);
    }

    /**
     * Truncates or pads a national value in UTF-16 code units without splitting a surrogate
     * pair. {@code maxUnits} is the COBOL character length of the field.
     */
    private String prepareNationalValue(String value, int maxUnits, boolean rightJustified) {
        Objects.requireNonNull(value, "value");
        rejectUnpairedSurrogates(value);
        if (!nationalCodec.supportsSupplementaryCodePoints()
                && value.codePoints().anyMatch(Character::isSupplementaryCodePoint)) {
            throw new CharacterConversionException(
                    "Supplementary code points are not supported by "
                            + nationalCodec.getClass().getSimpleName());
        }
        if (!rightJustified) {
            return truncateToCodeUnits(value, maxUnits);
        }
        String suffix = suffixByCodeUnits(value, maxUnits);
        return " ".repeat(maxUnits - suffix.length()) + suffix;
    }

    private static String truncateToCodeUnits(String value, int maxUnits) {
        int units = 0;
        int end = 0;
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            int codePointUnits = Character.charCount(codePoint);
            if (units + codePointUnits > maxUnits) {
                break;
            }
            units += codePointUnits;
            index += codePointUnits;
            end = index;
        }
        return value.substring(0, end);
    }

    private static String suffixByCodeUnits(String value, int maxUnits) {
        int units = 0;
        int start = value.length();
        while (start > 0) {
            int codePoint = value.codePointBefore(start);
            int codePointUnits = Character.charCount(codePoint);
            if (units + codePointUnits > maxUnits) {
                break;
            }
            units += codePointUnits;
            start -= codePointUnits;
        }
        return value.substring(start);
    }

    private static void rejectUnpairedSurrogates(String value) {
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length()
                        || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    throw new CharacterConversionException(
                            "Unpaired UTF-16 surrogate in national value: U+"
                                    + Integer.toHexString(character).toUpperCase());
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                throw new CharacterConversionException(
                        "Unpaired UTF-16 surrogate in national value: U+"
                                + Integer.toHexString(character).toUpperCase());
            }
        }
    }

    public BigDecimal getDecimal() {
        if (picture.edited()) {
            return CobolEdited.parse(getString(), picture);
        }
        if (!picture.isNumeric()) {
            throw new IllegalStateException("Field is not numeric: " + name);
        }
        if (supportsLongFast()) {
            try {
                return BigDecimal.valueOf(getLongFast());
            } catch (ArithmeticException ignored) {
                // Fall back to the arbitrary-precision path.
            }
        }
        return decodeDecimal(record.storage(), offset, length);
    }

    /** True when this item has a numeric PICTURE. */
    public boolean isNumeric() {
        return picture.isNumeric();
    }

    /**
     * Decodes a numeric value from a record image without touching this field's own storage.
     * Used by SORT / MERGE key comparison.
     */
    public BigDecimal decodeDecimal(byte[] storage, int start, int count) {
        if (!picture.isNumeric()) {
            throw new IllegalStateException("Field is not numeric: " + name);
        }
        BigDecimal stored = switch (usage) {
            case DISPLAY -> readDisplayDecimal(storage, start, count);
            case COMP_1 -> BigDecimal.valueOf(
                    ByteBuffer.wrap(storage, start, 4).order(ByteOrder.BIG_ENDIAN).getFloat());
            case COMP_2 -> BigDecimal.valueOf(
                    ByteBuffer.wrap(storage, start, 8).order(ByteOrder.BIG_ENDIAN).getDouble());
            case COMP_3 -> readPackedDecimal(storage, start, count);
            case COMP, COMP_5 -> readBinaryDecimal(storage, start, count);
            case INDEX -> readBinaryDecimal(storage, start, count);
            case NATIONAL -> throw new IllegalStateException("Invalid numeric usage: " + usage);
        };
        return applyScaling(stored);
    }

    public void setDecimal(BigDecimal value) {
        setDecimal(value, RoundingMode.DOWN);
    }

    public void setDecimal(BigDecimal value, RoundingMode roundingMode) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(roundingMode, "roundingMode");
        if (picture.edited()) {
            writeEdited(value, roundingMode);
            return;
        }
        if (!picture.isNumeric()) {
            throw new IllegalStateException("Field is not numeric: " + name);
        }
        if (value.scale() == 0
                && value.precision() <= 18
                && supportsLongFast()) {
            try {
                setLongFast(value.longValueExact());
                return;
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        BigDecimal stored = removeScaling(value);
        switch (usage) {
            case DISPLAY -> writeDisplayDecimal(stored, roundingMode);
            case COMP_1 -> writeFloat(stored.floatValue());
            case COMP_2 -> writeDouble(stored.doubleValue());
            case COMP_3 -> writePackedDecimal(stored, roundingMode);
            case COMP, COMP_5 -> writeBinaryDecimal(stored, roundingMode);
            case INDEX -> writeBinaryDecimal(stored, roundingMode);
            case NATIONAL -> throw new IllegalStateException("Invalid numeric usage: " + usage);
        }
    }

    private BigDecimal applyScaling(BigDecimal stored) {
        if (picture.scaling() > 0) {
            return stored.movePointRight(picture.scaling());
        }
        if (picture.scaling() < 0) {
            return stored.movePointLeft(-picture.scaling());
        }
        return stored;
    }

    private BigDecimal removeScaling(BigDecimal value) {
        if (picture.scaling() > 0) {
            return value.movePointLeft(picture.scaling());
        }
        if (picture.scaling() < 0) {
            return value.movePointRight(-picture.scaling());
        }
        return value;
    }

    /**
     * Returns true when the value can be represented without losing significant digits.
     */
    public boolean fits(BigDecimal value, RoundingMode roundingMode) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(roundingMode, "roundingMode");
        if (picture.edited()) {
            return CobolEdited.fits(value, picture, roundingMode);
        }
        if (!picture.isNumeric()) {
            return false;
        }
        if (usage == Usage.COMP_1) {
            return Float.isFinite(value.floatValue());
        }
        if (usage == Usage.COMP_2) {
            return Double.isFinite(value.doubleValue());
        }
        BigDecimal stored = removeScaling(value);
        BigDecimal scaled = stored.setScale(picture.scale(), roundingMode);
        String digits = scaled.movePointRight(picture.scale()).toBigInteger().abs().toString();
        return digits.length() <= picture.digits();
    }

    public long getLong() {
        if (supportsLongFast()) {
            try {
                return getLongFast();
            } catch (ArithmeticException ignored) {
                // Fall back to the arbitrary-precision path.
            }
        }
        return getDecimal().longValue();
    }

    public void setLong(long value) {
        if (supportsLongFast()) {
            setLongFast(value);
            return;
        }
        setDecimal(BigDecimal.valueOf(value));
    }

    /** True when this field can be read/written through the long fast path. */
    public boolean supportsLongFast() {
        if (picture.edited()
                || !picture.isNumeric()
                || picture.scale() != 0
                || picture.scaling() != 0
                || picture.digits() > 18) {
            return false;
        }
        return switch (usage) {
            case DISPLAY, COMP_3 -> true;
            case COMP, COMP_5, INDEX -> length == 2 || length == 4 || length == 8;
            default -> false;
        };
    }

    /** Reads a scale-0 integer without creating a BigDecimal. */
    public long getLongFast() {
        if (!supportsLongFast()) {
            throw new IllegalStateException(
                    "Field does not support the long fast path: " + name);
        }
        return switch (usage) {
            case DISPLAY -> readDisplayLong();
            case COMP_3 -> readPackedLong();
            case COMP, COMP_5, INDEX -> readBinaryLong();
            default -> throw new IllegalStateException(
                    "Unsupported fast-path usage: " + usage);
        };
    }

    /** Writes a scale-0 integer without creating a BigDecimal. */
    public void setLongFast(long value) {
        if (!supportsLongFast()) {
            throw new IllegalStateException(
                    "Field does not support the long fast path: " + name);
        }
        if (value == Long.MIN_VALUE) {
            setDecimal(BigDecimal.valueOf(value));
            return;
        }
        switch (usage) {
            case DISPLAY -> writeDisplayLong(value);
            case COMP_3 -> writePackedLong(value);
            case COMP, COMP_5, INDEX -> writeBinaryLong(value);
            default -> throw new IllegalStateException(
                    "Unsupported fast-path usage: " + usage);
        }
    }

    /** Returns true when the value fits the PICTURE without truncation. */
    public boolean fitsLong(long value) {
        if (!supportsLongFast()
                || value == Long.MIN_VALUE
                || (!picture.signed() && value < 0)) {
            return false;
        }
        long maximum = pow10(picture.digits()) - 1;
        return Math.abs(value) <= maximum;
    }

    private static long pow10(int digits) {
        long value = 1;
        for (int index = 0; index < digits; index++) {
            value *= 10;
        }
        return value;
    }

    public byte[] getBytes() {
        return Arrays.copyOfRange(record.storage(), offset, offset + activeLength());
    }

    public void setBytes(byte[] value) {
        if (picture.kind() == Picture.Kind.NATIONAL) {
            nationalCodec.encode(
                    " ".repeat(picture.characterLength()), record.storage(), offset, length);
        } else {
            Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        }
        int copyLength = Math.min(value.length, length);
        System.arraycopy(value, 0, record.storage(), offset, copyLength);
    }

    public CobolField slice(int start, int length) {
        if (start < 1 || length < 1) {
            throw new IllegalArgumentException(
                    "Reference modification requires start >= 1 and length >= 1");
        }
        int byteStart;
        int byteLength;
        Picture slicePicture;
        if (picture.kind() == Picture.Kind.NATIONAL) {
            byteStart = (start - 1) * 2;
            byteLength = length * 2;
            slicePicture = Picture.n(length);
        } else if (picture.kind() == Picture.Kind.ALPHANUMERIC) {
            byteStart = start - 1;
            byteLength = length;
            slicePicture = Picture.x(length);
        } else if (picture.kind() == Picture.Kind.NUMERIC && usage == Usage.DISPLAY) {
            byteStart = start - 1;
            byteLength = length;
            slicePicture = Picture.x(length);
        } else {
            throw new IllegalStateException(
                    "Reference modification requires an alphanumeric item: " + name);
        }
        if (byteStart + byteLength > this.length) {
            throw new IndexOutOfBoundsException(
                    "Reference modification is outside " + name);
        }
        if (picture.kind() == Picture.Kind.NATIONAL
                && charset.equals(StandardCharsets.UTF_16BE)) {
            validateNationalSlice(byteStart, byteLength);
        }
        return new CobolField(
                record,
                name,
                offset + byteStart,
                byteLength,
                slicePicture,
                usage,
                charset,
                nationalCodec);
    }

    public CobolField sliceFrom(int start) {
        int characters = picture.kind() == Picture.Kind.NATIONAL
                ? this.length / 2 : this.length;
        return slice(start, characters - start + 1);
    }

    private void validateNationalSlice(int byteStart, int byteLength) {
        int end = byteStart + byteLength;
        if (byteStart > 0
                && isLowSurrogateUnit(byteStart)
                && isHighSurrogateUnit(byteStart - 2)) {
            throw new IllegalArgumentException(
                    "Reference modification splits a UTF-16 surrogate pair in " + name);
        }
        if (end < length
                && isHighSurrogateUnit(end - 2)
                && isLowSurrogateUnit(end)) {
            throw new IllegalArgumentException(
                    "Reference modification splits a UTF-16 surrogate pair in " + name);
        }
    }

    private boolean isHighSurrogateUnit(int relativeOffset) {
        int unit = surrogateUnitAt(relativeOffset);
        return unit >= 0xD800 && unit <= 0xDBFF;
    }

    private boolean isLowSurrogateUnit(int relativeOffset) {
        int unit = surrogateUnitAt(relativeOffset);
        return unit >= 0xDC00 && unit <= 0xDFFF;
    }

    private int surrogateUnitAt(int relativeOffset) {
        if (relativeOffset < 0 || relativeOffset + 1 >= length) {
            return -1;
        }
        int absolute = offset + relativeOffset;
        return ((record.storage()[absolute] & 0xFF) << 8)
                | (record.storage()[absolute + 1] & 0xFF);
    }

    public void setFrom(CobolField other) {
        if (picture.kind() == Picture.Kind.ALPHANUMERIC
                && (picture.alphanumericEdited()
                        || other.picture.alphanumericEdited())) {
            if (this == other) {
                return;
            }
            if (picture.alphanumericEdited()) {
                setString(other.getString());
            } else {
                writeText(other.getString());
            }
            return;
        }
        if (picture.edited() && other.picture.isNumeric()) {
            setDecimal(other.getDecimal());
            return;
        }
        if (picture.edited()) {
            if (other.picture.isNumeric() || other.picture.edited()) {
                setDecimal(other.getDecimal());
            } else {
                setString(other.getString());
            }
            return;
        }
        if (picture.isNumeric()
                && (other.picture.isNumeric() || other.picture.edited())) {
            setDecimal(other.getDecimal());
            return;
        }
        if (picture.kind() == Picture.Kind.ALPHANUMERIC
                && !picture.edited()
                && other.picture.kind() == Picture.Kind.NUMERIC) {
            writeText(other.unsignedString());
            return;
        }
        if (copiesBytesFrom(other)) {
            int count = other.activeLength();
            byte[] storage = record.storage();
            byte[] copy = Arrays.copyOfRange(
                    other.record.storage(), other.offset, other.offset + count);
            Arrays.fill(storage, offset, offset + length, (byte) ' ');
            int position = justifiedRight ? offset + length - count : offset;
            System.arraycopy(copy, 0, storage, position, count);
            return;
        }
        setString(other.getString());
    }

    /**
     * An alphanumeric-to-alphanumeric MOVE between items with the same charset copies bytes
     * when the source fits, so undecodable bytes such as HIGH-VALUE are preserved.
     */
    private boolean copiesBytesFrom(CobolField other) {
        return picture.kind() == Picture.Kind.ALPHANUMERIC
                && other.picture.kind() == Picture.Kind.ALPHANUMERIC
                && !picture.edited() && !picture.alphanumericEdited()
                && !other.picture.edited() && !other.picture.alphanumericEdited()
                && activeLengthSupplier == null
                && charset.equals(other.charset)
                && other.activeLength() <= length;
    }

    public void add(CobolField other) {
        if (supportsLongFast() && other.supportsLongFast()) {
            try {
                long result = Math.addExact(
                        getLongFast(), other.getLongFast());
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        add(other.getDecimal());
    }

    public void add(BigDecimal value) {
        if (value.scale() == 0
                && value.precision() <= 18
                && supportsLongFast()) {
            try {
                long result = Math.addExact(
                        getLongFast(), value.longValueExact());
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        setDecimal(getDecimal().add(value));
    }

    public void add(long value) {
        if (supportsLongFast()) {
            try {
                long result = Math.addExact(getLongFast(), value);
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        add(BigDecimal.valueOf(value));
    }

    public void subtract(CobolField other) {
        if (supportsLongFast() && other.supportsLongFast()) {
            try {
                long result = Math.subtractExact(
                        getLongFast(), other.getLongFast());
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        subtract(other.getDecimal());
    }

    public void subtract(BigDecimal value) {
        if (value.scale() == 0
                && value.precision() <= 18
                && supportsLongFast()) {
            try {
                long result = Math.subtractExact(
                        getLongFast(), value.longValueExact());
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        setDecimal(getDecimal().subtract(value));
    }

    public void subtract(long value) {
        if (supportsLongFast()) {
            try {
                long result = Math.subtractExact(getLongFast(), value);
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        subtract(BigDecimal.valueOf(value));
    }

    public void multiply(BigDecimal value) {
        if (value.scale() == 0
                && value.precision() <= 18
                && supportsLongFast()) {
            try {
                long result = Math.multiplyExact(
                        getLongFast(), value.longValueExact());
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        setDecimal(getDecimal().multiply(value));
    }

    public void multiply(CobolField other) {
        if (supportsLongFast() && other.supportsLongFast()) {
            try {
                long result = Math.multiplyExact(
                        getLongFast(), other.getLongFast());
                if (fitsLong(result)) {
                    setLongFast(result);
                    return;
                }
            } catch (ArithmeticException ignored) {
                // Fall through to the arbitrary-precision path.
            }
        }
        multiply(other.getDecimal());
    }

    public void divide(BigDecimal divisor) {
        if (divisor.signum() == 0) {
            throw new ArithmeticException("Division by zero");
        }
        int scale = Math.max(picture.scale(), 0) + 4;
        setDecimal(getDecimal().divide(divisor, scale, RoundingMode.DOWN));
    }

    public void divide(CobolField other) {
        divide(other.getDecimal());
    }

    public int compareTo(Object other) {
        if (other instanceof CobolField field) {
            boolean numeric = picture.isNumeric() || picture.edited();
            boolean otherNumeric = field.picture.isNumeric() || field.picture.edited();
            if (numeric && otherNumeric) {
                return getDecimal().compareTo(field.getDecimal());
            }
            if (picture.kind() == Picture.Kind.NUMERIC
                    && field.picture.kind() != Picture.Kind.NUMERIC) {
                return compareText(unsignedString(), field.getString());
            }
            if (field.picture.kind() == Picture.Kind.NUMERIC
                    && picture.kind() != Picture.Kind.NUMERIC) {
                return compareText(getString(), field.unsignedString());
            }
            return compareText(getString(), field.getString());
        }
        if (other instanceof BigDecimal decimal) {
            if (picture.isNumeric() || picture.edited()) {
                return getDecimal().compareTo(decimal);
            }
            String text = getString().trim();
            if (!text.isEmpty()) {
                try {
                    return new BigDecimal(text).compareTo(decimal);
                } catch (NumberFormatException ignored) {
                    // fall through to text comparison
                }
            }
            return compareText(getString(), decimal.toPlainString());
        }
        if (other instanceof Number number) {
            BigDecimal decimal = new BigDecimal(number.toString());
            if (picture.isNumeric() || picture.edited()) {
                return getDecimal().compareTo(decimal);
            }
            String text = getString().trim();
            if (!text.isEmpty()) {
                try {
                    return new BigDecimal(text).compareTo(decimal);
                } catch (NumberFormatException ignored) {
                    // fall through to text comparison
                }
            }
            return compareText(getString(), decimal.toPlainString());
        }
        if (other instanceof String text) {
            if (picture.kind() == Picture.Kind.NUMERIC) {
                return compareText(unsignedString(), text);
            }
            return compareText(getString(), text);
        }
        return compareText(getString(), String.valueOf(other));
    }

    private static int compareText(String left, String right) {
        int length = Math.max(left.length(), right.length());
        return CobolCollating.compare(padRight(left, length), padRight(right, length));
    }

    private static String padRight(String value, int length) {
        if (value.length() >= length) {
            return value;
        }
        return value + " ".repeat(length - value.length());
    }

    public Object getObject() {
        if (picture.edited()) {
            return getString();
        }
        if (picture.isNumeric()) {
            if (usage == Usage.COMP_1 || usage == Usage.COMP_2) {
                return getDecimal();
            }
            return picture.scale() == 0 && picture.digits() <= 18 ? getLong() : getDecimal();
        }
        return getString();
    }

    public void setObject(Object value) {
        if (value == null) {
            initialize();
        } else if (value instanceof byte[] bytes) {
            setBytes(bytes);
        } else if (value instanceof Number number) {
            setDecimal(new BigDecimal(number.toString()));
        } else {
            setString(value.toString());
        }
    }

    @Override
    public String toString() {
        return displayString();
    }

    private void writeAlphanumeric(String value) {
        byte[] encoded = justifiedRight
                ? encodeRightAtCharacterBoundary(value, length)
                : encodeAtCharacterBoundary(value, length);
        Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        int position = justifiedRight ? offset + length - encoded.length : offset;
        System.arraycopy(encoded, 0, record.storage(), position, encoded.length);
    }

    private byte[] encodeRightAtCharacterBoundary(String value, int limit) {
        int start = value.length();
        int bytes = 0;
        while (start > 0) {
            int codePoint = value.codePointBefore(start);
            byte[] encoded = encodeCodePoint(codePoint);
            if (bytes + encoded.length > limit) {
                break;
            }
            bytes += encoded.length;
            start -= Character.charCount(codePoint);
        }
        ByteArrayOutputStream result = new ByteArrayOutputStream(bytes);
        for (int index = start; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            result.writeBytes(encodeCodePoint(codePoint));
            index += Character.charCount(codePoint);
        }
        return result.toByteArray();
    }

    private void writeEdited(BigDecimal value, RoundingMode roundingMode) {
        if (blankWhenZero && value.signum() == 0) {
            Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
            return;
        }
        String text = CobolEdited.format(value, picture, roundingMode);
        Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        if (charset.equals(StandardCharsets.US_ASCII) && isAscii(text)) {
            int count = Math.min(text.length(), length);
            for (int index = 0; index < count; index++) {
                record.storage()[offset + index] = (byte) text.charAt(index);
            }
            return;
        }
        byte[] encoded = text.getBytes(charset);
        System.arraycopy(
                encoded, 0, record.storage(), offset,
                Math.min(encoded.length, length));
    }

    private static boolean isAscii(String text) {
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    private byte[] encodeAtCharacterBoundary(String value, int maxBytes) {
        if (asciiCompatible() && isAscii(value)) {
            int count = Math.min(value.length(), maxBytes);
            byte[] result = new byte[count];
            for (int index = 0; index < count; index++) {
                result[index] = (byte) value.charAt(index);
            }
            return result;
        }
        if (!needsCodePointEncoding(value)) {
            byte[] whole = encodeWhole(value);
            if (whole != null && whole.length <= maxBytes) {
                return whole;
            }
        }
        ByteArrayOutputStream accepted = new ByteArrayOutputStream(
                Math.min(maxBytes, value.length() * 2));
        for (int index = 0; index < value.length(); ) {
            int codePoint = value.codePointAt(index);
            byte[] bytes = encodeCodePoint(codePoint);
            if (accepted.size() + bytes.length > maxBytes) {
                break;
            }
            accepted.writeBytes(bytes);
            index += Character.charCount(codePoint);
        }
        return accepted.toByteArray();
    }

    /** Charset of this item's character data. */
    Charset charset() {
        return charset;
    }

    /**
     * U+FFFD (HIGH-VALUE), surrogates, and US-ASCII replacement need per-code-point handling;
     * anything else can be encoded in one pass.
     */
    private boolean needsCodePointEncoding(String value) {
        if (charset.equals(StandardCharsets.US_ASCII)) {
            return true;
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == '\uFFFD' || Character.isSurrogate(character)) {
                return true;
            }
        }
        return false;
    }

    /** Encodes the whole value, or returns {@code null} when a character is unmappable. */
    private byte[] encodeWhole(String value) {
        if (charset.equals(StandardCharsets.UTF_8)) {
            return value.getBytes(StandardCharsets.UTF_8);
        }
        try {
            ByteBuffer buffer = encoder().encode(CharBuffer.wrap(value));
            byte[] result = new byte[buffer.remaining()];
            buffer.get(result);
            return result;
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /**
     * Encodes one code point in this item's charset. Used by STRING to fill alphanumeric
     * receiving items by bytes.
     */
    byte[] encodeCodePoint(int codePoint) {
        if (codePoint < 0x80 && asciiCompatible()) {
            return SINGLE_BYTES[codePoint];
        }
        if (codePoint < 0 || codePoint > Character.MAX_CODE_POINT
                || (codePoint >= Character.MIN_SURROGATE
                        && codePoint <= Character.MAX_SURROGATE)) {
            throw new CharacterConversionException(
                    "Invalid Unicode code point: U+"
                            + Integer.toHexString(codePoint).toUpperCase());
        }
        boolean ascii = charset.equals(StandardCharsets.US_ASCII);
        if (codePoint == 0xFFFD
                && (ascii || charset.equals(StandardCharsets.UTF_8)
                        || !encoder().canEncode((char) codePoint))) {
            // An undecodable byte such as HIGH-VALUE (0xFF) reads back as U+FFFD.
            return new byte[] {(byte) 0xFF};
        }
        if (ascii) {
            // US-ASCII items hold numeric DISPLAY text; keep the historical '?' replacement.
            return SINGLE_BYTES['?'];
        }
        try {
            ByteBuffer buffer = encoder().encode(
                    CharBuffer.wrap(Character.toChars(codePoint)));
            byte[] result = new byte[buffer.remaining()];
            buffer.get(result);
            return result;
        } catch (CharacterCodingException e) {
            throw new CharacterConversionException(
                    "Character cannot be encoded as " + charset.name() + ": U+"
                            + Integer.toHexString(codePoint).toUpperCase(),
                    e);
        }
    }

    /** A strict encoder for this charset, reused per thread. */
    private CharsetEncoder encoder() {
        return ENCODERS.get().computeIfAbsent(charset, value -> value.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT));
    }

    private boolean asciiCompatible() {
        return charset.equals(StandardCharsets.UTF_8)
                || charset.equals(StandardCharsets.US_ASCII)
                || charset.equals(StandardCharsets.ISO_8859_1)
                || charset.name().equalsIgnoreCase("windows-31j");
    }

    private String formatNumeric() {
        if (supportsLongFast()
                && picture.scale() == 0
                && picture.scaling() == 0) {
            long value = getLongFast();
            if (value != Long.MIN_VALUE) {
                if (blankWhenZero && value == 0) {
                    return " ".repeat(length);
                }
                long magnitude = Math.abs(value);
                String digits = Long.toString(magnitude);
                int width = picture.digits();
                if (digits.length() > width) {
                    digits = digits.substring(digits.length() - width);
                } else if (digits.length() < width) {
                    char[] padded = new char[width];
                    Arrays.fill(padded, '0');
                    digits.getChars(0, digits.length(), padded, width - digits.length());
                    digits = new String(padded);
                }
                if (picture.separateSign()) {
                    String sign = value < 0 ? "-" : "+";
                    return picture.signPosition() == Picture.SignPosition.LEADING
                            ? sign + digits : digits + sign;
                }
                return (value < 0 ? "-" : "") + digits;
            }
        }
        return formatNumericSlow();
    }

    private String formatNumericSlow() {
        BigDecimal value = getDecimal();
        if (blankWhenZero && value.signum() == 0) {
            return " ".repeat(length);
        }
        BigInteger unscaled = value.movePointRight(picture.scale()).toBigInteger();
        String digits = unscaled.abs().toString();
        int width = picture.digits() + Math.max(0, picture.scaling());
        if (digits.length() > width) {
            digits = digits.substring(digits.length() - width);
        } else if (digits.length() < width) {
            digits = "0".repeat(width - digits.length()) + digits;
        }
        if (picture.separateSign()) {
            String sign = value.signum() < 0 ? "-" : "+";
            return picture.signPosition() == Picture.SignPosition.LEADING
                    ? sign + digits : digits + sign;
        }
        return (value.signum() < 0 ? "-" : "") + digits;
    }

    private String formatFloating() {
        return getDecimal().stripTrailingZeros().toPlainString();
    }

    private long readDisplayLong() {
        int start = offset;
        int end = offset + length;
        boolean negative = false;
        if (picture.separateSign()) {
            int signIndex = picture.signPosition() == Picture.SignPosition.LEADING
                    ? offset : offset + length - 1;
            char sign = (char) (record.storage()[signIndex] & 0xFF);
            if (sign == '-') {
                negative = true;
            } else if (sign != '+' && sign != ' ') {
                throw new ArithmeticException(
                        "Invalid sign in " + name + ": " + sign);
            }
            if (picture.signPosition() == Picture.SignPosition.LEADING) {
                start = offset + 1;
            } else {
                end = offset + length - 1;
            }
        }
        long value = 0;
        boolean anyDigit = false;
        int overpunchIndex = picture.signPosition() == Picture.SignPosition.LEADING_EMBEDDED
                ? start : end - 1;
        for (int index = start; index < end; index++) {
            int raw = record.storage()[index] & 0xFF;
            if (raw == 0 || raw == ' ') {
                continue;
            }
            char character = (char) raw;
            if (character >= '0' && character <= '9') {
                value = Math.addExact(
                        Math.multiplyExact(value, 10), character - '0');
                anyDigit = true;
                continue;
            }
            if (character == '-' && !anyDigit) {
                negative = true;
                continue;
            }
            if (character == '+' && !anyDigit) {
                continue;
            }
            int overpunch = !picture.separateSign()
                    && index == overpunchIndex
                    ? overpunchDigit(character) : -1;
            if (overpunch >= 0) {
                value = Math.addExact(
                        Math.multiplyExact(value, 10), overpunch);
                anyDigit = true;
                if (character == '}'
                        || (character >= 'J' && character <= 'R')) {
                    negative = true;
                }
                continue;
            }
            throw new ArithmeticException(
                    "Invalid numeric DISPLAY data in " + name + ": " + character);
        }
        return negative ? -value : value;
    }

    private void writeDisplayLong(long value) {
        long magnitude = Math.abs(value);
        long modulus = pow10(picture.digits());
        magnitude %= modulus;
        String digits = Long.toString(magnitude);
        int width = picture.digits();
        if (digits.length() > width) {
            digits = digits.substring(digits.length() - width);
        } else if (digits.length() < width) {
            digits = "0".repeat(width - digits.length()) + digits;
        }
        Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        if (blankWhenZero && value == 0) {
            return;
        }
        int dataOffset = offset;
        if (picture.separateSign()) {
            int signOffset = picture.signPosition() == Picture.SignPosition.LEADING
                    ? offset : offset + width;
            record.storage()[signOffset] = (byte) (value < 0 ? '-' : '+');
            if (picture.signPosition() == Picture.SignPosition.LEADING) {
                dataOffset = offset + 1;
            }
        }
        for (int index = 0; index < width; index++) {
            record.storage()[dataOffset + index] = (byte) digits.charAt(index);
        }
        if (picture.signed()
                && !picture.separateSign()
                && value < 0) {
            int signDigit = picture.signPosition() == Picture.SignPosition.LEADING_EMBEDDED
                    ? offset : offset + width - 1;
            int digit = record.storage()[signDigit] - '0';
            record.storage()[signDigit] =
                    (byte) (digit == 0 ? '}' : ('J' + digit - 1));
        }
    }

    private long readPackedLong() {
        int bytes = length;
        int sign = record.storage()[offset + bytes - 1] & 0x0F;
        long value = 0;
        int digits = 0;
        for (int index = 0; index < bytes; index++) {
            int current = record.storage()[offset + index] & 0xFF;
            if (index < bytes - 1) {
                value = Math.addExact(
                        Math.multiplyExact(value, 100),
                        ((current >> 4) & 0x0F) * 10 + (current & 0x0F));
                digits += 2;
            } else {
                value = Math.addExact(
                        Math.multiplyExact(value, 10),
                        (current >> 4) & 0x0F);
                digits++;
            }
        }
        if (digits > picture.digits()) {
            value %= pow10(picture.digits());
        }
        return sign == 0x0D ? -value : value;
    }

    private void writePackedLong(long value) {
        long magnitude = Math.abs(value);
        magnitude %= pow10(picture.digits());
        String digits = Long.toString(magnitude);
        int width = picture.digits();
        if (digits.length() > width) {
            digits = digits.substring(digits.length() - width);
        } else if (digits.length() < width) {
            digits = "0".repeat(width - digits.length()) + digits;
        }
        if (digits.length() % 2 == 0) {
            digits = "0" + digits;
        }
        byte[] bytes = new byte[length];
        int byteIndex = 0;
        for (int index = 0; index < digits.length() - 1; index += 2) {
            int high = digits.charAt(index) - '0';
            int low = digits.charAt(index + 1) - '0';
            bytes[byteIndex++] = (byte) ((high << 4) | low);
        }
        int lastDigit = digits.charAt(digits.length() - 1) - '0';
        bytes[byteIndex] = (byte) ((lastDigit << 4)
                | (value < 0 ? 0x0D : 0x0C));
        System.arraycopy(bytes, 0, record.storage(), offset, length);
    }

    private long readBinaryLong() {
        long raw = 0;
        for (int index = 0; index < length; index++) {
            raw = (raw << 8) | (record.storage()[offset + index] & 0xFF);
        }
        if (picture.signed() && length < 8) {
            int shift = 64 - length * 8;
            raw = (raw << shift) >> shift;
        }
        if (!picture.signed() && raw < 0) {
            throw new ArithmeticException(
                    "Unsigned binary value exceeds long: " + name);
        }
        return raw;
    }

    private void writeBinaryLong(long value) {
        long raw = value;
        if (!picture.signed()) {
            raw = Math.abs(raw);
        }
        if (usage != Usage.COMP_5) {
            long modulus = pow10(picture.digits());
            if (Math.abs(raw) >= modulus) {
                raw %= modulus;
            }
        }
        for (int index = length - 1; index >= 0; index--) {
            record.storage()[offset + index] = (byte) (raw & 0xFF);
            raw >>= 8;
        }
    }

    private BigDecimal readDisplayDecimal(byte[] storage, int offset, int length) {
        int start = offset;
        int end = offset + length;
        boolean negative = false;
        if (picture.separateSign()) {
            int signIndex = picture.signPosition() == Picture.SignPosition.LEADING
                    ? offset : offset + length - 1;
            char sign = (char) (storage[signIndex] & 0xFF);
            if (sign == '-') {
                negative = true;
            } else if (sign != '+' && sign != ' ') {
                throw new IllegalArgumentException(
                        "Invalid sign in " + name + ": " + sign);
            }
            if (picture.signPosition() == Picture.SignPosition.LEADING) {
                start = offset + 1;
            } else {
                end = offset + length - 1;
            }
        }
        StringBuilder digits = new StringBuilder(length);
        int overpunchIndex = picture.signPosition() == Picture.SignPosition.LEADING_EMBEDDED
                ? start : end - 1;
        for (int i = start; i < end; i++) {
            int raw = storage[i] & 0xFF;
            if (raw == 0 || raw == ' ') {
                continue;
            }
            char character = (char) raw;
            if (character >= '0' && character <= '9') {
                digits.append(character);
                continue;
            }
            if (character == '-' && digits.isEmpty()) {
                negative = true;
                continue;
            }
            if (character == '+' && digits.isEmpty()) {
                continue;
            }
            int overpunch = !picture.separateSign() && i == overpunchIndex
                    ? overpunchDigit(character) : -1;
            if (overpunch >= 0) {
                digits.append((char) ('0' + overpunch));
                if (character == '}' || (character >= 'J' && character <= 'R')) {
                    negative = true;
                }
                continue;
            }
            throw new IllegalArgumentException(
                    "Invalid numeric DISPLAY data in " + name + ": " + character);
        }
        if (digits.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal value = new BigDecimal(new BigInteger(digits.toString()), picture.scale());
        return negative ? value.negate() : value;
    }

    private void writeDisplayDecimal(BigDecimal value, RoundingMode roundingMode) {
        BigDecimal truncated = value.setScale(picture.scale(), roundingMode);
        BigInteger unscaled = truncated.movePointRight(picture.scale()).toBigInteger();
        String digits = unscaled.abs().toString();
        int width = picture.digits();
        if (digits.length() > width) {
            digits = digits.substring(digits.length() - width);
        } else if (digits.length() < width) {
            digits = "0".repeat(width - digits.length()) + digits;
        }
        Arrays.fill(record.storage(), offset, offset + length, (byte) ' ');
        if (blankWhenZero && truncated.signum() == 0) {
            return;
        }
        int dataOffset = offset;
        if (picture.separateSign()) {
            int signOffset = picture.signPosition() == Picture.SignPosition.LEADING
                    ? offset : offset + width;
            record.storage()[signOffset] = (byte) (truncated.signum() < 0 ? '-' : '+');
            if (picture.signPosition() == Picture.SignPosition.LEADING) {
                dataOffset = offset + 1;
            }
        }
        for (int i = 0; i < width; i++) {
            record.storage()[dataOffset + i] = (byte) digits.charAt(i);
        }
        if (picture.signed()
                && !picture.separateSign()
                && truncated.signum() < 0) {
            int signDigit = picture.signPosition() == Picture.SignPosition.LEADING_EMBEDDED
                    ? offset : offset + width - 1;
            int digit = record.storage()[signDigit] - '0';
            record.storage()[signDigit] =
                    (byte) (digit == 0 ? '}' : ('J' + digit - 1));
        }
    }

    private BigDecimal readPackedDecimal(byte[] storage, int offset, int length) {
        int bytes = length;
        int sign = storage[offset + bytes - 1] & 0x0F;
        StringBuilder digits = new StringBuilder(bytes * 2);
        for (int i = 0; i < bytes; i++) {
            int value = storage[offset + i] & 0xFF;
            digits.append((char) ('0' + (value >> 4)));
            if (i < bytes - 1) {
                digits.append((char) ('0' + (value & 0x0F)));
            }
        }
        String text = digits.toString();
        if (text.length() > picture.digits()) {
            text = text.substring(text.length() - picture.digits());
        }
        BigDecimal value = new BigDecimal(new BigInteger(text), picture.scale());
        return sign == 0x0D ? value.negate() : value;
    }

    private void writePackedDecimal(BigDecimal value, RoundingMode roundingMode) {
        BigDecimal truncated = value.setScale(picture.scale(), roundingMode);
        String digits = truncated.movePointRight(picture.scale()).toBigInteger().abs().toString();
        int width = picture.digits();
        if (digits.length() > width) {
            digits = digits.substring(digits.length() - width);
        } else if (digits.length() < width) {
            digits = "0".repeat(width - digits.length()) + digits;
        }
        if (digits.length() % 2 == 0) {
            digits = "0" + digits;
        }
        byte[] bytes = new byte[length];
        int byteIndex = 0;
        for (int i = 0; i < digits.length() - 1; i += 2) {
            int high = digits.charAt(i) - '0';
            int low = digits.charAt(i + 1) - '0';
            bytes[byteIndex++] = (byte) ((high << 4) | low);
        }
        int lastDigit = digits.charAt(digits.length() - 1) - '0';
        bytes[byteIndex] = (byte) ((lastDigit << 4)
                | (truncated.signum() < 0 ? 0x0D : 0x0C));
        System.arraycopy(bytes, 0, record.storage(), offset, length);
    }

    private float readFloat() {
        return ByteBuffer.wrap(record.storage(), offset, 4).getFloat();
    }

    private double readDouble() {
        return ByteBuffer.wrap(record.storage(), offset, 8).getDouble();
    }

    private void writeFloat(float value) {
        ByteBuffer.wrap(record.storage(), offset, 4).putFloat(value);
    }

    private void writeDouble(double value) {
        ByteBuffer.wrap(record.storage(), offset, 8).putDouble(value);
    }

    private BigDecimal readBinaryDecimal(byte[] storage, int offset, int length) {
        ByteBuffer buffer = ByteBuffer.wrap(storage, offset, length).order(ByteOrder.BIG_ENDIAN);
        long raw = switch (length) {
            case 2 -> picture.signed() ? buffer.getShort() : Short.toUnsignedInt(buffer.getShort());
            case 4 -> picture.signed() ? buffer.getInt() : Integer.toUnsignedLong(buffer.getInt());
            case 8 -> buffer.getLong();
            default -> throw new IllegalStateException("Unsupported COMP length: " + length);
        };
        return BigDecimal.valueOf(raw, picture.scale());
    }

    private void writeBinaryDecimal(BigDecimal value, RoundingMode roundingMode) {
        BigDecimal truncated = value.setScale(picture.scale(), roundingMode);
        BigInteger unscaled = truncated.movePointRight(picture.scale()).toBigInteger();
        boolean negative = unscaled.signum() < 0 && picture.signed();
        BigInteger magnitude = unscaled.abs();
        if (usage != Usage.COMP_5) {
            magnitude = magnitude.mod(BigInteger.TEN.pow(picture.digits()));
        }
        long raw = (negative ? magnitude.negate() : magnitude).longValueExact();
        ByteBuffer buffer = ByteBuffer.wrap(record.storage(), offset, length).order(ByteOrder.BIG_ENDIAN);
        switch (length) {
            case 2 -> buffer.putShort((short) raw);
            case 4 -> buffer.putInt((int) raw);
            case 8 -> buffer.putLong(raw);
            default -> throw new IllegalStateException("Unsupported COMP length: " + length);
        }
    }

    private static int overpunchDigit(char character) {
        if (character == '{' || character == '}') {
            return 0;
        }
        if (character >= 'A' && character <= 'I') {
            return character - 'A' + 1;
        }
        if (character >= 'J' && character <= 'R') {
            return character - 'J' + 1;
        }
        return -1;
    }
}
