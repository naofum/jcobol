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
package com.github.naofum.jcobol.compiler.lexer;

import com.github.naofum.jcobol.compiler.CompilerException;
import com.github.naofum.jcobol.compiler.source.SourceLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Minimal COBOL lexer for the PoC subset.
 */
public final class Lexer {

    private static final Pattern EXEC_BLOCK =
            Pattern.compile("(?i)\\bEXEC\\s+(SQL|CICS)\\b");
    private static final String END_EXEC_KEYWORD = "END-EXEC";

    public List<Token> lex(List<SourceLine> lines) {
        List<Token> tokens = new ArrayList<>();
        StringBuilder block = null;
        TokenType blockType = null;
        int blockLine = 0;
        String blockFile = null;
        for (SourceLine sourceLine : lines) {
            String line = sourceLine.text();
            int lineNumber = sourceLine.lineNumber();
            String file = sourceLine.sourceFile();
            if (block != null) {
                block.append('\n').append(line);
                int end = findEndExec(block);
                if (end >= 0) {
                    tokens.add(new Token(
                            blockType,
                            block.substring(0, end).trim(), blockLine, 1,
                            blockFile));
                    String remainder = block.substring(
                            end + END_EXEC_KEYWORD.length());
                    block = null;
                    blockType = null;
                    blockFile = null;
                    lexLine(remainder, lineNumber, file, tokens);
                }
                continue;
            }
            Matcher start = EXEC_BLOCK.matcher(line);
            if (start.find()) {
                lexLine(line.substring(0, start.start()), lineNumber, file,
                        tokens);
                blockType = start.group(1).equalsIgnoreCase("CICS")
                        ? TokenType.EXEC_CICS : TokenType.EXEC_SQL;
                blockLine = lineNumber;
                blockFile = file;
                StringBuilder current = new StringBuilder(
                        line.substring(start.end()));
                int end = findEndExec(current);
                if (end >= 0) {
                    tokens.add(new Token(
                            blockType,
                            current.substring(0, end).trim(), blockLine, 1,
                            blockFile));
                    lexLine(current.substring(end + END_EXEC_KEYWORD.length()),
                            lineNumber, file, tokens);
                    blockType = null;
                    blockFile = null;
                } else {
                    block = current;
                }
                continue;
            }
            lexLine(line, lineNumber, file, tokens);
        }
        if (block != null) {
            throw new CompilerException(
                    (blockType == TokenType.EXEC_CICS
                            ? "EXEC CICS" : "EXEC SQL")
                            + " requires END-EXEC", blockLine, 1);
        }
        int line = lines.isEmpty() ? 1 : lines.get(lines.size() - 1).lineNumber();
        tokens.add(new Token(TokenType.EOF, "", line, 1, lines.isEmpty()
                ? null : lines.get(lines.size() - 1).sourceFile()));
        return tokens;
    }

