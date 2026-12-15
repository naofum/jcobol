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
import io.github.naofum.jcobol.compiler.source.SourceLine;
import io.github.naofum.jcobol.runtime.Picture;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal text listing with source, data map, and procedure summary.
 *
 * @param programId the PROGRAM-ID
 * @param sourceFile the COBOL source file, or {@code null} if unknown
 * @param generatedJava the generated Java source file, or {@code null} if unknown
 * @param sourceLines the source lines after copybook expansion and replacement
 * @param dataItems the data-division map entries
 * @param paragraphs the procedure-division paragraph summary
 */
public record CompilerListing(
        String programId,
        Path sourceFile,
        Path generatedJava,
        List<SourceLine> sourceLines,
        List<DataEntry> dataItems,
        List<ParagraphEntry> paragraphs) {

    /**
     * One data item in the data-division map.
     *
     * @param level the level number
     * @param name the data name
     * @param picture the PICTURE text, or empty if none
     * @param usage the USAGE name, or empty if none
     * @param offset the byte offset of the item
     * @param length the byte length of the item
     * @param occurs the effective OCCURS count
     */
    public record DataEntry(
            int level,
            String name,
            String picture,
            String usage,
            int offset,
            int length,
            int occurs) {
    }

    /**
     * One paragraph in the procedure-division summary.
     *
     * @param name the paragraph name
     * @param section the enclosing section name, or empty if none
     * @param statements the number of statements in the paragraph
     * @param line the source line of the first statement, or {@code 0} if unknown
     */
    public record ParagraphEntry(
            String name,
            String section,
            int statements,
            int line) {
    }

    /** Creates a listing with immutable copies of the lists. */
    public CompilerListing {
        sourceLines = List.copyOf(sourceLines);
        dataItems = List.copyOf(dataItems);
        paragraphs = List.copyOf(paragraphs);
    }

    /**
     * Builds the listing for an analyzed program.
     *
     * @param program the analyzed program
     * @param sourceFile the COBOL source file
     * @param sourceLines the source lines after copybook expansion and replacement
     * @param generatedJava the generated Java source file
     * @return the listing
     */
    public static CompilerListing build(
            Ast.Program program,
            Path sourceFile,
            List<SourceLine> sourceLines,
            Path generatedJava) {
        List<DataEntry> data = new ArrayList<>();
        for (Ast.DataItem item : program.dataItems()) {
            data.add(new DataEntry(
                    item.level(),
                    item.name(),
                    pictureText(item.picture()),
                    item.usage() == null ? "" : item.usage().name(),
                    item.offset(),
                    item.length(),
                    item.effectiveOccurs()));
        }
        List<ParagraphEntry> paragraphEntries = new ArrayList<>();
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            int line = 0;
            for (Ast.Statement statement : paragraph.statements()) {
                Ast.SourceLocation location = program.statementLocation(statement);
                if (location != null) {
                    line = location.line();
                    break;
                }
            }
            paragraphEntries.add(new ParagraphEntry(
                    paragraph.name(),
                    paragraph.section() == null ? "" : paragraph.section(),
                    paragraph.statements().size(),
                    line));
        }
        return new CompilerListing(
                program.programId(),
                sourceFile,
                generatedJava,
                sourceLines,
                data,
                paragraphEntries);
    }

    /**
     * Returns this listing as plain text.
     *
     * @return the text listing
     */
    public String toText() {
        StringBuilder text = new StringBuilder();
        text.append("JCOBOL LISTING\n");
        text.append("PROGRAM-ID: ").append(programId).append('\n');
        if (sourceFile != null) {
            text.append("SOURCE:     ").append(sourceFile).append('\n');
        }
        if (generatedJava != null) {
            text.append("GENERATED:  ").append(generatedJava).append('\n');
        }
        text.append('\n').append("SOURCE LISTING\n");
        for (SourceLine line : sourceLines) {
            text.append(String.format("%06d", line.lineNumber())).append(' ');
            if (line.sourceFile() != null) {
                text.append('[').append(line.sourceFile()).append("] ");
            }
            text.append(line.text()).append('\n');
        }
        text.append('\n').append("DATA DIVISION MAP\n");
        text.append(String.format("%-8s %-7s %-5s %-30s %-12s %-8s %s%n",
                "OFFSET", "LENGTH", "LEVEL", "NAME", "PICTURE", "USAGE", "OCCURS"));
        for (DataEntry entry : dataItems) {
            text.append(String.format("%-8d %-7d %-5d %-30s %-12s %-8s %d%n",
                    entry.offset(), entry.length(), entry.level(),
                    entry.name(), entry.picture(), entry.usage(),
                    entry.occurs()));
        }
        text.append('\n').append("PROCEDURE DIVISION\n");
        text.append(String.format("%-30s %-20s %-10s %s%n",
                "PARAGRAPH", "SECTION", "STATEMENTS", "LINE"));
        for (ParagraphEntry paragraph : paragraphs) {
            text.append(String.format("%-30s %-20s %-10d %d%n",
                    paragraph.name(), paragraph.section(),
                    paragraph.statements(), paragraph.line()));
        }
        return text.toString();
    }

    /**
     * Returns this listing as a standalone HTML document.
     *
     * @return the HTML listing
     */
    public String toHtml() {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n<html lang=\"ja\">\n<head>\n")
                .append("<meta charset=\"UTF-8\">\n")
                .append("<title>JCOBOL Listing: ")
                .append(Html.escape(programId)).append("</title>\n")
                .append("<style>body{font-family:Consolas,monospace;margin:1.5em;}")
                .append("table{border-collapse:collapse;margin:0.5em 0 1em;}")
                .append("th,td{border:1px solid #ccc;padding:3px 6px;text-align:left;}")
                .append("th{background:#eee;}pre{background:#f7f7f7;padding:0.8em;overflow:auto;}")
                .append("h1,h2{margin-top:1.2em;}</style>\n</head>\n<body>\n");
        html.append("<h1>JCOBOL Listing: ")
                .append(Html.escape(programId)).append("</h1>\n");
        html.append("<table>\n");
        appendMeta(html, "PROGRAM-ID", programId);
        if (sourceFile != null) {
            appendMeta(html, "SOURCE", sourceFile.toString());
        }
        if (generatedJava != null) {
            appendMeta(html, "GENERATED", generatedJava.toString());
        }
        html.append("</table>\n");

        html.append("<h2>Source Listing</h2>\n<pre>\n");
        for (SourceLine line : sourceLines) {
            html.append(String.format("%06d ", line.lineNumber()));
            if (line.sourceFile() != null) {
                html.append('[').append(Html.escape(line.sourceFile())).append("] ");
            }
            html.append(Html.escape(line.text())).append('\n');
        }
        html.append("</pre>\n");

        html.append("<h2>Data Division Map</h2>\n");
        html.append("<table><tr><th>Offset</th><th>Length</th><th>Level</th>")
                .append("<th>Name</th><th>Picture</th><th>Usage</th><th>Occurs</th></tr>\n");
        for (DataEntry entry : dataItems) {
            html.append("<tr>")
                    .append("<td>").append(entry.offset()).append("</td>")
                    .append("<td>").append(entry.length()).append("</td>")
                    .append("<td>").append(entry.level()).append("</td>")
                    .append("<td>").append(Html.escape(entry.name())).append("</td>")
                    .append("<td>").append(Html.escape(entry.picture())).append("</td>")
                    .append("<td>").append(Html.escape(entry.usage())).append("</td>")
                    .append("<td>").append(entry.occurs()).append("</td>")
                    .append("</tr>\n");
        }
        html.append("</table>\n");

        html.append("<h2>Procedure Division</h2>\n");
        html.append("<table><tr><th>Paragraph</th><th>Section</th>")
                .append("<th>Statements</th><th>Line</th></tr>\n");
        for (ParagraphEntry paragraph : paragraphs) {
            html.append("<tr>")
                    .append("<td>").append(Html.escape(paragraph.name())).append("</td>")
                    .append("<td>").append(Html.escape(paragraph.section())).append("</td>")
                    .append("<td>").append(paragraph.statements()).append("</td>")
                    .append("<td>").append(paragraph.line()).append("</td>")
                    .append("</tr>\n");
        }
        html.append("</table>\n");
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static void appendMeta(
            StringBuilder html, String name, String value) {
        html.append("<tr><th>").append(Html.escape(name))
                .append("</th><td>").append(Html.escape(value))
                .append("</td></tr>\n");
    }

    /**
     * Writes this listing as UTF-8 text, creating parent directories as needed.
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

    private static String pictureText(Picture picture) {
        if (picture == null) {
            return "";
        }
        if (picture.edited()) {
            return picture.editPattern();
        }
        String sign = picture.signed() ? "S" : "";
        String base = switch (picture.kind()) {
            case NUMERIC -> sign + "9(" + picture.digits() + ")";
            case NATIONAL -> "N(" + picture.characterLength() + ")";
            case ALPHANUMERIC -> "X(" + picture.digits() + ")";
        };
        if (picture.kind() == Picture.Kind.NUMERIC && picture.scale() > 0) {
            base += "V9(" + picture.scale() + ")";
        }
        return base;
    }
}
