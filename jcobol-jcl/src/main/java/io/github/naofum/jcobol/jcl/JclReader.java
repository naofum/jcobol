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
package io.github.naofum.jcobol.jcl;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads JCL cards into statements: name, operation, and operand fields, continuation cards,
 * comment and JES2 statements, and in-stream data.
 */
public final class JclReader {

    private static final int OPERAND_END = 71;
    private static final int CONTINUE_INDICATOR = 72;
    private static final int CONTINUE_FROM = 4;
    private static final int CONTINUE_TO = 16;

    private static final Set<String> UNSUPPORTED = Set.of(
            "IF", "THEN", "ELSE", "ENDIF", "SET", "INCLUDE", "JCLLIB", "OUTPUT", "CNTL",
            "ENDCNTL", "XMIT", "COMMAND", "EXPORT", "SCHEDULE", "JOBGROUP", "ENDGROUP",
            "GJOB", "JOBSET", "SJOB", "ENDSET", "AFTER", "BEFORE", "CONCURRENT");

    private final boolean procedure;

    private JclReader(boolean procedure) {
        this.procedure = procedure;
    }

    /**
     * A reader for a job stream.
     *
     * @return the reader
     */
    public static JclReader forJob() {
        return new JclReader(false);
    }

    /**
     * A reader for a cataloged procedure member: in-stream data is not allowed.
     *
     * @return the reader
     */
    public static JclReader forProcedure() {
        return new JclReader(true);
    }

