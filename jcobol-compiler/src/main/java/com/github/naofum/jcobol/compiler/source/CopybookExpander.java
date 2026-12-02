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
package com.github.naofum.jcobol.compiler.source;

import com.github.naofum.jcobol.compiler.CompilerException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Expands the free-format subset of COPY and COPY ... REPLACING.
 *
 * <p>Copybook text is normalized through {@link SourceReader}, so free-format and fixed-format
 * copybooks (with {@code >>SOURCE FORMAT FIXED}) are supported. The {@code REPLACE} directive is
 * applied later by {@link SourceReplacer}. */
public final class CopybookExpander {

    private static final Pattern COPY = Pattern.compile(
            "(?i)^COPY\\s+(?:\"([^\"]+)\"|'([^']+)'|([A-Z0-9_.-]+))"
                    + "(?:\\s+(?:OF|IN)\\s+([A-Z0-9_.-]+))?"
                    + "(?:\\s+REPLACING\\s+(.+?))?\\.?\\s*$");
    private static final Pattern SQL_INCLUDE_START = Pattern.compile(
            "(?i)\\bEXEC\\s+SQL\\s+INCLUDE\\b");
    private static final Pattern SQL_INCLUDE = Pattern.compile(
            "(?i)^EXEC\\s+SQL\\s+INCLUDE\\s+([A-Z0-9_.-]+)"
                    + "(?:\\s+(?:OF|IN)\\s+([A-Z0-9_.-]+))?"
                    + "\\s+END-EXEC$");

    private static final int MAX_DEPTH = 20;

    private final Path baseDirectory;
    private final List<Path> searchPaths;
    private final Deque<Path> stack = new ArrayDeque<>();
    private final int depth;
    private final boolean fixedFormat;

    public CopybookExpander(Path baseDirectory) {
        this(baseDirectory, List.of(), 0, false);
    }

    public CopybookExpander(Path baseDirectory, boolean fixedFormat) {
        this(baseDirectory, List.of(), 0, fixedFormat);
    }

    public CopybookExpander(
            Path baseDirectory, List<Path> searchPaths, boolean fixedFormat) {
        this(baseDirectory, searchPaths, 0, fixedFormat);
    }

    private CopybookExpander(
            Path baseDirectory, List<Path> searchPaths, int depth, boolean fixedFormat) {
        this.baseDirectory = baseDirectory;
        this.searchPaths = List.copyOf(searchPaths);
        this.depth = depth;
        this.fixedFormat = fixedFormat;
    }

