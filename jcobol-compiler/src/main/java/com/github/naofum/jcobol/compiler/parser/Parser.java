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
package com.github.naofum.jcobol.compiler.parser;

import com.github.naofum.jcobol.compiler.CompilerException;
import com.github.naofum.jcobol.compiler.ast.Ast;
import com.github.naofum.jcobol.compiler.lexer.Token;
import com.github.naofum.jcobol.compiler.lexer.TokenType;
import com.github.naofum.jcobol.runtime.CobolString;
import com.github.naofum.jcobol.runtime.Picture;
import com.github.naofum.jcobol.runtime.Usage;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Recursive-descent parser for the PoC COBOL subset.
 */
public final class Parser {

    private static final Set<String> STATEMENT_STARTERS = Set.of(
            "DISPLAY", "MOVE", "ADD", "SUBTRACT", "COMPUTE", "IF", "EVALUATE", "PERFORM",
            "GO", "STOP", "GOBACK", "CONTINUE", "OPEN", "CLOSE", "READ", "WRITE", "START",
            "REWRITE", "DELETE", "STRING", "UNSTRING", "INSPECT", "CALL", "SORT", "MERGE",
            "SEARCH", "ALTER", "EXIT", "NEXT", "SET", "INITIALIZE", "MULTIPLY", "DIVIDE", "CANCEL",
            "ACCEPT", "RELEASE", "RETURN", "COMMIT", "ROLLBACK", "TRANSFORM", "ENTRY");

    private static final Set<String> STATEMENT_KEYWORDS = Set.of(
            "DISPLAY", "MOVE", "ADD", "SUBTRACT", "COMPUTE", "IF", "ELSE", "END-IF",
            "PERFORM", "STOP", "GOBACK", "CONTINUE", "OPEN", "READ", "WRITE", "CLOSE",
            "END-READ", "END-WRITE", "END-START", "END-REWRITE", "END-DELETE",
            "END-STRING", "END-UNSTRING", "END-INSPECT", "END-PERFORM",
            "END-EVALUATE", "WHEN", "START", "REWRITE", "DELETE", "NEXT", "END-SEARCH",
            "END-CALL", "CALL", "EVALUATE", "STRING", "UNSTRING", "INSPECT", "SORT", "MERGE",
            "SEARCH", "GO", "ALTER", "EXIT", "SET", "INITIALIZE", "MULTIPLY", "DIVIDE", "CANCEL",
            "ACCEPT", "RELEASE", "RETURN", "END-RETURN", "COMMIT", "ROLLBACK",
            "END-ADD", "END-SUBTRACT", "END-MULTIPLY", "END-DIVIDE", "END-COMPUTE",
            "TRANSFORM", "ENTRY");
    private static final Set<String> OCCURS_CLAUSE_KEYWORDS = Set.of(
            "INDEXED", "ASCENDING", "DESCENDING", "DEPENDING", "REDEFINES", "RENAMES",
            "USAGE", "VALUE", "PIC", "PICTURE", "COMP", "COMP-1", "COMP-2", "COMP-3",
            "COMP-4", "COMP-5", "COMPUTATIONAL", "COMPUTATIONAL-1", "COMPUTATIONAL-2",
            "COMPUTATIONAL-3", "COMPUTATIONAL-4", "COMPUTATIONAL-5", "PACKED-DECIMAL",
            "BINARY", "DISPLAY", "DISPLAY-1", "NATIONAL", "SIGN", "OCCURS", "JUSTIFIED",
            "BLANK", "SYNCHRONIZED", "EXTERNAL", "GLOBAL");
    private static final Set<String> PIC_TERMINATORS = Set.of(
            "USAGE", "VALUE", "COMP", "COMP-1", "COMP-2", "COMP-3", "COMP-4", "COMP-5",
            "COMPUTATIONAL", "COMPUTATIONAL-1", "COMPUTATIONAL-2", "COMPUTATIONAL-3",
            "COMPUTATIONAL-4", "COMPUTATIONAL-5", "PACKED-DECIMAL", "DISPLAY", "DISPLAY-1",
            "NATIONAL", "OCCURS", "REDEFINES", "RENAMES", "JUSTIFIED", "JUST", "BLANK", "SIGN",
            "SYNCHRONIZED", "SYNC", "LEADING", "TRAILING", "SEPARATE", "IS", "EXTERNAL", "GLOBAL");

    private boolean decimalPointComma;
    private char currencySymbol = '$';
    private final Map<String, List<Ast.ClassRange>> userClasses = new LinkedHashMap<>();
    private final Map<String, List<String>> alphabets = new LinkedHashMap<>();
    private String programCollatingSequence;
    private final List<Token> tokens;
    private int position;
    private int fillerCounter;
    private int subscriptDepth;
    private boolean functionArgumentMode;
    private Ast.Operand lastComparisonLeft;
    private String lastComparisonOperator;
    private final Set<String> conditionNames = new HashSet<>();
    private final List<Ast.DataItem> linkageItems = new ArrayList<>();
    private final List<String> procedureUsing = new ArrayList<>();
    private String procedureReturning;
    private List<Ast.Declarative> parsedDeclaratives = List.of();
    private List<Ast.Section> parsedSections = List.of();
    private List<Ast.EntryPoint> parsedEntryPoints = List.of();
    private boolean lastProgramClosed;
    private boolean debuggingMode;
    private final List<Ast.ExecSql> parsedSqlDeclarations = new ArrayList<>();
    private com.github.naofum.jcobol.compiler.sql.SqlWhenever sqlWhenever =
            com.github.naofum.jcobol.compiler.sql.SqlWhenever.NONE;
    private boolean cicsUsed;
    private final java.util.IdentityHashMap<Ast.Statement, Ast.SourceLocation>
            statementLocations = new java.util.IdentityHashMap<>();

    public Parser(List<Token> tokens) {
        this.tokens = List.copyOf(tokens);
    }

    public List<Ast.Program> parseAll() {
        List<Ast.Program> programs = new ArrayList<>();
        java.util.ArrayDeque<Ast.Program> open = new java.util.ArrayDeque<>();
        skipPeriods();
        while (!check(TokenType.EOF)) {
            if (isEndProgram()) {
                consumeEndProgram();
                if (!open.isEmpty()) {
                    open.pop();
                }
                skipPeriods();
                continue;
            }
            Ast.Program parent = open.peek();
            lastProgramClosed = false;
            Ast.Program program = parseProgram();
            if (parent != null) {
                program.setParentProgramId(parent.programId());
            }
            programs.add(program);
            if (!lastProgramClosed) {
                open.push(program);
            }
            skipPeriods();
        }
        if (programs.isEmpty()) {
            throw error("No COBOL program found");
        }
        return programs;
    }

    private Ast.Program parseProgram() {
        linkageItems.clear();
        procedureUsing.clear();
        procedureReturning = null;
        parsedDeclaratives = List.of();
        parsedSections = List.of();
        parsedEntryPoints = List.of();
        parsedSqlDeclarations.clear();
        sqlWhenever = com.github.naofum.jcobol.compiler.sql.SqlWhenever.NONE;
        cicsUsed = false;
        statementLocations.clear();
        userClasses.clear();
        decimalPointComma = false;
        debuggingMode = false;
        skipPeriods();
        if (!checkWord("PROGRAM-ID")) {
            expectWord("IDENTIFICATION");
            expectWord("DIVISION");
            expect(TokenType.PERIOD);
        }
        expectWord("PROGRAM-ID");
        expect(TokenType.PERIOD);
        String programId = expect(TokenType.WORD).text();
        boolean initial = false;
        if (matchWord("IS")) {
            expectWord("INITIAL");
            initial = true;
        }
        expect(TokenType.PERIOD);

        List<Ast.DataItem> dataItems = new ArrayList<>();
        List<Ast.FileDefinition> files = List.of();
        List<Ast.SortFileDefinition> sortFiles = List.of();
        List<Ast.ReportDefinition> reports = new ArrayList<>();
        List<Ast.Paragraph> paragraphs = List.of();
        Map<String, Integer> switchOn = new HashMap<>();
        Map<String, Integer> switchOff = new HashMap<>();
        Map<String, Integer> switchNames = new HashMap<>();
        List<List<String>> sameRecordAreas = new ArrayList<>();
        alphabets.clear();
        programCollatingSequence = null;

        while (!check(TokenType.EOF) && !isProgramStart()
                && !isProgramIdStart() && !isEndProgram()) {
            if (matchWord("DATA")) {
                expectWord("DIVISION");
                expect(TokenType.PERIOD);
                List<Ast.SortFileDefinition> parsedSortFiles = new ArrayList<>();
                dataItems = parseDataDivision(files, parsedSortFiles, reports);
                sortFiles = parsedSortFiles;
            } else if (matchWord("PROCEDURE")) {
                expectWord("DIVISION");
                paragraphs = parseProcedureDivision();
            } else if (matchWord("ENVIRONMENT")) {
                expectWord("DIVISION");
                expect(TokenType.PERIOD);
                List<Ast.FileDefinition> parsedFiles =
                        parseEnvironmentDivision(
                                switchOn, switchOff, switchNames, sameRecordAreas);
                files = parsedFiles;
            } else if (isIdentificationParagraph()) {
                advance();
                while (!check(TokenType.EOF) && !isDivisionStart()) {
                    advance();
                }
            } else {
                throw error("Expected DATA or PROCEDURE DIVISION");
            }
        }
        addSpecialRegisters(dataItems, cicsUsed);
        if (!sortFiles.isEmpty()) {
            List<Ast.SortFileDefinition> sorts = sortFiles;
            files = files.stream()
                    .filter(file -> sorts.stream()
                            .noneMatch(sort -> sort.name().equalsIgnoreCase(file.name())))
                    .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        }
        Ast.Program program = new Ast.Program(
                programId, dataItems, files, sortFiles, linkageItems, paragraphs);
        program.setStatementLocations(statementLocations);
        program.setProcedureUsing(procedureUsing);
        program.setProcedureReturning(procedureReturning);
        program.setDeclaratives(parsedDeclaratives);
        program.setSections(parsedSections);
        program.setEntryPoints(parsedEntryPoints);
        program.setInitial(initial);
        program.setSwitches(switchOn, switchOff, switchNames);
        program.setSameRecordAreas(sameRecordAreas);
        program.setDebuggingMode(debuggingMode);
        program.setReports(reports);
        program.setSqlDeclarations(parsedSqlDeclarations);
        program.setUserClasses(userClasses.entrySet().stream()
                .map(entry -> new Ast.UserClass(entry.getKey(), entry.getValue()))
                .toList());
        if (programCollatingSequence != null) {
            program.setCollatingSequence(alphabets.getOrDefault(
                    programCollatingSequence.toUpperCase(Locale.ROOT), List.of()));
        }
        conditionNames.addAll(switchOn.keySet());
        conditionNames.addAll(switchOff.keySet());
        if (isEndProgram()) {
            consumeEndProgram();
            lastProgramClosed = true;
        }
        return program;
    }

    private boolean isIdentificationParagraph() {
        return checkWord("AUTHOR") || checkWord("INSTALLATION")
                || checkWord("DATE-WRITTEN") || checkWord("DATE-COMPILED")
                || checkWord("SECURITY");
    }

    private boolean isDivisionStart() {
        return (checkWord("DATA") || checkWord("ENVIRONMENT")
                || checkWord("PROCEDURE") || checkWord("IDENTIFICATION"))
                && peek(1).isWord("DIVISION");
    }

    private boolean isProgramStart() {
        return checkWord("IDENTIFICATION") && peek(1).isWord("DIVISION");
    }

    private boolean isProgramIdStart() {
        return checkWord("PROGRAM-ID");
    }

    private boolean isEndProgram() {
        return checkWord("END") && peek(1).isWord("PROGRAM");
    }

    private void consumeEndProgram() {
        advance();
        advance();
        if (check(TokenType.WORD)) {
            advance();
        }
        match(TokenType.PERIOD);
    }

    private List<Ast.FileDefinition> parseEnvironmentDivision(
            Map<String, Integer> switchOn,
            Map<String, Integer> switchOff,
            Map<String, Integer> switchNames,
            List<List<String>> sameRecordAreas) {
        List<Ast.FileDefinition> files = new ArrayList<>();
        while (!check(TokenType.EOF) && !checkWord("DATA") && !checkWord("PROCEDURE")) {
            if (matchWord("INPUT-OUTPUT")) {
                matchWord("SECTION");
                expect(TokenType.PERIOD);
                continue;
            }
            if (matchWord("FILE-CONTROL")) {
                expect(TokenType.PERIOD);
                continue;
            }
            if (matchWord("I-O-CONTROL")) {
                expect(TokenType.PERIOD);
                while (!check(TokenType.EOF)
                        && !checkWord("DATA")
                        && !checkWord("PROCEDURE")) {
                    if (matchWord("SAME")) {
                        matchWord("RECORD");
                        matchWord("SORT");
                        matchWord("AREA");
                        matchWord("FOR");
                        List<String> names = new ArrayList<>();
                        while (!check(TokenType.EOF)
                                && !check(TokenType.PERIOD)) {
                            if (check(TokenType.WORD)) {
                                names.add(advance().text());
                            } else {
                                advance();
                            }
                        }
                        if (names.size() > 1) {
                            sameRecordAreas.add(names);
                        }
                        match(TokenType.PERIOD);
                    } else {
                        advance();
                    }
                }
                continue;
            }
            if (matchWord("SELECT")) {
                files.add(parseSelect());
                continue;
            }
            if (matchWord("CONFIGURATION")) {
                parseConfigurationSection(switchOn, switchOff, switchNames);
                continue;
            }
            advance();
        }
        return files;
    }

    private void parseConfigurationSection(
            Map<String, Integer> switchOn,
            Map<String, Integer> switchOff,
            Map<String, Integer> switchNames) {
        while (!check(TokenType.EOF)
                && !checkWord("INPUT-OUTPUT")
                && !checkWord("DATA")
                && !checkWord("PROCEDURE")) {
            if (matchWord("SOURCE-COMPUTER")) {
                match(TokenType.PERIOD);
                while (!check(TokenType.EOF)
                        && !checkWord("OBJECT-COMPUTER")
                        && !checkWord("SPECIAL-NAMES")
                        && !checkWord("INPUT-OUTPUT")
                        && !checkWord("DATA")
                        && !checkWord("PROCEDURE")) {
                    if (matchWord("WITH")) {
                        if (matchWord("DEBUGGING")) {
                            matchWord("MODE");
                            debuggingMode = true;
                        }
                    } else {
                        advance();
                    }
                }
            } else if (matchWord("OBJECT-COMPUTER")) {
                match(TokenType.PERIOD);
                while (!check(TokenType.EOF)
                        && !checkWord("SPECIAL-NAMES")
                        && !checkWord("SOURCE-COMPUTER")
                        && !checkWord("INPUT-OUTPUT")
                        && !checkWord("DATA")
                        && !checkWord("PROCEDURE")) {
                    if (matchWord("PROGRAM")) {
                        if (matchWord("COLLATING")) {
                            matchWord("SEQUENCE");
                            matchWord("IS");
                            if (check(TokenType.WORD)) {
                                programCollatingSequence = advance().text();
                            }
                        }
                    } else {
                        advance();
                    }
                }
            } else if (matchWord("SPECIAL-NAMES")) {
                expect(TokenType.PERIOD);
                parseSpecialNames(switchOn, switchOff, switchNames);
            } else {
                advance();
            }
        }
    }

    private String parseClassLiteral() {
        Token token = advance();
        if (token.type() == TokenType.STRING) {
            return token.text();
        }
        if (token.type() == TokenType.NUMBER) {
            return normalizeNumber(token.text());
        }
        if (token.type() == TokenType.WORD) {
            return switch (token.text()) {
                case "XXXXX090" -> "A";
                case "XXXXX091" -> "D";
                default -> token.text();
            };
        }
        throw new CompilerException(
                "Expected a class literal", token.line(), token.column());
    }

