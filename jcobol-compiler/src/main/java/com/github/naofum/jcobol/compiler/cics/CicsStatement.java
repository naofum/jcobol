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
package com.github.naofum.jcobol.compiler.cics;

import com.github.naofum.jcobol.compiler.CompilerException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parsed EXEC CICS command. Only the documented jcobol subset is accepted.
 */
public record CicsStatement(
        Kind kind,
        Value name,
        HostVariable target,
        HostVariable source,
        HostVariable resp,
        HostVariable resp2,
        Value statusCode,
        Value statusText,
        HostVariable commarea,
        Map<String, String> conditions,
        boolean noHandle,
        QueueOptions queueOptions) {

    public CicsStatement {
        queueOptions = queueOptions == null
                ? QueueOptions.NONE : queueOptions;
    }

    public enum Kind {
        WEB_RECEIVE,
        WEB_SEND,
        WEB_READ_HEADER,
        WEB_WRITE_HEADER,
        GET_CONTAINER,
        PUT_CONTAINER,
        DELETE_CONTAINER,
        ASSIGN,
        RETURN,
        HANDLE_CONDITION,
        HANDLE_ABEND,
        ABEND,
        LINK,
        XCTL,
        WRITEQ_TS,
        READQ_TS,
        DELETEQ_TS,
        SYNCPOINT,
        SYNCPOINT_ROLLBACK
    }

    /** Options specific to TS queue commands. */
    public record QueueOptions(
            Value item,
            HostVariable numItems,
            boolean rewrite,
            boolean next) {

        public static final QueueOptions NONE =
                new QueueOptions(null, null, false, false);
    }

    /** A literal or a COBOL data item used as a CICS name/value. */
    public record Value(String text, boolean literal) {
    }

    public record HostVariable(String name, List<String> qualifiers) {

        public HostVariable {
            name = name.toUpperCase(Locale.ROOT);
            qualifiers = qualifiers.stream()
                    .map(qualifier -> qualifier.toUpperCase(Locale.ROOT))
                    .toList();
        }

        public static HostVariable parse(String raw) {
            String text = raw == null ? "" : raw.trim();
            if (text.startsWith(":")) {
                text = text.substring(1);
            }
            if (text.isBlank()) {
                throw new CompilerException("EXEC CICS data area is empty");
            }
            if (text.indexOf('(') >= 0) {
                throw new CompilerException(
                        "EXEC CICS subscripts are not supported: " + raw);
            }
            String normalized = text.replace(" IN ", " OF ");
            String[] parts = normalized.split(" OF ");
            List<String> qualifiers = parts.length <= 1
                    ? List.of()
                    : List.of(parts).subList(1, parts.length);
            return new HostVariable(parts[0], qualifiers);
        }
    }

    private enum TokenKind {
        WORD,
        NUMBER,
        STRING,
        LPAREN,
        RPAREN,
        COMMA
    }

    private record Token(TokenKind kind, String text) {
    }

    private record RawValue(String text, boolean literal) {
    }

    private record Parenthesized(RawValue value, int next) {
    }

    public static CicsStatement parse(String raw) {
        List<Token> tokens = tokenize(raw);
        if (tokens.isEmpty()) {
            throw new CompilerException("EXEC CICS requires a command");
        }
        int index = 0;
        String first = word(tokens, index++);
        if (first.equals("WEB")) {
            return parseWeb(tokens, index);
        }
        if (first.equals("GET")
                || first.equals("PUT")
                || first.equals("DELETE")) {
            return parseContainer(first, tokens, index);
        }
        if (first.equals("ASSIGN")) {
            return parseAssign(tokens, index);
        }
        if (first.equals("RETURN")) {
            return parseReturn(tokens, index);
        }
        if (first.equals("HANDLE")) {
            return parseHandle(tokens, index);
        }
        if (first.equals("ABEND")) {
            return parseAbend(tokens, index);
        }
        if (first.equals("LINK") || first.equals("XCTL")) {
            return parseProgramTransfer(first, tokens, index);
        }
        if (first.equals("WRITEQ")
                || first.equals("READQ")
                || first.equals("DELETEQ")) {
            return parseTemporaryStorage(first, tokens, index);
        }
        if (first.equals("SYNCPOINT")) {
            boolean rollback = index < tokens.size()
                    && word(tokens, index).equals("ROLLBACK");
            return create(
                    rollback ? Kind.SYNCPOINT_ROLLBACK : Kind.SYNCPOINT,
                    Map.of(), null, null, null, null, null, null);
        }
        throw new CompilerException(
                "Unsupported EXEC CICS command: " + first);
    }

    private static CicsStatement parseWeb(List<Token> tokens, int index) {
        String command = word(tokens, index++);
        if (command.equals("RECEIVE")) {
            Map<String, RawValue> options = options(tokens, index);
            checkOptions(options, "INTO", "RESP", "RESP2", "NOHANDLE");
            return create(Kind.WEB_RECEIVE, options, null,
                    host(options, "INTO"), null, null, null, null);
        }
        if (command.equals("SEND")) {
            Map<String, RawValue> options = options(tokens, index);
            checkOptions(options, "FROM", "STATUSCODE", "STATUSTEXT",
                    "RESP", "RESP2", "NOHANDLE");
            return create(Kind.WEB_SEND, options, null, null,
                    host(options, "FROM"), null, null, null);
        }
        if (command.equals("READ") || command.equals("WRITE")) {
            if (index >= tokens.size()
                    || !word(tokens, index).equals("HTTPHEADER")) {
                throw new CompilerException(
                        "WEB " + command + " requires HTTPHEADER");
            }
            index++;
            Parenthesized name = parenthesized(tokens, index);
            index = name.next();
            Map<String, RawValue> options = options(tokens, index);
            checkOptions(options, "INTO", "FROM",
                    "RESP", "RESP2", "NOHANDLE");
            return create(
                    command.equals("READ")
                            ? Kind.WEB_READ_HEADER : Kind.WEB_WRITE_HEADER,
                    options, value(name.value()),
                    host(options, "INTO"), host(options, "FROM"),
                    null, null, null);
        }
        throw new CompilerException(
                "Unsupported EXEC CICS WEB command: " + command);
    }

    private static CicsStatement parseContainer(
            String command, List<Token> tokens, int index) {
        if (index >= tokens.size()
                || !word(tokens, index).equals("CONTAINER")) {
            throw new CompilerException(
                    command + " requires CONTAINER");
        }
        index++;
        Parenthesized name = parenthesized(tokens, index);
        index = name.next();
        Map<String, RawValue> options = options(tokens, index);
        if (command.equals("GET")) {
            checkOptions(options, "INTO", "RESP", "RESP2", "NOHANDLE");
        } else if (command.equals("PUT")) {
            checkOptions(options, "FROM", "RESP", "RESP2", "NOHANDLE");
        } else {
            checkOptions(options, "RESP", "RESP2", "NOHANDLE");
        }
        Kind kind = switch (command) {
            case "GET" -> Kind.GET_CONTAINER;
            case "PUT" -> Kind.PUT_CONTAINER;
            default -> Kind.DELETE_CONTAINER;
        };
        return create(kind, options, value(name.value()),
                host(options, "INTO"), host(options, "FROM"),
                null, null, null);
    }

    private static CicsStatement parseAssign(List<Token> tokens, int index) {
        if (index >= tokens.size()) {
            throw new CompilerException("ASSIGN requires a field");
        }
        String field = word(tokens, index++);
        if (!field.equals("USERID")
                && !field.equals("TRANSID")
                && !field.equals("TASKID")
                && !field.equals("APPLID")
                && !field.equals("SYSID")
                && !field.equals("ABCODE")) {
            throw new CompilerException(
                    "Unsupported EXEC CICS ASSIGN field: " + field);
        }
        Parenthesized target = parenthesized(tokens, index);
        index = target.next();
        Map<String, RawValue> options = options(tokens, index);
        checkOptions(options, "RESP", "RESP2", "NOHANDLE");
        return create(Kind.ASSIGN, options, new Value(field, true),
                hostValue(target.value()), null, null, null, null);
    }

    private static CicsStatement parseReturn(List<Token> tokens, int index) {
        Map<String, RawValue> options = options(tokens, index);
        checkOptions(options, "TRANSID", "COMMAREA",
                "RESP", "RESP2", "NOHANDLE");
        return create(Kind.RETURN, options, value(options, "TRANSID"),
                null, null, null, null, host(options, "COMMAREA"));
    }

    private static CicsStatement parseHandle(List<Token> tokens, int index) {
        if (index >= tokens.size()) {
            throw new CompilerException(
                    "HANDLE requires CONDITION or ABEND");
        }
        String command = word(tokens, index++);
        if (command.equals("ABEND")) {
            return parseHandleAbend(tokens, index);
        }
        if (!command.equals("CONDITION")) {
            throw new CompilerException(
                    "Unsupported EXEC CICS HANDLE command: " + command);
        }
        Map<String, String> conditions = new LinkedHashMap<>();
        while (index < tokens.size()) {
            String condition = word(tokens, index++).toUpperCase(Locale.ROOT);
            Parenthesized target = parenthesized(tokens, index);
            index = target.next();
            conditions.put(condition, target.value().text());
        }
        return new CicsStatement(
                Kind.HANDLE_CONDITION, null, null, null, null, null,
                null, null, null, conditions, false, QueueOptions.NONE);
    }

    private static CicsStatement parseHandleAbend(
            List<Token> tokens, int index) {
        if (index >= tokens.size()) {
            throw new CompilerException(
                    "HANDLE ABEND requires PROGRAM or CANCEL");
        }
        String option = word(tokens, index++);
        if (option.equals("CANCEL")) {
            if (index != tokens.size()) {
                throw new CompilerException(
                        "HANDLE ABEND CANCEL has trailing options");
            }
            return new CicsStatement(
                    Kind.HANDLE_ABEND, null, null, null, null, null,
                    null, null, null, Map.of(), false, QueueOptions.NONE);
        }
        if (!option.equals("PROGRAM")) {
            throw new CompilerException(
                    "Unsupported EXEC CICS HANDLE ABEND option: " + option);
        }
        Parenthesized target = parenthesized(tokens, index);
        if (target.next() != tokens.size()) {
            throw new CompilerException(
                    "HANDLE ABEND PROGRAM has trailing options");
        }
        return new CicsStatement(
                Kind.HANDLE_ABEND, value(target.value()), null, null,
                null, null, null, null, null, Map.of(), false,
                QueueOptions.NONE);
    }

    private static CicsStatement parseAbend(List<Token> tokens, int index) {
        Map<String, RawValue> options = options(tokens, index);
        checkOptions(options, "ABCODE", "RESP", "RESP2", "NOHANDLE");
        return create(Kind.ABEND, options, value(options, "ABCODE"),
                null, null, null, null, null);
    }

    private static CicsStatement parseProgramTransfer(
            String command, List<Token> tokens, int index) {
        Map<String, RawValue> options = options(tokens, index);
        checkOptions(options, "PROGRAM", "COMMAREA", "LENGTH",
                "RESP", "RESP2", "NOHANDLE");
        if (!options.containsKey("PROGRAM")) {
            throw new CompilerException(command + " requires PROGRAM");
        }
        return create(
                command.equals("LINK") ? Kind.LINK : Kind.XCTL,
                options, value(options, "PROGRAM"),
                null, null, null, null, host(options, "COMMAREA"));
    }

    private static CicsStatement parseTemporaryStorage(
            String command, List<Token> tokens, int index) {
        if (index >= tokens.size() || !word(tokens, index).equals("TS")) {
            throw new CompilerException(command + " requires TS");
        }
        index++;
        if (index >= tokens.size() || !word(tokens, index).equals("QUEUE")) {
            throw new CompilerException(command + " TS requires QUEUE");
        }
        index++;
        Parenthesized queue = parenthesized(tokens, index);
        index = queue.next();

        HostVariable target = null;
        HostVariable source = null;
        HostVariable resp = null;
        HostVariable resp2 = null;
        HostVariable numItems = null;
        Value item = null;
        boolean rewrite = false;
        boolean next = false;
        boolean noHandle = false;
        while (index < tokens.size()) {
            String option = word(tokens, index++);
            if (option.equals("NOHANDLE")) {
                noHandle = true;
                continue;
            }
            if (option.equals("REWRITE")) {
                rewrite = true;
                continue;
            }
            if (option.equals("NEXT")) {
                next = true;
                continue;
            }
            Parenthesized argument = parenthesized(tokens, index);
            index = argument.next();
            switch (option) {
                case "FROM" -> source = hostValue(argument.value());
                case "INTO" -> target = hostValue(argument.value());
                case "ITEM" -> item = value(argument.value());
                case "NUMITEMS" -> numItems = hostValue(argument.value());
                case "RESP" -> resp = hostValue(argument.value());
                case "RESP2" -> resp2 = hostValue(argument.value());
                case "LENGTH" -> {
                    // The length of the data area is used.
                }
                default -> throw new CompilerException(
                        "Unsupported EXEC CICS option: " + option);
            }
        }

        Kind kind = switch (command) {
            case "WRITEQ" -> Kind.WRITEQ_TS;
            case "READQ" -> Kind.READQ_TS;
            default -> Kind.DELETEQ_TS;
        };
        if (kind == Kind.WRITEQ_TS) {
            if (source == null || target != null || next) {
                throw new CompilerException("Invalid WRITEQ TS options");
            }
            if (rewrite && item == null) {
                throw new CompilerException(
                        "WRITEQ TS REWRITE requires ITEM");
            }
        } else if (kind == Kind.READQ_TS) {
            if (target == null || source != null || rewrite) {
                throw new CompilerException("Invalid READQ TS options");
            }
            if (item != null && next) {
                throw new CompilerException(
                        "READQ TS requires either ITEM or NEXT");
            }
        } else if (source != null || target != null || item != null
                || numItems != null || rewrite || next) {
            throw new CompilerException("Invalid DELETEQ TS options");
        }

        return new CicsStatement(
                kind, value(queue.value()), target, source,
                resp, resp2, null, null, null, Map.of(), noHandle,
                new QueueOptions(item, numItems, rewrite, next));
    }

    private static CicsStatement create(
            Kind kind,
            Map<String, RawValue> options,
            Value name,
            HostVariable target,
            HostVariable source,
            Value statusCode,
            Value statusText,
            HostVariable commarea) {
        return new CicsStatement(
                kind,
                name,
                target,
                source,
                host(options, "RESP"),
                host(options, "RESP2"),
                statusCode == null ? value(options, "STATUSCODE") : statusCode,
                statusText == null ? value(options, "STATUSTEXT") : statusText,
                commarea,
                Map.of(),
                options.containsKey("NOHANDLE"),
                QueueOptions.NONE);
    }

    private static void checkOptions(
            Map<String, RawValue> options, String... allowed) {
        List<String> names = List.of(allowed);
        for (String option : options.keySet()) {
            if (!names.contains(option)) {
                throw new CompilerException(
                        "Unsupported EXEC CICS option: " + option);
            }
        }
    }

    private static Value value(RawValue value) {
        return value == null ? null : new Value(value.text(), value.literal());
    }

    private static Value value(Map<String, RawValue> options, String name) {
        return value(options.get(name));
    }

    private static HostVariable hostValue(RawValue value) {
        if (value.literal()) {
            throw new CompilerException(
                    "EXEC CICS requires a data area: " + value.text());
        }
        return HostVariable.parse(value.text());
    }

    private static HostVariable host(
            Map<String, RawValue> options, String name) {
        RawValue value = options.get(name);
        return value == null ? null : hostValue(value);
    }

    private static Map<String, RawValue> options(
            List<Token> tokens, int index) {
        Map<String, RawValue> options = new LinkedHashMap<>();
        while (index < tokens.size()) {
            String name = word(tokens, index++);
            if (name.equals("NOHANDLE")) {
                options.put(name, new RawValue("", true));
                continue;
            }
            Parenthesized value = parenthesized(tokens, index);
            index = value.next();
            options.put(name.toUpperCase(Locale.ROOT), value.value());
        }
        return options;
    }

    private static Parenthesized parenthesized(
            List<Token> tokens, int index) {
        if (index >= tokens.size()
                || tokens.get(index).kind() != TokenKind.LPAREN) {
            throw new CompilerException(
                    "EXEC CICS option requires parentheses");
        }
        int depth = 0;
        StringBuilder text = new StringBuilder();
        boolean literal = false;
        for (int current = index; current < tokens.size(); current++) {
            Token token = tokens.get(current);
            if (token.kind() == TokenKind.LPAREN) {
                depth++;
                if (depth == 1) {
                    continue;
                }
            } else if (token.kind() == TokenKind.RPAREN) {
                depth--;
                if (depth == 0) {
                    return new Parenthesized(
                            new RawValue(text.toString().trim(), literal),
                            current + 1);
                }
            }
            if (depth == 1 && (token.kind() == TokenKind.STRING
                    || token.kind() == TokenKind.NUMBER)) {
                literal = true;
            }
            if (text.length() > 0) {
                text.append(' ');
            }
            text.append(token.text());
        }
        throw new CompilerException("EXEC CICS option is not closed");
    }

    private static String word(List<Token> tokens, int index) {
        if (index >= tokens.size()
                || tokens.get(index).kind() != TokenKind.WORD) {
            throw new CompilerException(
                    "EXEC CICS requires a keyword");
        }
        return tokens.get(index).text().toUpperCase(Locale.ROOT);
    }

    private static List<Token> tokenize(String text) {
        List<Token> tokens = new ArrayList<>();
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            if (Character.isWhitespace(character)) {
                index++;
                continue;
            }
            if (character == '(') {
                tokens.add(new Token(TokenKind.LPAREN, "("));
                index++;
                continue;
            }
            if (character == ')') {
                tokens.add(new Token(TokenKind.RPAREN, ")"));
                index++;
                continue;
            }
            if (character == ',') {
                tokens.add(new Token(TokenKind.COMMA, ","));
                index++;
                continue;
            }
            if (character == '\'' || character == '"') {
                char quote = character;
                index++;
                StringBuilder value = new StringBuilder();
                while (index < text.length()) {
                    char current = text.charAt(index);
                    if (current == quote) {
                        if (index + 1 < text.length()
                                && text.charAt(index + 1) == quote) {
                            value.append(quote);
                            index += 2;
                            continue;
                        }
                        index++;
                        break;
                    }
                    value.append(current);
                    index++;
                }
                tokens.add(new Token(TokenKind.STRING, value.toString()));
                continue;
            }
            if (Character.isDigit(character)) {
                int start = index;
                while (index < text.length()
                        && (Character.isDigit(text.charAt(index))
                                || text.charAt(index) == '.')) {
                    index++;
                }
                tokens.add(new Token(
                        TokenKind.NUMBER, text.substring(start, index)));
                continue;
            }
            if (isWordCharacter(character)) {
                int start = index;
                while (index < text.length()
                        && isWordCharacter(text.charAt(index))) {
                    index++;
                }
                tokens.add(new Token(
                        TokenKind.WORD, text.substring(start, index)));
                continue;
            }
            throw new CompilerException(
                    "Unsupported EXEC CICS character: " + character);
        }
        return tokens;
    }

    private static boolean isWordCharacter(char character) {
        return Character.isLetterOrDigit(character)
                || character == '-' || character == '_'
                || character == ':' || character == '#'
                || character == '$' || character == '@';
    }
}
