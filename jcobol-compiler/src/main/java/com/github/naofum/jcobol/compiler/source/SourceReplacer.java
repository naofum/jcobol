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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies the COBOL {@code REPLACE} compiler directive to normalized source lines.
 *
 * <p>Only the {@code ==pseudo-text== BY ==replacement==} form is supported. The directive is
 * removed from the token stream and applies to following lines until {@code REPLACE OFF}.
 */
public final class SourceReplacer {

    private record Mapping(Pattern pattern, String replacement) {
    }

    public List<SourceLine> apply(List<SourceLine> lines) {
        List<SourceLine> result = new ArrayList<>();
        List<Mapping> mappings = new ArrayList<>();
        List<SourceLine> buffer = new ArrayList<>();
        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            SourceLine line = lines.get(lineIndex);
            String trimmed = line.text().trim();
            String upper = trimmed.toUpperCase(Locale.ROOT);
            if (upper.equals("REPLACE OFF.") || upper.equals("REPLACE OFF")) {
                flush(buffer, mappings, result);
                mappings.clear();
                continue;
            }
            if (upper.startsWith("REPLACE ") || upper.equals("REPLACE")) {
                flush(buffer, mappings, result);
                StringBuilder directive = new StringBuilder(trimmed);
                while (!isCompleteReplace(directive.toString())
                        && lineIndex + 1 < lines.size()) {
                    lineIndex++;
                    directive.append(' ').append(lines.get(lineIndex).text().trim());
                }
                mappings.addAll(parse(directive.toString(), line.lineNumber()));
                continue;
            }
            buffer.add(line);
        }
        flush(buffer, mappings, result);
        return result;
    }

    private static void flush(
            List<SourceLine> buffer, List<Mapping> mappings, List<SourceLine> result) {
        if (buffer.isEmpty()) {
            return;
        }
        if (mappings.isEmpty()) {
            result.addAll(buffer);
            buffer.clear();
            return;
        }
        StringBuilder text = new StringBuilder();
        for (SourceLine line : buffer) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append(line.text());
        }
        String replaced = text.toString();
        for (Mapping mapping : mappings) {
            replaced = mapping.pattern().matcher(replaced).replaceAll(
                    Matcher.quoteReplacement(mapping.replacement()));
        }
        String[] replacedLines = replaced.split("\\R", -1);
        int firstLine = buffer.get(0).lineNumber();
        String sourceFile = buffer.get(0).sourceFile();
        for (int index = 0; index < replacedLines.length; index++) {
            result.add(new SourceLine(
                    firstLine + index, replacedLines[index], sourceFile));
        }
        buffer.clear();
    }

    private static boolean isCompleteReplace(String text) {
        if (!text.trim().endsWith(".")) {
            return false;
        }
        int count = 0;
        int index = 0;
        while ((index = text.indexOf("==", index)) >= 0) {
            count++;
            index += 2;
        }
        return count >= 4 && count % 2 == 0;
    }

    private static List<Mapping> parse(String text, int lineNumber) {
        List<Mapping> mappings = new ArrayList<>();
        int index = "REPLACE".length();
        while (index < text.length()) {
            index = skipSeparators(text, index);
            if (index >= text.length() || text.charAt(index) == '.') {
                break;
            }
            PseudoText token = readPseudoText(text, index, lineNumber);
            index = token.end();
            index = skipSeparators(text, index);
            if (!startsWithWord(text, index, "BY")) {
                throw new CompilerException(
                        "REPLACE requires BY after pseudo-text", lineNumber, index + 1);
            }
            index += 2;
            index = skipSeparators(text, index);
            PseudoText replacement = readPseudoText(text, index, lineNumber);
            index = replacement.end();
            String replacementText = replacement.text();
            if (!token.text().isEmpty()
                    && Character.isWhitespace(token.text().charAt(0))) {
                replacementText = " " + replacementText;
            }
            if (!token.text().isEmpty()
                    && Character.isWhitespace(
                            token.text().charAt(token.text().length() - 1))) {
                replacementText = replacementText + " ";
            }
            mappings.add(new Mapping(pattern(token.text()), replacementText));
        }
        if (mappings.isEmpty()) {
            throw new CompilerException("REPLACE requires pseudo-text", lineNumber, 1);
        }
        return mappings;
    }

    private record PseudoText(String text, int end) {
    }

    private static PseudoText readPseudoText(String text, int index, int lineNumber) {
        if (!text.startsWith("==", index)) {
            throw new CompilerException(
                    "REPLACE pseudo-text must start with ==", lineNumber, index + 1);
        }
        int start = index + 2;
        int end = text.indexOf("==", start);
        if (end < 0) {
            throw new CompilerException(
                    "Unterminated REPLACE pseudo-text", lineNumber, index + 1);
        }
        return new PseudoText(text.substring(start, end), end + 2);
    }

    private static Pattern pattern(String text) {
        if (text.isEmpty()) {
            throw new CompilerException("REPLACE pseudo-text must not be empty");
        }
        if (isWord(text)) {
            return Pattern.compile(
                    "(?<![A-Za-z0-9-])" + Pattern.quote(text) + "(?![A-Za-z0-9-])",
                    Pattern.CASE_INSENSITIVE);
        }
        return Pattern.compile(
                whitespacePattern(text), Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    }

    private static String whitespacePattern(String text) {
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
            // Separator commas, semicolons and spaces are equivalent for REPLACE matching.
            if (Character.isWhitespace(character)
                    || character == ',' || character == ';') {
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

    private static boolean isWord(String text) {
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (!Character.isLetterOrDigit(character) && character != '-') {
                return false;
            }
        }
        return true;
    }

    private static int skipSeparators(String text, int index) {
        int current = index;
        while (current < text.length()) {
            char character = text.charAt(current);
            if (Character.isWhitespace(character) || character == ',') {
                current++;
                continue;
            }
            break;
        }
        return current;
    }

    private static boolean startsWithWord(String text, int index, String word) {
        if (!text.regionMatches(true, index, word, 0, word.length())) {
            return false;
        }
        int after = index + word.length();
        if (after >= text.length()) {
            return true;
        }
        char character = text.charAt(after);
        return !Character.isLetterOrDigit(character) && character != '-';
    }
}