    private void skipToPeriod() {
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            advance();
        }
        match(TokenType.PERIOD);
    }

    private void parseSpecialNames(
            Map<String, Integer> switchOn,
            Map<String, Integer> switchOff,
            Map<String, Integer> switchNames) {
        int nextSwitch = 1;
        while (!check(TokenType.EOF)
                && !checkWord("INPUT-OUTPUT")
                && !checkWord("DATA")
                && !checkWord("PROCEDURE")) {
            if (match(TokenType.PERIOD)) {
                continue;
            }
            if (checkWord("ALPHABET")) {
                parseAlphabet();
                continue;
            }
            if (matchWord("CURRENCY")) {
                matchWord("SIGN");
                matchWord("IS");
                if (check(TokenType.STRING) || check(TokenType.WORD)
                        || check(TokenType.NUMBER)) {
                    String symbol = advance().text();
                    if (!symbol.isEmpty()) {
                        currencySymbol = symbol.charAt(0);
                    }
                }
                continue;
            }
            if (checkWord("CLASS")) {
                advance();
                String className =
                        expect(TokenType.WORD).text().toUpperCase(Locale.ROOT);
                matchWord("IS");
                List<Ast.ClassRange> ranges = new ArrayList<>();
                while (!check(TokenType.PERIOD) && !check(TokenType.EOF)
                        && !checkWord("CLASS")
                        && !checkWord("DECIMAL-POINT")
                        && !checkWord("SWITCH-1")
                        && !checkWord("SWITCH-2")) {
                    String from = parseClassLiteral();
                    String to = from;
                    if (matchWord("THRU") || matchWord("THROUGH")) {
                        to = parseClassLiteral();
                    }
                    if (to.equals(from) && from.length() > 1) {
                        for (int i = 0; i < from.length(); i++) {
                            String character = String.valueOf(from.charAt(i));
                            ranges.add(new Ast.ClassRange(character, character));
                        }
                    } else {
                        ranges.add(new Ast.ClassRange(
                                from.isEmpty() ? from : from.substring(0, 1),
                                to.isEmpty() ? to : to.substring(0, 1)));
                    }
                    match(TokenType.COMMA);
                }
                match(TokenType.PERIOD);
                userClasses.put(className, ranges);
                continue;
            }
            if (!check(TokenType.WORD)
                    || (!peek().text().startsWith("SWITCH-")
                            && !peek().text().startsWith("XXXXX"))) {
                while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                    if (checkWord("DECIMAL-POINT")) {
                        advance();
                        while (!check(TokenType.PERIOD)
                                && !check(TokenType.EOF)) {
                            if (matchWord("COMMA")) {
                                decimalPointComma = true;
                            } else {
                                advance();
                            }
                        }
                        break;
                    }
                    advance();
                }
                match(TokenType.PERIOD);
                continue;
            }
            String token = advance().text();
            int index = nextSwitch++;
            if (token.startsWith("SWITCH-")) {
                try {
                    index = Integer.parseInt(token.substring("SWITCH-".length()));
                } catch (NumberFormatException ignored) {
                    // keep the sequential number
                }
            }
            switchNames.put(token.toUpperCase(Locale.ROOT), index);
            if (matchWord("IS")) {
                if (check(TokenType.WORD)
                        && !checkWord("ON")
                        && !checkWord("OFF")) {
                    switchNames.put(advance().text().toUpperCase(Locale.ROOT), index);
                }
            }
            while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                if (check(TokenType.WORD)
                        && (peek().text().startsWith("SWITCH-")
                                || peek().text().startsWith("XXXXX")
                                || peek().text().equals("CLASS")
                                || peek().text().equals("ALPHABET")
                                || peek().text().equals("DECIMAL-POINT"))) {
                    break;
                }
                if (matchWord("ON")) {
                    matchWord("STATUS");
                    matchWord("IS");
                    switchOn.put(expect(TokenType.WORD).text().toUpperCase(Locale.ROOT), index);
                } else if (matchWord("OFF")) {
                    matchWord("STATUS");
                    matchWord("IS");
                    switchOff.put(expect(TokenType.WORD).text().toUpperCase(Locale.ROOT), index);
                } else {
                    advance();
                }
            }
            match(TokenType.PERIOD);
        }
    }

    /**
     * Parses an ALPHABET clause into an ordered list of character groups. All characters
     * in one group share the same collating position.
     */
    private void parseAlphabet() {
        advance();
        String name = null;
        if (check(TokenType.WORD) && !checkWord("IS")) {
            name = advance().text().toUpperCase(Locale.ROOT);
        }
        matchWord("IS");
        List<String> groups = new ArrayList<>();
        if (check(TokenType.WORD) && isPredefinedAlphabet(peek().text())) {
            advance();
            if (name != null) {
                alphabets.put(name, groups);
            }
            return;
        }
        int anchorStart = -1;
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)
                && !isSpecialNameStart()) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            if (matchWord("ALSO")) {
                String literal = parseAlphabetLiteral();
                if (anchorStart >= 0) {
                    for (int i = 0; i < literal.length()
                            && anchorStart + i < groups.size(); i++) {
                        groups.set(anchorStart + i,
                                groups.get(anchorStart + i) + literal.charAt(i));
                    }
                }
                continue;
            }
            String literal = parseAlphabetLiteral();
            int start = groups.size();
            if (matchWord("THRU") || matchWord("THROUGH")) {
                String end = parseAlphabetLiteral();
                if (!literal.isEmpty() && !end.isEmpty()) {
                    for (char character = literal.charAt(0);
                            character <= end.charAt(0); character++) {
                        groups.add(String.valueOf(character));
                    }
                }
            } else {
                for (int i = 0; i < literal.length(); i++) {
                    groups.add(String.valueOf(literal.charAt(i)));
                }
            }
            anchorStart = start;
        }
        if (name != null) {
            alphabets.put(name, groups);
        }
    }

    private static boolean isPredefinedAlphabet(String text) {
        String name = text.toUpperCase(Locale.ROOT);
        return name.equals("STANDARD-1") || name.equals("STANDARD-2")
                || name.equals("NATIVE") || name.equals("ASCII")
                || name.equals("EBCDIC");
    }

    private String parseAlphabetLiteral() {
        Token token = advance();
        return token.text();
    }

    private boolean isSpecialNameStart() {
        if (!check(TokenType.WORD)) {
            return false;
        }
        String word = peek().text().toUpperCase(Locale.ROOT);
        return word.equals("ALPHABET") || word.equals("CLASS")
                || word.equals("CURRENCY")
                || word.equals("DECIMAL-POINT")
                || word.startsWith("SWITCH-") || word.startsWith("XXXXX");
    }

    private Ast.FileDefinition parseSelect() {
        Token selectToken = peek();
        boolean optional = matchWord("OPTIONAL");
        String name = expect(TokenType.WORD).text();
        String assignPath = null;
        boolean assignFromEnvironment = false;
        String relativeKey = null;
        String recordKey = null;
        String fileStatus = null;
        boolean randomAccess = false;
        boolean sequentialAccess = true;
        Ast.Organization organization = Ast.Organization.SEQUENTIAL;
        List<Ast.AlternateKeyDefinition> alternateKeys = new ArrayList<>();

        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            if (matchWord("OPTIONAL")) {
                optional = true;
            } else if (matchWord("ASSIGN")) {
                matchWord("TO");
                Token path = advance();
                if (path.type() != TokenType.STRING && path.type() != TokenType.WORD) {
                    throw new CompilerException(
                            "ASSIGN requires a file name", path.line(), path.column());
                }
                assignPath = path.text();
                assignFromEnvironment = path.type() == TokenType.WORD;
            } else if (matchWord("ORGANIZATION")) {
                matchWord("IS");
                organization = parseOrganization();
            } else if (matchWord("ACCESS")) {
                matchWord("MODE");
                matchWord("IS");
                if (matchWord("RANDOM")) {
                    randomAccess = true;
                    sequentialAccess = false;
                } else if (matchWord("SEQUENTIAL")) {
                    randomAccess = false;
                    sequentialAccess = true;
                } else if (matchWord("DYNAMIC")) {
                    randomAccess = true;
                    sequentialAccess = false;
                }
            } else if (matchWord("ALTERNATE")) {
                expectWord("RECORD");
                matchWord("KEY");
                matchWord("IS");
                String field = parseQualifiedName();
                boolean duplicates = false;
                if (matchWord("WITH")) {
                    expectWord("DUPLICATES");
                    duplicates = true;
                } else if (matchWord("DUPLICATES")) {
                    duplicates = true;
                }
                alternateKeys.add(new Ast.AlternateKeyDefinition(field, duplicates));
            } else if (matchWord("FILE")) {
                if (matchWord("STATUS")) {
                    matchWord("IS");
                    fileStatus = expect(TokenType.WORD).text();
                }
            } else if (matchWord("FILE-STATUS")) {
                matchWord("IS");
                fileStatus = expect(TokenType.WORD).text();
            } else if (matchWord("STATUS")) {
                matchWord("IS");
                fileStatus = expect(TokenType.WORD).text();
            } else if (matchWord("RELATIVE")) {
                if (matchWord("KEY")) {
                    matchWord("IS");
                }
                relativeKey = parseQualifiedName();
            } else if (matchWord("RECORD-KEY")) {
                matchWord("IS");
                recordKey = parseQualifiedName();
            } else if (matchWord("RECORD")) {
                if (matchWord("DELIMITER")) {
                    matchWord("IS");
                    advance();
                } else {
                    matchWord("KEY");
                    matchWord("IS");
                    recordKey = parseQualifiedName();
                }
            } else if (matchWord("INDEXED")) {
                organization = Ast.Organization.INDEXED;
            } else if (matchWord("LINE")) {
                expectWord("SEQUENTIAL");
                organization = Ast.Organization.LINE_SEQUENTIAL;
            } else if (matchWord("SEQUENTIAL")) {
                organization = Ast.Organization.SEQUENTIAL;
            } else {
                advance();
            }
        }
        expect(TokenType.PERIOD);
        if (assignPath == null) {
            throw error("SELECT requires an ASSIGN clause: " + name);
        }
        Ast.FileDefinition file = new Ast.FileDefinition(name, assignPath, organization);
        file.setLine(selectToken.line());
        file.setSourceFile(selectToken.file());
        file.setRelativeKey(relativeKey);
        file.setRecordKey(recordKey);
        file.setFileStatus(fileStatus);
        file.setOptional(optional);
        file.setAssignFromEnvironment(assignFromEnvironment);
        file.setRandomAccess(randomAccess);
        file.setSequentialAccess(sequentialAccess);
        for (Ast.AlternateKeyDefinition alternateKey : alternateKeys) {
            file.addAlternateKey(alternateKey);
        }
        return file;
    }

    private Ast.Organization parseOrganization() {
        if (matchWord("LINE")) {
            expectWord("SEQUENTIAL");
            return Ast.Organization.LINE_SEQUENTIAL;
        }
        if (matchWord("RELATIVE")) {
            return Ast.Organization.RELATIVE;
        }
        if (matchWord("INDEXED")) {
            return Ast.Organization.INDEXED;
        }
        expectWord("SEQUENTIAL");
        return Ast.Organization.SEQUENTIAL;
    }

    private List<Ast.DataItem> parseDataDivision(
            List<Ast.FileDefinition> files,
            List<Ast.SortFileDefinition> sortFiles,
            List<Ast.ReportDefinition> reports) {
        List<Ast.DataItem> items = new ArrayList<>();
        while (!check(TokenType.EOF) && !checkWord("PROCEDURE")) {
            if (check(TokenType.EXEC_CICS)) {
                Token token = advance();
                throw new CompilerException(
                        "EXEC CICS is only allowed in PROCEDURE DIVISION",
                        token.line(), 1);
            }
            if (check(TokenType.EXEC_SQL)) {
                Token token = advance();
                var statement = com.github.naofum.jcobol.compiler.sql.SqlStatement.parse(
                        token.text());
                if (statement.kind()
                        == com.github.naofum.jcobol.compiler.sql.SqlStatement.Kind.CURSOR_DECLARE) {
                    parsedSqlDeclarations.add(new Ast.ExecSql(statement, token.line()));
                }
                continue;
            }
            if (matchWord("REPORT")) {
                expectWord("SECTION");
                expect(TokenType.PERIOD);
                parseReportSection(reports);
                continue;
            }
            if (matchWord("WORKING-STORAGE")) {
                matchWord("SECTION");
                expect(TokenType.PERIOD);
                continue;
            }
            if (matchWord("LINKAGE")) {
                matchWord("SECTION");
                expect(TokenType.PERIOD);
                while (!check(TokenType.EOF)
                        && !checkWord("WORKING-STORAGE")
                        && !checkWord("LOCAL-STORAGE")
                        && !checkWord("PROCEDURE")
                        && !checkWord("FILE")) {
                    if (check(TokenType.NUMBER)) {
                        Ast.DataItem item = parseDataItem();
                        items.add(item);
                        if (item.level() == 1 || item.level() == 77) {
                            linkageItems.add(item);
                        }
                    } else {
                        advance();
                    }
                }
                continue;
            }
            if (matchWord("LOCAL-STORAGE")) {
                matchWord("SECTION");
                expect(TokenType.PERIOD);
                while (!check(TokenType.EOF)
                        && !checkWord("WORKING-STORAGE")
                        && !checkWord("LINKAGE")
                        && !checkWord("PROCEDURE")
                        && !checkWord("FILE")) {
                    if (check(TokenType.NUMBER)) {
                        items.add(parseDataItem());
                    } else {
                        advance();
                    }
                }
                continue;
            }
            if (matchWord("FILE")) {
                expectWord("SECTION");
                expect(TokenType.PERIOD);
                parseFileSection(files, sortFiles, items);
                continue;
            }
            if (matchWord("SECTION")) {
                expect(TokenType.PERIOD);
                continue;
            }
            if (check(TokenType.NUMBER)) {
                items.add(parseDataItem());
                continue;
            }
            advance();
        }
        return items;
    }

    private void parseReportSection(List<Ast.ReportDefinition> reports) {
        while (!check(TokenType.EOF) && !checkWord("PROCEDURE")
                && !checkWord("WORKING-STORAGE") && !checkWord("LINKAGE")) {
            if (!matchWord("RD")) {
                advance();
                continue;
            }
            String reportName = expect(TokenType.WORD).text();
            Ast.ReportDefinition report = new Ast.ReportDefinition(reportName);
            while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                if (matchWord("PAGE")) {
                    matchWord("LIMIT");
                    matchWord("LIMITS");
                    matchWord("IS");
                    matchWord("ARE");
                    if (check(TokenType.NUMBER)) {
                        report.setPageLimit(Integer.parseInt(advance().text()));
                    }
                    matchWord("LINES");
                } else if (matchWord("HEADING")) {
                    if (check(TokenType.NUMBER)) {
                        report.setHeading(Integer.parseInt(advance().text()));
                    }
                } else if (matchWord("FIRST")) {
                    matchWord("DETAIL");
                    if (check(TokenType.NUMBER)) {
                        report.setFirstDetail(Integer.parseInt(advance().text()));
                    }
                } else if (matchWord("LAST")) {
                    matchWord("DETAIL");
                    if (check(TokenType.NUMBER)) {
                        report.setLastDetail(Integer.parseInt(advance().text()));
                    }
                } else if (matchWord("FOOTING")) {
                    if (check(TokenType.NUMBER)) {
                        report.setFooting(Integer.parseInt(advance().text()));
                    }
                } else {
                    advance();
                }
            }
            match(TokenType.PERIOD);

            Ast.ReportGroup currentGroup = null;
            while (!check(TokenType.EOF) && !checkWord("PROCEDURE")
                    && !checkWord("WORKING-STORAGE") && !checkWord("LINKAGE")) {
                if (!check(TokenType.NUMBER)) {
                    break;
                }
                int level = Integer.parseInt(advance().text());
                String name = null;
                if (check(TokenType.WORD) && !isReportClause(peek().text())) {
                    name = advance().text();
                }
                if (level == 1) {
                    currentGroup = new Ast.ReportGroup(
                            name == null ? "REPORT-GROUP-" + report.groups().size()
                                    : name);
                    report.groups().add(currentGroup);
                } else if (currentGroup == null) {
                    currentGroup = new Ast.ReportGroup("REPORT-GROUP-0");
                    report.groups().add(currentGroup);
                }
                parseReportClauses(currentGroup, level == 1);
                match(TokenType.PERIOD);
            }
            reports.add(report);
        }
    }

    private static boolean isReportClause(String word) {
        return switch (word) {
            case "LINE", "TYPE", "COLUMN", "PIC", "PICTURE", "SOURCE", "VALUE",
                    "NEXT", "GROUP", "SUM", "CONTROL", "PAGE", "HEADING", "FOOTING",
                    "PLUS", "IS", "NUMBER" -> true;
            default -> false;
        };
    }

    private void parseReportClauses(Ast.ReportGroup group, boolean groupLevel) {
        String picture = null;
        int column = 0;
        String source = null;
        String value = null;
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)
                && !check(TokenType.NUMBER)) {
            if (groupLevel && matchWord("LINE")) {
                matchWord("NUMBER");
                matchWord("IS");
                boolean plus = matchWord("PLUS");
                if (check(TokenType.NUMBER)) {
                    group.setLine(Integer.parseInt(advance().text()), plus);
                }
            } else if (groupLevel && matchWord("TYPE")) {
                matchWord("IS");
                String type = expect(TokenType.WORD).text().toUpperCase(Locale.ROOT);
                if (type.equals("PAGE")) {
                    if (matchWord("HEADING")) {
                        type = "PAGE_HEADING";
                    } else if (matchWord("FOOTING")) {
                        type = "PAGE_FOOTING";
                    }
                } else if (type.equals("PH")) {
                    type = "PAGE_HEADING";
                } else if (type.equals("PF")) {
                    type = "PAGE_FOOTING";
                } else if (type.equals("DE")) {
                    type = "DETAIL";
                } else if (type.equals("CH") || type.equals("CONTROL")) {
                    type = "CONTROL_HEADING";
                }
                group.setType(type);
            } else if (matchWord("PIC") || matchWord("PICTURE")) {
                matchWord("IS");
                picture = readPicText();
            } else if (matchWord("COLUMN")) {
                matchWord("NUMBER");
                matchWord("IS");
                if (check(TokenType.NUMBER)) {
                    column = Integer.parseInt(advance().text());
                }
            } else if (matchWord("SOURCE")) {
                matchWord("IS");
                if (check(TokenType.WORD)) {
                    source = parseQualifiedName();
                }
            } else if (matchWord("VALUE")) {
                matchWord("IS");
                if (check(TokenType.STRING) || check(TokenType.NUMBER)
                        || check(TokenType.WORD)) {
                    value = advance().text();
                }
            } else {
                advance();
            }
        }
        if (!groupLevel) {
            group.fields().add(new Ast.ReportField(picture, column, source, value));
        }
    }

    private static void addSpecialRegisters(
            List<Ast.DataItem> items, boolean cicsUsed) {
        items.add(new Ast.DataItem(
                1,
                "RETURN-CODE",
                Picture.numeric(9, 0, true),
                Usage.COMP_5,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "NUMBER-OF-CALL-PARAMETERS",
                Picture.numeric(4, 0, false),
                Usage.DISPLAY,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "LINAGE-COUNTER",
                Picture.numeric(6, 0, false),
                Usage.DISPLAY,
                "1"));
        items.add(new Ast.DataItem(
                1,
                "LINE-COUNTER",
                Picture.numeric(6, 0, false),
                Usage.DISPLAY,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "PAGE-COUNTER",
                Picture.numeric(3, 0, false),
                Usage.DISPLAY,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "DEBUG-LINE",
                Picture.numeric(6, 0, false),
                Usage.DISPLAY,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "DEBUG-NAME",
                Picture.x(30),
                Usage.DISPLAY,
                null));
        items.add(new Ast.DataItem(
                1,
                "DEBUG-CONTENTS",
                Picture.x(256),
                Usage.DISPLAY,
                null));
        items.add(new Ast.DataItem(
                1,
                "DEBUG-SUB-1",
                Picture.numeric(4, 0, false),
                Usage.DISPLAY,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "DEBUG-SUB-2",
                Picture.numeric(4, 0, false),
                Usage.DISPLAY,
                "0"));
        items.add(new Ast.DataItem(
                1,
                "DEBUG-SUB-3",
                Picture.numeric(4, 0, false),
                Usage.DISPLAY,
                "0"));
        if (!hasItem(items, "SQLCODE")) {
            items.add(new Ast.DataItem(
                    1,
                    "SQLCODE",
                    Picture.numeric(9, 0, true),
                    Usage.COMP,
                    "0"));
        }
        if (!hasItem(items, "SQLSTATE")) {
            items.add(new Ast.DataItem(
                    1,
                    "SQLSTATE",
                    Picture.x(5),
                    Usage.DISPLAY,
                    "00000"));
        }
        if (!hasItem(items, "SQLERRMC")) {
            items.add(new Ast.DataItem(
                    1,
                    "SQLERRMC",
                    Picture.x(70),
                    Usage.DISPLAY,
                    null));
        }
        if (cicsUsed) {
            addItem(items, "EIBRESP", Picture.numeric(9, 0, true),
                    Usage.COMP, "0");
            addItem(items, "EIBRESP2", Picture.numeric(9, 0, true),
                    Usage.COMP, "0");
            addItem(items, "EIBCALEN", Picture.numeric(4, 0, true),
                    Usage.COMP, "0");
            addItem(items, "EIBTRNID", Picture.x(4),
                    Usage.DISPLAY, null);
            addItem(items, "EIBUSER", Picture.x(8),
                    Usage.DISPLAY, null);
            addItem(items, "EIBTASKN", Picture.numeric(9, 0, true),
                    Usage.COMP, "0");
        }
    }

    private static void addItem(
            List<Ast.DataItem> items,
            String name,
            Picture picture,
            Usage usage,
            String value) {
        if (!hasItem(items, name)) {
            items.add(new Ast.DataItem(1, name, picture, usage, value));
        }
    }

    private static boolean hasItem(List<Ast.DataItem> items, String name) {
        return items.stream().anyMatch(item -> item.name().equalsIgnoreCase(name));
    }

    private void parseFileSection(
            List<Ast.FileDefinition> files,
            List<Ast.SortFileDefinition> sortFiles,
            List<Ast.DataItem> items) {
        Ast.FileDefinition currentFile = null;
        Ast.SortFileDefinition currentSort = null;
        while (!check(TokenType.EOF)
                && !checkWord("WORKING-STORAGE")
                && !checkWord("LINKAGE")
                && !checkWord("LOCAL-STORAGE")
                && !checkWord("PROCEDURE")) {
            if (checkWord("FD") || checkWord("SD")) {
                boolean sortFile = matchWord("SD");
                if (!sortFile) {
                    expectWord("FD");
                }
                String name = expect(TokenType.WORD).text();
                if (sortFile) {
                    currentSort = findOrCreateSortFile(sortFiles, name);
                    currentFile = null;
                } else {
                    currentFile = findFile(files, name);
                    currentSort = null;
                }
                List<String> clauses = new ArrayList<>();
                while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                    clauses.add(advance().text().toUpperCase(Locale.ROOT));
                }
                expect(TokenType.PERIOD);
                if (!sortFile) {
                    applyVarying(currentFile, clauses);
                    applyLinage(currentFile, clauses);
                    applyExternalGlobal(currentFile, clauses);
                    applyReportName(currentFile, clauses);
                }
                continue;
            }
            if (check(TokenType.NUMBER)) {
                Ast.DataItem item = parseDataItem();
                items.add(item);
                if (item.level() == 1) {
                    if (currentFile != null) {
                        currentFile.addRecordName(item.name());
                    } else if (currentSort != null) {
                        currentSort.setRecordName(item.name());
                    }
                }
                continue;
            }
            advance();
        }
    }

    private static void applyVarying(
            Ast.FileDefinition file, List<String> words) {
        int varying = words.indexOf("VARYING");
        if (varying < 0) {
            return;
        }
        int from = words.indexOf("FROM");
        int to = words.indexOf("TO");
        int depending = words.indexOf("DEPENDING");
        int min = 0;
        int max = 0;
        if (from >= 0 && from + 1 < words.size()) {
            try {
                min = Integer.parseInt(words.get(from + 1));
            } catch (NumberFormatException ignored) {
                min = 0;
            }
        }
        if (to >= 0 && to + 1 < words.size()) {
            try {
                max = Integer.parseInt(words.get(to + 1));
            } catch (NumberFormatException ignored) {
                max = 0;
            }
        }
        String dependingOn = null;
        if (depending >= 0 && depending + 1 < words.size()) {
            int index = depending + 1;
            if (words.get(index).equals("ON") && index + 1 < words.size()) {
                index++;
            }
            dependingOn = words.get(index);
        }
        if (max >= 0) {
            file.setVarying(true, min, max, dependingOn);
        }
    }

    private static void applyExternalGlobal(
            Ast.FileDefinition file, List<String> words) {
        if (words.contains("EXTERNAL")) {
            file.setExternal(true);
        }
        if (words.contains("GLOBAL")) {
            file.setGlobal(true);
        }
    }

    private static void applyReportName(
            Ast.FileDefinition file, List<String> words) {
        int report = words.indexOf("REPORT");
        if (report < 0) {
            return;
        }
        int index = report + 1;
        if (index < words.size() && words.get(index).equals("IS")) {
            index++;
        }
        if (index < words.size()) {
            file.setReportName(words.get(index));
        }
    }

    private static void applyLinage(
            Ast.FileDefinition file, List<String> words) {
        int linage = words.indexOf("LINAGE");
        if (linage < 0) {
            return;
        }
        int pageSize = 0;
        String pageName = null;
        int index = linage + 1;
        if (index < words.size() && words.get(index).equals("IS")) {
            index++;
        }
        if (index < words.size()) {
            String token = words.get(index);
            if (token.matches("\\d+")) {
                pageSize = parseIntOrZero(token);
            } else if (!token.equals("LINES")) {
                pageName = token;
            }
        }
        int footing = 0;
        String footingName = null;
        int footingIndex = indexOfFrom(words, "FOOTING", linage);
        if (footingIndex >= 0) {
            int at = indexOfFrom(words, "AT", footingIndex);
            int valueIndex = at >= 0 ? at + 1 : footingIndex + 1;
            if (valueIndex < words.size()) {
                String token = words.get(valueIndex);
                if (token.matches("\\d+")) {
                    footing = parseIntOrZero(token);
                } else {
                    footingName = token;
                }
            }
        }
        int top = 0;
        int topIndex = indexOfFrom(words, "TOP", linage);
        if (topIndex >= 0 && topIndex + 1 < words.size()) {
            top = parseIntOrZero(words.get(topIndex + 1));
        }
        int bottom = 0;
        int bottomIndex = indexOfFrom(words, "BOTTOM", linage);
        if (bottomIndex >= 0 && bottomIndex + 1 < words.size()) {
            bottom = parseIntOrZero(words.get(bottomIndex + 1));
        }
        if (pageSize > 0 || pageName != null) {
            file.setLinage(pageSize, pageName, footing, footingName, top, bottom);
        }
    }

    private static int indexOfFrom(List<String> words, String word, int from) {
        for (int i = Math.max(0, from); i < words.size(); i++) {
            if (words.get(i).equals(word)) {
                return i;
            }
        }
        return -1;
    }

    private static int parseIntOrZero(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Ast.SortFileDefinition findOrCreateSortFile(
            List<Ast.SortFileDefinition> sortFiles, String name) {
        for (Ast.SortFileDefinition sortFile : sortFiles) {
            if (sortFile.name().equalsIgnoreCase(name)) {
                return sortFile;
            }
        }
        Ast.SortFileDefinition sortFile = new Ast.SortFileDefinition(name);
        sortFiles.add(sortFile);
        return sortFile;
    }

    private static Ast.FileDefinition findFile(
            List<Ast.FileDefinition> files, String name) {
        for (Ast.FileDefinition file : files) {
            if (file.name().equalsIgnoreCase(name)) {
                return file;
            }
        }
        throw new CompilerException("FD without SELECT: " + name);
    }

    private void parseIndexedBy(List<String> indexes) {
        matchWord("BY");
        do {
            if (match(TokenType.COMMA)) {
                continue;
            }
            indexes.add(expect(TokenType.WORD).text());
        } while ((check(TokenType.WORD)
                && !OCCURS_CLAUSE_KEYWORDS.contains(peek().text()))
                || check(TokenType.COMMA));
    }

    private boolean isDataClauseStart() {
        if (!check(TokenType.WORD)) {
            return false;
        }
        return switch (peek().text()) {
            case "PIC", "PICTURE", "VALUE", "VALUES", "REDEFINES", "RENAMES", "USAGE",
                    "COMP", "COMP-1", "COMP-2", "COMP-3", "COMP-4", "COMP-5",
                    "COMPUTATIONAL", "COMPUTATIONAL-1", "COMPUTATIONAL-2",
                    "COMPUTATIONAL-3", "COMPUTATIONAL-4", "COMPUTATIONAL-5",
                    "PACKED-DECIMAL", "BINARY", "DISPLAY", "DISPLAY-1", "NATIONAL",
                    "BLANK", "JUSTIFIED", "JUST", "SIGN", "OCCURS", "SYNCHRONIZED",
                    "SYNC", "EXTERNAL", "GLOBAL", "TYPE", "INDEX" -> true;
            default -> false;
        };
    }

    private String parseRenamesTargetName() {
        StringBuilder name = new StringBuilder(expect(TokenType.WORD).text());
        while (matchWord("OF") || matchWord("IN")) {
            name.append('.').append(expect(TokenType.WORD).text());
        }
        return name.toString();
    }

    private Ast.DataItem parseDataItem() {
        Token levelToken = expect(TokenType.NUMBER);
        int level = Integer.parseInt(levelToken.text());
        boolean unnamed = check(TokenType.PERIOD) || isDataClauseStart();
        String name = unnamed ? "FILLER" : expect(TokenType.WORD).text();
        boolean filler = name.equals("FILLER");
        if (filler) {
            name = "FILLER_" + fillerCounter++;
        }

        Picture picture = null;
        Picture.SignPosition signPosition = Picture.SignPosition.EMBEDDED;
        boolean signClauseSpecified = false;
        boolean justifiedRight = false;
        boolean alphabetic = false;
        boolean blankWhenZero = false;
        boolean synchronizedStorage = false;
        boolean external = false;
        boolean global = false;
        Usage usage = Usage.DISPLAY;
        boolean usageClauseSpecified = false;
        String value = null;
        boolean valueAll = false;
        int occurs = 1;
        int occursMin = 1;
        String dependingOn = null;
        List<String> occursIndexes = new ArrayList<>();
        List<String> occursKeys = new ArrayList<>();
        List<Boolean> occursKeyAscendingFlags = new ArrayList<>();
        String redefines = null;
        String renamesFrom = null;
        String renamesThru = null;
        List<Ast.ConditionValue> conditionValues = new ArrayList<>();

        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            if (matchWord("PIC") || matchWord("PICTURE")) {
                matchWord("IS");
                String pictureText = readPicText();
                picture = Picture.parse(pictureText, currencySymbol, decimalPointComma);
                alphabetic = isAlphabeticPicture(pictureText);
            } else if (matchWord("USAGE")) {
                matchWord("IS");
                usage = parseUsage();
                usageClauseSpecified = true;
            } else if (matchWord("COMP-3") || matchWord("COMPUTATIONAL-3")
                    || matchWord("PACKED-DECIMAL")) {
                usage = Usage.COMP_3;
                usageClauseSpecified = true;
            } else if (matchWord("COMP-5") || matchWord("COMPUTATIONAL-5")) {
                usage = Usage.COMP_5;
                usageClauseSpecified = true;
            } else if (matchWord("COMP-1") || matchWord("COMPUTATIONAL-1")) {
                usage = Usage.COMP_1;
                usageClauseSpecified = true;
            } else if (matchWord("COMP-2") || matchWord("COMPUTATIONAL-2")) {
                usage = Usage.COMP_2;
                usageClauseSpecified = true;
            } else if (matchWord("COMP") || matchWord("COMP-4")
                    || matchWord("COMPUTATIONAL") || matchWord("COMPUTATIONAL-4")
                    || matchWord("BINARY")) {
                usage = Usage.COMP;
                usageClauseSpecified = true;
            } else if (matchWord("DISPLAY")) {
                usage = Usage.DISPLAY;
                usageClauseSpecified = true;
            } else if (matchWord("NATIONAL") || matchWord("DISPLAY-1")) {
                usage = Usage.NATIONAL;
                usageClauseSpecified = true;
            } else if (matchWord("SIGN")) {
                signClauseSpecified = true;
                matchWord("IS");
                boolean leading = matchWord("LEADING");
                boolean trailing = !leading && matchWord("TRAILING");
                if (matchWord("SEPARATE")) {
                    signPosition = leading
                            ? Picture.SignPosition.LEADING
                            : trailing
                                    ? Picture.SignPosition.TRAILING
                                    : Picture.SignPosition.EMBEDDED;
                } else if (leading) {
                    signPosition = Picture.SignPosition.LEADING_EMBEDDED;
                }
            } else if (matchWord("JUSTIFIED") || matchWord("JUST")) {
                matchWord("RIGHT");
                justifiedRight = true;
            } else if (matchWord("BLANK")) {
                matchWord("WHEN");
                matchWord("ZERO");
                matchWord("ZEROS");
                matchWord("ZEROES");
                blankWhenZero = true;
            } else if (matchWord("VALUE") || matchWord("VALUES")) {
                matchWord("IS");
                matchWord("ARE");
                if (level == 88) {
                    parseConditionValues(conditionValues);
                } else {
                    valueAll = matchWord("ALL");
                    value = parseValue(true);
                }
            } else if (matchWord("OCCURS")) {
                int first = Integer.parseInt(expect(TokenType.NUMBER).text());
                if (matchWord("TO")) {
                    occursMin = first;
                    occurs = Integer.parseInt(expect(TokenType.NUMBER).text());
                } else {
                    occursMin = 1;
                    occurs = first;
                }
                matchWord("TIMES");
                if (matchWord("DEPENDING")) {
                    matchWord("ON");
                    dependingOn = expect(TokenType.WORD).text();
                }
                if (matchWord("INDEXED")) {
                    matchWord("BY");
                    parseIndexedBy(occursIndexes);
                }
            } else if (matchWord("DEPENDING")) {
                matchWord("ON");
                dependingOn = expect(TokenType.WORD).text();
            } else if (matchWord("ASCENDING") || matchWord("DESCENDING")) {
                boolean ascending = previous().text().equalsIgnoreCase("ASCENDING");
                matchWord("KEY");
                matchWord("IS");
                do {
                    occursKeys.add(expect(TokenType.WORD).text());
                    occursKeyAscendingFlags.add(ascending);
                } while (check(TokenType.WORD)
                        && !OCCURS_CLAUSE_KEYWORDS.contains(peek().text()));
            } else if (matchWord("INDEXED")) {
                parseIndexedBy(occursIndexes);
            } else if (matchWord("REDEFINES")) {
                redefines = expect(TokenType.WORD).text();
            } else if (matchWord("RENAMES")) {
                renamesFrom = parseRenamesTargetName();
                if (matchWord("THRU") || matchWord("THROUGH")) {
                    renamesThru = parseRenamesTargetName();
                }
            } else if (matchWord("SYNCHRONIZED") || matchWord("SYNC")) {
                synchronizedStorage = true;
                matchWord("LEFT");
                matchWord("RIGHT");
            } else if (matchWord("EXTERNAL")) {
                external = true;
            } else if (matchWord("GLOBAL")) {
                global = true;
            } else if (matchWord("IS")) {
                if (matchWord("EXTERNAL")) {
                    external = true;
                } else if (matchWord("GLOBAL")) {
                    global = true;
                }
            } else {
                advance();
            }
        }
        expect(TokenType.PERIOD);

        if (picture != null && signPosition != Picture.SignPosition.EMBEDDED) {
            picture = picture.withSignPosition(signPosition);
        }
        if (usage == Usage.COMP_1 || usage == Usage.COMP_2) {
            if (picture != null) {
                throw error("COMP-1/COMP-2 cannot have PICTURE: " + name);
            }
            picture = Picture.numeric(usage == Usage.COMP_1 ? 7 : 15, 0, true);
        }

        if (occursMin < 0 || occursMin > occurs) {
            throw error("Invalid OCCURS range for " + name + ": " + occursMin + " TO " + occurs);
        }
        if (picture == null && level == 77 && usage != Usage.INDEX) {
            throw error("Level 77 requires PICTURE: " + name);
        }
        if (level == 88) {
            if (picture != null) {
                throw error("Level 88 cannot have PICTURE: " + name);
            }
            if (conditionValues.isEmpty()) {
                throw error("Level 88 requires VALUE: " + name);
            }
            conditionNames.add(name.toUpperCase(Locale.ROOT));
            if (occurs != 1) {
                throw error("Level 88 cannot have OCCURS: " + name);
            }
        }
        if (level == 66) {
            if (picture != null) {
                throw error("Level 66 cannot have PICTURE: " + name);
            }
            if (renamesFrom == null) {
                throw error("Level 66 requires RENAMES: " + name);
            }
            if (occurs != 1) {
                throw error("Level 66 cannot have OCCURS: " + name);
            }
        }
        if (usage == Usage.INDEX && picture == null) {
            picture = Picture.numeric(9, 0, true);
        }
        Ast.DataItem item = new Ast.DataItem(level, name, picture, usage, value);
        item.setLine(levelToken.line());
        item.setSourceFile(levelToken.file());
        item.setOccurs(occurs);
        item.setOccursMin(occursMin);
        item.setDependingOn(dependingOn);
        for (String index : occursIndexes) {
            item.addOccursIndex(index);
        }
        for (int i = 0; i < occursKeys.size(); i++) {
            item.addOccursKey(occursKeys.get(i), occursKeyAscendingFlags.get(i));
        }
        item.setRedefines(redefines);
        item.setRenames(renamesFrom, renamesThru);
        item.setValueAll(valueAll);
        item.setFiller(filler);
        item.setSynchronized(synchronizedStorage);
        item.setExternal(external);
        item.setGlobal(global);
        item.setSignPosition(signPosition);
        item.setSignClause(signClauseSpecified);
        item.setUsageClause(usageClauseSpecified);
        item.setJustifiedRight(justifiedRight);
        item.setAlphabetic(alphabetic);
        item.setBlankWhenZero(blankWhenZero);
        item.conditionValues().addAll(conditionValues);
        return item;
    }

    private void parseConditionValues(List<Ast.ConditionValue> values) {
        while (true) {
            boolean all = matchWord("ALL");
            boolean repeated = all;
            String from;
            if (!all && check(TokenType.WORD)
                    && isFigurativeConstant(peek().text())) {
                String name = advance().text().toUpperCase(Locale.ROOT);
                from = switch (name) {
                    case "SPACE", "SPACES" -> " ";
                    case "ZERO", "ZEROS", "ZEROES" -> "0";
                    case "HIGH-VALUE", "HIGH-VALUES" -> "\uFFFF";
                    case "LOW-VALUE", "LOW-VALUES" -> "\u0000";
                    case "QUOTE", "QUOTES" -> "\"";
                    default -> throw new IllegalStateException(name);
                };
                repeated = true;
            } else {
                from = parseValue();
                if ("\uFFFE".equals(from)) {
                    from = "\"";
                    repeated = true;
                } else if ("\uFFFF".equals(from) || "\u0000".equals(from)
                        || "\u0001".equals(from)) {
                    from = switch (from) {
                        case "\uFFFF" -> "\uFFFF";
                        case "\u0000" -> "\u0000";
                        default -> "0";
                    };
                    repeated = true;
                }
            }
            String to = null;
            if (matchWord("THRU") || matchWord("THROUGH")) {
                to = parseValue();
            }
            values.add(new Ast.ConditionValue(from, to, repeated));
            if (match(TokenType.COMMA)) {
                continue;
            }
            if (!isValueStart()) {
                break;
            }
        }
    }

    private boolean isValueStart() {
        if (check(TokenType.STRING) || check(TokenType.NUMBER)) {
            return true;
        }
        if (check(TokenType.OP)
                && (peek().text().equals("-") || peek().text().equals("+"))
                && peek(1).type() == TokenType.NUMBER) {
            return true;
        }
        if (!check(TokenType.WORD)) {
            return false;
        }
        return switch (peek().text()) {
            case "SPACE", "SPACES", "ZERO", "ZEROS", "ZEROES" -> true;
            default -> false;
        };
    }

    private static boolean isAlphabeticPicture(String text) {
        String symbols = text.replace(" ", "").toUpperCase(Locale.ROOT)
                .replaceAll("[0-9()]", "");
        if (symbols.isEmpty()) {
            return false;
        }
        for (int index = 0; index < symbols.length(); index++) {
            if (symbols.charAt(index) != 'A') {
                return false;
            }
        }
        return true;
    }

    private String readPicText() {
        StringBuilder text = new StringBuilder();
        while (!check(TokenType.EOF)
                && !(peek().type() == TokenType.WORD && PIC_TERMINATORS.contains(peek().text()))) {
            if (check(TokenType.PERIOD)) {
                if (!isPictureDecimalPoint()) {
                    break;
                }
                text.append(advance().text());
                continue;
            }
            if (check(TokenType.COMMA) && peek().text().equals(";")) {
                break;
            }
            text.append(advance().text());
        }
        if (text.isEmpty()) {
            throw error("PICTURE clause requires a picture string");
        }
        return text.toString();
    }

    private boolean isPictureDecimalPoint() {
        Token period = peek();
        Token next = peek(1);
        return next.line() == period.line()
                && next.column() == period.column() + 1
                && next.type() != TokenType.EOF;
    }

    private Usage parseUsage() {
        Token token = expect(TokenType.WORD);
        return switch (token.text()) {
            case "DISPLAY" -> Usage.DISPLAY;
            case "DISPLAY-1" -> Usage.NATIONAL;
            case "COMP-5", "COMPUTATIONAL-5" -> Usage.COMP_5;
            case "COMP-1", "COMPUTATIONAL-1" -> Usage.COMP_1;
            case "COMP-2", "COMPUTATIONAL-2" -> Usage.COMP_2;
            case "COMP", "COMP-4", "COMPUTATIONAL", "COMPUTATIONAL-4", "BINARY" ->
                    Usage.COMP;
            case "COMP-3", "COMPUTATIONAL-3", "PACKED-DECIMAL" -> Usage.COMP_3;
            case "INDEX" -> Usage.INDEX;
            case "NATIONAL" -> Usage.NATIONAL;
            default -> throw new CompilerException(
                    "Unsupported USAGE: " + token.text(), token.line(), token.column());
        };
    }

    private BigDecimal numericConstant(String text) {
        return new BigDecimal(normalizeNumber(text));
    }

    private String normalizeNumber(String text) {
        if (!decimalPointComma) {
            return text.replace(",", "");
        }
        String value = text.replace(".", "");
        int decimal = value.lastIndexOf(',');
        if (decimal < 0) {
            return value;
        }
        StringBuilder normalized = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character == ',' && i == decimal) {
                normalized.append('.');
            } else if (character != ',') {
                normalized.append(character);
            }
        }
        return normalized.toString();
    }

    private String parseValue() {
        return parseValue(false);
    }

    private String parseValue(boolean figurativeZero) {
        Token token = advance();
        if (token.type() == TokenType.OP
                && (token.text().equals("-") || token.text().equals("+"))
                && check(TokenType.NUMBER)) {
            String number = normalizeNumber(advance().text());
            return token.text().equals("-") ? "-" + number : number;
        }
        return switch (token.type()) {
            case STRING -> token.text();
            case NUMBER -> normalizeNumber(token.text());
            case WORD -> switch (token.text()) {
                case "SPACE", "SPACES" -> " ";
                case "ZERO", "ZEROS", "ZEROES" -> figurativeZero ? "\u0001" : "0";
                case "HIGH-VALUE", "HIGH-VALUES" -> "\uFFFF";
                case "LOW-VALUE", "LOW-VALUES" -> "\u0000";
                case "QUOTE", "QUOTES" -> "\uFFFE";
                default -> token.text();
            };
            default -> throw new CompilerException(
                    "Unsupported VALUE literal", token.line(), token.column());
        };
    }

    private List<Ast.Paragraph> parseProcedureDivision() {
        if (matchWord("USING")) {
            while (!check(TokenType.PERIOD)
                    && !check(TokenType.EOF)
                    && !checkWord("RETURNING")) {
                if (matchWord("BY")) {
                    if (!matchWord("REFERENCE")) {
                        if (!matchWord("VALUE")) {
                            matchWord("CONTENT");
                        }
                    }
                    continue;
                }
                if (match(TokenType.COMMA)) {
                    continue;
                }
                procedureUsing.add(expect(TokenType.WORD).text());
            }
        }
        if (matchWord("RETURNING")) {
            procedureReturning = expect(TokenType.WORD).text();
        }
        expect(TokenType.PERIOD);

        List<Ast.Declarative> declaratives = new ArrayList<>();
        if (matchWord("DECLARATIVES")) {
            expect(TokenType.PERIOD);
            declaratives.addAll(parseDeclaratives());
        }
        parsedDeclaratives = declaratives;

        List<Ast.Paragraph> paragraphs = new ArrayList<>();
        List<Ast.Section> sections = new ArrayList<>();
        String currentName = null;
        List<Ast.Statement> currentStatements = new ArrayList<>();
        String currentSection = null;
        int currentSectionStart = -1;
        int currentSegment = 0;

        while (!check(TokenType.EOF) && !isProgramStart()
                && !isProgramIdStart() && !isEndProgram()) {
            if (isSectionHeader()) {
                if (currentName != null) {
                    paragraphs.add(new Ast.Paragraph(
                            currentName, currentSection, currentStatements));
                    currentName = null;
                }
                if (currentSection != null) {
                    closeSection(sections, currentSection, currentSectionStart,
                            currentSegment, paragraphs);
                }
                currentSection = advance().text();
                expectWord("SECTION");
                currentSegment = 0;
                if (check(TokenType.NUMBER)) {
                    currentSegment = Integer.parseInt(advance().text());
                }
                expect(TokenType.PERIOD);
                currentSectionStart = paragraphs.size();
                currentStatements = new ArrayList<>();
                continue;
            }
            if (isParagraphHeader()) {
                if (currentName != null) {
                    paragraphs.add(new Ast.Paragraph(
                            currentName, currentSection, currentStatements));
                }
                currentName = advance().text();
                expect(TokenType.PERIOD);
                currentStatements = new ArrayList<>();
                continue;
            }
            if (currentName == null) {
                currentName = currentSection == null ? "MAIN" : currentSection;
            }
            if (match(TokenType.PERIOD)) {
                continue;
            }
            if (match(TokenType.COMMA)) {
                continue;
            }
            currentStatements.add(parseStatement());
            if (match(TokenType.PERIOD)) {
                currentStatements.add(new Ast.SentenceEnd());
            }
        }

        if (currentName != null) {
            paragraphs.add(new Ast.Paragraph(
                    currentName, currentSection, currentStatements));
        }
        if (currentSection != null) {
            closeSection(sections, currentSection, currentSectionStart,
                    currentSegment, paragraphs);
        }
        parsedSections = sections;
        List<Ast.EntryPoint> entries = new ArrayList<>();
        for (Ast.Paragraph paragraph : paragraphs) {
            for (Ast.Statement statement : paragraph.statements()) {
                if (statement instanceof Ast.Entry entry) {
                    entries.add(new Ast.EntryPoint(
                            entry.name(), entry.using(), paragraph.name()));
                }
            }
        }
        parsedEntryPoints = entries;
        return paragraphs;
    }

    private void closeSection(
            List<Ast.Section> sections,
            String name,
            int start,
            int segment,
            List<Ast.Paragraph> paragraphs) {
        if (start < 0 || start >= paragraphs.size()) {
            return;
        }
        sections.add(new Ast.Section(
                name,
                paragraphs.get(start).name(),
                paragraphs.get(paragraphs.size() - 1).name(),
                segment));
    }

    private boolean isSectionHeader() {
        return (check(TokenType.WORD) || check(TokenType.NUMBER))
                && !(check(TokenType.WORD) && STATEMENT_KEYWORDS.contains(peek().text()))
                && peek(1).isWord("SECTION");
    }

    private List<Ast.Declarative> parseDeclaratives() {
        List<Ast.Declarative> declaratives = new ArrayList<>();
        while (!check(TokenType.EOF) && !isEndDeclaratives()) {
            String sectionName = expect(TokenType.WORD).text();
            expectWord("SECTION");
            match(TokenType.NUMBER);
            expect(TokenType.PERIOD);

            List<String> files = new ArrayList<>();
            List<Ast.FileMode> modes = new ArrayList<>();
            UseClause use = parseUseSentence(files, modes);
            List<Ast.Paragraph> paragraphs = parseDeclarativeParagraphs(sectionName);
            declaratives.add(new Ast.Declarative(
                    sectionName, files, modes, paragraphs, use.global,
                    use.debugging, use.procedures, use.references,
                    use.allProcedures));
        }
        if (!isEndDeclaratives()) {
            throw error("DECLARATIVES requires END DECLARATIVES");
        }
        expectWord("END");
        expectWord("DECLARATIVES");
        match(TokenType.PERIOD);
        return declaratives;
    }

    private record UseClause(
            boolean global,
            boolean debugging,
            List<String> procedures,
            List<String> references,
            boolean allProcedures) {
    }

    private UseClause parseUseSentence(
            List<String> files, List<Ast.FileMode> modes) {
        expectWord("USE");
        boolean on = false;
        boolean procedure = false;
        boolean global = false;
        boolean debugging = false;
        boolean allProcedures = false;
        List<String> procedures = new ArrayList<>();
        List<String> references = new ArrayList<>();
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            if (matchWord("ON")) {
                on = true;
                continue;
            }
            if (!on && !procedure && matchWord("GLOBAL")) {
                global = true;
                continue;
            }
            if (!on && matchWord("PROCEDURE")) {
                procedure = true;
                continue;
            }
            if (!on && matchWord("DEBUGGING")) {
                debugging = true;
                continue;
            }
            if (!on && !procedure) {
                advance();
                continue;
            }
            if (debugging) {
                if (checkWord("ALL")) {
                    advance();
                    if (matchWord("REFERENCES")) {
                        matchWord("OF");
                        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                            if (checkWord("ALL") || checkWord("PROCEDURES")) {
                                advance();
                                continue;
                            }
                            StringBuilder name = new StringBuilder(
                                    expect(TokenType.WORD).text());
                            while (matchWord("OF") || matchWord("IN")) {
                                name.append(" OF ")
                                        .append(expect(TokenType.WORD).text());
                            }
                            references.add(name.toString());
                        }
                    } else {
                        allProcedures = true;
                        matchWord("PROCEDURES");
                    }
                } else {
                    StringBuilder name = new StringBuilder(
                            expect(TokenType.WORD).text());
                    while (matchWord("OF") || matchWord("IN")) {
                        name.append(" OF ").append(expect(TokenType.WORD).text());
                    }
                    if (!name.toString().equalsIgnoreCase("THRU")
                            && !name.toString().equalsIgnoreCase("THROUGH")) {
                        procedures.add(name.toString());
                    }
                }
                continue;
            }
            Token token = advance();
            switch (token.text()) {
                case "INPUT" -> modes.add(Ast.FileMode.INPUT);
                case "OUTPUT" -> modes.add(Ast.FileMode.OUTPUT);
                case "EXTEND" -> modes.add(Ast.FileMode.EXTEND);
                case "I-O" -> modes.add(Ast.FileMode.I_O);
                case "," -> {
                }
                default -> files.add(token.text());
            }
        }
        expect(TokenType.PERIOD);
        if (!on && modes.isEmpty() && files.isEmpty() && !debugging) {
            throw error("USE requires an ON clause");
        }
        return new UseClause(global, debugging, procedures, references, allProcedures);
    }

    private List<Ast.Paragraph> parseDeclarativeParagraphs(String sectionName) {
        List<Ast.Paragraph> paragraphs = new ArrayList<>();
        String currentName = null;
        List<Ast.Statement> currentStatements = new ArrayList<>();
        while (!check(TokenType.EOF)
                && !isEndDeclaratives()
                && !isDeclarativeSectionHeader()) {
            if (isParagraphHeader()) {
                if (currentName != null) {
                    paragraphs.add(new Ast.Paragraph(
                            currentName, sectionName, currentStatements));
                }
                currentName = advance().text();
                expect(TokenType.PERIOD);
                currentStatements = new ArrayList<>();
                continue;
            }
            if (currentName == null) {
                currentName = "DECLARATIVE";
            }
            if (match(TokenType.PERIOD)) {
                continue;
            }
            if (match(TokenType.COMMA)) {
                continue;
            }
            currentStatements.add(parseStatement());
            if (match(TokenType.PERIOD)) {
                currentStatements.add(new Ast.SentenceEnd());
            }
        }
        if (currentName != null) {
            paragraphs.add(new Ast.Paragraph(currentName, sectionName, currentStatements));
        }
        return paragraphs;
    }

    private boolean isEndDeclaratives() {
        return checkWord("END") && peek(1).isWord("DECLARATIVES");
    }

    private boolean isDeclarativeSectionHeader() {
        return check(TokenType.WORD) && peek(1).isWord("SECTION");
    }

    private boolean isParagraphHeader() {
        return (check(TokenType.WORD) || check(TokenType.NUMBER))
                && checkNext(TokenType.PERIOD)
                && !(check(TokenType.WORD) && STATEMENT_KEYWORDS.contains(peek().text()));
    }

    private Ast.Statement parseStatement() {
        Token start = peek();
        Ast.Statement statement = parseStatementInner();
        statementLocations.put(statement, new Ast.SourceLocation(
                start.file(), start.line(), start.column()));
        return statement;
    }

    private Ast.Statement parseStatementInner() {
        Token token = peek();
        if (token.type() == TokenType.EXEC_CICS) {
            advance();
            cicsUsed = true;
            return new Ast.ExecCics(
                    com.github.naofum.jcobol.compiler.cics.CicsStatement.parse(
                            token.text()),
                    token.line());
        }
        if (token.type() == TokenType.EXEC_SQL) {
            advance();
            String text = token.text().trim();
            if (text.regionMatches(true, 0, "WHENEVER", 0, 8)) {
                sqlWhenever = com.github.naofum.jcobol.compiler.sql.SqlWhenever.parse(
                        text, sqlWhenever);
                return new Ast.Continue();
            }
            var statement = com.github.naofum.jcobol.compiler.sql.SqlStatement.parse(
                    token.text());
            if (statement.kind()
                    == com.github.naofum.jcobol.compiler.sql.SqlStatement.Kind.CURSOR_DECLARE) {
                parsedSqlDeclarations.add(new Ast.ExecSql(statement, token.line()));
                return new Ast.Continue();
            }
            if (statement.kind()
                    == com.github.naofum.jcobol.compiler.sql.SqlStatement.Kind.DECLARE_SECTION) {
                return new Ast.Continue();
            }
            return new Ast.ExecSql(statement, token.line(), sqlWhenever);
        }
        if (token.type() != TokenType.WORD) {
            throw error("Expected a COBOL statement");
        }
        lastComparisonLeft = null;
        lastComparisonOperator = null;
        return switch (token.text()) {
            case "DISPLAY" -> {
                advance();
                yield parseDisplay();
            }
            case "ENTRY" -> {
                advance();
                yield parseEntry();
            }
            case "TRANSFORM" -> {
                advance();
                yield parseTransform();
            }
            case "MOVE" -> {
                advance();
                yield parseMove();
            }
            case "ADD" -> {
                advance();
                yield parseAdd();
            }
            case "SUBTRACT" -> {
                advance();
                yield parseSubtract();
            }
            case "COMPUTE" -> {
                advance();
                yield parseCompute();
            }
            case "MULTIPLY" -> {
                advance();
                yield parseMultiply();
            }
            case "DIVIDE" -> {
                advance();
                yield parseDivide();
            }
            case "CANCEL" -> {
                advance();
                yield parseCancel();
            }
            case "ACCEPT" -> {
                advance();
                yield parseAccept();
            }
            case "IF" -> {
                advance();
                yield parseIf();
            }
            case "PERFORM" -> {
                advance();
                yield parsePerform();
            }
            case "GO" -> {
                advance();
                yield parseGoTo();
            }
            case "STOP" -> {
                advance();
                if (matchWord("RUN")) {
                    Ast.Operand returnValue = null;
                    if (matchWord("RETURNING")) {
                        returnValue = parseOperand();
                    }
                    yield new Ast.StopRun(returnValue);
                }
                yield new Ast.StopLiteral(parseOperand());
            }
            case "GOBACK" -> {
                advance();
                Ast.Operand returnValue = null;
                if (matchWord("RETURNING")) {
                    returnValue = parseOperand();
                }
                yield new Ast.GoBack(returnValue);
            }
            case "CONTINUE" -> {
                advance();
                yield new Ast.Continue();
            }
            case "NEXT" -> {
                advance();
                expectWord("SENTENCE");
                yield new Ast.NextSentence();
            }
            case "INITIATE" -> {
                advance();
                yield new Ast.ReportInitiate(expect(TokenType.WORD).text());
            }
            case "GENERATE" -> {
                advance();
                yield new Ast.ReportGenerate(expect(TokenType.WORD).text());
            }
            case "TERMINATE" -> {
                advance();
                yield new Ast.ReportTerminate(expect(TokenType.WORD).text());
            }
            case "OPEN" -> {
                advance();
                yield parseOpen();
            }
            case "CLOSE" -> {
                advance();
                yield parseClose();
            }
            case "READ" -> {
                advance();
                yield parseRead();
            }
            case "WRITE" -> {
                advance();
                yield parseWrite();
            }
            case "START" -> {
                advance();
                yield parseStart();
            }
            case "REWRITE" -> {
                advance();
                yield parseRewrite();
            }
            case "DELETE" -> {
                advance();
                yield parseDelete();
            }
            case "SORT" -> {
                advance();
                yield parseSort();
            }
            case "RELEASE" -> {
                advance();
                yield parseRelease();
            }
            case "RETURN" -> {
                advance();
                yield parseReturn();
            }
            case "COMMIT" -> {
                advance();
                yield new Ast.Commit();
            }
            case "ROLLBACK" -> {
                advance();
                yield new Ast.Rollback();
            }
            case "MERGE" -> {
                advance();
                yield parseMerge();
            }
            case "SEARCH" -> {
                advance();
                yield parseSearch();
            }
            case "CALL" -> {
                advance();
                yield parseCall();
            }
            case "SET" -> {
                advance();
                yield parseSet();
            }
            case "INITIALIZE" -> {
                advance();
                yield parseInitialize();
            }
            case "STRING" -> {
                advance();
                yield parseString();
            }
            case "UNSTRING" -> {
                advance();
                yield parseUnstring();
            }
            case "INSPECT" -> {
                advance();
                yield parseInspect();
            }
            case "EVALUATE" -> {
                advance();
                yield parseEvaluate();
            }
            case "ALTER" -> {
                advance();
                yield parseAlter();
            }
            case "EXIT" -> {
                advance();
                if (matchWord("PROGRAM")) {
                    yield new Ast.GoBack(null);
                }
                if (matchWord("PARAGRAPH")) {
                    yield new Ast.ExitParagraph();
                }
                if (matchWord("SECTION")) {
                    yield new Ast.ExitSection();
                }
                if (matchWord("PERFORM")) {
                    yield new Ast.ExitPerform(matchWord("CYCLE"));
                }
                yield new Ast.Continue();
            }
            default -> throw new CompilerException(
                    "Unsupported statement: " + token.text(),
                    token.line(), token.column());
        };
    }

    private Ast.Display parseDisplay() {
        List<Ast.Operand> operands = new ArrayList<>();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !isBlockTerminator()
                && !checkWord("WITH")
                && !checkWord("UPON")
                && !checkWord("AT")
                && !checkWord("NOT")
                && !checkWord("END-OF-PAGE")
                && !checkWord("EOP")
                && !isStatementStart()) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            operands.add(parseOperand());
        }
        Ast.DisplayDevice device = Ast.DisplayDevice.CONSOLE;
        if (matchWord("UPON")) {
            String name = expect(TokenType.WORD).text().toUpperCase(Locale.ROOT);
            device = switch (name) {
                case "CONSOLE", "SYSOUT" -> Ast.DisplayDevice.CONSOLE;
                case "SYSERR" -> Ast.DisplayDevice.SYSERR;
                default -> Ast.DisplayDevice.CONSOLE;
            };
        }
        boolean noAdvancing = false;
        if (matchWord("WITH")) {
            expectWord("NO");
            expectWord("ADVANCING");
            noAdvancing = true;
        }
        return new Ast.Display(operands, noAdvancing, device);
    }

    private Ast.Entry parseEntry() {
        String name;
        if (check(TokenType.STRING)) {
            name = advance().text();
        } else {
            name = expect(TokenType.WORD).text();
        }
        List<String> using = new ArrayList<>();
        if (matchWord("USING")) {
            while (!check(TokenType.PERIOD)
                    && !check(TokenType.EOF)
                    && !isStatementStart()
                    && !isBlockTerminator()) {
                if (match(TokenType.COMMA)) {
                    continue;
                }
                using.add(expect(TokenType.WORD).text());
            }
        }
        return new Ast.Entry(name, using);
    }

    private Ast.Transform parseTransform() {
        Ast.Operand target = parseTarget();
        expectWord("FROM");
        Ast.Operand from = parseOperand();
        expectWord("TO");
        Ast.Operand to = parseOperand();
        return new Ast.Transform(target, from, to);
    }

    private Ast.Move parseMove() {
        boolean all = matchWord("ALL");
        boolean corresponding = !all
                && (matchWord("CORRESPONDING") || matchWord("CORR"));
        Ast.Operand source = parseOperand();
        expectWord("TO");
        List<Ast.Operand> targets = new ArrayList<>();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !isBlockTerminator()
                && !isStatementStart()) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            targets.add(parseTarget());
        }
        if (targets.isEmpty()) {
            throw error("MOVE requires a target field");
        }
        return new Ast.Move(source, targets, all, corresponding);
    }

    private Ast.Operand parseTarget() {
        String name = expect(TokenType.WORD).text();
        List<String> qualifiers = parseQualifiers();
        if (match(TokenType.LPAREN)) {
            return parseOptionalSlice(parseSubscriptOrReference(name, qualifiers));
        }
        return new Ast.Field(name, qualifiers);
    }

    private Ast.Operand parseOptionalSlice(Ast.Operand operand) {
        if (operand instanceof Ast.IndexedField indexed
                && match(TokenType.LPAREN)) {
            Ast.Expression start = parseExpression();
            expect(TokenType.COLON);
            Ast.Expression length = check(TokenType.RPAREN) ? null : parseExpression();
            expect(TokenType.RPAREN);
            return new Ast.IndexedSlice(
                    indexed.name(), indexed.indices(), indexed.qualifiers(),
                    start, length);
        }
        return operand;
    }

    private List<String> parseQualifiers() {
        List<String> qualifiers = new ArrayList<>();
        while (checkWord("OF") || checkWord("IN")) {
            advance();
            qualifiers.add(expect(TokenType.WORD).text());
        }
        return qualifiers;
    }

    private Ast.Operand parseSubscriptOrReference(
            String name, List<String> qualifiers) {
        if (checkWord("ALL") && peek(1).type() == TokenType.RPAREN) {
            advance();
            expect(TokenType.RPAREN);
            return new Ast.AllSubscript(name, qualifiers);
        }
        subscriptDepth++;
        Ast.Expression first;
        try {
            first = parseExpression();
        } finally {
            subscriptDepth--;
        }
        if (match(TokenType.COLON)) {
            Ast.Expression length = check(TokenType.RPAREN) ? null : parseExpression();
            expect(TokenType.RPAREN);
            return new Ast.ReferenceModification(name, qualifiers, first, length);
        }
        List<Ast.Expression> indices = new ArrayList<>();
        indices.add(first);
        while (true) {
            if (match(TokenType.COMMA)) {
                subscriptDepth++;
                try {
                    indices.add(parseExpression());
                } finally {
                    subscriptDepth--;
                }
                continue;
            }
            if (check(TokenType.RPAREN)) {
                break;
            }
            subscriptDepth++;
            try {
                indices.add(parseExpression());
            } finally {
                subscriptDepth--;
            }
        }
        expect(TokenType.RPAREN);
        return new Ast.IndexedField(name, indices, qualifiers);
    }

    private Ast.Add parseAdd() {
        boolean corresponding = matchWord("CORRESPONDING") || matchWord("CORR");
        List<Ast.Operand> sources = new ArrayList<>();
        if (corresponding) {
            sources.add(parseOperand());
        } else {
            while (!checkWord("TO") && !checkWord("GIVING")
                    && !check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                if (match(TokenType.COMMA)) {
                    continue;
                }
                sources.add(parseOperand());
            }
        }
        List<Ast.Operand> targets = new ArrayList<>();
        List<Ast.ArithmeticGiving> targetGivings = new ArrayList<>();
        if (matchWord("TO")) {
            while (true) {
                Ast.Operand target = parseOperand();
                targets.add(target);
                boolean targetRounded = matchWord("ROUNDED");
                targetGivings.add(new Ast.ArithmeticGiving(target, targetRounded));
                if (match(TokenType.COMMA)) {
                    if (isStatementStart() || isBlockTerminator()) {
                        break;
                    }
                    continue;
                }
                if (!isArithmeticGivingTargetStart("END-ADD")) {
                    break;
                }
            }
        } else if (!corresponding) {
            // GIVING without TO is the second format; the tail below parses it.
        }
        ArithmeticTail tail = parseArithmeticTail("END-ADD", true);
        if (tail.remainder() != null) {
            throw error("ADD does not allow REMAINDER");
        }
        if (targets.isEmpty() && tail.giving() == null) {
            throw error("ADD requires TO or GIVING");
        }
        if (corresponding && tail.giving() != null) {
            throw error("ADD CORRESPONDING does not allow GIVING");
        }
        boolean targetRounding = tail.rounded()
                || targetGivings.stream().anyMatch(Ast.ArithmeticGiving::rounded);
        return new Ast.Add(
                sources, targets, tail.giving(), targetRounding,
                tail.hasOnSizeError(), tail.onSizeError(), tail.notOnSizeError(),
                corresponding, tail.givingTargets(), targetGivings);
    }

    private Ast.Subtract parseSubtract() {
        boolean corresponding = matchWord("CORRESPONDING") || matchWord("CORR");
        List<Ast.Operand> sources = new ArrayList<>();
        if (corresponding) {
            sources.add(parseOperand());
        } else {
            while (!checkWord("FROM") && !check(TokenType.PERIOD) && !check(TokenType.EOF)) {
                if (match(TokenType.COMMA)) {
                    continue;
                }
                sources.add(parseOperand());
            }
        }
        expectWord("FROM");
        List<Ast.Operand> targets = new ArrayList<>();
        List<Ast.ArithmeticGiving> targetGivings = new ArrayList<>();
        while (true) {
            Ast.Operand target = parseOperand();
            targets.add(target);
            boolean targetRounded = matchWord("ROUNDED");
            targetGivings.add(new Ast.ArithmeticGiving(target, targetRounded));
            if (match(TokenType.COMMA)) {
                if (isStatementStart() || isBlockTerminator()) {
                    break;
                }
                continue;
            }
            if (!isArithmeticGivingTargetStart("END-SUBTRACT")) {
                break;
            }
        }
        ArithmeticTail tail = parseArithmeticTail("END-SUBTRACT", true);
        if (tail.remainder() != null) {
            throw error("SUBTRACT does not allow REMAINDER");
        }
        if (corresponding && tail.giving() != null) {
            throw error("SUBTRACT CORRESPONDING does not allow GIVING");
        }
        boolean targetRounding = tail.rounded()
                || targetGivings.stream().anyMatch(Ast.ArithmeticGiving::rounded);
        return new Ast.Subtract(
                sources, targets, tail.giving(), targetRounding,
                tail.hasOnSizeError(), tail.onSizeError(), tail.notOnSizeError(),
                corresponding, tail.givingTargets(), targetGivings);
    }

    private Ast.Multiply parseMultiply() {
        Ast.Operand left = parseOperand();
        expectWord("BY");
        List<Ast.Operand> receivers = new ArrayList<>();
        List<Ast.ArithmeticGiving> receiverGivings = new ArrayList<>();
        Ast.Operand receiver = parseOperand();
        receivers.add(receiver);
        receiverGivings.add(new Ast.ArithmeticGiving(receiver, matchWord("ROUNDED")));
        while (true) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            if (matchWord("ROUNDED")) {
                Ast.ArithmeticGiving previous =
                        receiverGivings.get(receiverGivings.size() - 1);
                receiverGivings.set(receiverGivings.size() - 1,
                        new Ast.ArithmeticGiving(previous.target(), true));
                continue;
            }
            if (!check(TokenType.WORD)
                    || isStatementStart()
                    || isBlockTerminator()
                    || checkWord("GIVING")
                    || checkWord("ON")
                    || checkWord("NOT")
                    || checkWord("REMAINDER")) {
                break;
            }
            receiver = parseOperand();
            receivers.add(receiver);
            receiverGivings.add(new Ast.ArithmeticGiving(
                    receiver, matchWord("ROUNDED")));
        }
        ArithmeticTail tail = parseArithmeticTail("END-MULTIPLY", true);
        if (tail.remainder() != null) {
            throw error("MULTIPLY does not allow REMAINDER");
        }
        return new Ast.Multiply(
                left, receivers, tail.giving(), tail.rounded(),
                tail.hasOnSizeError(), tail.onSizeError(), tail.notOnSizeError(),
                tail.givingTargets(), receiverGivings);
    }

    private Ast.Divide parseDivide() {
        Ast.Operand dividend = parseOperand();
        boolean into;
        if (matchWord("INTO")) {
            into = true;
        } else {
            expectWord("BY");
            into = false;
        }
        List<Ast.Operand> divisors = new ArrayList<>();
        List<Ast.ArithmeticGiving> divisorGivings = new ArrayList<>();
        Ast.Operand firstDivisor = parseOperand();
        divisors.add(firstDivisor);
        divisorGivings.add(new Ast.ArithmeticGiving(
                firstDivisor, into && matchWord("ROUNDED")));
        if (into) {
            while (true) {
                if (match(TokenType.COMMA)) {
                    continue;
                }
                if (!isArithmeticGivingTargetStart("END-DIVIDE")) {
                    break;
                }
                Ast.Operand receiver = parseOperand();
                divisors.add(receiver);
                divisorGivings.add(new Ast.ArithmeticGiving(
                        receiver, matchWord("ROUNDED")));
            }
        }
        ArithmeticTail tail = parseArithmeticTail("END-DIVIDE", true);
        if (!into && tail.giving() == null) {
            throw error("DIVIDE BY requires GIVING");
        }
        return new Ast.Divide(
                dividend, divisors, tail.giving(), tail.remainder(), into, tail.rounded(),
                tail.hasOnSizeError(), tail.onSizeError(), tail.notOnSizeError(),
                tail.givingTargets(), divisorGivings);
    }

    private record ArithmeticTail(
            Ast.Operand giving,
            Ast.Operand remainder,
            boolean rounded,
            boolean hasOnSizeError,
            List<Ast.Statement> onSizeError,
            List<Ast.Statement> notOnSizeError,
            List<Ast.ArithmeticGiving> givingTargets) {
    }

    private ArithmeticTail parseArithmeticTail(String endKeyword, boolean allowGiving) {
        Ast.Operand giving = null;
        List<Ast.ArithmeticGiving> givingTargets = new ArrayList<>();
        Ast.Operand remainder = null;
        boolean rounded = false;
        boolean hasOnSizeError = false;
        List<Ast.Statement> onSizeError = List.of();
        List<Ast.Statement> notOnSizeError = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !checkWord(endKeyword)) {
            if ((isBlockTerminator() && !checkWord("NOT")) || isStatementStart()) {
                break;
            }
            if (allowGiving && matchWord("GIVING")) {
                while (true) {
                    Ast.Operand target = parseTarget();
                    boolean targetRounded = matchWord("ROUNDED");
                    givingTargets.add(new Ast.ArithmeticGiving(target, targetRounded));
                    if (giving == null) {
                        giving = target;
                        rounded = targetRounded;
                    }
                    if (!isArithmeticGivingTargetStart(endKeyword)) {
                        break;
                    }
                }
            } else if (matchWord("ROUNDED")) {
                rounded = true;
            } else if (matchWord("REMAINDER")) {
                remainder = parseTarget();
            } else if (checkWord("ON") && peek(1).isWord("SIZE")) {
                advance();
                advance();
                expectWord("ERROR");
                hasOnSizeError = true;
                onSizeError = parseStatementsUntil(Set.of("NOT", endKeyword, "."));
            } else if (checkWord("NOT") && peek(1).isWord("ON")
                    && peek(2).isWord("SIZE")) {
                advance();
                advance();
                advance();
                expectWord("ERROR");
                notOnSizeError = parseStatementsUntil(Set.of(endKeyword, "."));
            } else if (checkWord("ON") || checkWord("NOT")) {
                // Leave ON/NOT for an enclosing statement (for example a CALL phrase).
                break;
            } else {
                advance();
            }
        }
        matchWord(endKeyword);
        return new ArithmeticTail(
                giving, remainder, rounded, hasOnSizeError, onSizeError, notOnSizeError,
                givingTargets);
    }

    private boolean isArithmeticGivingTargetStart(String endKeyword) {
        if (!check(TokenType.WORD) && !check(TokenType.NUMBER)) {
            return false;
        }
        if (checkWord("ON") || checkWord("NOT") || checkWord("ROUNDED")
                || checkWord("REMAINDER") || checkWord("SIZE")
                || checkWord("ERROR") || checkWord("GIVING")
                || checkWord(endKeyword)) {
            return false;
        }
        return !isStatementStart() && !isBlockTerminator();
    }

    private Ast.Statement parseCompute() {
        List<Ast.Operand> targets = new ArrayList<>();
        boolean targetRounded = false;
        targets.add(parseOperand());
        while (!(check(TokenType.OP) && peek().text().equals("="))) {
            if (matchWord("ROUNDED")) {
                targetRounded = true;
                continue;
            }
            targets.add(parseOperand());
        }
        Token operator = expect(TokenType.OP);
        if (!operator.text().equals("=")) {
            throw new CompilerException(
                    "COMPUTE requires '='", operator.line(), operator.column());
        }
        Ast.Expression expression = parseExpression();
        ArithmeticTail tail = parseArithmeticTail("END-COMPUTE", false);
        if (tail.giving() != null) {
            throw error("COMPUTE does not allow GIVING");
        }
        if (tail.remainder() != null) {
            throw error("COMPUTE does not allow REMAINDER");
        }
        List<Ast.Statement> statements = new ArrayList<>();
        for (Ast.Operand target : targets) {
            statements.add(new Ast.Compute(
                    target, expression, targetRounded || tail.rounded(),
                    tail.hasOnSizeError(), tail.onSizeError(), tail.notOnSizeError()));
        }
        return statements.size() == 1
                ? statements.get(0) : new Ast.SetSequence(statements);
    }

    private Ast.Statement parsePerform() {
        boolean testAfter = false;
        if (matchWord("WITH")) {
            expectWord("TEST");
            if (matchWord("AFTER")) {
                testAfter = true;
            } else {
                expectWord("BEFORE");
            }
        } else if (matchWord("TEST")) {
            if (matchWord("AFTER")) {
                testAfter = true;
            } else {
                expectWord("BEFORE");
            }
        }
        if (checkWord("VARYING")) {
            return parsePerformVarying(List.of(), testAfter);
        }
        if (matchWord("UNTIL")) {
            Ast.Condition until = parseCondition();
            List<Ast.Statement> body = parseStatementsUntil(Set.of("END-PERFORM"));
            expectWord("END-PERFORM");
            return new Ast.PerformUntil(body, until, testAfter);
        }
        if ((check(TokenType.NUMBER)
                        || (check(TokenType.WORD) && !checkWord("TEST")))
                && peek(1).type() == TokenType.WORD
                && peek(1).text().equals("TIMES")) {
            Ast.Operand count = parseOperand();
            expectWord("TIMES");
            List<Ast.Statement> body = parseStatementsUntil(Set.of("END-PERFORM"));
            expectWord("END-PERFORM");
            return new Ast.PerformTimes(count, body);
        }
        if (isStatementStart()) {
            List<Ast.Statement> body = parseStatementsUntil(Set.of("END-PERFORM"));
            expectWord("END-PERFORM");
            return new Ast.PerformTimes(new Ast.NumericLiteral(BigDecimal.ONE), body);
        }
        String from = paragraphReference(takeName());
        String thru = null;
        if (matchWord("THRU") || matchWord("THROUGH")) {
            thru = paragraphReference(takeName());
        }
        boolean withTest = matchWord("WITH");
        if (withTest || (checkWord("TEST")
                && (peek(1).isWord("AFTER") || peek(1).isWord("BEFORE")))) {
            expectWord("TEST");
            if (matchWord("AFTER")) {
                testAfter = true;
            } else {
                expectWord("BEFORE");
                testAfter = false;
            }
        }
        if (checkWord("VARYING")) {
            return parsePerformVarying(List.of(new Ast.Perform(from, thru)), testAfter);
        }
        if (matchWord("UNTIL")) {
            Ast.Condition until = parseCondition();
            return new Ast.PerformUntil(
                    List.of(new Ast.Perform(from, thru)), until, testAfter);
        }
        if (testAfter) {
            throw error("TEST AFTER requires VARYING or UNTIL in the PoC");
        }
        if ((check(TokenType.NUMBER) || check(TokenType.WORD))
                && peek(1).isWord("TIMES")) {
            Ast.Operand count = parseOperand();
            expectWord("TIMES");
            return new Ast.PerformTimes(
                    count, List.of(new Ast.Perform(from, thru)));
        }
        return new Ast.Perform(from, thru);
    }

    private Ast.PerformVarying parsePerformVarying(
            List<Ast.Statement> bodyPrefix, boolean testAfter) {
        expectWord("VARYING");
        List<Ast.VaryingClause> clauses = new ArrayList<>();
        clauses.add(parseVaryingClause());
        while (matchWord("AFTER")) {
            clauses.add(parseVaryingClause());
        }

        List<Ast.Statement> body = new ArrayList<>(bodyPrefix);
        if (bodyPrefix.isEmpty()) {
            body.addAll(parseStatementsUntil(Set.of("END-PERFORM")));
            expectWord("END-PERFORM");
        } else {
            matchWord("END-PERFORM");
        }
        return new Ast.PerformVarying(clauses, testAfter, body);
    }

    private Ast.VaryingClause parseVaryingClause() {
        Ast.Operand target = parseTarget();
        expectWord("FROM");
        Ast.Operand from = parseOperand();
        expectWord("BY");
        Ast.Operand by = parseOperand();
        expectWord("UNTIL");
        Ast.Condition until = parseCondition();
        return new Ast.VaryingClause(target, from, by, until);
    }

    private Ast.Alter parseAlter() {
        List<Ast.AlterClause> clauses = new ArrayList<>();
        while (check(TokenType.WORD) && !isBlockTerminator()) {
            String paragraph = paragraphReference(takeName());
            expectWord("TO");
            if (matchWord("PROCEED")) {
                expectWord("TO");
            }
            String target = paragraphReference(takeName());
            clauses.add(new Ast.AlterClause(paragraph, target));
            match(TokenType.COMMA);
        }
        if (clauses.isEmpty()) {
            throw error("ALTER requires a clause");
        }
        return new Ast.Alter(clauses);
    }

    private Ast.Statement parseGoTo() {
        matchWord("TO");
        if (check(TokenType.PERIOD) || check(TokenType.EOF)
                || isBlockTerminator()) {
            return new Ast.GoTo("");
        }
        List<String> targets = new ArrayList<>();
        targets.add(takeName());
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)
                && !check(TokenType.COMMA) && !isBlockTerminator()) {
            if (matchWord("OF") || matchWord("IN")) {
                String section = expect(TokenType.WORD).text();
                int last = targets.size() - 1;
                targets.set(last, targets.get(last) + " OF " + section);
                continue;
            }
            if (matchWord("DEPENDING")) {
                matchWord("ON");
                return new Ast.GoToDepending(targets, parseOperand());
            }
            targets.add(takeName());
        }
        if (targets.size() != 1) {
            throw error("Multiple GO TO targets require DEPENDING ON");
        }
        return new Ast.GoTo(targets.get(0));
    }

    private String takeName() {
        if (check(TokenType.WORD) || check(TokenType.NUMBER)) {
            return advance().text();
        }
        throw error("Expected a paragraph name");
    }

    private String parseQualifiedName() {
        StringBuilder result = new StringBuilder(expect(TokenType.WORD).text());
        while (matchWord("OF") || matchWord("IN")) {
            result.append('.').append(expect(TokenType.WORD).text());
        }
        return result.toString();
    }

    private String paragraphReference(String name) {
        StringBuilder result = new StringBuilder(name);
        while (matchWord("OF") || matchWord("IN")) {
            result.append(" OF ").append(expect(TokenType.WORD).text());
        }
        return result.toString();
    }

    private Ast.Open parseOpen() {
        List<Ast.OpenFile> files = new ArrayList<>();
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            Token modeToken = expect(TokenType.WORD);
            Ast.FileMode mode = switch (modeToken.text()) {
                case "INPUT" -> Ast.FileMode.INPUT;
                case "OUTPUT" -> Ast.FileMode.OUTPUT;
                case "EXTEND" -> Ast.FileMode.EXTEND;
                case "I-O" -> Ast.FileMode.I_O;
                default -> throw new CompilerException(
                        "Unsupported OPEN mode: " + modeToken.text(),
                        modeToken.line(),
                        modeToken.column());
            };
            files.add(new Ast.OpenFile(expect(TokenType.WORD).text(), mode));
            while (true) {
                if (match(TokenType.COMMA)) {
                    continue;
                }
                if (checkWord("WITH") || checkWord("REEL") || checkWord("UNIT")
                        || checkWord("NO") || checkWord("REWIND")) {
                    if (matchWord("WITH")) {
                        matchWord("NO");
                        matchWord("REWIND");
                    } else if (matchWord("NO")) {
                        matchWord("REWIND");
                    } else if (matchWord("REWIND")) {
                        // NO REWIND without WITH
                    } else {
                        advance();
                        matchWord("FOR");
                        matchWord("REMOVAL");
                    }
                    continue;
                }
                if (!check(TokenType.WORD)
                        || isOpenMode(peek().text())
                        || isStatementStart()
                        || isBlockTerminator()) {
                    break;
                }
                files.add(new Ast.OpenFile(advance().text(), mode));
            }
        }
        return new Ast.Open(files);
    }

    private static boolean isOpenMode(String word) {
        return word.equals("INPUT")
                || word.equals("OUTPUT")
                || word.equals("EXTEND")
                || word.equals("I-O");
    }

    private Ast.Close parseClose() {
        List<String> files = new ArrayList<>();
        files.add(expect(TokenType.WORD).text());
        while (true) {
            if (match(TokenType.COMMA)) {
                files.add(expect(TokenType.WORD).text());
                continue;
            }
            if (!check(TokenType.WORD)
                    || isStatementStart()
                    || isBlockTerminator()
                    || checkWord("WITH")
                    || checkWord("LOCK")
                    || checkWord("NO")
                    || checkWord("REWIND")
                    || checkWord("REEL")
                    || checkWord("UNIT")) {
                break;
            }
            files.add(advance().text());
        }
        boolean reel = false;
        boolean lock = false;
        if (matchWord("WITH")) {
            lock = matchWord("LOCK");
            matchWord("NO");
            matchWord("REWIND");
        } else if (matchWord("LOCK")) {
            lock = true;
        } else if (matchWord("NO")) {
            matchWord("REWIND");
        } else if (matchWord("REWIND")) {
            // NO REWIND without WITH
        } else if (matchWord("REEL") || matchWord("UNIT")) {
            reel = true;
            matchWord("FOR");
            matchWord("REMOVAL");
        }
        return new Ast.Close(files, reel, lock);
    }

    private Ast.Read parseRead() {
        String file = expect(TokenType.WORD).text();
        boolean next = matchWord("NEXT");
        boolean previous = false;
        if (next) {
            matchWord("RECORD");
        } else if (matchWord("PREVIOUS")) {
            previous = true;
            matchWord("RECORD");
        }
        String keyField = null;
        Ast.Operand into = null;
        boolean scanning = true;
        while (scanning) {
            scanning = false;
            if (matchWord("RECORD")) {
                scanning = true;
            } else if (keyField == null && matchWord("KEY")) {
                matchWord("IS");
                keyField = parseQualifiedName();
                scanning = true;
            } else if (into == null && matchWord("INTO")) {
                into = parseTarget();
                scanning = true;
            }
        }
        List<Ast.Statement> atEnd = List.of();
        List<Ast.Statement> invalidKey = List.of();
        List<Ast.Statement> notAtEnd = List.of();
        List<Ast.Statement> notInvalidKey = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (matchWord("AT")) {
                expectWord("END");
                atEnd = parseStatementsUntil(Set.of("NOT", "INVALID", "END-READ", "."));
                if (matchWord("END-READ")) {
                    break;
                }
            } else if (matchWord("END")) {
                // `END` is an abbreviation of `AT END` in some COBOL dialects.
                atEnd = parseStatementsUntil(Set.of("NOT", "INVALID", "END-READ", "."));
                if (matchWord("END-READ")) {
                    break;
                }
            } else if (matchWord("INVALID")) {
                matchWord("KEY");
                invalidKey = parseStatementsUntil(Set.of("NOT", "AT", "END-READ", "."));
                if (matchWord("END-READ")) {
                    break;
                }
            } else if (matchWord("NOT")) {
                if (matchWord("AT")) {
                    expectWord("END");
                    notAtEnd = parseStatementsUntil(
                            Set.of("INVALID", "AT", "END-READ", "."));
                    if (matchWord("END-READ")) {
                        break;
                    }
                } else if (matchWord("END")) {
                    // NIST abbreviation of NOT AT END.
                    notAtEnd = parseStatementsUntil(
                            Set.of("INVALID", "AT", "END-READ", "."));
                    if (matchWord("END-READ")) {
                        break;
                    }
                } else if (matchWord("INVALID")) {
                    matchWord("KEY");
                    notInvalidKey = parseStatementsUntil(
                            Set.of("AT", "END-READ", "."));
                    if (matchWord("END-READ")) {
                        break;
                    }
                }
            } else {
                advance();
            }
        }
        matchWord("END-READ");
        return new Ast.Read(
                file, keyField, into, atEnd, invalidKey,
                notAtEnd, notInvalidKey, next, previous);
    }

    private Ast.Call parseCall() {
        Ast.Operand program;
        if (check(TokenType.STRING)) {
            program = new Ast.StringLiteral(advance().text());
        } else if (check(TokenType.WORD)) {
            program = new Ast.Field(expect(TokenType.WORD).text());
        } else {
            throw error("CALL requires a program name");
        }

        List<Ast.CallArgument> using = new ArrayList<>();
        Ast.Operand returning = null;
        boolean hasOnException = false;
        List<Ast.Statement> onException = List.of();
        List<Ast.Statement> notOnException = List.of();
        boolean byContent = false;
        boolean byValue = false;

        while (!check(TokenType.PERIOD) && !check(TokenType.EOF) && !checkWord("END-CALL")) {
            if (matchWord("USING")) {
                while (!check(TokenType.PERIOD)
                        && !check(TokenType.EOF)
                        && !checkWord("ON")
                        && !checkWord("NOT")
                        && !checkWord("OVERFLOW")
                        && !checkWord("EXCEPTION")
                        && !checkWord("RETURNING")
                        && !checkWord("GIVING")
                        && !checkWord("END-CALL")
                        && !isStatementStart()) {
                    if (matchWord("BY")) {
                        if (matchWord("REFERENCE")) {
                            byContent = false;
                            byValue = false;
                        } else if (matchWord("CONTENT")) {
                            byContent = true;
                            byValue = false;
                        } else if (matchWord("VALUE")) {
                            byContent = false;
                            byValue = true;
                        } else {
                            throw error("Expected REFERENCE, CONTENT, or VALUE after BY");
                        }
                    } else if (matchWord("REFERENCE")) {
                        byContent = false;
                        byValue = false;
                    } else if (matchWord("CONTENT")) {
                        byContent = true;
                        byValue = false;
                    } else if (matchWord("VALUE")) {
                        byContent = false;
                        byValue = true;
                    } else if (match(TokenType.COMMA)) {
                        continue;
                    } else {
                        using.add(new Ast.CallArgument(
                                parseOperand(), byContent, byValue));
                    }
                }
            } else if (matchWord("ON")) {
                if (!matchWord("EXCEPTION")) {
                    expectWord("OVERFLOW");
                }
                hasOnException = true;
                onException = parseStatementsUntil(Set.of("NOT", "END-CALL", "."));
            } else if (matchWord("EXCEPTION") || matchWord("OVERFLOW")) {
                hasOnException = true;
                onException = parseStatementsUntil(Set.of("NOT", "END-CALL", "."));
            } else if (matchWord("NOT")) {
                matchWord("ON");
                if (!matchWord("EXCEPTION")) {
                    expectWord("OVERFLOW");
                }
                notOnException = parseStatementsUntil(Set.of("END-CALL", "."));
            } else if (matchWord("RETURNING") || matchWord("GIVING")) {
                returning = parseOperand();
            } else {
                break;
            }
        }
        matchWord("END-CALL");
        return new Ast.Call(
                program, using, returning, hasOnException, onException, notOnException);
    }

    private Ast.Accept parseAccept() {
        Ast.Operand target = parseOperand();
        Ast.AcceptSource source = Ast.AcceptSource.LINE;
        Ast.Operand environment = null;
        if (matchWord("FROM")) {
            String name = expect(TokenType.WORD).text().toUpperCase(Locale.ROOT);
            if (name.equals("ENVIRONMENT")) {
                environment = parseOperand();
                source = Ast.AcceptSource.ENVIRONMENT;
            } else {
                source = switch (name) {
                    case "DATE" -> matchWord("YYYYMMDD")
                            ? Ast.AcceptSource.DATE_YYYYMMDD
                            : Ast.AcceptSource.DATE;
                    case "TIME" -> Ast.AcceptSource.TIME;
                    case "DAY" -> matchWord("YYYYDDD")
                            ? Ast.AcceptSource.DAY_YYYYDDD
                            : Ast.AcceptSource.DAY;
                    case "DAY-OF-WEEK" -> Ast.AcceptSource.DAY_OF_WEEK;
                    case "CONSOLE", "SYSIN" -> Ast.AcceptSource.LINE;
                    case "COMMAND-LINE" -> Ast.AcceptSource.COMMAND_LINE;
                    default -> Ast.AcceptSource.LINE;
                };
            }
        }
        return new Ast.Accept(target, source, environment);
    }

    private Ast.Cancel parseCancel() {
        List<Ast.Operand> programs = new ArrayList<>();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !isBlockTerminator()
                && !isStatementStart()) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            programs.add(parseOperand());
        }
        if (programs.isEmpty()) {
            throw error("CANCEL requires a program name");
        }
        return new Ast.Cancel(programs);
    }

    private Ast.Statement parseSet() {
        List<Ast.Statement> clauses = new ArrayList<>();
        clauses.add(parseSetClause());
        while (check(TokenType.WORD)
                && peek(1).type() != TokenType.PERIOD
                && !isStatementStart()
                && !isBlockTerminator()
                && !check(TokenType.PERIOD)) {
            clauses.add(parseSetClause());
        }
        return clauses.size() == 1 ? clauses.get(0) : new Ast.SetSequence(clauses);
    }

    private Ast.Statement parseSetClause() {
        List<Ast.Operand> targets = new ArrayList<>();
        targets.add(parseTarget());
        while (true) {
            if (match(TokenType.COMMA)) {
                targets.add(parseTarget());
                continue;
            }
            if (check(TokenType.WORD)
                    && !checkWord("TO")
                    && !checkWord("UP")
                    && !checkWord("DOWN")
                    && !isStatementStart()
                    && !isBlockTerminator()) {
                targets.add(parseTarget());
                continue;
            }
            break;
        }
        if (matchWord("TO")) {
            if (matchWord("TRUE") || matchWord("ON")) {
                return new Ast.SetCondition(conditionNames(targets), true);
            }
            if (matchWord("FALSE") || matchWord("OFF")) {
                return new Ast.SetCondition(conditionNames(targets), false);
            }
            return new Ast.SetIndex(targets, parseOperand(), Ast.SetIndexMode.TO);
        }
        if (matchWord("UP")) {
            expectWord("BY");
            return new Ast.SetIndex(targets, parseOperand(), Ast.SetIndexMode.UP);
        }
        if (matchWord("DOWN")) {
            expectWord("BY");
            return new Ast.SetIndex(targets, parseOperand(), Ast.SetIndexMode.DOWN);
        }
        throw error("Expected TO, UP BY, or DOWN BY after SET");
    }

    private List<String> conditionNames(List<Ast.Operand> targets) {
        List<String> names = new ArrayList<>();
        for (Ast.Operand target : targets) {
            if (target instanceof Ast.Field field) {
                names.add(field.name());
            } else if (target instanceof Ast.IndexedField indexed) {
                names.add(indexed.name());
            } else {
                throw error("SET condition-name requires a data name");
            }
        }
        return names;
    }

    private Ast.Initialize parseInitialize() {
        Ast.Operand target = parseTarget();
        List<Ast.Operand> targets = new ArrayList<>();
        targets.add(target);
        while (check(TokenType.WORD)
                && !checkWord("REPLACING")
                && !checkWord("WITH")
                && !isBlockTerminator()
                && !check(TokenType.PERIOD)) {
            targets.add(parseTarget());
        }
        List<Ast.InitializeReplacement> replacements = new ArrayList<>();
        boolean withFiller = false;
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF) && !isBlockTerminator()) {
            if (matchWord("REPLACING")) {
                while (check(TokenType.WORD)
                        && isInitializeCategory(peek().text())) {
                    String category = advance().text();
                    matchWord("DATA");
                    expectWord("BY");
                    boolean identifier = check(TokenType.WORD)
                            && !isFigurativeConstant(peek().text());
                    String value = parseValue();
                    replacements.add(new Ast.InitializeReplacement(
                            category, value, identifier));
                    match(TokenType.COMMA);
                }
            } else if (matchWord("WITH")) {
                if (matchWord("FILLER")) {
                    withFiller = true;
                }
            } else {
                advance();
            }
        }
        return new Ast.Initialize(target, replacements, withFiller, targets);
    }

    private static boolean isFigurativeConstant(String text) {
        return switch (text.toUpperCase(Locale.ROOT)) {
            case "SPACE", "SPACES", "ZERO", "ZEROS", "ZEROES",
                    "HIGH-VALUE", "HIGH-VALUES", "LOW-VALUE", "LOW-VALUES",
                    "QUOTE", "QUOTES" -> true;
            default -> false;
        };
    }

    private static boolean isInitializeCategory(String text) {
        return switch (text.toUpperCase(Locale.ROOT)) {
            case "ALPHANUMERIC", "ALPHABETIC", "NUMERIC", "NATIONAL",
                    "ALPHANUMERIC-EDITED", "NUMERIC-EDITED" -> true;
            default -> false;
        };
    }

    private Ast.Sort parseSort() {
        String sortFile = expect(TokenType.WORD).text();
        List<Ast.SortKey> keys = new ArrayList<>();
        List<String> usingFiles = new ArrayList<>();
        List<String> givingFiles = new ArrayList<>();
        String inputProcedure = null;
        String inputThru = null;
        String outputProcedure = null;
        String outputThru = null;
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            if (matchWord("ON")) {
                keys.addAll(parseSortKeys());
            } else if (checkWord("ASCENDING") || checkWord("DESCENDING")) {
                // `ON` is optional before a sort key clause.
                keys.addAll(parseSortKeys());
            } else if (matchWord("USING")) {
                while (!check(TokenType.PERIOD)
                        && !check(TokenType.EOF)
                        && !checkWord("GIVING")
                        && !checkWord("ON")
                        && !checkWord("INPUT")
                        && !checkWord("OUTPUT")
                        && !checkWord("WITH")
                        && !checkWord("COLLATING")) {
                    if (match(TokenType.COMMA)) {
                        continue;
                    }
                    usingFiles.add(expect(TokenType.WORD).text());
                }
            } else if (matchWord("GIVING")) {
                while (!check(TokenType.PERIOD)
                        && !check(TokenType.EOF)
                        && !isSortClause(peek().text())) {
                    if (match(TokenType.COMMA)) {
                        continue;
                    }
                    givingFiles.add(expect(TokenType.WORD).text());
                }
            } else if (matchWord("INPUT")) {
                expectWord("PROCEDURE");
                matchWord("IS");
                inputProcedure = expect(TokenType.WORD).text();
                if (matchWord("THRU") || matchWord("THROUGH")) {
                    inputThru = expect(TokenType.WORD).text();
                }
            } else if (matchWord("OUTPUT")) {
                expectWord("PROCEDURE");
                matchWord("IS");
                outputProcedure = expect(TokenType.WORD).text();
                if (matchWord("THRU") || matchWord("THROUGH")) {
                    outputThru = expect(TokenType.WORD).text();
                }
            } else if (matchWord("WITH") || matchWord("COLLATING")
                    || matchWord("SEQUENCE")) {
                matchWord("IS");
                if (check(TokenType.WORD) && !isSortClause(peek().text())) {
                    advance();
                }
            } else {
                advance();
            }
        }
        if (keys.isEmpty()) {
            throw error("SORT requires at least one sort key");
        }
        if (!usingFiles.isEmpty() && inputProcedure != null) {
            throw error("SORT cannot specify both USING and INPUT PROCEDURE");
        }
        if (!givingFiles.isEmpty() && outputProcedure != null) {
            throw error("SORT cannot specify both GIVING and OUTPUT PROCEDURE");
        }
        if (usingFiles.isEmpty() && inputProcedure == null) {
            throw error("SORT requires USING or INPUT PROCEDURE");
        }
        if (givingFiles.isEmpty() && outputProcedure == null) {
            throw error("SORT requires GIVING or OUTPUT PROCEDURE");
        }
        return new Ast.Sort(
                sortFile, usingFiles, givingFiles, keys,
                inputProcedure, inputThru, outputProcedure, outputThru);
    }

    private Ast.ReleaseRecord parseRelease() {
        String record = expect(TokenType.WORD).text();
        Ast.Operand from = null;
        if (matchWord("FROM")) {
            from = parseOperand();
        }
        return new Ast.ReleaseRecord(record, from);
    }

    private Ast.ReturnRecord parseReturn() {
        String sortFile = expect(TokenType.WORD).text();
        matchWord("RECORD");
        Ast.Operand into = null;
        if (matchWord("INTO")) {
            into = parseTarget();
        }
        boolean hasAtEnd = false;
        List<Ast.Statement> atEnd = List.of();
        List<Ast.Statement> notAtEnd = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !checkWord("END-RETURN")) {
            if (matchWord("AT")) {
                expectWord("END");
                hasAtEnd = true;
                atEnd = parseStatementsUntil(Set.of("NOT", "END-RETURN", "."));
            } else if (matchWord("END")) {
                // `END` is an abbreviation of `AT END` in some COBOL dialects.
                hasAtEnd = true;
                atEnd = parseStatementsUntil(Set.of("NOT", "END-RETURN", "."));
            } else if (matchWord("NOT")) {
                if (matchWord("AT")) {
                    expectWord("END");
                }
                notAtEnd = parseStatementsUntil(Set.of("END-RETURN", "."));
            } else {
                advance();
            }
        }
        matchWord("END-RETURN");
        return new Ast.ReturnRecord(sortFile, into, hasAtEnd, atEnd, notAtEnd);
    }

    private Ast.Merge parseMerge() {
        String sortFile = expect(TokenType.WORD).text();
        List<Ast.SortKey> keys = new ArrayList<>();
        List<String> using = new ArrayList<>();
        List<String> givingFiles = new ArrayList<>();
        String outputProcedure = null;
        String outputThru = null;
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            if (matchWord("ON")) {
                keys.addAll(parseSortKeys());
            } else if (checkWord("ASCENDING") || checkWord("DESCENDING")) {
                // `ON` is optional before a sort key clause.
                keys.addAll(parseSortKeys());
            } else if (matchWord("USING")) {
                while (!check(TokenType.PERIOD)
                        && !check(TokenType.EOF)
                        && !checkWord("GIVING")
                        && !checkWord("ON")
                        && !checkWord("OUTPUT")) {
                    if (match(TokenType.COMMA)) {
                        continue;
                    }
                    using.add(expect(TokenType.WORD).text());
                }
            } else if (matchWord("GIVING")) {
                while (!check(TokenType.PERIOD)
                        && !check(TokenType.EOF)
                        && !isSortClause(peek().text())) {
                    if (match(TokenType.COMMA)) {
                        continue;
                    }
                    givingFiles.add(expect(TokenType.WORD).text());
                }
            } else if (matchWord("OUTPUT")) {
                expectWord("PROCEDURE");
                matchWord("IS");
                outputProcedure = expect(TokenType.WORD).text();
                if (matchWord("THRU") || matchWord("THROUGH")) {
                    outputThru = expect(TokenType.WORD).text();
                }
            } else if (matchWord("WITH") || matchWord("COLLATING")
                    || matchWord("SEQUENCE")) {
                matchWord("IS");
                if (check(TokenType.WORD) && !isSortClause(peek().text())) {
                    advance();
                }
            } else {
                advance();
            }
        }
        if (using.isEmpty() || keys.isEmpty()) {
            throw error("MERGE requires keys and USING");
        }
        if (!givingFiles.isEmpty() && outputProcedure != null) {
            throw error("MERGE cannot specify both GIVING and OUTPUT PROCEDURE");
        }
        if (givingFiles.isEmpty() && outputProcedure == null) {
            throw error("MERGE requires GIVING or OUTPUT PROCEDURE");
        }
        return new Ast.Merge(
                sortFile, using, givingFiles, keys, outputProcedure, outputThru);
    }

    private Ast.Search parseSearch() {
        boolean all = matchWord("ALL");
        String table = expect(TokenType.WORD).text();
        String varying = null;
        if (matchWord("VARYING")) {
            if (all) {
                throw error("SEARCH ALL does not allow VARYING");
            }
            varying = expect(TokenType.WORD).text();
        }
        List<Ast.Statement> atEnd = List.of();
        Ast.Condition when = null;
        List<Ast.Statement> body = List.of();
        boolean ended = false;
        while (!check(TokenType.EOF) && !checkWord("END-SEARCH") && !check(TokenType.PERIOD)) {
            if (matchWord("AT")) {
                matchWord("END");
                atEnd = parseStatementsUntil(Set.of("WHEN", "END-SEARCH", "."));
            } else if (matchWord("END")) {
                atEnd = parseStatementsUntil(Set.of("WHEN", "END-SEARCH", "."));
            } else if (matchWord("WHEN")) {
                when = parseCondition();
                body = parseStatementsUntil(Set.of("END-SEARCH", "."));
                if (check(TokenType.PERIOD)) {
                    ended = true;
                    break;
                }
            } else {
                break;
            }
        }
        if (!ended) {
            expectWord("END-SEARCH");
        }
        if (when == null) {
            throw error("SEARCH requires a WHEN clause");
        }
        return new Ast.Search(table, all, atEnd, when, body, varying);
    }

    private List<Ast.SortKey> parseSortKeys() {
        boolean ascending;
        if (matchWord("ASCENDING")) {
            ascending = true;
        } else if (matchWord("DESCENDING")) {
            ascending = false;
        } else {
            throw error("Expected ASCENDING or DESCENDING");
        }
        matchWord("KEY");
        matchWord("IS");
        List<Ast.SortKey> keys = new ArrayList<>();
        while (check(TokenType.WORD) && !isSortClause(peek().text())) {
            String field = expect(TokenType.WORD).text();
            while (matchWord("OF") || matchWord("IN")) {
                field = field + " OF " + expect(TokenType.WORD).text();
            }
            keys.add(new Ast.SortKey(field, ascending));
        }
        if (keys.isEmpty()) {
            throw error("Expected a sort key");
        }
        return keys;
    }

    private static boolean isSortClause(String word) {
        return switch (word) {
            case "ON", "USING", "GIVING", "INPUT", "OUTPUT", "WITH", "COLLATING",
                    "SEQUENCE", "ASCENDING", "DESCENDING" -> true;
            default -> false;
        };
    }

    private Ast.Start parseStart() {
        String file = expect(TokenType.WORD).text();
        Ast.StartComparison comparison = Ast.StartComparison.EQUAL;
        String keyField = null;
        if (matchWord("KEY")) {
            matchWord("IS");
            if (matchWord("NOT")) {
                if (check(TokenType.OP)) {
                    String operator = advance().text();
                    comparison = switch (operator) {
                        case "<" -> Ast.StartComparison.GREATER_OR_EQUAL;
                        case "<=" -> Ast.StartComparison.GREATER;
                        case ">" -> Ast.StartComparison.LESS_OR_EQUAL;
                        case ">=" -> Ast.StartComparison.LESS;
                        default -> throw error("Unsupported START operator: NOT " + operator);
                    };
                } else if (matchWord("LESS")) {
                    matchWord("THAN");
                    comparison = Ast.StartComparison.GREATER_OR_EQUAL;
                } else if (matchWord("GREATER")) {
                    matchWord("THAN");
                    comparison = Ast.StartComparison.LESS_OR_EQUAL;
                } else {
                    throw error("Expected LESS or GREATER after NOT");
                }
            } else if (check(TokenType.OP)) {
                String operator = advance().text();
                comparison = switch (operator) {
                    case "=" -> Ast.StartComparison.EQUAL;
                    case ">" -> Ast.StartComparison.GREATER;
                    case ">=" -> Ast.StartComparison.GREATER_OR_EQUAL;
                    case "<" -> Ast.StartComparison.LESS;
                    case "<=" -> Ast.StartComparison.LESS_OR_EQUAL;
                    default -> throw error("Unsupported START operator: " + operator);
                };
            } else if (matchWord("GREATER")) {
                matchWord("THAN");
                if (matchWord("OR")) {
                    expectWord("EQUAL");
                    matchWord("TO");
                    comparison = Ast.StartComparison.GREATER_OR_EQUAL;
                } else {
                    comparison = Ast.StartComparison.GREATER;
                }
            } else if (matchWord("LESS")) {
                matchWord("THAN");
                if (matchWord("OR")) {
                    expectWord("EQUAL");
                    matchWord("TO");
                    comparison = Ast.StartComparison.LESS_OR_EQUAL;
                } else {
                    comparison = Ast.StartComparison.LESS;
                }
            } else if (matchWord("EQUAL")) {
                matchWord("TO");
                comparison = Ast.StartComparison.EQUAL;
            }
            keyField = parseQualifiedName();
        }
        List<Ast.Statement> invalidKey = List.of();
        List<Ast.Statement> notInvalidKey = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (matchWord("INVALID")) {
                matchWord("KEY");
                invalidKey = parseStatementsUntil(Set.of("NOT", "END-START", "."));
                if (matchWord("END-START")) {
                    break;
                }
            } else if (matchWord("NOT")) {
                expectWord("INVALID");
                matchWord("KEY");
                notInvalidKey = parseStatementsUntil(Set.of("END-START", "."));
                if (matchWord("END-START")) {
                    break;
                }
            } else {
                advance();
            }
        }
        matchWord("END-START");
        return new Ast.Start(
                file, keyField, comparison, invalidKey, notInvalidKey);
    }

    private Ast.Rewrite parseRewrite() {
        String record = expect(TokenType.WORD).text();
        Ast.Operand from = null;
        if (matchWord("FROM")) {
            from = parseTarget();
        }
        List<Ast.Statement> invalidKey = List.of();
        List<Ast.Statement> notInvalidKey = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (matchWord("INVALID")) {
                matchWord("KEY");
                invalidKey = parseStatementsUntil(Set.of("NOT", "END-REWRITE", "."));
                if (matchWord("END-REWRITE")) {
                    break;
                }
            } else if (matchWord("NOT")) {
                expectWord("INVALID");
                matchWord("KEY");
                notInvalidKey = parseStatementsUntil(Set.of("END-REWRITE", "."));
                if (matchWord("END-REWRITE")) {
                    break;
                }
            } else {
                advance();
            }
        }
        matchWord("END-REWRITE");
        return new Ast.Rewrite(record, from, invalidKey, notInvalidKey);
    }

    private Ast.Delete parseDelete() {
        String file = expect(TokenType.WORD).text();
        List<Ast.Statement> invalidKey = List.of();
        List<Ast.Statement> notInvalidKey = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (matchWord("INVALID")) {
                matchWord("KEY");
                invalidKey = parseStatementsUntil(Set.of("NOT", "END-DELETE", "."));
                if (matchWord("END-DELETE")) {
                    break;
                }
            } else if (matchWord("NOT")) {
                expectWord("INVALID");
                matchWord("KEY");
                notInvalidKey = parseStatementsUntil(Set.of("END-DELETE", "."));
                if (matchWord("END-DELETE")) {
                    break;
                }
            } else {
                advance();
            }
        }
        matchWord("END-DELETE");
        return new Ast.Delete(file, invalidKey, notInvalidKey);
    }

    private static int spelledNumber(String word) {
        return switch (word.toUpperCase(Locale.ROOT)) {
            case "ZERO", "ZEROS", "ZEROES" -> 0;
            case "ONE" -> 1;
            case "TWO" -> 2;
            case "THREE" -> 3;
            case "FOUR" -> 4;
            case "FIVE" -> 5;
            case "SIX" -> 6;
            case "SEVEN" -> 7;
            case "EIGHT" -> 8;
            case "NINE" -> 9;
            case "TEN" -> 10;
            case "ELEVEN" -> 11;
            case "TWELVE" -> 12;
            case "THIRTEEN" -> 13;
            case "FOURTEEN" -> 14;
            case "FIFTEEN" -> 15;
            case "SIXTEEN" -> 16;
            case "SEVENTEEN" -> 17;
            case "EIGHTEEN" -> 18;
            case "NINETEEN" -> 19;
            case "TWENTY" -> 20;
            default -> -1;
        };
    }

    private Ast.Write parseWrite() {
        String record = expect(TokenType.WORD).text();
        if (matchWord("IN") || matchWord("OF")) {
            expect(TokenType.WORD);
        }
        Ast.Operand from = null;
        if (matchWord("FROM")) {
            from = parseTarget();
        }
        List<Ast.Statement> invalidKey = List.of();
        List<Ast.Statement> notInvalidKey = List.of();
        List<Ast.Statement> endOfPage = List.of();
        List<Ast.Statement> notEndOfPage = List.of();
        int advancingLines = 0;
        String advancingVariable = null;
        boolean advancingPage = false;
        boolean advancingBefore = false;
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (match(TokenType.COMMA)) {
                continue;
            }
            if (matchWord("BEFORE") || matchWord("AFTER")) {
                boolean before = previous().text().equals("BEFORE");
                advancingBefore = before;
                matchWord("ADVANCING");
                if (matchWord("PAGE")) {
                    advancingPage = true;
                } else if (check(TokenType.NUMBER)) {
                    Token count = advance();
                    advancingLines = new BigDecimal(count.text()).intValueExact();
                    matchWord("LINE");
                    matchWord("LINES");
                } else if (check(TokenType.WORD)) {
                    String word = advance().text();
                    int number = spelledNumber(word);
                    if (number >= 0) {
                        advancingLines = number;
                    } else {
                        advancingVariable = word;
                    }
                    matchWord("LINE");
                    matchWord("LINES");
                } else {
                    throw error("Expected an ADVANCING count");
                }
            } else if (matchWord("AT")) {
                if (matchWord("END-OF-PAGE") || matchWord("EOP")) {
                    endOfPage = parseStatementsUntil(Set.of("NOT", "AT", "END-WRITE", "."));
                } else {
                    break;
                }
            } else if (matchWord("END-OF-PAGE") || matchWord("EOP")) {
                endOfPage = parseStatementsUntil(Set.of("NOT", "AT", "END-WRITE", "."));
            } else if (matchWord("NOT")) {
                if (matchWord("AT")) {
                    if (matchWord("END-OF-PAGE") || matchWord("EOP")) {
                        notEndOfPage = parseStatementsUntil(Set.of("NOT", "AT", "END-WRITE", "."));
                    } else {
                        break;
                    }
                } else if (matchWord("END-OF-PAGE") || matchWord("EOP")) {
                    notEndOfPage = parseStatementsUntil(Set.of("NOT", "AT", "END-WRITE", "."));
                } else if (matchWord("INVALID")) {
                    matchWord("KEY");
                    notInvalidKey = parseStatementsUntil(Set.of("END-WRITE", "."));
                    if (matchWord("END-WRITE")) {
                        break;
                    }
                } else {
                    break;
                }
            } else if (matchWord("INVALID")) {
                matchWord("KEY");
                invalidKey = parseStatementsUntil(Set.of("NOT", "END-WRITE", "."));
                if (matchWord("END-WRITE")) {
                    break;
                }
            } else {
                break;
            }
        }
        matchWord("END-WRITE");
        return new Ast.Write(
                record,
                from,
                invalidKey,
                notInvalidKey,
                endOfPage,
                notEndOfPage,
                advancingLines,
                advancingVariable,
                advancingPage,
                advancingBefore);
    }

    private Ast.StringOp parseString() {
        List<Ast.StringPart> parts = new ArrayList<>();
        int delimitedFrom = 0;
        while (!checkWord("INTO") && !check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            Ast.Operand source = parseOperand();
            parts.add(new Ast.StringPart(source, null));
            if (matchWord("DELIMITED")) {
                matchWord("BY");
                Ast.Operand delimiter = matchWord("SIZE")
                        ? null : parseDelimiterOperand();
                for (int index = delimitedFrom; index < parts.size(); index++) {
                    parts.set(index, new Ast.StringPart(
                            parts.get(index).source(), delimiter));
                }
                delimitedFrom = parts.size();
            }
        }
        expectWord("INTO");
        Ast.Operand target = parseTarget();
        Ast.Operand pointer = null;
        boolean hasOnOverflow = false;
        List<Ast.Statement> onOverflow = List.of();
        List<Ast.Statement> notOnOverflow = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !checkWord("END-STRING")
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (matchWord("WITH") || checkWord("POINTER")) {
                matchWord("WITH");
                expectWord("POINTER");
                pointer = parseTarget();
            } else if (matchWord("ON") || checkWord("OVERFLOW")) {
                matchWord("ON");
                expectWord("OVERFLOW");
                hasOnOverflow = true;
                onOverflow = parseStatementsUntil(Set.of("NOT", "END-STRING", "."));
            } else if (matchWord("NOT")) {
                matchWord("ON");
                expectWord("OVERFLOW");
                notOnOverflow = parseStatementsUntil(Set.of("END-STRING", "."));
            } else {
                advance();
            }
        }
        matchWord("END-STRING");
        return new Ast.StringOp(
                parts, target, pointer, hasOnOverflow, onOverflow, notOnOverflow);
    }

    private Ast.Unstring parseUnstring() {
        Ast.Operand source = parseOperand();
        boolean all = false;
        List<Ast.Operand> delimiters = new ArrayList<>();
        if (matchWord("DELIMITED")) {
            matchWord("BY");
            all = matchWord("ALL");
            delimiters.add(parseDelimiterOperand());
            while (matchWord("OR")) {
                matchWord("ALL");
                delimiters.add(parseDelimiterOperand());
            }
        }
        expectWord("INTO");
        List<Ast.UnstringTarget> targets = new ArrayList<>();
        Ast.Operand pointer = null;
        Ast.Operand tallying = null;
        boolean hasOnOverflow = false;
        List<Ast.Statement> onOverflow = List.of();
        List<Ast.Statement> notOnOverflow = List.of();
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !checkWord("END-UNSTRING")
                && (!isBlockTerminator() || checkWord("NOT"))) {
            if (matchWord("WITH") || checkWord("POINTER")) {
                matchWord("WITH");
                expectWord("POINTER");
                pointer = parseTarget();
                continue;
            }
            if (matchWord("TALLYING")) {
                matchWord("IN");
                tallying = parseTarget();
                continue;
            }
            if (matchWord("ON") || checkWord("OVERFLOW")) {
                matchWord("ON");
                expectWord("OVERFLOW");
                hasOnOverflow = true;
                onOverflow = parseStatementsUntil(Set.of("NOT", "END-UNSTRING", "."));
                continue;
            }
            if (matchWord("NOT")) {
                expectWord("ON");
                expectWord("OVERFLOW");
                notOnOverflow = parseStatementsUntil(Set.of("END-UNSTRING", "."));
                continue;
            }
            Ast.Operand target = parseTarget();
            Ast.Operand delimiterField = null;
            Ast.Operand countField = null;
            while (checkWord("DELIMITER") || checkWord("COUNT")) {
                if (matchWord("DELIMITER")) {
                    matchWord("IN");
                    delimiterField = parseTarget();
                } else {
                    expectWord("COUNT");
                    matchWord("IN");
                    countField = parseTarget();
                }
            }
            targets.add(new Ast.UnstringTarget(target, delimiterField, countField));
        }
        if (targets.isEmpty()) {
            throw error("UNSTRING requires at least one target");
        }
        matchWord("END-UNSTRING");
        return new Ast.Unstring(
                source,
                delimiters,
                all,
                targets,
                pointer,
                tallying,
                hasOnOverflow,
                onOverflow,
                notOnOverflow);
    }

    private Ast.Statement parseInspect() {
        Ast.Operand source = parseOperand();
        if (matchWord("TALLYING")) {
            List<Ast.TallyCounter> counters = new ArrayList<>();
            do {
                Ast.Operand target = parseTarget();
                expectWord("FOR");
                do {
                    CobolString.Mode mode;
                    if (matchWord("ALL")) {
                        mode = CobolString.Mode.ALL;
                    } else if (matchWord("LEADING")) {
                        mode = CobolString.Mode.LEADING;
                    } else if (matchWord("TRAILING")) {
                        mode = CobolString.Mode.TRAILING;
                    } else if (matchWord("CHARACTERS")) {
                        mode = CobolString.Mode.CHARACTERS;
                    } else {
                        throw error("Unsupported INSPECT TALLYING form");
                    }
                    do {
                        Ast.Operand pattern = mode == CobolString.Mode.CHARACTERS
                                ? null : parseOperand();
                        Ast.Operand afterBoundary = null;
                        Ast.Operand beforeBoundary = null;
                        boolean afterInitial = false;
                        boolean beforeInitial = false;
                        while (checkWord("BEFORE") || checkWord("AFTER")) {
                            boolean after = matchWord("AFTER");
                            if (!after) {
                                matchWord("BEFORE");
                            }
                            boolean initial = matchWord("INITIAL");
                            Ast.Operand boundary = parseOperand();
                            if (after) {
                                afterBoundary = boundary;
                                afterInitial = initial;
                            } else {
                                beforeBoundary = boundary;
                                beforeInitial = initial;
                            }
                        }
                        counters.add(new Ast.TallyCounter(
                                target, pattern, mode,
                                afterBoundary, afterInitial,
                                beforeBoundary, beforeInitial));
                    } while (mode != CobolString.Mode.CHARACTERS && isTallyPatternStart());
                } while (checkWord("ALL") || checkWord("LEADING")
                        || checkWord("TRAILING") || checkWord("CHARACTERS"));
            } while (matchWord("TALLYING") || isTallyCounterStart());
            Ast.InspectTally tally = new Ast.InspectTally(source, counters);
            if (matchWord("REPLACING")) {
                return new Ast.InspectTallyReplace(tally, parseInspectReplacing(source));
            }
            consumeInspectTerminator();
            return tally;
        }
        if (matchWord("REPLACING")) {
            return parseInspectReplacing(source);
        }
        if (matchWord("CONVERTING")) {
            Ast.Operand from = parseOperand();
            expectWord("TO");
            Ast.Operand to = parseOperand();
            Ast.Operand afterBoundary = null;
            Ast.Operand beforeBoundary = null;
            boolean afterInitial = false;
            boolean beforeInitial = false;
            while (checkWord("BEFORE") || checkWord("AFTER")) {
                boolean after = matchWord("AFTER");
                if (!after) {
                    matchWord("BEFORE");
                }
                boolean initial = matchWord("INITIAL");
                Ast.Operand boundary = parseOperand();
                if (after) {
                    afterBoundary = boundary;
                    afterInitial = initial;
                } else {
                    beforeBoundary = boundary;
                    beforeInitial = initial;
                }
            }
            consumeInspectTerminator();
            return new Ast.InspectConvert(
                    source, from, to,
                    afterBoundary, afterInitial, beforeBoundary, beforeInitial);
        }
        throw error("Unsupported INSPECT form");
    }

    private Ast.InspectReplace parseInspectReplacing(Ast.Operand source) {
        List<Ast.InspectReplacement> replacements = new ArrayList<>();
        do {
            Ast.ReplaceMode mode = Ast.ReplaceMode.ALL;
            boolean characters = matchWord("CHARACTERS");
            if (!characters) {
                if (matchWord("FIRST")) {
                    mode = Ast.ReplaceMode.FIRST;
                } else if (matchWord("LEADING")) {
                    mode = Ast.ReplaceMode.LEADING;
                } else if (matchWord("TRAILING")) {
                    mode = Ast.ReplaceMode.TRAILING;
                } else {
                    matchWord("ALL");
                }
            } else {
                mode = Ast.ReplaceMode.CHARACTERS;
            }
            Ast.Operand from = characters ? null : parseOperand();
            expectWord("BY");
            Ast.Operand to = parseOperand();
            Ast.Operand afterBoundary = null;
            Ast.Operand beforeBoundary = null;
            boolean afterInitial = false;
            boolean beforeInitial = false;
            while (checkWord("BEFORE") || checkWord("AFTER")) {
                boolean after = matchWord("AFTER");
                if (!after) {
                    matchWord("BEFORE");
                }
                boolean initial = matchWord("INITIAL");
                Ast.Operand boundary = parseOperand();
                if (after) {
                    afterBoundary = boundary;
                    afterInitial = initial;
                } else {
                    beforeBoundary = boundary;
                    beforeInitial = initial;
                }
            }
            replacements.add(new Ast.InspectReplacement(
                    from, to, mode,
                    afterBoundary, afterInitial, beforeBoundary, beforeInitial));
        } while (checkWord("ALL")
                || checkWord("FIRST")
                || checkWord("LEADING")
                || checkWord("TRAILING")
                || checkWord("CHARACTERS"));
        consumeInspectTerminator();
        return new Ast.InspectReplace(source, replacements);
    }

    private boolean isTallyCounterStart() {
        if (!check(TokenType.WORD)) {
            return false;
        }
        int offset = 1;
        if (peek(offset).type() == TokenType.LPAREN) {
            int depth = 0;
            do {
                TokenType type = peek(offset).type();
                if (type == TokenType.LPAREN) {
                    depth++;
                } else if (type == TokenType.RPAREN) {
                    depth--;
                } else if (type == TokenType.EOF || type == TokenType.PERIOD) {
                    return false;
                }
                offset++;
            } while (depth > 0);
        }
        return peek(offset).isWord("FOR");
    }

    private boolean isTallyPatternStart() {
        if (check(TokenType.STRING) || check(TokenType.NUMBER)) {
            return true;
        }
        if (!check(TokenType.WORD) || isTallyCounterStart()) {
            return false;
        }
        for (String keyword : List.of("ALL", "LEADING", "TRAILING", "CHARACTERS", "TALLYING",
                "REPLACING", "END-INSPECT", "BEFORE", "AFTER", "WHEN", "NOT")) {
            if (checkWord(keyword)) {
                return false;
            }
        }
        return !isStatementStart() && !isBlockTerminator();
    }

    private void consumeInspectTerminator() {
        while (!check(TokenType.PERIOD)
                && !check(TokenType.EOF)
                && !checkWord("END-INSPECT")
                && !isStatementStart()
                && !isBlockTerminator()) {
            advance();
        }
        matchWord("END-INSPECT");
    }

    private Ast.Operand parseDelimiterOperand() {
        if (check(TokenType.NUMBER)) {
            return new Ast.StringLiteral(advance().text());
        }
        return parseOperand();
    }

    private Ast.Statement parseEvaluate() {
        if (matchWord("TRUE")) {
            if (!matchWord("ALSO")) {
                return parseEvaluateTrue(true);
            }
            List<Ast.AlsoSubject> subjects = new ArrayList<>();
            subjects.add(Ast.AlsoSubject.truthSubject());
            do {
                subjects.add(parseEvaluateSubject());
            } while (matchWord("ALSO"));
            return parseEvaluateAlso(subjects);
        }
        if (matchWord("FALSE")) {
            return parseEvaluateTrue(false);
        }
        Ast.Operand first = parseArithmeticComparisonOperand();
        boolean classNegated = matchWord("NOT");
        Ast.Condition classCondition = parseEvaluateClassCondition(first);
        if (classCondition != null) {
            if (classNegated) {
                classCondition = new Ast.Not(classCondition);
            }
            return parseEvaluateClass(classCondition);
        }
        if (classNegated) {
            throw error("EVALUATE NOT requires a class or sign condition");
        }
        if (!matchWord("ALSO")) {
            return parseEvaluateSingle(first);
        }
        List<Ast.AlsoSubject> subjects = new ArrayList<>();
        subjects.add(Ast.AlsoSubject.of(first));
        do {
            subjects.add(parseEvaluateSubject());
        } while (matchWord("ALSO"));
        return parseEvaluateAlso(subjects);
    }

    private Ast.AlsoSubject parseEvaluateSubject() {
        if (matchWord("TRUE")) {
            return Ast.AlsoSubject.truthSubject(true);
        }
        if (matchWord("FALSE")) {
            return Ast.AlsoSubject.truthSubject(false);
        }
        if (check(TokenType.WORD)
                && conditionNames.contains(peek().text().toUpperCase(Locale.ROOT))) {
            String name = advance().text();
            parseQualifiers();
            return Ast.AlsoSubject.ofCondition(new Ast.ConditionName(name));
        }
        return Ast.AlsoSubject.of(parseArithmeticComparisonOperand());
    }

    private Ast.Condition parseEvaluateClassCondition(Ast.Operand subject) {
        if (check(TokenType.WORD)
                && userClasses.containsKey(peek().text().toUpperCase(Locale.ROOT))) {
            return new Ast.UserClassCondition(subject, advance().text());
        }
        if (checkWord("NUMERIC") || checkWord("NUMERIC-EDITED")) {
            advance();
            return new Ast.ClassCondition(subject, Ast.ClassKind.NUMERIC);
        }
        if (checkWord("ALPHABETIC") || checkWord("ALPHABETIC-LOWER")
                || checkWord("ALPHABETIC-UPPER")) {
            String kind = advance().text();
            Ast.ClassKind classKind = switch (kind) {
                case "ALPHABETIC-LOWER" -> Ast.ClassKind.ALPHABETIC_LOWER;
                case "ALPHABETIC-UPPER" -> Ast.ClassKind.ALPHABETIC_UPPER;
                default -> Ast.ClassKind.ALPHABETIC;
            };
            return new Ast.ClassCondition(subject, classKind);
        }
        if (checkWord("POSITIVE") || checkWord("NEGATIVE") || checkWord("ZERO")) {
            return new Ast.SignCondition(subject, advance().text());
        }
        return null;
    }

    private Ast.EvaluateTrue parseEvaluateClass(Ast.Condition subjectCondition) {
        List<Ast.TrueWhenClause> whens = new ArrayList<>();
        while (!check(TokenType.EOF) && !checkWord("END-EVALUATE")) {
            expectWord("WHEN");
            if (matchWord("OTHER") || matchWord("ANY")) {
                List<Ast.Statement> body =
                        parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
                whens.add(new Ast.TrueWhenClause(null, true, body));
                if (checkWord("WHEN")) {
                    throw error("WHEN OTHER must be the last EVALUATE clause");
                }
                if (check(TokenType.PERIOD)) {
                    break;
                }
                continue;
            }
            boolean truth;
            if (matchWord("TRUE")) {
                truth = true;
            } else if (matchWord("FALSE")) {
                truth = false;
            } else {
                throw error("EVALUATE class subject requires WHEN TRUE or FALSE");
            }
            Ast.Condition condition = truth
                    ? subjectCondition : new Ast.Not(subjectCondition);
            List<Ast.Statement> body =
                    parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
            whens.add(new Ast.TrueWhenClause(condition, false, body));
            if (check(TokenType.PERIOD)) {
                break;
            }
        }
        matchWord("END-EVALUATE");
        if (whens.isEmpty()) {
            throw error("EVALUATE requires at least one WHEN clause");
        }
        return new Ast.EvaluateTrue(whens);
    }

    private Ast.Evaluate parseEvaluateSingle(Ast.Operand subject) {
        List<Ast.WhenClause> whens = new ArrayList<>();
        while (!check(TokenType.EOF) && !checkWord("END-EVALUATE")
                && !check(TokenType.PERIOD)) {
            expectWord("WHEN");
            if (matchWord("OTHER")) {
                List<Ast.Statement> body =
                        parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
                whens.add(new Ast.WhenClause(null, null, true, body));
                if (checkWord("WHEN")) {
                    throw error("WHEN OTHER must be the last EVALUATE clause");
                }
                if (check(TokenType.PERIOD)) {
                    break;
                }
                continue;
            }
            boolean negated = matchWord("NOT");
            Ast.Operand value = parseArithmeticComparisonOperand();
            Ast.Operand thru = null;
            if (matchWord("THRU") || matchWord("THROUGH")) {
                thru = parseArithmeticComparisonOperand();
            }
            List<Ast.Statement> body =
                    parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
            whens.add(new Ast.WhenClause(value, thru, false, negated, body));
            if (check(TokenType.PERIOD)) {
                break;
            }
        }
        matchWord("END-EVALUATE");
        if (whens.isEmpty()) {
            throw error("EVALUATE requires at least one WHEN clause");
        }
        return new Ast.Evaluate(subject, whens);
    }

    private Ast.EvaluateAlso parseEvaluateAlso(List<Ast.AlsoSubject> subjects) {
        List<Ast.AlsoWhenClause> whens = new ArrayList<>();
        while (!check(TokenType.EOF) && !checkWord("END-EVALUATE")
                && !check(TokenType.PERIOD)) {
            expectWord("WHEN");
            if (matchWord("OTHER")) {
                List<Ast.Statement> body =
                        parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
                whens.add(new Ast.AlsoWhenClause(List.of(), true, body));
                if (checkWord("WHEN")) {
                    throw error("WHEN OTHER must be the last EVALUATE clause");
                }
                if (check(TokenType.PERIOD)) {
                    break;
                }
                continue;
            }
            List<Ast.AlsoWhenItem> items = new ArrayList<>();
            for (int i = 0; i < subjects.size(); i++) {
                if (i > 0 && !matchWord("ALSO")) {
                    throw error("EVALUATE ALSO WHEN requires " + subjects.size() + " items");
                }
                boolean negated = matchWord("NOT");
                if (matchWord("ANY")) {
                    items.add(new Ast.AlsoWhenItem(null, null, true, null));
                } else if (subjects.get(i).condition() != null) {
                    if (matchWord("TRUE")) {
                        items.add(Ast.AlsoWhenItem.ofCondition(
                                subjects.get(i).condition()));
                    } else if (matchWord("FALSE")) {
                        items.add(new Ast.AlsoWhenItem(
                                null, null, false, subjects.get(i).condition(), true));
                    } else {
                        throw error("EVALUATE condition-name requires TRUE or FALSE");
                    }
                } else if (subjects.get(i).truth()) {
                    items.add(new Ast.AlsoWhenItem(
                            null, null, false, parseCondition(), negated));
                } else {
                    Ast.Operand value = parseArithmeticComparisonOperand();
                    Ast.Operand thru = null;
                    if (matchWord("THRU") || matchWord("THROUGH")) {
                        thru = parseArithmeticComparisonOperand();
                    }
                    items.add(new Ast.AlsoWhenItem(value, thru, false, null, negated));
                }
            }
            List<Ast.Statement> body =
                    parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
            whens.add(new Ast.AlsoWhenClause(items, false, body));
            if (check(TokenType.PERIOD)) {
                break;
            }
        }
        matchWord("END-EVALUATE");
        if (whens.isEmpty()) {
            throw error("EVALUATE ALSO requires at least one WHEN clause");
        }
        return new Ast.EvaluateAlso(subjects, whens);
    }

    private Ast.EvaluateTrue parseEvaluateTrue(boolean subjectTruth) {
        List<Ast.TrueWhenClause> whens = new ArrayList<>();
        while (!check(TokenType.EOF) && !checkWord("END-EVALUATE")
                && !check(TokenType.PERIOD)) {
            expectWord("WHEN");
            if (matchWord("OTHER")) {
                List<Ast.Statement> body =
                        parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
                whens.add(new Ast.TrueWhenClause(null, true, body));
                if (checkWord("WHEN")) {
                    throw error("WHEN OTHER must be the last EVALUATE clause");
                }
                if (check(TokenType.PERIOD)) {
                    break;
                }
                continue;
            }
            Ast.Condition condition = parseCondition();
            if (!subjectTruth) {
                condition = new Ast.Not(condition);
            }
            List<Ast.Statement> body =
                    parseStatementsUntil(Set.of("WHEN", "END-EVALUATE", "."));
            whens.add(new Ast.TrueWhenClause(condition, false, body));
            if (check(TokenType.PERIOD)) {
                break;
            }
        }
        matchWord("END-EVALUATE");
        if (whens.isEmpty()) {
            throw error("EVALUATE TRUE requires at least one WHEN clause");
        }
        return new Ast.EvaluateTrue(mergeTrueWhens(whens));
    }

    private static List<Ast.TrueWhenClause> mergeTrueWhens(
            List<Ast.TrueWhenClause> whens) {
        List<Ast.TrueWhenClause> result = new ArrayList<>();
        Ast.Condition pending = null;
        for (int i = 0; i < whens.size(); i++) {
            Ast.TrueWhenClause clause = whens.get(i);
            if (clause.other()) {
                if (pending != null) {
                    result.add(new Ast.TrueWhenClause(pending, false, List.of()));
                    pending = null;
                }
                result.add(clause);
                continue;
            }
            Ast.Condition condition = pending == null
                    ? clause.condition()
                    : new Ast.Or(pending, clause.condition());
            pending = null;
            boolean hasNext = i + 1 < whens.size();
            if (clause.body().isEmpty() && hasNext && !whens.get(i + 1).other()) {
                pending = condition;
                continue;
            }
            result.add(new Ast.TrueWhenClause(condition, false, clause.body()));
        }
        if (pending != null) {
            result.add(new Ast.TrueWhenClause(pending, false, List.of()));
        }
        return result;
    }

    private Ast.If parseIf() {
        Ast.Condition condition = parseCondition();
        matchWord("THEN");

        List<Ast.Statement> thenStatements = parseStatementsUntil(
                Set.of("ELSE", "END-IF", "."));
        List<Ast.Statement> elseStatements = List.of();
        if (matchWord("ELSE")) {
            elseStatements = parseStatementsUntil(Set.of("END-IF", "."));
            if (checkWord("ELSE")) {
                return new Ast.If(condition, thenStatements, elseStatements);
            }
        }
        if (matchWord("END-IF")) {
            return new Ast.If(condition, thenStatements, elseStatements);
        }
        if (check(TokenType.PERIOD)) {
            return new Ast.If(condition, thenStatements, elseStatements);
        }
        throw error("The IF statement requires END-IF or a period");
    }

    private List<Ast.Statement> parseStatementsUntil(Set<String> terminators) {
        List<Ast.Statement> statements = new ArrayList<>();
        while (!check(TokenType.EOF)
                && !(check(TokenType.WORD) && terminators.contains(peek().text()))
                && !(check(TokenType.PERIOD) && terminators.contains("."))) {
            if (isBlockTerminator() && !terminators.contains(peek().text())) {
                break;
            }
            if (match(TokenType.PERIOD)) {
                continue;
            }
            if (match(TokenType.COMMA)) {
                continue;
            }
            statements.add(parseStatement());
            if (!terminators.contains(".")) {
                match(TokenType.PERIOD);
            }
        }
        return statements;
    }

    private Ast.Condition parseCondition() {
        lastComparisonLeft = null;
        lastComparisonOperator = null;
        return parseOrCondition();
    }

    private Ast.Condition parseOrCondition() {
        Ast.Condition left = parseAndCondition();
        while (matchWord("OR")) {
            left = new Ast.Or(left, parseAndCondition());
        }
        return left;
    }

    private Ast.Condition parseAndCondition() {
        Ast.Condition left = parseNotCondition();
        while (matchWord("AND")) {
            left = new Ast.And(left, parseNotCondition());
        }
        return left;
    }

    private Ast.Condition parseNotCondition() {
        if (matchWord("NOT")) {
            return new Ast.Not(parseNotCondition());
        }
        return parseSimpleCondition();
    }

    private Ast.Condition parseSimpleCondition() {
        Ast.Operand left;
        if (match(TokenType.LPAREN)) {
            int saved = position;
            Ast.Expression expression = null;
            boolean arithmetic = false;
            try {
                expression = parseExpression();
                arithmetic = check(TokenType.RPAREN);
            } catch (CompilerException ignored) {
                arithmetic = false;
            }
            if (arithmetic) {
                expect(TokenType.RPAREN);
                left = toOperand(expression);
            } else {
                position = saved;
                Ast.Operand savedLeft = lastComparisonLeft;
                String savedOperator = lastComparisonOperator;
                Ast.Condition condition = parseCondition();
                expect(TokenType.RPAREN);
                lastComparisonLeft = savedLeft;
                lastComparisonOperator = savedOperator;
                return condition;
            }
        } else {
            if (lastComparisonLeft != null && isImpliedComparisonStart()) {
                matchWord("IS");
                boolean negated = matchWord("NOT");
                String text;
                if (check(TokenType.OP)) {
                    text = advance().text();
                } else {
                    text = parseWordComparison();
                }
                if (negated) {
                    text = negateComparison(text);
                }
                Ast.Operand right = parseArithmeticComparisonOperand();
                return new Ast.Comparison(lastComparisonLeft, text, right);
            }
            if (lastComparisonLeft != null && lastComparisonOperator != null
                    && (check(TokenType.NUMBER) || check(TokenType.STRING))
                    && !literalStartsNewComparison()) {
                Ast.Operand right = parseArithmeticComparisonOperand();
                return new Ast.Comparison(
                        lastComparisonLeft, lastComparisonOperator, right);
            }
            if (isBareConditionName()) {
                String bareName = peek().text();
                if (conditionNames.contains(bareName.toUpperCase(Locale.ROOT))
                        || lastComparisonLeft == null || lastComparisonOperator == null) {
                    return new Ast.ConditionName(advance().text());
                }
                advance();
                List<String> qualifiers = parseQualifiers();
                return new Ast.Comparison(
                        lastComparisonLeft, lastComparisonOperator,
                        new Ast.Field(bareName, qualifiers));
            }
            left = parseArithmeticComparisonOperand();
        }
        if (left instanceof Ast.Field qualifiedCondition && !isComparisonStart()) {
            return new Ast.ConditionName(
                    qualifiedCondition.name(), qualifiedCondition.qualifiers());
        }
        if (left instanceof Ast.IndexedField indexedCondition && !isComparisonStart()) {
            return new Ast.IndexedConditionName(
                    indexedCondition.name(), indexedCondition.indices(),
                    indexedCondition.qualifiers());
        }
        if (!isComparisonStart() && lastComparisonLeft != null
                && lastComparisonOperator != null) {
            return new Ast.Comparison(
                    lastComparisonLeft, lastComparisonOperator, left);
        }
        matchWord("IS");
        boolean negated = matchWord("NOT");
        if (check(TokenType.WORD)
                && userClasses.containsKey(peek().text().toUpperCase(Locale.ROOT))) {
            Ast.Condition condition =
                    new Ast.UserClassCondition(left, advance().text());
            return negated ? new Ast.Not(condition) : condition;
        }
        if (checkWord("POSITIVE") || checkWord("NEGATIVE") || checkWord("ZERO")) {
            String sign = advance().text();
            Ast.Condition condition = new Ast.SignCondition(left, sign);
            return negated ? new Ast.Not(condition) : condition;
        }
        if (checkWord("NUMERIC") || checkWord("NUMERIC-EDITED")) {
            advance();
            Ast.Condition condition = new Ast.ClassCondition(left, Ast.ClassKind.NUMERIC);
            return negated ? new Ast.Not(condition) : condition;
        }
        if (checkWord("ALPHABETIC") || checkWord("ALPHABETIC-LOWER")
                || checkWord("ALPHABETIC-UPPER")) {
            String kind = advance().text();
            Ast.ClassKind classKind = switch (kind) {
                case "ALPHABETIC-LOWER" -> Ast.ClassKind.ALPHABETIC_LOWER;
                case "ALPHABETIC-UPPER" -> Ast.ClassKind.ALPHABETIC_UPPER;
                default -> Ast.ClassKind.ALPHABETIC;
            };
            Ast.Condition condition = new Ast.ClassCondition(left, classKind);
            return negated ? new Ast.Not(condition) : condition;
        }
        String text;
        if (check(TokenType.OP)) {
            text = advance().text();
        } else {
            text = parseWordComparison();
        }
        if (negated) {
            text = switch (text) {
                case "=" -> "<>";
                case "<>" -> "=";
                case ">" -> "<=";
                case "<" -> ">=";
                case ">=" -> "<";
                case "<=" -> ">";
                default -> throw new CompilerException(
                        "Unsupported negated comparison: NOT " + text);
            };
        }
        Ast.Operand right = parseArithmeticComparisonOperand();
        lastComparisonLeft = left;
        lastComparisonOperator = text;
        return new Ast.Comparison(left, text, right);
    }

    private boolean isImpliedComparisonStart() {
        if (check(TokenType.OP)) {
            return switch (peek().text()) {
                case "=", "<", ">", "<=", ">=", "<>" -> true;
                default -> false;
            };
        }
        if (checkWord("IS")) {
            Token next = peek(1);
            if (next.type() == TokenType.OP) {
                return true;
            }
            return next.isWord("NOT") || next.isWord("EQUAL") || next.isWord("EQUALS")
                    || next.isWord("GREATER") || next.isWord("LESS");
        }
        return checkWord("EQUAL") || checkWord("EQUALS")
                || checkWord("GREATER") || checkWord("LESS");
    }

    private static String negateComparison(String text) {
        return switch (text) {
            case "=" -> "<>";
            case "<>" -> "=";
            case ">" -> "<=";
            case "<" -> ">=";
            case ">=" -> "<";
            case "<=" -> ">";
            default -> throw new CompilerException(
                    "Unsupported negated comparison: NOT " + text);
        };
    }

    private boolean literalStartsNewComparison() {
        Token next = peek(1);
        if (next.type() == TokenType.OP) {
            return switch (next.text()) {
                case "=", "<", ">", "<=", ">=", "<>" -> true;
                default -> false;
            };
        }
        return next.isWord("IS") || next.isWord("EQUAL") || next.isWord("EQUALS")
                || next.isWord("GREATER") || next.isWord("LESS")
                || next.isWord("NOT");
    }

    private Ast.Operand parseArithmeticComparisonOperand() {
        return toOperand(parseExpression());
    }

    private Ast.Operand toOperand(Ast.Expression expression) {
        return expression instanceof Ast.Value value
                ? value.operand()
                : new Ast.ArithmeticOperand(expression);
    }

    private boolean isComparisonStart() {
        if (check(TokenType.OP)) {
            return true;
        }
        if (!check(TokenType.WORD)) {
            return false;
        }
        return switch (peek().text()) {
            case "IS", "NOT", "EQUAL", "EQUALS", "GREATER", "LESS", "THAN",
                    "NUMERIC", "NUMERIC-EDITED", "ALPHABETIC", "ALPHABETIC-LOWER",
                    "ALPHABETIC-UPPER", "POSITIVE", "NEGATIVE", "ZERO" -> true;
            default -> userClasses.containsKey(
                    peek().text().toUpperCase(Locale.ROOT));
        };
    }

    private String parseWordComparison() {
        if (matchWord("EQUAL") || matchWord("EQUALS")) {
            matchWord("TO");
            return "=";
        }
        String operator;
        if (matchWord("GREATER")) {
            operator = ">";
            matchWord("THAN");
        } else if (matchWord("LESS")) {
            operator = "<";
            matchWord("THAN");
        } else {
            throw error("Expected a comparison operator");
        }
        if (matchWord("OR")) {
            expectWord("EQUAL");
            matchWord("TO");
            return operator + "=";
        }
        return operator;
    }

    private boolean isBareConditionName() {
        if (!check(TokenType.WORD)) {
            return false;
        }
        if (peek().text().equalsIgnoreCase("FUNCTION")) {
            return false;
        }
        if (peek().text().equalsIgnoreCase("ALL")
                && (peek(1).type() == TokenType.STRING
                        || peek(1).type() == TokenType.NUMBER
                        || peek(1).isWord("ZERO") || peek(1).isWord("ZEROS")
                        || peek(1).isWord("ZEROES") || peek(1).isWord("SPACE")
                        || peek(1).isWord("SPACES") || peek(1).isWord("HIGH-VALUE")
                        || peek(1).isWord("HIGH-VALUES") || peek(1).isWord("LOW-VALUE")
                        || peek(1).isWord("LOW-VALUES") || peek(1).isWord("QUOTE")
                        || peek(1).isWord("QUOTES"))) {
            return false;
        }
        Token next = peek(1);
        if (next.type() == TokenType.OP || next.type() == TokenType.LPAREN) {
            return false;
        }
        if (next.type() == TokenType.WORD
                && userClasses.containsKey(next.text().toUpperCase(Locale.ROOT))) {
            return false;
        }
        return next.type() != TokenType.WORD
                || (!next.text().equals("IS")
                        && !next.text().equals("NOT")
                        && !next.text().equals("EQUAL")
                        && !next.text().equals("EQUALS")
                        && !next.text().equals("GREATER")
                        && !next.text().equals("LESS")
                        && !next.text().equals("THEN")
                        && !next.text().equals("OF")
                        && !next.text().equals("IN")
                        && !next.text().equals("NUMERIC")
                        && !next.text().equals("NUMERIC-EDITED")
                        && !next.text().equals("ALPHABETIC")
                        && !next.text().equals("ALPHABETIC-LOWER")
                        && !next.text().equals("ALPHABETIC-UPPER")
                        && !next.text().equals("ALL")
                        && !next.text().equals("POSITIVE")
                        && !next.text().equals("NEGATIVE")
                        && !next.text().equals("ZERO"));
    }

    private Ast.Expression parseExpression() {
        Ast.Expression left = parseTerm();
        while (check(TokenType.OP)
                && (peek().text().equals("+") || peek().text().equals("-"))) {
            if ((subscriptDepth > 0 && isSignedSubscriptStart())
                    || (functionArgumentMode && isSignedSubscriptStart())) {
                break;
            }
            char operator = advance().text().charAt(0);
            Ast.Expression right = parseTerm();
            left = new Ast.Binary(operator, left, right);
        }
        return left;
    }

    private boolean isAnotherFunctionArgument() {
        if (check(TokenType.RPAREN) || check(TokenType.EOF)
                || check(TokenType.PERIOD)) {
            return false;
        }
        if (check(TokenType.STRING) || check(TokenType.NUMBER)) {
            return true;
        }
        if (check(TokenType.OP)
                && (peek().text().equals("+") || peek().text().equals("-"))
                && peek(1).type() == TokenType.NUMBER) {
            return true;
        }
        if (check(TokenType.WORD)) {
            String word = peek().text().toUpperCase(Locale.ROOT);
            return !word.equals("LEADING") && !word.equals("TRAILING")
                    && !isStatementStart();
        }
        return false;
    }

    private boolean isSignedSubscriptStart() {
        Token operator = peek();
        Token next = peek(1);
        return next.type() == TokenType.NUMBER
                && next.line() == operator.line()
                && next.column() == operator.column() + 1;
    }

    private Ast.Expression parseTerm() {
        Ast.Expression left = parsePower();
        while (check(TokenType.OP)
                && (peek().text().equals("*") || peek().text().equals("/"))) {
            char operator = advance().text().charAt(0);
            Ast.Expression right = parsePower();
            left = new Ast.Binary(operator, left, right);
        }
        return left;
    }

    private Ast.Expression parsePower() {
        Ast.Expression left = parseFactor();
        if (check(TokenType.OP) && peek().text().equals("**")) {
            advance();
            Ast.Expression right = parsePower();
            left = new Ast.Binary('^', left, right);
        }
        return left;
    }

    private Ast.Expression parseFactor() {
        if (check(TokenType.OP)
                && (peek().text().equals("+") || peek().text().equals("-"))) {
            char sign = advance().text().charAt(0);
            Ast.Expression operand = parseFactor();
            if (sign == '+') {
                return operand;
            }
            return new Ast.Binary('-',
                    new Ast.Value(new Ast.NumericLiteral(BigDecimal.ZERO)), operand);
        }
        if (match(TokenType.LPAREN)) {
            Ast.Expression expression = parseExpression();
            expect(TokenType.RPAREN);
            return expression;
        }
        return new Ast.Value(parseOperand());
    }

    private Ast.Operand parseOperand() {
        Token token = advance();
        return switch (token.type()) {
            case STRING -> new Ast.StringLiteral(token.text());
            case NUMBER -> new Ast.NumericLiteral(
                    numericConstant(token.text()), normalizeNumber(token.text()));
            case OP -> {
                if ((token.text().equals("-") || token.text().equals("+"))
                        && check(TokenType.NUMBER)) {
                    String normalized = normalizeNumber(advance().text());
                    BigDecimal value = new BigDecimal(normalized);
                    yield new Ast.NumericLiteral(
                            token.text().equals("-") ? value.negate() : value,
                            (token.text().equals("-") ? "-" : "+") + normalized);
                }
                throw new CompilerException(
                        "Expected a COBOL operand", token.line(), token.column());
            }
            case WORD -> {
                String name = token.text().toUpperCase(Locale.ROOT);
                if (name.equals("LENGTH")
                        && (matchWord("OF") || matchWord("IN"))) {
                    yield new Ast.FunctionCall(
                            "LENGTH-OF", List.of(parseOperand()));
                }
                if (name.equals("ALL")) {
                    if (check(TokenType.STRING) || check(TokenType.NUMBER)) {
                        Token literal = advance();
                        yield new Ast.AllLiteral(literal.text());
                    }
                    if (check(TokenType.WORD)) {
                        String figurative = switch (peek().text()) {
                            case "ZERO", "ZEROS", "ZEROES" -> "0";
                            case "SPACE", "SPACES" -> " ";
                            case "HIGH-VALUE", "HIGH-VALUES" -> "\uFFFD";
                            case "LOW-VALUE", "LOW-VALUES" -> "\u0000";
                            case "QUOTE", "QUOTES" -> "\"";
                            default -> null;
                        };
                        if (figurative != null) {
                            advance();
                            yield new Ast.AllLiteral(figurative);
                        }
                    }
                }
                if (name.equals("FUNCTION")) {
                    String function = expect(TokenType.WORD).text();
                    List<Ast.Operand> arguments = new ArrayList<>();
                    if (match(TokenType.LPAREN)) {
                        if (!check(TokenType.RPAREN)) {
                            do {
                                boolean savedMode = functionArgumentMode;
                                functionArgumentMode = true;
                                Ast.Expression parsed;
                                try {
                                    parsed = parseExpression();
                                } finally {
                                    functionArgumentMode = savedMode;
                                }
                                arguments.add(parsed instanceof Ast.Value value
                                        ? value.operand()
                                        : new Ast.ArithmeticOperand(parsed));
                            } while (match(TokenType.COMMA)
                                    || isAnotherFunctionArgument());
                            if (arguments.size() == 1
                                    && (checkWord("LEADING") || checkWord("TRAILING"))) {
                                arguments.add(new Ast.StringLiteral(advance().text()));
                            }
                        }
                        expect(TokenType.RPAREN);
                    }
                    yield new Ast.FunctionCall(function, arguments);
                }
                if (name.equals("DFHRESP")) {
                    expect(TokenType.LPAREN);
                    String condition = expect(TokenType.WORD).text();
                    expect(TokenType.RPAREN);
                    var cicsCondition =
                            com.github.naofum.jcobol.runtime.cics.CicsCondition
                                    .fromName(condition);
                    if (cicsCondition == null) {
                        throw new CompilerException(
                                "Unsupported DFHRESP condition: " + condition,
                                token.line(), token.column());
                    }
                    yield new Ast.NumericLiteral(
                            java.math.BigDecimal.valueOf(cicsCondition.resp()),
                            Integer.toString(cicsCondition.resp()));
                }
                if (name.equals("LOW-VALUE") || name.equals("LOW-VALUES")) {
                    yield new Ast.SpecialLiteral(Ast.SpecialKind.LOW_VALUE);
                }
                if (name.equals("HIGH-VALUE") || name.equals("HIGH-VALUES")) {
                    yield new Ast.SpecialLiteral(Ast.SpecialKind.HIGH_VALUE);
                }
                if (name.equals("QUOTE") || name.equals("QUOTES")) {
                    yield new Ast.SpecialLiteral(Ast.SpecialKind.QUOTE);
                }
                if (name.equals("SPACE") || name.equals("SPACES")) {
                    yield new Ast.StringLiteral(" ");
                }
                if (name.equals("ZERO") || name.equals("ZEROS") || name.equals("ZEROES")) {
                    yield Ast.NumericLiteral.zero();
                }
                List<String> qualifiers = parseQualifiers();
                if (match(TokenType.LPAREN)) {
                    yield parseOptionalSlice(
                            parseSubscriptOrReference(name, qualifiers));
                }
                yield new Ast.Field(name, qualifiers);
            }
            default -> throw new CompilerException(
                    "Expected a COBOL operand", token.line(), token.column());
        };
    }

    private boolean isStatementStart() {
        return check(TokenType.WORD) && STATEMENT_STARTERS.contains(peek().text());
    }

    private boolean isBlockTerminator() {
        return check(TokenType.WORD)
                && (peek().text().equals("ELSE")
                        || peek().text().equals("END-IF")
                        || peek().text().equals("END-READ")
                        || peek().text().equals("END-STRING")
                        || peek().text().equals("END-UNSTRING")
                        || peek().text().equals("END-INSPECT")
                        || peek().text().equals("END-PERFORM")
                        || peek().text().equals("END-EVALUATE")
                        || peek().text().equals("END-WRITE")
                        || peek().text().equals("END-START")
                        || peek().text().equals("END-REWRITE")
                        || peek().text().equals("END-DELETE")
                        || peek().text().equals("END-SEARCH")
                        || peek().text().equals("END-CALL")
                        || peek().text().equals("END-RETURN")
                        || peek().text().equals("END-ADD")
                        || peek().text().equals("END-SUBTRACT")
                        || peek().text().equals("END-MULTIPLY")
                        || peek().text().equals("END-DIVIDE")
                        || peek().text().equals("END-COMPUTE")
                        || peek().text().equals("NOT")
                        || peek().text().equals("WHEN"));
    }

    private void skipUntilPeriod() {
        while (!check(TokenType.PERIOD) && !check(TokenType.EOF)) {
            advance();
        }
        match(TokenType.PERIOD);
    }

    private void skipUntilWord(String... words) {
        while (!check(TokenType.EOF)) {
            for (String word : words) {
                if (checkWord(word)) {
                    return;
                }
            }
            advance();
        }
    }

    private void skipPeriods() {
        while (match(TokenType.PERIOD)) {
            // skip
        }
    }

    private Token peek() {
        return peek(0);
    }

    private Token peek(int offset) {
        int index = Math.min(position + offset, tokens.size() - 1);
        return tokens.get(Math.max(index, 0));
    }

    private Token previous() {
        return tokens.get(Math.max(0, position - 1));
    }

    private Token advance() {
        return tokens.get(position++);
    }

    private boolean check(TokenType type) {
        return peek().type() == type;
    }

    private boolean checkNext(TokenType type) {
        return position + 1 < tokens.size() && tokens.get(position + 1).type() == type;
    }

    private boolean checkWord(String word) {
        return peek().isWord(word);
    }

    private boolean match(TokenType type) {
        if (check(type)) {
            advance();
            return true;
        }
        return false;
    }

    private boolean matchWord(String word) {
        if (checkWord(word)) {
            advance();
            return true;
        }
        return false;
    }

    private Token expect(TokenType type) {
        if (!check(type)) {
            throw error("Expected " + type + " but found '" + peek().text() + "'");
        }
        return advance();
    }

    private Token expectWord(String word) {
        if (!checkWord(word)) {
            throw error("Expected '" + word + "' but found '" + peek().text() + "'");
        }
        return advance();
    }

    private CompilerException error(String message) {
        Token token = peek();
        return new CompilerException(message, token.line(), token.column());
    }
}