    /**
     * Reads statements up to the end of the text or a null statement ({@code //}).
     *
     * @param content the JCL text; a leading byte order mark is ignored
     * @param source the name of the file or member the text came from
     * @return the statements, in order
     * @throws JclException if the text has a JCL error
     */
    public List<JclStatement> read(String content, String source) {
        String text = content.startsWith("\uFEFF") ? content.substring(1) : content;
        String[] lines = text.split("\\R", -1);
        int count = lines.length;
        if (count > 0 && lines[count - 1].isEmpty()) {
            count--;
        }
        List<JclCard> cards = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            cards.add(new JclCard(source, index + 1, lines[index]));
        }
        return read(cards);
    }

    /**
     * Reads statements from cards, up to the end or a null statement ({@code //}).
     *
     * @param cards the cards, in order
     * @return the statements, in order
     * @throws JclException if the cards have a JCL error
     */
    public List<JclStatement> read(List<JclCard> cards) {
        List<JclStatement> statements = new ArrayList<>();
        boolean stepSeen = false;
        int index = 0;
        while (index < cards.size()) {
            JclCard card = cards.get(index);
            String text = card.text();
            if (text.startsWith("//*")) {
                statements.add(new JclStatement(
                        JclStatement.Kind.COMMENT, null, "", List.of(card), List.of(), false));
                index++;
                continue;
            }
            if (text.startsWith("/*")) {
                if (Character.isLetter(card.column(3))) {
                    statements.add(new JclStatement(
                            JclStatement.Kind.JES2, null, "", List.of(card), List.of(), false));
                }
                // A delimiter outside in-stream data is ignored.
                index++;
                continue;
            }
            if (text.startsWith("//")) {
                if (card.columns(3, CONTINUE_INDICATOR).isBlank()) {
                    break;
                }
                index = readStatement(cards, index, statements);
                JclStatement statement = statements.get(statements.size() - 1);
                if (statement.kind() == JclStatement.Kind.EXEC) {
                    stepSeen = true;
                }
                if (statement.inStream()) {
                    if (procedure) {
                        throw new JclException(
                                "In-stream data is not allowed in a procedure", statement);
                    }
                    index = readData(cards, index, statements);
                }
                continue;
            }
            if (procedure) {
                throw new JclException("In-stream data is not allowed in a procedure", card);
            }
            if (!stepSeen) {
                throw new JclException("In-stream data before the first EXEC statement", card);
            }
            JclCard generated = new JclCard(card.source(), card.line(),
                    "//SYSIN     DD *               GENERATED STATEMENT");
            statements.add(new JclStatement(
                    JclStatement.Kind.DD, "SYSIN", "*", List.of(generated), List.of(), true));
            index = readData(cards, index, statements);
        }
        return statements;
    }

    /** Reads in-stream data for the last statement; returns the index of the next card. */
    private static int readData(List<JclCard> cards, int start, List<JclStatement> statements) {
        int position = statements.size() - 1;
        JclStatement statement = statements.get(position);
        boolean dataKeyword = statement.operands().positional().get(0).equals("DATA");
        String delimiter = statement.operands().value("DLM")
                .map(JclOperands::unquote)
                .orElse("/*");
        if (delimiter.length() != 2) {
            throw new JclException("DLM must be two characters: " + delimiter, statement);
        }
        List<String> data = new ArrayList<>();
        int index = start;
        while (index < cards.size()) {
            String text = cards.get(index).text();
            if (text.startsWith(delimiter)) {
                index++;
                break;
            }
            if (!dataKeyword && text.startsWith("//")) {
                break;
            }
            data.add(text);
            index++;
        }
        statements.set(position, statement.withData(data));
        return index;
    }

    /** Reads one statement with its continuation cards; returns the index of the next card. */
    private static int readStatement(List<JclCard> cards, int start, List<JclStatement> out) {
        JclCard first = cards.get(start);
        int column = 3;
        StringBuilder name = new StringBuilder();
        while (column <= CONTINUE_INDICATOR && first.column(column) != ' ') {
            name.append(first.column(column));
            column++;
        }
        column = skipBlanks(first, column);
        StringBuilder operation = new StringBuilder();
        while (column <= OPERAND_END && first.column(column) != ' ') {
            operation.append(first.column(column));
            column++;
        }
        String op = operation.toString().toUpperCase(Locale.ROOT);
        if (op.isEmpty()) {
            throw new JclException("Missing operation field", first);
        }
        if (UNSUPPORTED.contains(op)) {
            throw new JclException(
                    "The " + op + " statement is not supported (MVS-compatible JCL only)", first);
        }
        JclStatement.Kind kind = switch (op) {
            case "JOB" -> JclStatement.Kind.JOB;
            case "EXEC" -> JclStatement.Kind.EXEC;
            case "DD" -> JclStatement.Kind.DD;
            case "PROC" -> JclStatement.Kind.PROC;
            case "PEND" -> JclStatement.Kind.PEND;
            default -> throw new JclException("Unknown JCL operation: " + op, first);
        };
        if (name.length() > 0 && kind != JclStatement.Kind.DD) {
            validateName(name.toString(), first);
        }

        List<JclCard> used = new ArrayList<>();
        used.add(first);
        StringBuilder operands = new StringBuilder();
        int index = start;
        JclCard card = first;
        column = skipBlanks(card, column);
        boolean quoted = false;
        while (true) {
            while (column <= OPERAND_END) {
                char character = card.column(column);
                if (!quoted && character == ' ') {
                    break;
                }
                if (character == '\'') {
                    quoted = !quoted;
                }
                operands.append(character);
                column++;
            }
            boolean quotedContinuation = quoted && column > OPERAND_END;
            boolean continued = !quoted && operands.length() > 0
                    && operands.charAt(operands.length() - 1) == ',';
            if (!quotedContinuation && !continued) {
                break;
            }
            index++;
            if (index >= cards.size()) {
                throw new JclException("Missing continuation card", card);
            }
            JclCard next = cards.get(index);
            if (!next.text().startsWith("//") || next.text().startsWith("//*")
                    || next.column(3) != ' ') {
                throw new JclException("Expected a continuation card", next);
            }
            used.add(next);
            card = next;
            if (quotedContinuation) {
                if (!next.columns(3, CONTINUE_TO - 1).isBlank()) {
                    throw new JclException(
                            "A continued apostrophe string must resume in column 16", next);
                }
                column = CONTINUE_TO;
            } else {
                column = skipBlanks(next, 3);
                if (column < CONTINUE_FROM || column > CONTINUE_TO) {
                    throw new JclException(
                            "A continuation must start in columns 4 through 16", next);
                }
            }
        }
        if (quoted) {
            throw new JclException("Unterminated apostrophe", card);
        }
        // A nonblank column 72 continues the comment field on the next card.
        while (card.column(CONTINUE_INDICATOR) != ' ' && index + 1 < cards.size()) {
            JclCard next = cards.get(index + 1);
            if (!next.text().startsWith("//") || next.column(3) != ' ') {
                break;
            }
            index++;
            used.add(next);
            card = next;
        }
        String operandText = kind == JclStatement.Kind.PEND ? "" : operands.toString();
        out.add(new JclStatement(kind, name.toString(), operandText, used, List.of(), false));
        return index + 1;
    }

    private static int skipBlanks(JclCard card, int column) {
        int current = column;
        while (current <= OPERAND_END && card.column(current) == ' ') {
            current++;
        }
        return current;
    }

    static void validateName(String name, JclCard card) {
        if (name.length() > 8 || !isNameStart(name.charAt(0))) {
            throw new JclException("Invalid name: " + name, card);
        }
        for (int index = 1; index < name.length(); index++) {
            char character = name.charAt(index);
            if (!isNameStart(character) && !(character >= '0' && character <= '9')) {
                throw new JclException("Invalid name: " + name, card);
            }
        }
    }

    private static boolean isNameStart(char character) {
        return (character >= 'A' && character <= 'Z')
                || character == '$' || character == '#' || character == '@';
    }
}
