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
package com.github.naofum.jcobol.compiler.sql;

import com.github.naofum.jcobol.compiler.CompilerException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Embedded SQL statement. SQL text is kept opaque; only the statement kind, the
 * {@code SELECT ... INTO} target list, and COBOL host variables are interpreted.
 */
public record SqlStatement(
        Kind kind,
        String sql,
        List<HostVariable> parameters,
        List<HostVariable> targets,
        String name,
        String referencedStatement) {

    private static final Pattern SPECIAL_REGISTER = Pattern.compile(
            "(?i)\\b(CURRENT\\s+DATE|CURRENT\\s+TIME(?:STAMP)?"
                    + "|CURRENT\\s+USER|CURRENT\\s+SCHEMA)\\b");

    public enum Kind {
        SELECT,
        INSERT,
        UPDATE,
        DELETE,
        COMMIT,
        ROLLBACK,
        OTHER,
        CURSOR_DECLARE,
        CURSOR_OPEN,
        FETCH,
        CURSOR_CLOSE,
        PREPARE,
        EXECUTE,
        EXECUTE_IMMEDIATE,
        DECLARE_SECTION,
        SET
    }

    public record HostVariable(
            String name,
            String indicator,
            boolean target,
            String subscript) {

        public HostVariable(String name, String indicator, boolean target) {
            this(name, indicator, target, null);
        }

        public HostVariable {
            name = name.toUpperCase(Locale.ROOT);
            indicator = indicator == null
                    ? null : indicator.toUpperCase(Locale.ROOT);
            subscript = subscript == null || subscript.isBlank()
                    ? null : subscript.trim();
        }

        public boolean hasSubscript() {
            return subscript != null;
        }

        public String unqualifiedName() {
            int separator = name.indexOf(" OF ");
            if (separator < 0) {
                separator = name.indexOf(" IN ");
            }
            return separator < 0 ? name : name.substring(0, separator);
        }

        public List<String> qualifiers() {
            String normalized = name.replace(" IN ", " OF ");
            String[] parts = normalized.split(" OF ");
            if (parts.length <= 1) {
                return List.of();
            }
            return List.of(parts).subList(1, parts.length);
        }
    }

    public SqlStatement {
        sql = sql == null ? "" : sql.trim();
        parameters = List.copyOf(parameters);
        targets = List.copyOf(targets);
        name = name == null ? null : name.toUpperCase(Locale.ROOT);
        referencedStatement = referencedStatement == null
                ? null : referencedStatement.toUpperCase(Locale.ROOT);
    }

    public SqlStatement(Kind kind, String sql, List<HostVariable> parameters,
            List<HostVariable> targets, String name) {
        this(kind, sql, parameters, targets, name, null);
    }

    public SqlStatement(Kind kind, String sql, List<HostVariable> parameters,
            List<HostVariable> targets) {
        this(kind, sql, parameters, targets, null, null);
    }

    public boolean dynamicCursor() {
        return kind == Kind.CURSOR_DECLARE && referencedStatement != null;
    }

    /** True for UPDATE / DELETE statements without a WHERE search condition. */
    public boolean updatesWithoutWhere() {
        return (kind == Kind.UPDATE || kind == Kind.DELETE)
                && !containsKeyword(sql, "WHERE");
    }

    public static SqlStatement parse(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            throw new CompilerException("EXEC SQL requires a statement");
        }
        List<Word> words = scanWords(text);
        if (words.isEmpty()) {
            throw new CompilerException("EXEC SQL requires a statement");
        }
        String first = words.get(0).text();
        String upper = text.toUpperCase(Locale.ROOT);
        if (upper.startsWith("BEGIN DECLARE SECTION")
                || upper.startsWith("END DECLARE SECTION")) {
            return new SqlStatement(
                    Kind.DECLARE_SECTION, text, List.of(), List.of());
        }
        if (first.equals("DECLARE")) {
            return parseCursorDeclare(text, words);
        }
        if (first.equals("OPEN")) {
            return parseCursorOpen(text, words);
        }
        if (first.equals("FETCH")) {
            return parseFetch(text, words);
        }
        if (first.equals("CLOSE") && words.size() > 1) {
            return new SqlStatement(
                    Kind.CURSOR_CLOSE, "", List.of(), List.of(),
                    words.get(1).text());
        }
        if (first.equals("PREPARE")) {
            return parsePrepare(text, words);
        }
        if (first.equals("EXECUTE")) {
            return parseExecute(text, words);
        }
        if (first.equals("SET")) {
            return parseSet(text, words);
        }
        Kind kind = kindOf(text);
        if (kind == Kind.COMMIT || kind == Kind.ROLLBACK) {
            return new SqlStatement(kind, kind.name(), List.of(), List.of());
        }
        if (kind == Kind.SELECT) {
            return parseSelect(text);
        }
        ParsedSql parsed = replaceHostVariables(text);
        return new SqlStatement(kind, parsed.sql(), parsed.hosts(), List.of());
    }

    private static SqlStatement parseCursorDeclare(
            String text, List<Word> words) {
        int cursor = findWord(words, "CURSOR", 1);
        int from = cursor < 0 ? -1 : findWord(words, "FOR", cursor + 1);
        if (words.size() < 2 || cursor < 0 || from < 0) {
            throw new CompilerException("Invalid DECLARE CURSOR statement");
        }
        String cursorName = words.get(1).text();
        String target = text.substring(words.get(from).end()).trim();
        if (!target.toUpperCase(Locale.ROOT).startsWith("SELECT")) {
            if (!target.matches("[A-Za-z][A-Za-z0-9_-]*")) {
                throw new CompilerException(
                        "DECLARE CURSOR requires SELECT or a statement name");
            }
            return new SqlStatement(
                    Kind.CURSOR_DECLARE, "", List.of(), List.of(),
                    cursorName, target);
        }
        ParsedSql parsed = replaceHostVariables(target);
        return new SqlStatement(
                Kind.CURSOR_DECLARE, parsed.sql(), parsed.hosts(), List.of(),
                cursorName);
    }

    private static SqlStatement parseCursorOpen(
            String text, List<Word> words) {
        if (words.size() < 2) {
            throw new CompilerException("OPEN requires a cursor name");
        }
        String cursor = words.get(1).text();
        int using = findWord(words, "USING", 2);
        List<HostVariable> parameters = using < 0
                ? List.of()
                : parseTargets(text.substring(words.get(using).end()));
        return new SqlStatement(
                Kind.CURSOR_OPEN, "", parameters, List.of(), cursor);
    }

    private static SqlStatement parseFetch(
            String text, List<Word> words) {
        int into = findWord(words, "INTO", 2);
        if (words.size() < 2 || into < 0) {
            throw new CompilerException("FETCH requires INTO");
        }
        String cursor = words.get(1).text();
        List<HostVariable> targets = parseTargets(
                text.substring(words.get(into).end()));
        return new SqlStatement(
                Kind.FETCH, "", List.of(), targets, cursor);
    }

    private static SqlStatement parsePrepare(
            String text, List<Word> words) {
        int from = findWord(words, "FROM", 2);
        if (words.size() < 2 || from < 0) {
            throw new CompilerException("PREPARE requires FROM");
        }
        String sourceText = text.substring(words.get(from).end());
        String literal = quotedLiteral(sourceText);
        if (literal != null) {
            return new SqlStatement(
                    Kind.PREPARE, literal, List.of(), List.of(),
                    words.get(1).text());
        }
        List<HostVariable> source = parseTargets(sourceText);
        if (source.size() != 1) {
            throw new CompilerException("PREPARE FROM requires one host variable");
        }
        return new SqlStatement(
                Kind.PREPARE, "", source, List.of(), words.get(1).text());
    }

    private static SqlStatement parseExecute(
            String text, List<Word> words) {
        if (words.size() >= 2 && words.get(1).text().equals("IMMEDIATE")) {
            String sourceText = text.substring(words.get(1).end());
            String literal = quotedLiteral(sourceText);
            if (literal != null) {
                return new SqlStatement(
                        Kind.EXECUTE_IMMEDIATE, literal,
                        List.of(), List.of());
            }
            List<HostVariable> source = parseTargets(sourceText);
            if (source.size() != 1) {
                throw new CompilerException(
                        "EXECUTE IMMEDIATE requires one host variable");
            }
            return new SqlStatement(
                    Kind.EXECUTE_IMMEDIATE, "", source, List.of());
        }
        if (words.size() < 2) {
            throw new CompilerException("EXECUTE requires a statement name");
        }
        int using = findWord(words, "USING", 2);
        int into = findWord(words, "INTO", 2);
        List<HostVariable> parameters = List.of();
        if (using >= 0) {
            int end = into > using ? words.get(into).start() : text.length();
            parameters = parseTargets(
                    text.substring(words.get(using).end(), end));
        }
        List<HostVariable> targets = List.of();
        if (into >= 0) {
            int end = using > into ? words.get(using).start() : text.length();
            targets = parseTargets(
                    text.substring(words.get(into).end(), end));
        }
        return new SqlStatement(
                Kind.EXECUTE, "", parameters, targets, words.get(1).text());
    }

    private static SqlStatement parseSet(String text, List<Word> words) {
        int equals = findAssignment(text);
        if (equals < 0) {
            throw new CompilerException("SET requires '='");
        }
        String targetText = text.substring(words.get(0).end(), equals);
        List<HostVariable> targets = parseTargets(targetText);
        if (targets.size() != 1) {
            throw new CompilerException("SET requires one host variable target");
        }
        String expression = translateSpecialRegisters(
                text.substring(equals + 1).trim());
        if (expression.isEmpty()) {
            throw new CompilerException("SET requires an expression");
        }
        ParsedSql parsed = replaceHostVariables(expression);
        return new SqlStatement(
                Kind.SET, parsed.sql(), parsed.hosts(), targets);
    }

    private static int findAssignment(String text) {
        int depth = 0;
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
            } else if (character == '-' && next == '-') {
                index++;
                lineComment = true;
            } else if (character == '/' && next == '*') {
                index++;
                blockComment = true;
            } else if (character == '(') {
                depth++;
            } else if (character == ')') {
                depth = Math.max(0, depth - 1);
            } else if (character == '=' && depth == 0) {
                return index;
            }
        }
        return -1;
    }

    private static String translateSpecialRegisters(String expression) {
        if (expression.trim().equalsIgnoreCase("USER")) {
            return "CURRENT_USER";
        }
        StringBuilder translated = new StringBuilder();
        Matcher special = SPECIAL_REGISTER.matcher(expression);
        char quote = 0;
        int index = 0;
        while (index < expression.length()) {
            char character = expression.charAt(index);
            if (quote != 0) {
                translated.append(character);
                if (character == quote) {
                    if (index + 1 < expression.length()
                            && expression.charAt(index + 1) == quote) {
                        translated.append(expression.charAt(index + 1));
                        index += 2;
                        continue;
                    }
                    quote = 0;
                }
                index++;
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                translated.append(character);
                index++;
                continue;
            }
            special.region(index, expression.length());
            if ((index == 0
                    || !isSqlWordCharacter(expression.charAt(index - 1)))
                    && special.lookingAt()) {
                String keyword = special.group(1)
                        .replaceAll("\\s+", " ")
                        .toUpperCase(Locale.ROOT);
                translated.append(switch (keyword) {
                    case "CURRENT DATE" -> "CURRENT_DATE";
                    case "CURRENT TIME" -> "CURRENT_TIME";
                    case "CURRENT TIMESTAMP" -> "CURRENT_TIMESTAMP";
                    case "CURRENT USER" -> "CURRENT_USER";
                    case "CURRENT SCHEMA" -> "CURRENT_SCHEMA";
                    default -> keyword;
                });
                index = special.end();
                continue;
            }
            translated.append(character);
            index++;
        }
        return translated.toString();
    }

    private static boolean containsKeyword(String text, String keyword) {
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
            if (Character.isLetter(character) || character == '_') {
                int start = index;
                while (index < text.length()
                        && isSqlWordCharacter(text.charAt(index))) {
                    index++;
                }
                if (text.substring(start, index).equalsIgnoreCase(keyword)) {
                    return true;
                }
                index--;
            }
        }
        return false;
    }

    private static boolean isSqlWordCharacter(char character) {
        return Character.isLetterOrDigit(character)
                || character == '_' || character == '$'
                || character == '#' || character == '@';
    }

    private static SqlStatement parseSelect(String text) {
        List<Word> words = scanWords(text);
        int select = findWord(words, "SELECT", 0);
        if (select < 0) {
            throw new CompilerException("Invalid SELECT statement");
        }
        int into = findWord(words, "INTO", select + 1);
        if (into < 0) {
            throw new CompilerException(
                    "SQL-A requires SELECT ... INTO ...");
        }
        int from = findWord(words, "FROM", into + 1);
        int targetEnd = from < 0 ? text.length() : words.get(from).start();
        String targetText = text.substring(words.get(into).end(), targetEnd);
        List<HostVariable> targets = parseTargets(targetText);
        String base = text.substring(0, words.get(into).start())
                + (from < 0 ? "" : " " + text.substring(words.get(from).start()));
        ParsedSql parsed = replaceHostVariables(base);
        return new SqlStatement(Kind.SELECT, parsed.sql(), parsed.hosts(), targets);
    }

    private static List<HostVariable> parseTargets(String text) {
        List<HostVariable> targets = new ArrayList<>();
        for (String part : splitTopLevel(text)) {
            String target = part.trim();
            if (target.isEmpty()) {
                continue;
            }
            int[] position = {0};
            HostVariable host = parseHostVariable(target, position, true);
            skipWhitespace(target, position);
            if (host == null || position[0] != target.length()) {
                throw new CompilerException(
                        "Unsupported SELECT INTO item: " + target);
            }
            targets.add(host);
        }
        if (targets.isEmpty()) {
            throw new CompilerException("SELECT INTO requires a host variable");
        }
        return targets;
    }

    private static List<String> splitTopLevel(String text) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        int depth = 0;
        char quote = 0;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (quote != 0) {
                if (character == quote) {
                    if (index + 1 < text.length()
                            && text.charAt(index + 1) == quote) {
                        index++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
            } else if (character == '(') {
                depth++;
            } else if (character == ')') {
                depth = Math.max(0, depth - 1);
            } else if (character == ',' && depth == 0) {
                parts.add(text.substring(start, index));
                start = index + 1;
            }
        }
        parts.add(text.substring(start));
        return parts;
    }

    /** Returns the value of a quoted SQL string literal, or null. */
    private static String quotedLiteral(String text) {
        String trimmed = text.trim();
        if (trimmed.length() < 2) {
            return null;
        }
        char quote = trimmed.charAt(0);
        if ((quote != '\'' && quote != '"')
                || trimmed.charAt(trimmed.length() - 1) != quote) {
            return null;
        }
        return trimmed.substring(1, trimmed.length() - 1)
                .replace("" + quote + quote, "" + quote);
    }

    private static ParsedSql replaceHostVariables(String text) {
        StringBuilder sql = new StringBuilder();
        List<HostVariable> hosts = new ArrayList<>();
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (lineComment) {
                sql.append(character);
                if (character == '\n') {
                    lineComment = false;
                }
                continue;
            }
            if (blockComment) {
                sql.append(character);
                if (character == '*' && index + 1 < text.length()
                        && text.charAt(index + 1) == '/') {
                    sql.append('/');
                    index++;
                    blockComment = false;
                }
                continue;
            }
            if (quote != 0) {
                sql.append(character);
                if (character == quote) {
                    if (index + 1 < text.length()
                            && text.charAt(index + 1) == quote) {
                        sql.append(quote);
                        index++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                sql.append(character);
                continue;
            }
            if (character == '-' && index + 1 < text.length()
                    && text.charAt(index + 1) == '-') {
                sql.append("--");
                index++;
                lineComment = true;
                continue;
            }
            if (character == '/' && index + 1 < text.length()
                    && text.charAt(index + 1) == '*') {
                sql.append("/*");
                index++;
                blockComment = true;
                continue;
            }
            if (character == ':' && index + 1 < text.length()
                    && text.charAt(index + 1) != ':') {
                int[] position = {index};
                HostVariable host = parseHostVariable(text, position, false);
                if (host != null) {
                    sql.append('?');
                    hosts.add(host);
                    index = position[0] - 1;
                    continue;
                }
            }
            sql.append(character);
        }
        return new ParsedSql(sql.toString().trim(), hosts);
    }

    private static HostVariable parseHostVariable(
            String text, int[] position, boolean target) {
        int index = position[0];
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        if (index >= text.length() || text.charAt(index) != ':') {
            return null;
        }
        index++;
        int start = index;
        while (index < text.length() && isHostCharacter(text.charAt(index))) {
            index++;
        }
        if (index == start) {
            return null;
        }
        String name = text.substring(start, index);
        while (true) {
            int lookahead = index;
            while (lookahead < text.length()
                    && Character.isWhitespace(text.charAt(lookahead))) {
                lookahead++;
            }
            int wordStart = lookahead;
            while (lookahead < text.length()
                    && Character.isLetterOrDigit(text.charAt(lookahead))) {
                lookahead++;
            }
            String word = text.substring(wordStart, lookahead)
                    .toUpperCase(Locale.ROOT);
            if (!word.equals("OF") && !word.equals("IN")) {
                break;
            }
            int qualifierStart = lookahead;
            while (qualifierStart < text.length()
                    && Character.isWhitespace(text.charAt(qualifierStart))) {
                qualifierStart++;
            }
            int qualifierEnd = qualifierStart;
            while (qualifierEnd < text.length()
                    && isHostCharacter(text.charAt(qualifierEnd))) {
                qualifierEnd++;
            }
            if (qualifierEnd == qualifierStart) {
                break;
            }
            name = name + " OF " + text.substring(qualifierStart, qualifierEnd);
            index = qualifierEnd;
        }
        String subscript = null;
        int subscriptStart = index;
        while (subscriptStart < text.length()
                && Character.isWhitespace(text.charAt(subscriptStart))) {
            subscriptStart++;
        }
        if (subscriptStart < text.length()
                && text.charAt(subscriptStart) == '(') {
            int depth = 0;
            int end = subscriptStart;
            for (; end < text.length(); end++) {
                char character = text.charAt(end);
                if (character == '(') {
                    depth++;
                } else if (character == ')') {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                }
            }
            if (depth == 0 && end < text.length()) {
                subscript = text.substring(subscriptStart + 1, end);
                index = end + 1;
            }
        }
        String indicator = null;
        int indicatorStart = index;
        while (indicatorStart < text.length()
                && Character.isWhitespace(text.charAt(indicatorStart))) {
            indicatorStart++;
        }
        if (indicatorStart < text.length()
                && text.charAt(indicatorStart) == ':') {
            index = indicatorStart + 1;
            int nameStart = index;
            while (index < text.length() && isHostCharacter(text.charAt(index))) {
                index++;
            }
            if (index > nameStart) {
                indicator = text.substring(nameStart, index);
            }
        }
        position[0] = index;
        return new HostVariable(name, indicator, target, subscript);
    }

    private static void skipWhitespace(String text, int[] position) {
        int index = position[0];
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        position[0] = index;
    }

    private static boolean isHostCharacter(char character) {
        return Character.isLetterOrDigit(character)
                || character == '-' || character == '_';
    }

    private static Kind kindOf(String text) {
        List<Word> words = scanWords(text);
        if (words.isEmpty()) {
            return Kind.OTHER;
        }
        return switch (words.get(0).text()) {
            case "SELECT" -> Kind.SELECT;
            case "INSERT" -> Kind.INSERT;
            case "UPDATE" -> Kind.UPDATE;
            case "DELETE" -> Kind.DELETE;
            case "COMMIT" -> Kind.COMMIT;
            case "ROLLBACK" -> Kind.ROLLBACK;
            default -> Kind.OTHER;
        };
    }

    private static int findWord(List<Word> words, String text, int from) {
        for (int index = from; index < words.size(); index++) {
            Word word = words.get(index);
            if (word.depth() == 0 && word.text().equals(text)) {
                return index;
            }
        }
        return -1;
    }

    private static List<Word> scanWords(String text) {
        List<Word> words = new ArrayList<>();
        int depth = 0;
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (lineComment) {
                if (character == '\n') {
                    lineComment = false;
                }
                continue;
            }
            if (blockComment) {
                if (character == '*' && index + 1 < text.length()
                        && text.charAt(index + 1) == '/') {
                    index++;
                    blockComment = false;
                }
                continue;
            }
            if (quote != 0) {
                if (character == quote) {
                    if (index + 1 < text.length()
                            && text.charAt(index + 1) == quote) {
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
            if (character == '-' && index + 1 < text.length()
                    && text.charAt(index + 1) == '-') {
                index++;
                lineComment = true;
                continue;
            }
            if (character == '/' && index + 1 < text.length()
                    && text.charAt(index + 1) == '*') {
                index++;
                blockComment = true;
                continue;
            }
            if (character == '(') {
                depth++;
                continue;
            }
            if (character == ')') {
                depth = Math.max(0, depth - 1);
                continue;
            }
            if (Character.isLetter(character) || character == '_') {
                int start = index;
                while (index + 1 < text.length()) {
                    char next = text.charAt(index + 1);
                    if (Character.isLetterOrDigit(next)
                            || next == '_' || next == '$' || next == '#') {
                        index++;
                    } else {
                        break;
                    }
                }
                words.add(new Word(
                        text.substring(start, index + 1).toUpperCase(Locale.ROOT),
                        start, index + 1, depth));
            }
        }
        return words;
    }

    private record Word(String text, int start, int end, int depth) {
    }

    private record ParsedSql(String sql, List<HostVariable> hosts) {
    }
}
