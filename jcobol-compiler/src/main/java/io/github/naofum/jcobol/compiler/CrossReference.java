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
package io.github.naofum.jcobol.compiler;

import io.github.naofum.jcobol.compiler.ast.Ast;

import java.io.IOException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Data-item, paragraph, file, and CALL cross-reference.
 *
 * @param programId the PROGRAM-ID
 * @param entries the entries, sorted by kind and then by name
 */
public record CrossReference(
        String programId,
        List<Entry> entries) {

    /**
     * One defined or referenced name.
     *
     * @param kind the kind: {@code DATA}, {@code PARAGRAPH}, {@code FILE}, or {@code PROGRAM}
     * @param name the name
     * @param sourceFile the file containing the definition; empty when {@code null} or unknown
     * @param definitionLine the definition line, or {@code 0} if unknown
     * @param references the references to the name
     */
    public record Entry(
            String kind,
            String name,
            String sourceFile,
            int definitionLine,
            List<Reference> references) {

        /** Creates an entry, replacing a {@code null} file with an empty string and copying the references. */
        public Entry {
            sourceFile = sourceFile == null ? "" : sourceFile;
            references = List.copyOf(references);
        }
    }

    /**
     * One reference to a name.
     *
     * @param sourceFile the file containing the reference, or empty if unknown
     * @param line the source line, or {@code 0} if unknown
     * @param paragraph the paragraph containing the reference
     * @param usage how the name is used, such as {@code READ}, {@code WRITE}, {@code UPDATE},
     *     {@code CALL}, {@code REF}, or a file operation like {@code OPEN}
     */
    public record Reference(
            String sourceFile,
            int line,
            String paragraph,
            String usage) {
    }

    private static final Set<String> SPECIAL_NAMES = Set.of(
            "RETURN-CODE", "NUMBER-OF-CALL-PARAMETERS", "LINAGE-COUNTER",
            "LINE-COUNTER", "PAGE-COUNTER", "TALLY", "DEBUG-LINE",
            "DEBUG-NAME", "DEBUG-CONTENTS", "DEBUG-SUB-1", "DEBUG-SUB-2",
            "DEBUG-SUB-3", "SQLCODE", "SQLSTATE", "SQLERRMC", "SQLERRD",
            "SQLWARN0", "SQLWARN1", "SQLWARN2", "SQLWARN3", "SQLWARN4",
            "SQLWARN5", "SQLWARN6", "SQLWARN7", "SQLWARN8", "SQLWARN9",
            "SQLWARNA", "EIBRESP", "EIBRESP2", "EIBCALEN", "EIBTRNID",
            "EIBUSER", "EIBTASKN");

    /** Creates a cross-reference with an immutable copy of the entries. */
    public CrossReference {
        entries = List.copyOf(entries);
    }

    /**
     * Builds the cross-reference for an analyzed program.
     *
     * @param program the analyzed program
     * @return the cross-reference
     */
    public static CrossReference build(Ast.Program program) {
        Map<String, EntryBuilder> data = new LinkedHashMap<>();
        Map<String, EntryBuilder> paragraphs = new LinkedHashMap<>();
        Map<String, EntryBuilder> files = new LinkedHashMap<>();
        Map<String, EntryBuilder> programs = new LinkedHashMap<>();

        for (Ast.DataItem item : program.dataItems()) {
            if (SPECIAL_NAMES.contains(item.name().toUpperCase(Locale.ROOT))
                    || item.name().startsWith("FILLER_")) {
                continue;
            }
            data.putIfAbsent(item.name().toUpperCase(Locale.ROOT),
                    new EntryBuilder("DATA", item.name(),
                            item.sourceFile(), item.line()));
        }
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            Ast.SourceLocation location = null;
            for (Ast.Statement statement : paragraph.statements()) {
                location = program.statementLocation(statement);
                if (location != null) {
                    break;
                }
            }
            paragraphs.putIfAbsent(paragraph.name().toUpperCase(Locale.ROOT),
                    new EntryBuilder("PARAGRAPH", paragraph.name(),
                            location == null ? "" : location.file(),
                            location == null ? 0 : location.line()));
        }
        for (Ast.FileDefinition file : program.files()) {
            files.putIfAbsent(file.name().toUpperCase(Locale.ROOT),
                    new EntryBuilder("FILE", file.name(),
                            file.sourceFile(), file.line()));
        }

        Collector collector = new Collector(
                program, data, paragraphs, files, programs);
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            for (Ast.Statement statement : paragraph.statements()) {
                collector.visit(statement, paragraph.name());
            }
        }

        List<EntryBuilder> all = new ArrayList<>();
        all.addAll(data.values());
        all.addAll(paragraphs.values());
        all.addAll(files.values());
        all.addAll(programs.values());
        all.sort((left, right) -> {
            int kind = left.kind.compareTo(right.kind);
            return kind != 0 ? kind
                    : left.name.compareToIgnoreCase(right.name);
        });
        List<Entry> result = new ArrayList<>();
        for (EntryBuilder builder : all) {
            result.add(builder.build());
        }
        return new CrossReference(program.programId(), result);
    }

    /**
     * Returns this cross-reference as plain text.
     *
     * @return the text report
     */
    public String toText() {
        StringBuilder text = new StringBuilder();
        text.append("CROSS REFERENCE\n");
        text.append("PROGRAM-ID: ").append(programId).append('\n');
        text.append(String.format("%-8s %-30s %-8s %s%n",
                "KIND", "NAME", "DEFINED", "REFERENCES"));
        for (Entry entry : entries) {
            text.append(String.format("%-8s %-30s %-8s",
                    entry.kind(), entry.name(),
                    entry.definitionLine() <= 0
                            ? "-" : String.format("%06d", entry.definitionLine())));
            if (entry.references().isEmpty()) {
                text.append('\n');
                continue;
            }
            boolean first = true;
            for (Reference reference : entry.references()) {
                if (!first) {
                    text.append(String.format("%-48s", ""));
                }
                first = false;
                text.append(String.format("%06d %-8s %-20s %s%n",
                        reference.line(),
                        reference.usage(),
                        reference.paragraph(),
                        reference.sourceFile().isBlank()
                                ? "" : "[" + reference.sourceFile() + "]"));
            }
        }
        return text.toString();
    }

    /**
     * Returns this cross-reference as a standalone HTML document.
     *
     * @return the HTML report
     */
    public String toHtml() {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n<html lang=\"ja\">\n<head>\n")
                .append("<meta charset=\"UTF-8\">\n")
                .append("<title>JCOBOL Cross Reference: ")
                .append(Html.escape(programId)).append("</title>\n")
                .append("<style>body{font-family:Consolas,monospace;margin:1.5em;}")
                .append("table{border-collapse:collapse;margin:0.5em 0 1em;}")
                .append("th,td{border:1px solid #ccc;padding:3px 6px;text-align:left;vertical-align:top;}")
                .append("th{background:#eee;}tr:nth-child(even){background:#fafafa;}")
                .append("</style>\n</head>\n<body>\n");
        html.append("<h1>JCOBOL Cross Reference: ")
                .append(Html.escape(programId)).append("</h1>\n");
        html.append("<table><tr><th>Kind</th><th>Name</th><th>Defined</th>")
                .append("<th>References</th></tr>\n");
        for (Entry entry : entries) {
            html.append("<tr><td>").append(Html.escape(entry.kind()))
                    .append("</td><td>").append(Html.escape(entry.name()))
                    .append("</td><td>")
                    .append(entry.definitionLine() <= 0
                            ? "-" : String.format("%06d", entry.definitionLine()))
                    .append("</td><td>");
            for (Reference reference : entry.references()) {
                html.append(String.format("%06d", reference.line()))
                        .append(' ').append(Html.escape(reference.usage()))
                        .append(' ').append(Html.escape(reference.paragraph()));
                if (!reference.sourceFile().isBlank()) {
                    html.append(" <span class=\"file\">[")
                            .append(Html.escape(reference.sourceFile()))
                            .append("]</span>");
                }
                html.append("<br>");
            }
            html.append("</td></tr>\n");
        }
        html.append("</table>\n</body>\n</html>\n");
        return html.toString();
    }

    /**
     * Writes this cross-reference as UTF-8 text, creating parent directories as needed.
     *
     * @param path the output file
     * @throws IOException if the file cannot be written
     */
    public void write(Path path) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, toText(), StandardCharsets.UTF_8);
    }

    private static final class EntryBuilder {
        private final String kind;
        private final String name;
        private final String sourceFile;
        private final int definitionLine;
        private final Set<Reference> references = new LinkedHashSet<>();

        private EntryBuilder(
                String kind, String name, String sourceFile, int definitionLine) {
            this.kind = kind;
            this.name = name;
            this.sourceFile = sourceFile;
            this.definitionLine = definitionLine;
        }

        private void add(
                String sourceFile, int line, String paragraph, String usage) {
            references.add(new Reference(
                    sourceFile == null ? "" : sourceFile,
                    line, paragraph, usage));
        }

        private Entry build() {
            return new Entry(
                    kind, name, sourceFile, definitionLine,
                    List.copyOf(references));
        }
    }

    private static final class Collector {
        private final Ast.Program program;
        private final Map<String, EntryBuilder> data;
        private final Map<String, EntryBuilder> paragraphs;
        private final Map<String, EntryBuilder> files;
        private final Map<String, EntryBuilder> programs;

        private Collector(
                Ast.Program program,
                Map<String, EntryBuilder> data,
                Map<String, EntryBuilder> paragraphs,
                Map<String, EntryBuilder> files,
                Map<String, EntryBuilder> programs) {
            this.program = program;
            this.data = data;
            this.paragraphs = paragraphs;
            this.files = files;
            this.programs = programs;
        }

        private void visit(Ast.Statement statement, String paragraph) {
            Ast.SourceLocation location = program.statementLocation(statement);
            int line = location == null ? 0 : location.line();
            String file = location == null ? "" : location.file();

            if (statement instanceof Ast.Move move) {
                collect(move.targets(), paragraph, file, line, "WRITE");
                collect(move.source(), paragraph, file, line, "READ");
                return;
            }
            if (statement instanceof Ast.Add add) {
                collect(add.targets(), paragraph, file, line, "UPDATE");
                collect(add.sources(), paragraph, file, line, "READ");
                collect(add.giving(), paragraph, file, line, "WRITE");
                collect(add.givingTargets(), paragraph, file, line, "WRITE");
                return;
            }
            if (statement instanceof Ast.Subtract subtract) {
                collect(subtract.targets(), paragraph, file, line, "UPDATE");
                collect(subtract.sources(), paragraph, file, line, "READ");
                collect(subtract.giving(), paragraph, file, line, "WRITE");
                collect(subtract.givingTargets(), paragraph, file, line, "WRITE");
                return;
            }
            if (statement instanceof Ast.Multiply multiply) {
                collect(multiply.receivers(), paragraph, file, line, "UPDATE");
                collect(multiply.left(), paragraph, file, line, "READ");
                collect(multiply.giving(), paragraph, file, line, "WRITE");
                collect(multiply.givingTargets(), paragraph, file, line, "WRITE");
                return;
            }
            if (statement instanceof Ast.Divide divide) {
                collect(divide.dividend(), paragraph, file, line, "READ");
                collect(divide.divisors(), paragraph, file, line, "READ");
                collect(divide.giving(), paragraph, file, line, "WRITE");
                collect(divide.givingTargets(), paragraph, file, line, "WRITE");
                return;
            }
            if (statement instanceof Ast.Compute compute) {
                collect(compute.target(), paragraph, file, line, "WRITE");
                collect(compute.expression(), paragraph, file, line, "READ");
                return;
            }
            if (statement instanceof Ast.Open open) {
                for (Ast.OpenFile openFile : open.files()) {
                    referenceFile(openFile.file(), paragraph, file, line, "OPEN");
                }
                return;
            }
            if (statement instanceof Ast.Close close) {
                for (String name : close.files()) {
                    referenceFile(name, paragraph, file, line, "CLOSE");
                }
                return;
            }
            if (statement instanceof Ast.Read read) {
                referenceFile(read.file(), paragraph, file, line, "READ");
                referenceData(read.keyField(), paragraph, file, line, "READ");
                collect(read.into(), paragraph, file, line, "WRITE");
                visitAll(read.atEnd(), paragraph);
                visitAll(read.invalidKey(), paragraph);
                visitAll(read.notAtEnd(), paragraph);
                visitAll(read.notInvalidKey(), paragraph);
                return;
            }
            if (statement instanceof Ast.Write write) {
                referenceData(write.record(), paragraph, file, line, "WRITE");
                collect(write.from(), paragraph, file, line, "READ");
                visitAll(write.invalidKey(), paragraph);
                visitAll(write.notInvalidKey(), paragraph);
                visitAll(write.endOfPage(), paragraph);
                visitAll(write.notEndOfPage(), paragraph);
                return;
            }
            if (statement instanceof Ast.Start start) {
                referenceFile(start.file(), paragraph, file, line, "START");
                referenceData(start.keyField(), paragraph, file, line, "READ");
                visitAll(start.invalidKey(), paragraph);
                visitAll(start.notInvalidKey(), paragraph);
                return;
            }
            if (statement instanceof Ast.Rewrite rewrite) {
                referenceData(rewrite.record(), paragraph, file, line, "UPDATE");
                collect(rewrite.from(), paragraph, file, line, "READ");
                visitAll(rewrite.invalidKey(), paragraph);
                visitAll(rewrite.notInvalidKey(), paragraph);
                return;
            }
            if (statement instanceof Ast.Delete delete) {
                referenceFile(delete.file(), paragraph, file, line, "DELETE");
                visitAll(delete.invalidKey(), paragraph);
                visitAll(delete.notInvalidKey(), paragraph);
                return;
            }
            if (statement instanceof Ast.Call call) {
                referenceProgram(call.program(), paragraph, file, line);
                collect(call.using(), paragraph, file, line, "READ");
                collect(call.returning(), paragraph, file, line, "WRITE");
                visitAll(call.onException(), paragraph);
                visitAll(call.notOnException(), paragraph);
                return;
            }

            for (RecordComponent component
                    : statement.getClass().getRecordComponents()) {
                try {
                    collect(component.getAccessor().invoke(statement),
                            paragraph, file, line, "REF");
                } catch (ReflectiveOperationException ignored) {
                    // Tooling-only collection; ignore inaccessible components.
                }
            }
        }

        private void visitAll(List<Ast.Statement> statements, String paragraph) {
            for (Ast.Statement statement : statements) {
                visit(statement, paragraph);
            }
        }

        private void collect(
                Object value, String paragraph, String file, int line,
                String usage) {
            if (value == null) {
                return;
            }
            if (value instanceof Ast.Field field) {
                referenceData(field.name(), paragraph, file, line, usage);
                return;
            }
            if (value instanceof Ast.IndexedField indexed) {
                referenceData(indexed.name(), paragraph, file, line, usage);
                return;
            }
            if (value instanceof Ast.IndexedSlice slice) {
                referenceData(slice.name(), paragraph, file, line, usage);
                return;
            }
            if (value instanceof Ast.ReferenceModification reference) {
                referenceData(reference.name(), paragraph, file, line, usage);
                return;
            }
            if (value instanceof Ast.AllSubscript all) {
                referenceData(all.name(), paragraph, file, line, usage);
                return;
            }
            if (value instanceof
                    io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable host) {
                referenceData(host.name(), paragraph, file, line, usage);
                if (host.indicator() != null) {
                    referenceData(host.indicator(), paragraph, file, line, usage);
                }
                return;
            }
            if (value instanceof
                    io.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable host) {
                referenceData(host.name(), paragraph, file, line, usage);
                return;
            }
            if (value instanceof Ast.Statement statement) {
                visit(statement, paragraph);
                return;
            }
            if (value instanceof List<?> list) {
                for (Object element : list) {
                    collect(element, paragraph, file, line, usage);
                }
                return;
            }
            if (value instanceof String name) {
                referenceParagraph(name, paragraph, file, line);
                return;
            }
            if (value instanceof Record record) {
                for (RecordComponent component
                        : record.getClass().getRecordComponents()) {
                    try {
                        collect(component.getAccessor().invoke(record),
                                paragraph, file, line, usage);
                    } catch (ReflectiveOperationException ignored) {
                        // Tooling-only collection.
                    }
                }
            }
        }

        private void referenceData(
                String name, String paragraph, String file, int line,
                String usage) {
            if (name == null) {
                return;
            }
            EntryBuilder builder = data.get(name.toUpperCase(Locale.ROOT));
            if (builder != null) {
                builder.add(file, line, paragraph, usage);
            }
        }

        private void referenceParagraph(
                String name, String paragraph, String file, int line) {
            if (name == null) {
                return;
            }
            EntryBuilder builder = paragraphs.get(name.toUpperCase(Locale.ROOT));
            if (builder != null) {
                builder.add(file, line, paragraph, "REF");
            }
        }

        private void referenceFile(
                String name, String paragraph, String file, int line,
                String usage) {
            if (name == null) {
                return;
            }
            EntryBuilder builder = files.get(name.toUpperCase(Locale.ROOT));
            if (builder == null) {
                builder = new EntryBuilder("FILE", name, "", 0);
                files.put(name.toUpperCase(Locale.ROOT), builder);
            }
            builder.add(file, line, paragraph, usage);
        }

        private void referenceProgram(
                Ast.Operand operand, String paragraph, String file, int line) {
            String name = null;
            if (operand instanceof Ast.StringLiteral literal) {
                name = literal.value();
            } else if (operand instanceof Ast.Field field) {
                name = field.name();
            }
            if (name == null || name.isBlank()) {
                return;
            }
            EntryBuilder builder = programs.get(name.toUpperCase(Locale.ROOT));
            if (builder == null) {
                builder = new EntryBuilder("PROGRAM", name, "", 0);
                programs.put(name.toUpperCase(Locale.ROOT), builder);
            }
            builder.add(file, line, paragraph, "CALL");
        }
    }
}