    /**
     * Finds END-EXEC outside SQL string literals and comments.
     */
    private static int findEndExec(CharSequence text) {
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            char next = index + 1 < text.length()
                    ? text.charAt(index + 1) : 0;
            if (lineComment) {
                if (character == '\n') {
                    lineComment = false;
                }
                continue;
            }
            if (blockComment) {
                if (character == '*' && next == '/') {
                    index++;
                    blockComment = false;
                }
                continue;
            }
            if (quote != 0) {
                if (character == quote) {
                    if (next == quote) {
                        index++;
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
            if (character == '-' && next == '-') {
                index++;
                lineComment = true;
                continue;
            }
            if (character == '/' && next == '*') {
                index++;
                blockComment = true;
                continue;
            }
            if (regionMatchesIgnoreCase(text, index, END_EXEC_KEYWORD)
                    && !isIdentifierCharacter(
                            index == 0 ? 0 : text.charAt(index - 1))
                    && !isIdentifierCharacter(
                            index + END_EXEC_KEYWORD.length() < text.length()
                                    ? text.charAt(
                                            index + END_EXEC_KEYWORD.length())
                                    : 0)) {
                return index;
            }
        }
        return -1;
    }

    private static boolean regionMatchesIgnoreCase(
            CharSequence text, int offset, String value) {
        if (offset + value.length() > text.length()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (Character.toUpperCase(text.charAt(offset + index))
                    != value.charAt(index)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIdentifierCharacter(char character) {
        return Character.isLetterOrDigit(character)
                || character == '-' || character == '_';
    }

    private void lexLine(
            String line, int lineNumber, String file, List<Token> tokens) {
        int index = 0;
        int column = 1;
        while (index < line.length()) {
            char character = line.charAt(index);
            if (Character.isWhitespace(character)) {
                index++;
                column++;
                continue;
            }
            if (character == '*' && index + 1 < line.length() && line.charAt(index + 1) == '>') {
                return;
            }
            if (character == '\'' || character == '"') {
                StringBuilder value = new StringBuilder();
                char quote = character;
                index++;
                column++;
                boolean closed = false;
                while (index < line.length()) {
                    char current = line.charAt(index);
                    if (current == quote) {
                        if (index + 1 < line.length() && line.charAt(index + 1) == quote) {
                            value.append(quote);
                            index += 2;
                            column += 2;
                            continue;
                        }
                        index++;
                        column++;
                        closed = true;
                        break;
                    }
                    value.append(current);
                    index++;
                    column++;
                }
                if (!closed) {
                    throw new CompilerException("Unterminated string literal", lineNumber, column);
                }
                tokens.add(new Token(TokenType.STRING, value.toString(), lineNumber, column, file));
                continue;
            }
            if (character == '.'
                    && index + 1 < line.length()
                    && Character.isDigit(line.charAt(index + 1))) {
                int start = index;
                int startColumn = column;
                index++;
                column++;
                while (index < line.length() && Character.isDigit(line.charAt(index))) {
                    index++;
                    column++;
                }
                tokens.add(new Token(
                        TokenType.NUMBER, line.substring(start, index), lineNumber, startColumn, file));
                continue;
            }
            if (Character.isDigit(character)) {
                int start = index;
                int startColumn = column;
                while (index < line.length()) {
                    char digit = line.charAt(index);
                    if (Character.isDigit(digit)) {
                        index++;
                        column++;
                        continue;
                    }
                    if (digit == ',' && index + 1 < line.length()
                            && Character.isDigit(line.charAt(index + 1))) {
                        index++;
                        column++;
                        continue;
                    }
                    break;
                }
                if (index < line.length()
                        && (Character.isLetter(line.charAt(index))
                                || (line.charAt(index) == '-'
                                        && index + 1 < line.length()
                                        && Character.isLetter(line.charAt(index + 1))))) {
                    while (index < line.length()) {
                        char next = line.charAt(index);
                        if (!Character.isLetterOrDigit(next) && next != '-') {
                            break;
                        }
                        index++;
                        column++;
                    }
                    tokens.add(new Token(TokenType.WORD,
                            line.substring(start, index).toUpperCase(Locale.ROOT),
                            lineNumber, startColumn, file));
                    continue;
                }
                if (index + 1 < line.length()
                        && line.charAt(index) == '.'
                        && Character.isDigit(line.charAt(index + 1))) {
                    index++;
                    column++;
                    while (index < line.length()) {
                        char digit = line.charAt(index);
                        if (Character.isDigit(digit)) {
                            index++;
                            column++;
                            continue;
                        }
                        if (digit == ',' && index + 1 < line.length()
                                && Character.isDigit(line.charAt(index + 1))) {
                            index++;
                            column++;
                            continue;
                        }
                        break;
                    }
                }
                tokens.add(new Token(
                        TokenType.NUMBER, line.substring(start, index), lineNumber, startColumn, file));
                continue;
            }
            if (Character.isLetter(character) || character == '_') {
                int start = index;
                int startColumn = column;
                while (index < line.length()) {
                    char current = line.charAt(index);
                    if (Character.isLetterOrDigit(current) || current == '_') {
                        index++;
                        column++;
                        continue;
                    }
                    if (current == '-'
                            && index + 1 < line.length()
                            && (Character.isLetterOrDigit(line.charAt(index + 1))
                                    || line.charAt(index + 1) == '_'
                                    || line.charAt(index + 1) == '-')) {
                        index++;
                        column++;
                        continue;
                    }
                    break;
                }
                String word = line.substring(start, index).toUpperCase(Locale.ROOT);
                tokens.add(new Token(TokenType.WORD, word, lineNumber, startColumn, file));
                continue;
            }
            if ("+-*/=<>$".indexOf(character) >= 0) {
                int startColumn = column;
                String operator = String.valueOf(character);
                index++;
                column++;
                if (index < line.length()) {
                    char next = line.charAt(index);
                    if ((character == '<' && (next == '=' || next == '>'))
                            || (character == '>' && next == '=')
                            || (character == '*' && next == '*')) {
                        operator += next;
                        index++;
                        column++;
                    }
                }
                tokens.add(new Token(TokenType.OP, operator, lineNumber, startColumn, file));
                continue;
            }
            switch (character) {
                case '.' -> tokens.add(new Token(TokenType.PERIOD, ".", lineNumber, column, file));
                case ',' -> tokens.add(new Token(TokenType.COMMA, ",", lineNumber, column, file));
                case ';' -> tokens.add(new Token(TokenType.COMMA, ";", lineNumber, column, file));
                case '(' -> tokens.add(new Token(TokenType.LPAREN, "(", lineNumber, column, file));
                case ')' -> tokens.add(new Token(TokenType.RPAREN, ")", lineNumber, column, file));
                case ':' -> tokens.add(new Token(TokenType.COLON, ":", lineNumber, column, file));
                default -> throw new CompilerException(
                        "Unexpected character '" + character + "'", lineNumber, column);
            }
            index++;
            column++;
        }
    }
}
