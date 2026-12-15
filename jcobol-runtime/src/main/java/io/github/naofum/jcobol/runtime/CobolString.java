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

import java.util.Locale;
import java.util.Objects;

/**
 * PoC implementations of STRING, UNSTRING and INSPECT.
 *
 * <p>Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CobolString {

    public enum Mode {
        ALL,
        LEADING,
        TRAILING,
        CHARACTERS
    }

    private CobolString() {
    }

    /**
     * Returns the prefix of source before the delimiter. A null or empty delimiter means SIZE.
     */
    public static String delimited(String source, String delimiter) {
        Objects.requireNonNull(source, "source");
        if (delimiter == null || delimiter.isEmpty()) {
            return source;
        }
        int index = source.indexOf(delimiter);
        return index < 0 ? source : source.substring(0, index);
    }

    /**
     * Replaces each character in {@code source} that appears in {@code from} with the character at
     * the same position in {@code to}.
     */
    public static String transform(String source, String from, String to) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.length() != to.length()) {
            throw new IllegalArgumentException(
                    "TRANSFORM FROM and TO must have the same length");
        }
        StringBuilder result = new StringBuilder(source.length());
        for (int index = 0; index < source.length(); index++) {
            char character = source.charAt(index);
            int replacement = from.indexOf(character);
            result.append(replacement >= 0 ? to.charAt(replacement) : character);
        }
        return result.toString();
    }

    public static String fill(CobolField target, String pattern) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(pattern, "pattern");
        if (pattern.isEmpty()) {
            return "";
        }
        int length = target.picture().characterLength();
        StringBuilder result = new StringBuilder(length + pattern.length());
        while (result.length() < length) {
            result.append(pattern);
        }
        return truncateToCodeUnits(result.toString(), length);
    }

    public static String substitute(String source, String... replacements) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(replacements, "replacements");
        if (replacements.length < 2 || replacements.length % 2 != 0) {
            throw new IllegalArgumentException(
                    "SUBSTITUTE requires replacement pairs");
        }
        String result = source;
        for (int i = 0; i < replacements.length; i += 2) {
            if (replacements[i].isEmpty()) {
                continue;
            }
            result = result.replace(replacements[i], replacements[i + 1]);
        }
        return result;
    }

    public static String hexOf(String value) {
        Objects.requireNonNull(value, "value");
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            result.append(Character.forDigit((b >> 4) & 0x0F, 16));
            result.append(Character.forDigit(b & 0x0F, 16));
        }
        return result.toString().toUpperCase(Locale.ROOT);
    }

    public static String hexToChar(String value) {
        Objects.requireNonNull(value, "value");
        String hex = value.trim();
        if (hex.length() % 2 != 0) {
            throw new IllegalArgumentException("HEX-TO-CHAR requires an even number of digits");
        }
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int high = Character.digit(hex.charAt(i * 2), 16);
            int low = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new IllegalArgumentException("Invalid hex digit in HEX-TO-CHAR");
            }
            bytes[i] = (byte) ((high << 4) | low);
        }
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Applies STRING semantics: copies value into target at the 1-based pointer position.
     * Alphanumeric targets are filled by bytes in the target charset; national targets by
     * UTF-16 code units. A character is copied only when all of its bytes or code units fit.
     *
     * @return {@code true} when the value did not fit in the target
     */
    public static boolean stringInto(CobolField target, CobolField pointer, String value) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(value, "value");
        int start = pointer == null ? 0 : (int) pointer.getLong() - 1;
        if (start < 0) {
            start = 0;
        }
        boolean bytewise = isBytewise(target);
        int capacity = bytewise ? target.length() : target.picture().characterLength();
        if (start >= capacity) {
            return !value.isEmpty();
        }
        int copied = 0;
        int index = 0;
        if (bytewise) {
            byte[] bytes = java.util.Arrays.copyOf(target.getBytes(), capacity);
            for (int fill = target.getBytes().length; fill < capacity; fill++) {
                bytes[fill] = (byte) ' ';
            }
            while (index < value.length()) {
                int codePoint = value.codePointAt(index);
                byte[] encoded = target.encodeCodePoint(codePoint);
                if (start + copied + encoded.length > capacity) {
                    break;
                }
                System.arraycopy(encoded, 0, bytes, start + copied, encoded.length);
                copied += encoded.length;
                index += Character.charCount(codePoint);
            }
            target.setBytes(bytes);
        } else {
            StringBuilder result = new StringBuilder(target.getString());
            while (index < value.length()) {
                int codePoint = value.codePointAt(index);
                if (codePoint >= Character.MIN_SURROGATE
                        && codePoint <= Character.MAX_SURROGATE) {
                    throw new CharacterConversionException(
                            "Unpaired UTF-16 surrogate in STRING source: U+"
                                    + Integer.toHexString(codePoint).toUpperCase());
                }
                int units = Character.charCount(codePoint);
                if (start + copied + units > capacity) {
                    break;
                }
                int targetPosition = start + copied;
                while (result.length() < targetPosition + units) {
                    result.append(' ');
                }
                replaceCodeUnits(
                        result,
                        targetPosition,
                        targetPosition + units,
                        new String(Character.toChars(codePoint)));
                copied += units;
                index += units;
            }
            target.setString(result.toString());
        }
        if (pointer != null) {
            pointer.setLong(Math.min(start + copied + 1L, capacity + 1L));
        }
        return index < value.length();
    }

    public record Target(CobolField value, CobolField delimiter, CobolField count) {

        public Target {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Applies the simple UNSTRING form: split by one delimiter and move pieces into targets.
     */
    public static void unstring(String source, String delimiter, CobolField... targets) {
        Objects.requireNonNull(delimiter, "delimiter");
        unstring(source, new String[] {delimiter}, false, null, valueTargets(targets));
    }

    /**
     * UNSTRING with DELIMITER IN / COUNT IN / WITH POINTER.
     */
    public static void unstring(
            String source, String delimiter, CobolField pointer, Target... targets) {
        Objects.requireNonNull(delimiter, "delimiter");
        unstring(source, new String[] {delimiter}, false, pointer, targets);
    }

    /**
     * UNSTRING with multiple delimiters and ON OVERFLOW support.
     *
     * @return {@code true} when the source was exhausted before all targets were filled
     */
    public static boolean unstring(
            String source,
            String[] delimiters,
            boolean all,
            CobolField pointer,
            Target... targets) {
        return unstringTallying(source, delimiters, all, pointer, null, targets);
    }

    /**
     * UNSTRING with multiple delimiters and ON OVERFLOW support.
     *
     * @return {@code true} when the source was exhausted before all targets were filled
     */
    public static boolean unstringTallying(
            String source,
            String[] delimiters,
            boolean all,
            CobolField pointer,
            CobolField tallying,
            Target... targets) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(delimiters, "delimiters");
        if (delimiters.length == 0) {
            return unstringBySize(source, pointer, tallying, targets);
        }
        for (String delimiter : delimiters) {
            if (delimiter == null || delimiter.isEmpty()) {
                throw new IllegalArgumentException("UNSTRING delimiter must not be empty");
            }
        }

        int rawStart = pointer == null ? 0 : (int) pointer.getLong() - 1;
        if (rawStart < 0 || rawStart > source.length()
                || (pointer != null && rawStart == source.length() && !source.isEmpty())) {
            return true;
        }
        int start = rawStart;
        String remaining = source.substring(start);
        int cursor = 0;

        for (int i = 0; i < targets.length; i++) {
            if (cursor >= remaining.length() && !(i == 0 && remaining.isEmpty())) {
                break;
            }
            int[] found = findDelimiter(remaining, delimiters, cursor);
            String piece;
            String foundDelimiter = "";
            if (found == null) {
                piece = remaining.substring(cursor);
                cursor = remaining.length();
            } else {
                piece = remaining.substring(cursor, found[0]);
                foundDelimiter = delimiters[found[1]];
                cursor = found[0] + foundDelimiter.length();
                if (all) {
                    while (true) {
                        int[] repeated = findDelimiter(remaining, delimiters, cursor);
                        if (repeated == null || repeated[0] != cursor) {
                            break;
                        }
                        cursor += delimiters[repeated[1]].length();
                    }
                }
            }
            Target target = targets[i];
            target.value().setString(piece);
            if (target.delimiter() != null) {
                target.delimiter().setString(foundDelimiter);
            }
            if (target.count() != null) {
                target.count().setLong(piece.length());
            }
            if (tallying != null) {
                tallying.setLong(tallying.getLong() + 1L);
            }
        }

        if (pointer != null) {
            pointer.setLong(Math.min(start + cursor + 1L, source.length() + 1L));
        }
        return cursor < remaining.length();
    }

    private static boolean unstringBySize(
            String source,
            CobolField pointer,
            CobolField tallying,
            Target... targets) {
        int start = pointer == null ? 0 : (int) pointer.getLong() - 1;
        if (start < 0 || start > source.length()
                || (pointer != null && start == source.length() && !source.isEmpty())) {
            return true;
        }
        int cursor = start;
        int index = 0;
        for (; index < targets.length && cursor < source.length(); index++) {
            Target target = targets[index];
            int length = target.value().picture().characterLength();
            int end = Math.min(cursor + length, source.length());
            if (isBytewise(target.value())) {
                end = cursor;
                int bytes = 0;
                while (end < source.length()) {
                    int codePoint = source.codePointAt(end);
                    int size = target.value().encodeCodePoint(codePoint).length;
                    if (bytes + size > target.value().length()) {
                        break;
                    }
                    bytes += size;
                    end += Character.charCount(codePoint);
                }
            } else if (end > cursor && end < source.length()
                    && Character.isHighSurrogate(source.charAt(end - 1))
                    && Character.isLowSurrogate(source.charAt(end))) {
                end--;
            }
            String piece = source.substring(cursor, end);
            target.value().setString(piece);
            if (target.delimiter() != null) {
                target.delimiter().setString("");
            }
            if (target.count() != null) {
                target.count().setLong(piece.length());
            }
            if (tallying != null) {
                tallying.setLong(tallying.getLong() + 1L);
            }
            cursor = end;
        }
        if (pointer != null) {
            pointer.setLong(Math.min(cursor + 1L, source.length() + 1L));
        }
        return cursor < source.length();
    }

    private static Target[] valueTargets(CobolField... fields) {
        Target[] targets = new Target[fields.length];
        for (int i = 0; i < fields.length; i++) {
            targets[i] = new Target(fields[i], null, null);
        }
        return targets;
    }

    private static int[] findDelimiter(String source, String[] delimiters, int from) {
        int bestIndex = -1;
        int best = -1;
        for (int i = 0; i < delimiters.length; i++) {
            int index = source.indexOf(delimiters[i], from);
            if (index >= 0 && (bestIndex < 0 || index < bestIndex)) {
                bestIndex = index;
                best = i;
            }
        }
        return bestIndex < 0 ? null : new int[] {bestIndex, best};
    }

    public static long tally(String source, String pattern, Mode mode) {
        return tally(source, pattern, mode, null, false);
    }

    public static long tally(
            String source,
            String pattern,
            Mode mode,
            String boundary,
            boolean afterInitial) {
        return tally(source, pattern, mode,
                afterInitial ? boundary : null, afterInitial,
                afterInitial ? null : boundary, false);
    }

    public static long tally(
            String source,
            String pattern,
            Mode mode,
            String afterBoundary,
            boolean afterInitial,
            String beforeBoundary,
            boolean beforeInitial) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(mode, "mode");
        int[] region = region(
                source, afterBoundary, afterInitial, beforeBoundary, beforeInitial);
        String inspected = source.substring(region[0], region[1]);
        if (mode == Mode.CHARACTERS) {
            return inspected.length();
        }
        if (pattern == null || pattern.isEmpty()) {
            return 0;
        }
        if (mode == Mode.LEADING) {
            int count = 0;
            int index = 0;
            while (inspected.startsWith(pattern, index)) {
                count++;
                index += pattern.length();
            }
            return count;
        }
        if (mode == Mode.TRAILING) {
            int count = 0;
            int end = inspected.length();
            while (end >= pattern.length()
                    && inspected.startsWith(pattern, end - pattern.length())) {
                count++;
                end -= pattern.length();
            }
            return count;
        }
        int count = 0;
        int index = 0;
        while ((index = inspected.indexOf(pattern, index)) >= 0) {
            count++;
            index += pattern.length();
        }
        return count;
    }

    public record Tally(
            String pattern,
            Mode mode,
            String afterBoundary,
            boolean afterInitial,
            String beforeBoundary,
            boolean beforeInitial) {

        public Tally(String pattern, Mode mode, String boundary, boolean afterInitial) {
            this(pattern, mode,
                    afterInitial ? boundary : null, afterInitial,
                    afterInitial ? null : boundary, false);
        }
    }

    /**
     * Evaluates several TALLYING phrases in one left-to-right scan: each character position
     * is counted by the first phrase that matches there.
     */
    public static long[] tallyAll(String source, Tally... tallies) {
        Objects.requireNonNull(source, "source");
        long[] counts = new long[tallies.length];
        int[][] regions = new int[tallies.length][];
        int[] leadingNext = new int[tallies.length];
        for (int i = 0; i < tallies.length; i++) {
            Tally tally = tallies[i];
            regions[i] = region(
                    source, tally.afterBoundary(), tally.afterInitial(),
                    tally.beforeBoundary(), tally.beforeInitial());
            leadingNext[i] = regions[i][0];
            if (tally.mode() == Mode.TRAILING) {
                counts[i] = tally(source, tally.pattern(), Mode.TRAILING,
                        tally.afterBoundary(), tally.afterInitial(),
                        tally.beforeBoundary(), tally.beforeInitial());
            }
        }
        int position = 0;
        while (position < source.length()) {
            int advance = 0;
            for (int i = 0; i < tallies.length && advance == 0; i++) {
                Tally tally = tallies[i];
                int[] region = regions[i];
                if (tally.mode() == Mode.TRAILING
                        || position < region[0] || position >= region[1]) {
                    continue;
                }
                if (tally.mode() == Mode.CHARACTERS) {
                    advance = 1;
                } else {
                    String pattern = tally.pattern();
                    if (pattern == null || pattern.isEmpty()
                            || position + pattern.length() > region[1]
                            || !source.startsWith(pattern, position)
                            || (tally.mode() == Mode.LEADING && position != leadingNext[i])) {
                        continue;
                    }
                    advance = pattern.length();
                    leadingNext[i] = position + advance;
                }
                counts[i]++;
            }
            position += advance == 0 ? 1 : advance;
        }
        return counts;
    }

    private static int[] region(String source, String boundary, boolean afterInitial) {
        return region(source,
                afterInitial ? boundary : null, afterInitial,
                afterInitial ? null : boundary, false);
    }

    private static int[] region(
            String source,
            String afterBoundary,
            boolean afterInitial,
            String beforeBoundary,
            boolean beforeInitial) {
        int start = 0;
        if (afterBoundary != null && !afterBoundary.isEmpty()) {
            int index = source.indexOf(afterBoundary);
            if (index < 0) {
                return new int[] {source.length(), source.length()};
            }
            start = index + afterBoundary.length();
        }
        int end = source.length();
        if (beforeBoundary != null && !beforeBoundary.isEmpty()) {
            int index = source.indexOf(beforeBoundary);
            if (index >= 0) {
                end = index;
            }
        }
        if (end < start) {
            end = start;
        }
        return new int[] {start, end};
    }

    public static String converting(String source, String from, String to) {
        return converting(source, from, to, null, false);
    }

    public static String converting(
            String source,
            String from,
            String to,
            String boundary,
            boolean afterInitial) {
        return converting(source, from, to,
                afterInitial ? boundary : null, afterInitial,
                afterInitial ? null : boundary, false);
    }

    public static String converting(
            String source,
            String from,
            String to,
            String afterBoundary,
            boolean afterInitial,
            String beforeBoundary,
            boolean beforeInitial) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        int[] region = region(
                source, afterBoundary, afterInitial, beforeBoundary, beforeInitial);
        StringBuilder result = new StringBuilder(source.length());
        result.append(source, 0, region[0]);
        for (int i = region[0]; i < region[1]; i++) {
            char character = source.charAt(i);
            int index = from.indexOf(character);
            result.append(index >= 0 && index < to.length() ? to.charAt(index) : character);
        }
        result.append(source, region[1], source.length());
        return result.toString();
    }

    public enum ReplaceMode {
        ALL,
        LEADING,
        TRAILING,
        FIRST,
        CHARACTERS
    }

    public static String replace(String source, String from, String to, ReplaceMode mode) {
        return replace(source, from, to, mode, null, false);
    }

    public static String replace(
            String source,
            String from,
            String to,
            ReplaceMode mode,
            String boundary,
            boolean afterInitial) {
        return replace(source, from, to, mode,
                afterInitial ? boundary : null, afterInitial,
                afterInitial ? null : boundary, false);
    }

    public static String replace(
            String source,
            String from,
            String to,
            ReplaceMode mode,
            String afterBoundary,
            boolean afterInitial,
            String beforeBoundary,
            boolean beforeInitial) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(mode, "mode");
        if (mode == ReplaceMode.CHARACTERS) {
            Objects.requireNonNull(to, "to");
            int[] region = region(
                    source, afterBoundary, afterInitial, beforeBoundary, beforeInitial);
            String replacement = to.isEmpty() ? " " : to.substring(0, 1);
            return source.substring(0, region[0])
                    + replacement.repeat(region[1] - region[0])
                    + source.substring(region[1]);
        }
        Objects.requireNonNull(from, "from");
        if (from.isEmpty()) {
            return source;
        }
        int[] region = region(
                source, afterBoundary, afterInitial, beforeBoundary, beforeInitial);
        String inspected = source.substring(region[0], region[1]);
        return source.substring(0, region[0])
                + replaceCore(inspected, from, to, mode)
                + source.substring(region[1]);
    }

    public record Replacement(
            String from,
            String to,
            ReplaceMode mode,
            String afterBoundary,
            boolean afterInitial,
            String beforeBoundary,
            boolean beforeInitial) {
    }

    /**
     * Applies several REPLACING phrases. All BEFORE/AFTER boundaries are located in the
     * original data item, then the replacements are applied in the specified order.
     */
    public static String replacing(String source, Replacement... replacements) {
        Objects.requireNonNull(source, "source");
        int[][] regions = new int[replacements.length][];
        for (int i = 0; i < replacements.length; i++) {
            Replacement replacement = replacements[i];
            regions[i] = region(
                    source, replacement.afterBoundary(), replacement.afterInitial(),
                    replacement.beforeBoundary(), replacement.beforeInitial());
        }
        String result = source;
        for (int i = 0; i < replacements.length; i++) {
            Replacement replacement = replacements[i];
            int start = Math.min(regions[i][0], result.length());
            int end = Math.min(regions[i][1], result.length());
            if (end < start) {
                end = start;
            }
            if (replacement.mode() == ReplaceMode.CHARACTERS) {
                String replacementText = replacement.to().isEmpty()
                        ? " " : replacement.to().substring(0, 1);
                result = result.substring(0, start)
                        + replacementText.repeat(end - start)
                        + result.substring(end);
            } else if (replacement.from() != null && !replacement.from().isEmpty()) {
                result = result.substring(0, start)
                        + replaceCore(result.substring(start, end),
                                replacement.from(), replacement.to(), replacement.mode())
                        + result.substring(end);
            }
        }
        return result;
    }

    private static String replaceCore(
            String source, String from, String to, ReplaceMode mode) {
        return switch (mode) {
            case CHARACTERS -> throw new IllegalStateException(
                    "CHARACTERS is handled before replaceCore");
            case ALL -> source.replace(from, to);
            case FIRST -> {
                int index = source.indexOf(from);
                yield index < 0
                        ? source
                        : source.substring(0, index) + to
                                + source.substring(index + from.length());
            }
            case LEADING -> {
                int index = 0;
                while (source.startsWith(from, index)) {
                    index += from.length();
                }
                yield to.repeat(index / from.length()) + source.substring(index);
            }
            case TRAILING -> {
                int end = source.length();
                while (end >= from.length()
                        && source.startsWith(from, end - from.length())) {
                    end -= from.length();
                }
                yield source.substring(0, end)
                        + to.repeat((source.length() - end) / from.length());
            }
        };
    }

    /**
     * Replaces code units {@code [start, end)}. A surrogate pair cut by the range is not
     * left half-written: its orphaned half becomes a space so later positions do not move.
     */
    private static void replaceCodeUnits(
            StringBuilder result, int start, int end, String replacement) {
        if (start > 0 && start < result.length()
                && Character.isLowSurrogate(result.charAt(start))
                && Character.isHighSurrogate(result.charAt(start - 1))) {
            result.setCharAt(start - 1, ' ');
        }
        if (end > start && end < result.length()
                && Character.isHighSurrogate(result.charAt(end - 1))
                && Character.isLowSurrogate(result.charAt(end))) {
            result.setCharAt(end, ' ');
        }
        result.replace(start, end, replacement);
    }

    private static boolean isBytewise(CobolField field) {
        return field.picture().kind() == Picture.Kind.ALPHANUMERIC
                && !field.picture().edited()
                && !field.picture().alphanumericEdited();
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
}