    public List<SourceLine> expand(List<SourceLine> lines) {
        if (depth > MAX_DEPTH) {
            throw new CompilerException("COPY nesting is too deep");
        }
        List<SourceLine> result = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            SourceLine line = lines.get(lineIndex);
            String rawText = line.text();
            String text = rawText.trim();
            if (text.startsWith("*")) {
                result.add(line);
                continue;
            }
            int sqlIncludeIndex = findInlineSqlInclude(rawText);
            if (sqlIncludeIndex >= 0) {
                int lastLine = lineIndex;
                StringBuilder combined = new StringBuilder(
                        rawText.substring(sqlIncludeIndex).trim());
                int end = findEndExec(combined.toString());
                while (end < 0 && lastLine + 1 < lines.size()) {
                    lastLine++;
                    combined.append(' ').append(lines.get(lastLine).text().trim());
                    end = findEndExec(combined.toString());
                }
                if (end < 0) {
                    throw new CompilerException(
                            "EXEC SQL INCLUDE requires END-EXEC",
                            line.lineNumber(), 1);
                }
                String directive = combined.substring(0, end + 8).trim();
                String trailing = combined.substring(end + 8);
                lineIndex = lastLine;
                Matcher matcher = SQL_INCLUDE.matcher(directive);
                if (!matcher.matches()) {
                    throw new CompilerException(
                            "Invalid EXEC SQL INCLUDE statement",
                            line.lineNumber(), 1);
                }
                String name = matcher.group(1);
                String qualifier = matcher.group(2);
                List<SourceLine> included;
                if (name.equalsIgnoreCase("SQLCA")) {
                    included = sqlcaLines(line.lineNumber());
                } else {
                    Path copybook = resolve(name, qualifier);
                    included = expandCopybook(copybook, null);
                }
                String prefix = rawText.substring(0, sqlIncludeIndex);
                for (int index = 0; index < included.size(); index++) {
                    String includedText = included.get(index).text();
                    if (index == 0 && !prefix.isBlank()) {
                        includedText = prefix + includedText;
                    }
                    if (index == included.size() - 1 && !trailing.isBlank()) {
                        String trimmedTrailing = trailing.trim();
                        if (!(trimmedTrailing.equals(".")
                                && includedText.trim().endsWith("."))) {
                            includedText = includedText + trailing;
                        }
                    }
                    result.add(new SourceLine(
                            included.get(index).lineNumber(), includedText,
                            included.get(index).sourceFile()));
                }
                continue;
            }
            int copyIndex = findInlineCopy(rawText);
            if (copyIndex < 0) {
                result.add(line);
                continue;
            }
            String prefix = rawText.substring(0, copyIndex);
            StringBuilder combined = new StringBuilder(
                    rawText.substring(copyIndex).trim());
            int terminator = findCopyTerminator(combined.toString());
            int lastLine = lineIndex;
            while (terminator < 0 && lastLine + 1 < lines.size()) {
                lastLine++;
                combined.append(' ').append(lines.get(lastLine).text().trim());
                terminator = findCopyTerminator(combined.toString());
            }
            if (terminator < 0) {
                throw new CompilerException(
                        "Invalid COPY statement", line.lineNumber(), 1);
            }
            String directive = combined.substring(0, terminator + 1);
            String trailing = combined.substring(terminator + 1);
            lineIndex = lastLine;
            Matcher matcher = COPY.matcher(directive);
            if (!matcher.matches()) {
                throw new CompilerException(
                        "Invalid COPY statement", line.lineNumber(), 1);
            }
            String name = matcher.group(1) != null
                    ? matcher.group(1)
                    : matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            if (name.endsWith(".")) {
                name = name.substring(0, name.length() - 1);
            }
            String replacing = matcher.group(5);
            String qualifier = matcher.group(4);
            if (qualifier != null && qualifier.endsWith(".")) {
                qualifier = qualifier.substring(0, qualifier.length() - 1);
            }
            Path copybook = resolve(name, qualifier);
            if (stack.contains(copybook)) {
                throw new CompilerException("Recursive COPY: " + copybook);
            }
            stack.push(copybook);
            try {
                List<SourceLine> expanded = expandCopybook(copybook, replacing);
                for (int index = 0; index < expanded.size(); index++) {
                    String expandedText = expanded.get(index).text();
                    if (index == 0 && !prefix.isEmpty()) {
                        expandedText = prefix + expandedText;
                    }
                    if (index == expanded.size() - 1 && !trailing.isBlank()) {
                        expandedText = expandedText + trailing;
                    }
                    result.add(new SourceLine(
                            expanded.get(index).lineNumber(), expandedText,
                            expanded.get(index).sourceFile()));
                }
            } finally {
                stack.pop();
            }
        }
        return result;
    }

    private static int findCopyTerminator(String text) {
        boolean quoted = false;
        boolean pseudo = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '"' || character == '\'') {
                quoted = !quoted;
                continue;
            }
            if (!quoted && index + 1 < text.length()
                    && text.charAt(index) == '=' && text.charAt(index + 1) == '=') {
                pseudo = !pseudo;
                index++;
                continue;
            }
            if (!quoted && !pseudo && character == '.') {
                boolean decimalPoint = index > 0 && index + 1 < text.length()
                        && Character.isDigit(text.charAt(index - 1))
                        && Character.isDigit(text.charAt(index + 1));
                if (!decimalPoint) {
                    return index;
                }
            }
        }
        return -1;
    }

    private static int findInlineSqlInclude(String text) {
        Matcher matcher = SQL_INCLUDE_START.matcher(text);
        return matcher.find() ? matcher.start() : -1;
    }

    private static int findEndExec(String text) {
        String upper = text.toUpperCase(Locale.ROOT);
        return upper.indexOf("END-EXEC");
    }

    private static List<SourceLine> sqlcaLines(int lineNumber) {
        String[] lines = {
            "01 SQLCA.",
            "   05 SQLCAID PIC X(8) VALUE \"SQLCA   \".",
            "   05 SQLCABC PIC S9(9) COMP VALUE 136.",
            "   05 SQLCODE PIC S9(9) COMP.",
            "   05 SQLERRM.",
            "      10 SQLERRML PIC S9(4) COMP.",
            "      10 SQLERRMC PIC X(70).",
            "   05 SQLERRP PIC X(8).",
            "   05 SQLERRD OCCURS 6 TIMES PIC S9(9) COMP.",
            "   05 SQLWARN.",
            "      10 SQLWARN0 PIC X.",
            "      10 SQLWARN1 PIC X.",
            "      10 SQLWARN2 PIC X.",
            "      10 SQLWARN3 PIC X.",
            "      10 SQLWARN4 PIC X.",
            "      10 SQLWARN5 PIC X.",
            "      10 SQLWARN6 PIC X.",
            "      10 SQLWARN7 PIC X.",
            "   05 SQLEXT.",
            "      10 SQLWARN8 PIC X.",
            "      10 SQLWARN9 PIC X.",
            "      10 SQLWARNA PIC X.",
            "      10 SQLSTATE PIC X(5) VALUE \"00000\"."
        };
        List<SourceLine> result = new ArrayList<>();
        for (String line : lines) {
            result.add(new SourceLine(lineNumber, line, "<SQLCA>"));
        }
        return result;
    }

    private static int findInlineCopy(String text) {
        boolean quoted = false;
        for (int index = 0; index + 4 <= text.length(); index++) {
            char character = text.charAt(index);
            if (character == '"' || character == '\'') {
                quoted = !quoted;
                continue;
            }
            if (quoted || !text.regionMatches(true, index, "COPY", 0, 4)) {
                continue;
            }
            char previous = index == 0 ? ' ' : text.charAt(index - 1);
            char next = index + 4 < text.length() ? text.charAt(index + 4) : ' ';
            if (Character.isLetterOrDigit(previous) || previous == '-'
                    || !Character.isWhitespace(next)) {
                continue;
            }
            return index;
        }
        return -1;
    }

    private static boolean startsWithCopy(String text) {
        if (!text.regionMatches(true, 0, "COPY", 0, 4)) {
            return false;
        }
        if (text.length() == 4) {
            return true;
        }
        char next = text.charAt(4);
        return !Character.isLetterOrDigit(next) && next != '-';
    }

    private static boolean isCompleteCopy(String text) {
        if (!text.trim().endsWith(".")) {
            return false;
        }
        String upper = text.toUpperCase(Locale.ROOT);
        if (!upper.contains("REPLACING") || !upper.contains("==")) {
            return true;
        }
        int count = 0;
        int index = 0;
        while ((index = text.indexOf("==", index)) >= 0) {
            count++;
            index += 2;
        }
        return count >= 4 && count % 2 == 0;
    }

    private List<SourceLine> expandCopybook(Path copybook, String replacing) {
        List<SourceLine> lines;
        try {
            String content = Files.readString(copybook, StandardCharsets.UTF_8);
            if (!content.isEmpty() && content.charAt(0) == '\uFEFF') {
                content = content.substring(1);
            }
            String leading = content.stripLeading().toUpperCase(Locale.ROOT);
            if (fixedFormat && !leading.startsWith(">>SOURCE FORMAT")) {
                content = ">>SOURCE FORMAT FIXED\n" + content;
                leading = ">>SOURCE FORMAT FIXED";
            }
            if (leading.startsWith(">>SOURCE FORMAT FIXED")) {
                content = includeDebugLines(content);
            }
            lines = new SourceReader().read(content);
            String copybookName = copybook.toString();
            lines = lines.stream()
                    .map(line -> new SourceLine(
                            line.lineNumber(), line.text(), copybookName))
                    .toList();
            if (replacing != null) {
                StringBuilder joined = new StringBuilder();
                for (SourceLine line : lines) {
                    if (joined.length() > 0) {
                        joined.append('\n');
                    }
                    joined.append(line.text());
                }
                String replaced = applyReplacements(joined.toString(), replacing);
                lines = new ArrayList<>();
                String[] replacedLines = replaced.split("\\R", -1);
                for (int index = 0; index < replacedLines.length; index++) {
                    lines.add(new SourceLine(
                            index + 1, replacedLines[index],
                            copybook.toString()));
                }
            }
        } catch (IOException e) {
            throw new CompilerException("Cannot read COPY book: " + copybook, e);
        }

        CopybookExpander nested = new CopybookExpander(
                copybook.toAbsolutePath().getParent(), searchPaths, depth + 1, fixedFormat);
        nested.stack.addAll(stack);
        return nested.expand(lines);
    }

    private Path resolve(String name, String qualifier) {
        List<Path> candidates = new ArrayList<>();
        if (qualifier != null) {
            String value = System.getenv(qualifier);
            if (value != null && !value.isBlank()) {
                addQualifiedCandidates(candidates, Path.of(value), name);
            }
            addQualifiedCandidates(candidates, Path.of(qualifier), name);
            if (baseDirectory != null) {
                addQualifiedCandidates(candidates, baseDirectory.resolve(qualifier), name);
            }
        }
        if (baseDirectory != null) {
            candidates.add(baseDirectory.resolve(name));
            candidates.add(baseDirectory.resolve("copybooks").resolve(name));
        }
        for (Path searchPath : searchPaths) {
            candidates.add(searchPath.resolve(name));
            candidates.add(searchPath.resolve("copybooks").resolve(name));
        }
        candidates.add(Path.of(name));
        candidates.add(Path.of("copybooks").resolve(name));

        List<Path> withExtensions = new ArrayList<>(candidates);
        if (!hasExtension(name)) {
            for (Path candidate : candidates) {
                withExtensions.add(Path.of(candidate + ".cpy"));
                withExtensions.add(Path.of(candidate + ".cob"));
                withExtensions.add(Path.of(candidate + ".cbl"));
            }
        }
        for (Path candidate : withExtensions) {
            Path absolute = candidate.toAbsolutePath().normalize();
            if (Files.isRegularFile(absolute)) {
                return absolute;
            }
        }
        throw new CompilerException("COPY book not found: " + name
                + (qualifier == null ? "" : " in library " + qualifier));
    }

    private static void addQualifiedCandidates(
            List<Path> candidates, Path library, String name) {
        if (Files.isDirectory(library)) {
            candidates.add(library.resolve(name));
            candidates.add(library.resolve("copybooks").resolve(name));
        } else if (Files.isRegularFile(library)) {
            candidates.add(library);
        }
    }

    private static boolean hasExtension(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".cpy") || lower.endsWith(".cob") || lower.endsWith(".cbl");
    }

    /**
     * Debug lines take part in pseudo-text matching even when they are not part of the
     * compiled source. Treat them as ordinary fixed-format text lines while expanding.
     */
    private static String includeDebugLines(String content) {
        StringBuilder result = new StringBuilder();
        for (String line : content.split("\\R", -1)) {
            if (line.length() >= 7 && line.charAt(6) == 'D') {
                line = line.substring(0, 6) + ' ' + line.substring(7);
            }
            result.append(line).append('\n');
        }
        return result.toString();
    }

    private static String applyReplacements(String text, String replacing) {
        List<Replacement> replacements = parseReplacements(replacing);
        StringBuilder result = new StringBuilder();
        int position = 0;
        while (position < text.length()) {
            Replacement best = null;
            int bestStart = -1;
            int bestEnd = -1;
            for (Replacement candidate : replacements) {
                Matcher matcher = candidate.pattern().matcher(text);
                matcher.region(position, text.length());
                if (matcher.find() && (bestStart < 0 || matcher.start() < bestStart)) {
                    best = candidate;
                    bestStart = matcher.start();
                    bestEnd = matcher.end();
                }
            }
            if (best == null) {
                result.append(text, position, text.length());
                break;
            }
            result.append(text, position, bestStart);
            result.append(best.replacement());
            position = bestEnd;
        }
        return result.toString();
    }

    private record Operand(String text, boolean pseudo, boolean literal, int end) {
    }

    private record Replacement(Pattern pattern, String replacement) {
    }

    private static List<Replacement> parseReplacements(String clause) {
        List<Replacement> replacements = new ArrayList<>();
        int index = 0;
        while (true) {
            index = skipSpaces(clause, index);
            if (index >= clause.length() || clause.charAt(index) == '.') {
                break;
            }
            Operand left = readOperand(clause, index);
            index = skipSpaces(clause, left.end());
            if (!startsWithWord(clause, index, "BY")) {
                throw new CompilerException(
                        "Invalid COPY REPLACING clause: " + clause);
            }
            index = skipSpaces(clause, index + 2);
            Operand right = readOperand(clause, index);
            index = skipSpaces(clause, right.end());
            replacements.add(new Replacement(patternFor(left), replacementFor(left, right)));
        }
        if (replacements.isEmpty()) {
            throw new CompilerException("Invalid COPY REPLACING clause: " + clause);
        }
        return replacements;
    }

    private static Operand readOperand(String text, int index) {
        if (index >= text.length()) {
            throw new CompilerException("Invalid COPY REPLACING clause: " + text);
        }
        if (text.startsWith("==", index)) {
            int end = text.indexOf("==", index + 2);
            if (end < 0) {
                throw new CompilerException("Invalid COPY REPLACING clause: " + text);
            }
            return new Operand(text.substring(index + 2, end), true, false, end + 2);
        }
        char first = text.charAt(index);
        if (first == '"' || first == '\'') {
            int end = index + 1;
            while (end < text.length() && text.charAt(end) != first) {
                end++;
            }
            if (end >= text.length()) {
                throw new CompilerException("Invalid COPY REPLACING clause: " + text);
            }
            return new Operand(text.substring(index, end + 1), false, true, end + 1);
        }

        StringBuilder operand = new StringBuilder();
        int current = index;
        if ((first == '+' || first == '-') && current + 1 < text.length()
                && Character.isDigit(text.charAt(current + 1))) {
            operand.append(first);
            current++;
        }
        while (current < text.length() && isWordCharacter(text.charAt(current))) {
            operand.append(text.charAt(current));
            current++;
        }
        if (operand.isEmpty()) {
            throw new CompilerException("Invalid COPY REPLACING clause: " + text);
        }
        if (current + 1 < text.length() && text.charAt(current) == '.'
                && Character.isDigit(text.charAt(current + 1))) {
            operand.append('.');
            current++;
            while (current < text.length() && Character.isDigit(text.charAt(current))) {
                operand.append(text.charAt(current));
                current++;
            }
        }
        while (true) {
            int next = skipSpaces(text, current);
            String qualifier = null;
            if (startsWithWord(text, next, "OF")) {
                qualifier = "OF";
            } else if (startsWithWord(text, next, "IN")) {
                qualifier = "IN";
            }
            if (qualifier != null) {
                int nameStart = skipSpaces(text, next + 2);
                int nameEnd = nameStart;
                while (nameEnd < text.length()
                        && isWordCharacter(text.charAt(nameEnd))) {
                    nameEnd++;
                }
                if (nameEnd == nameStart) {
                    break;
                }
                operand.append(' ').append(qualifier).append(' ')
                        .append(text, nameStart, nameEnd);
                current = nameEnd;
                continue;
            }
            if (next < text.length() && text.charAt(next) == '(') {
                int close = text.indexOf(')', next + 1);
                if (close < 0) {
                    break;
                }
                operand.append(' ').append(text, next, close + 1);
                current = close + 1;
                continue;
            }
            break;
        }
        return new Operand(operand.toString(), false, false, current);
    }

    private static Pattern patternFor(Operand operand) {
        if (operand.literal()) {
            return Pattern.compile(Pattern.quote(operand.text()),
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        }
        String core = operand.pseudo()
                ? stripSeparators(operand.text()) : operand.text();
        if (core.isEmpty()) {
            throw new CompilerException("COPY REPLACING text must not be empty");
        }
        StringBuilder pattern = new StringBuilder();
        if (isWordCharacter(core.charAt(0))) {
            pattern.append("(?<![A-Za-z0-9_-])");
        }
        pattern.append(separatorPattern(core));
        if (isWordCharacter(core.charAt(core.length() - 1))) {
            pattern.append("(?![A-Za-z0-9_-])");
        }
        return Pattern.compile(pattern.toString(),
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    }

    private static String replacementFor(Operand left, Operand right) {
        String result = right.text();
        if (left.pseudo()) {
            if (startsWithSeparator(left.text()) && !result.startsWith(" ")) {
                result = " " + result;
            }
            if (endsWithSeparator(left.text()) && !result.endsWith(" ")) {
                result = result + " ";
            }
        }
        return result;
    }

    private static String stripSeparators(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isSeparator(text.charAt(start))) {
            start++;
        }
        while (end > start && isSeparator(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean startsWithSeparator(String text) {
        return !text.isEmpty() && isSeparator(text.charAt(0));
    }

    private static boolean endsWithSeparator(String text) {
        return !text.isEmpty() && isSeparator(text.charAt(text.length() - 1));
    }

    private static boolean isSeparator(char character) {
        return Character.isWhitespace(character) || character == ',' || character == ';';
    }

    private static String separatorPattern(String text) {
        StringBuilder pattern = new StringBuilder();
        boolean separator = false;
        char quote = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (quote != 0) {
                pattern.append(Pattern.quote(String.valueOf(character)));
                if (character == quote) {
                    quote = 0;
                }
                separator = false;
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                pattern.append(Pattern.quote(String.valueOf(character)));
                separator = false;
                continue;
            }
            if (isSeparator(character)) {
                if (!separator) {
                    pattern.append("[\\s,;]+");
                    separator = true;
                }
            } else {
                pattern.append(Pattern.quote(String.valueOf(character)));
                separator = false;
            }
        }
        return pattern.toString();
    }

    private static int skipSpaces(String text, int index) {
        int current = index;
        while (current < text.length() && Character.isWhitespace(text.charAt(current))) {
            current++;
        }
        return current;
    }

    private static boolean startsWithWord(String text, int index, String word) {
        if (!text.regionMatches(true, index, word, 0, word.length())) {
            return false;
        }
        int after = index + word.length();
        return after >= text.length() || !isWordCharacter(text.charAt(after));
    }

    private static boolean isWordCharacter(char character) {
        return Character.isLetterOrDigit(character)
                || character == '-' || character == '_';
    }
}
