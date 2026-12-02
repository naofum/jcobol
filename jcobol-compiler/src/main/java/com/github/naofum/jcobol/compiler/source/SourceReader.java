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
import com.github.naofum.jcobol.encoding.CharacterWidth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads UTF-8 COBOL source and normalizes fixed/free format.
 *
 * <p>Fixed-format columns are counted by display width (full-width characters count as two), not
 * by UTF-8 byte offset. The PoC defaults to free format and supports {@code >>SOURCE FORMAT FIXED}.
 */
public final class SourceReader {

    private final List<Path> copybookPaths;

    public SourceReader() {
        this(List.of());
    }

    public SourceReader(List<Path> copybookPaths) {
        this.copybookPaths = List.copyOf(copybookPaths);
    }

    public List<SourceLine> read(Path path) {
        try {
            String content = stripBom(Files.readString(path, StandardCharsets.UTF_8));
            List<SourceLine> lines = read(content);
            String sourceFile = path.toString();
            lines = lines.stream()
                    .map(line -> new SourceLine(
                            line.lineNumber(), line.text(), sourceFile))
                    .toList();
            Path baseDirectory = path.toAbsolutePath().getParent();
            boolean fixed = content.stripLeading().toUpperCase(Locale.ROOT)
                    .startsWith(">>SOURCE FORMAT FIXED");
            return new CopybookExpander(baseDirectory, copybookPaths, fixed)
                    .expand(lines);
        } catch (IOException e) {
            throw new CompilerException("Cannot read COBOL source: " + path + " (" + e.getMessage() + ")");
        }
    }

    public List<SourceLine> read(String source) {
        source = stripBom(source);
        String[] rawLines = source.split("\\R", -1);
        List<SourceLine> result = new ArrayList<>();
        boolean fixed = false;
        boolean debuggingMode = source.toUpperCase(Locale.ROOT)
                .contains("WITH DEBUGGING MODE");

        boolean inCommentBlock = false;
        for (int i = 0; i < rawLines.length; i++) {
            int lineNumber = i + 1;
            String line = rawLines[i];
            String directive = line.trim().toUpperCase();
            if (directive.startsWith(">>SOURCE FORMAT FIXED")) {
                fixed = true;
                continue;
            }
            if (directive.startsWith(">>SOURCE FORMAT FREE")) {
                fixed = false;
                continue;
            }

            if (fixed) {
                FixedParts parts = splitFixed(line);
                if (parts.indicator() == '*' || parts.indicator() == '/'
                        || (parts.indicator() == 'D' && !debuggingMode)
                        || parts.indicator() == 'P'
                        || parts.indicator() == 'U') {
                    inCommentBlock = true;
                    continue;
                }
                if (parts.indicator() == '-' && inCommentBlock) {
                    // A continuation line belonging to a commented-out literal.
                    continue;
                }
                inCommentBlock = false;
                String rawArea = stripInlineComment(parts.area());
                String area = endsInsideLiteral(rawArea)
                        ? rawArea.stripLeading() : rawArea.trim();
                if (area.isEmpty()) {
                    continue;
                }
                if (parts.indicator() == '-' && !result.isEmpty()) {
                    SourceLine previous = result.remove(result.size() - 1);
                    result.add(new SourceLine(
                            previous.lineNumber(), joinContinuation(previous.text(), area)));
                } else {
                    result.add(new SourceLine(lineNumber, area));
                }
            } else {
                String text = stripInlineComment(line).trim();
                if (!text.isEmpty()) {
                    result.add(new SourceLine(lineNumber, text));
                }
            }
        }
        return result;
    }

    /**
     * Joins a continuation line. When a nonnumeric literal is left open at the end of the
     * previous line, the quote that opens the continuation line is not part of the literal.
     */
    private static String joinContinuation(String previous, String area) {
        if (!area.isEmpty()) {
            char first = area.charAt(0);
            if (first == '"' || first == '\'') {
                return previous + area.substring(1);
            }
        }
        return previous + area;
    }

    private static boolean endsInsideLiteral(String text) {
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote == 0) {
                if (c == '"' || c == '\'') {
                    quote = c;
                }
            } else if (c == quote) {
                if (i + 1 < text.length() && text.charAt(i + 1) == quote) {
                    i++;
                } else {
                    quote = 0;
                }
            }
        }
        return quote != 0;
    }

    private static FixedParts splitFixed(String line) {
        String expanded = expandTabs(line);
        StringBuilder area = new StringBuilder();
        char indicator = ' ';
        int column = 0;
        for (int i = 0; i < expanded.length(); ) {
            int codePoint = expanded.codePointAt(i);
            int width = CharacterWidth.of(codePoint);
            if (column == 6) {
                indicator = (char) codePoint;
            }
            if (column >= 7 && column + width <= 72) {
                area.appendCodePoint(codePoint);
            }
            column += width;
            if (column >= 72) {
                break;
            }
            i += Character.charCount(codePoint);
        }
        return new FixedParts(indicator, area.toString());
    }

    private static String stripBom(String text) {
        return !text.isEmpty() && text.charAt(0) == '\uFEFF'
                ? text.substring(1) : text;
    }

    private static String expandTabs(String line) {
        StringBuilder result = new StringBuilder();
        int column = 0;
        for (int index = 0; index < line.length(); ) {
            int codePoint = line.codePointAt(index);
            if (codePoint == '\t') {
                int spaces = 8 - (column % 8);
                result.append(" ".repeat(spaces));
                column += spaces;
            } else {
                result.appendCodePoint(codePoint);
                column += CharacterWidth.of(codePoint);
            }
            index += Character.charCount(codePoint);
        }
        return result.toString();
    }

    private static String stripInlineComment(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char character = line.charAt(i);
            if (quote != 0) {
                if (character == quote) {
                    if (i + 1 < line.length() && line.charAt(i + 1) == quote) {
                        i++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                continue;
            }
            if (character == '*' && i + 1 < line.length() && line.charAt(i + 1) == '>') {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private record FixedParts(char indicator, String area) {
    }
}
