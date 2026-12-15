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
package io.github.naofum.jcobol.compiler.codegen;

import io.github.naofum.jcobol.compiler.CompilerException;
import io.github.naofum.jcobol.compiler.SourceMap;
import io.github.naofum.jcobol.compiler.ast.Ast;
import io.github.naofum.jcobol.encoding.Cp932FixedNationalCodec;
import io.github.naofum.jcobol.encoding.EncodingContext;
import io.github.naofum.jcobol.runtime.Picture;
import io.github.naofum.jcobol.runtime.Usage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Emits readable Java source for a parsed COBOL program.
 */
public final class JavaEmitter {

    private final Deque<String> sentenceLabels = new ArrayDeque<>();
    private final Set<String> indexNames = new HashSet<>();
    private final Map<String, String> indexVariables = new LinkedHashMap<>();
    private final Map<String, String> sectionStarts = new LinkedHashMap<>();
    private final Map<String, String> sectionEnds = new LinkedHashMap<>();
    private final List<PendingSourceMap> pendingSourceMaps = new ArrayList<>();
    private int callCounter;

    private record PendingSourceMap(
            int offset, Ast.SourceLocation location, String paragraph) {
    }
    private int unstringCounter;
    private String whenCompiled;
    private Ast.Program currentProgram;
    private List<Ast.DataItem> inheritedItems = List.of();
    private List<Ast.FileDefinition> inheritedFiles = List.of();
    private EncodingContext encodingContext;

    private static final String LICENSE_HEADER = """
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
            """;

    public GeneratedSource emit(
            Ast.Program program, Path outputDirectory, EncodingContext encodingContext) {
        return emit(program, outputDirectory, encodingContext, List.of(), List.of());
    }

    public GeneratedSource emit(
            Ast.Program program,
            Path outputDirectory,
            EncodingContext encodingContext,
            List<Ast.DataItem> inheritedItems) {
        return emit(program, outputDirectory, encodingContext, inheritedItems, List.of());
    }

    public GeneratedSource emit(
            Ast.Program program,
            Path outputDirectory,
            EncodingContext encodingContext,
            List<Ast.DataItem> inheritedItems,
            List<Ast.FileDefinition> inheritedFiles) {
        indexNames.clear();
        indexVariables.clear();
        sectionStarts.clear();
        sectionEnds.clear();
        pendingSourceMaps.clear();
        callCounter = 0;
        unstringCounter = 0;
        OffsetDateTime compiledAt = OffsetDateTime.now();
        int offsetSeconds = compiledAt.getOffset().getTotalSeconds();
        int offsetHours = Math.abs(offsetSeconds) / 3600;
        int offsetMinutes = Math.abs(offsetSeconds) % 3600 / 60;
        whenCompiled = compiledAt.format(
                DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%02d", compiledAt.getNano() / 10_000_000)
                + (offsetSeconds < 0 ? "-" : "+")
                + String.format("%02d%02d", offsetHours, offsetMinutes);
        currentProgram = program;
        this.inheritedItems = List.copyOf(inheritedItems);
        this.inheritedFiles = List.copyOf(inheritedFiles);
        this.encodingContext = encodingContext;
        for (Ast.Section section : program.sections()) {
            String key = section.name().toUpperCase(Locale.ROOT);
            sectionStarts.put(key, section.startParagraph());
            sectionEnds.put(key, section.endParagraph());
        }
        for (Ast.DataItem item : program.dataItems()) {
            for (String indexName : item.occursIndexes()) {
                if (indexNames.add(indexName.toUpperCase(Locale.ROOT))) {
                    indexVariables.put(
                            indexName.toUpperCase(Locale.ROOT),
                            "idx_" + sanitize(indexName));
                }
            }
        }
        String className = sanitizeClassName(program.programId());
        StringBuilder source = new StringBuilder();
        source.append(LICENSE_HEADER);
        source.append("package io.github.naofum.jcobol.generated;\n\n");
        source.append("import io.github.naofum.jcobol.runtime.*;\n");
        source.append("import io.github.naofum.jcobol.runtime.cics.*;\n");
        source.append("import java.math.BigDecimal;\n");
        source.append("import java.math.RoundingMode;\n\n");
        source.append("/** Generated from COBOL PROGRAM-ID ").append(program.programId()).append(". */\n");
        source.append("public class ").append(className).append(" extends AbstractCobolProgram {\n\n");
        source.append("    /** JCOBOL version that generated this class; the runtime must be the same version. */\n");
        source.append("    public static final String __JCOBOL_VERSION = ")
                .append(quote(io.github.naofum.jcobol.compiler.JcobolCompiler.VERSION)).append(";\n\n");
        source.append("    static {\n");
        source.append("        CobolVersion.check(__JCOBOL_VERSION, ")
                .append(quote(program.programId())).append(");\n");
        source.append("    }\n\n");

        for (Ast.DataItem item : declaredItems()) {
            if (item.elementary()
                    || item.effectiveOccurs() > 1
                    || !item.tableDimensions().isEmpty()
                    || isConditionTarget(program, item)
                    || isScalarGroup(item)) {
                String type;
                int dimensions = item.tableDimensions().size();
                if (dimensions == 0 && item.effectiveOccurs() > 1) {
                    dimensions = 1;
                }
                type = dimensions == 0
                        ? "CobolField"
                        : dimensions == 1 ? "CobolTableField" : "CobolMultiTableField";
                source.append("    private ")
                        .append(type)
                        .append(" ").append(fieldName(item)).append(";\n");
            }
        }
        for (String indexVariable : indexVariables.values()) {
            source.append("    private int ").append(indexVariable).append(";\n");
        }
        source.append("    private int __declarativeDepth;\n");
        source.append("    private int __currentSegment = -1;\n");
        source.append("    private String __debugEntry = \"START PROGRAM\";\n");
        source.append("    private boolean __debugSectionEntry = true;\n");
        for (Ast.FileDefinition file : allFiles()) {
            source.append("    private String ").append(fileFieldName(file.name()))
                    .append("__mode = \"\";\n");
            source.append("    private boolean ").append(fileFieldName(file.name()))
                    .append("__lastRead;\n");
            source.append("    private boolean ").append(fileFieldName(file.name()))
                    .append("__atEnd;\n");
            if (file.organization() == Ast.Organization.RELATIVE) {
                source.append("    private final CobolRelativeFile ")
                        .append(fileFieldName(file.name()))
                        .append(" = ");
                appendSharedFilePrefix(source, file);
                source.append("new CobolRelativeFile(")
                        .append(file.assignFromEnvironment()
                                ? "CobolRuntime.resolveFileName(" + quote(file.assignPath()) + ")"
                                : quote(file.assignPath()))
                        .append(", ")
                        .append(file.recordLength());
                if (file.varying()) {
                    source.append(", true, ").append(file.varyingMin());
                }
                source.append(")");
                if (file.relativeKey() != null) {
                    Ast.DataItem keyItem = findDataItem(program, file.relativeKey());
                    if (keyItem != null && keyItem.picture().isNumeric()
                            && keyItem.picture().scale() == 0) {
                        int digits = keyItem.picture().digits();
                        long limit = 1;
                        for (int index = 0; index < digits; index++) {
                            limit *= 10;
                        }
                        limit -= 1;
                        if (limit > 0 && limit < Integer.MAX_VALUE) {
                            source.append(".withRelativeKeyLimit(")
                                    .append(limit).append(")");
                        }
                    }
                }
                source.append(file.optional() ? ".asOptional()" : "");
                appendSharedFileSuffix(source, file);
                source.append(";\n");
            } else if (file.organization() == Ast.Organization.INDEXED) {
                source.append("    private final CobolIndexedFile ")
                        .append(fileFieldName(file.name()))
                        .append(" = ");
                appendSharedFilePrefix(source, file);
                source.append("new CobolIndexedFile(")
                        .append(file.assignFromEnvironment()
                                ? "CobolRuntime.resolveFileName(" + quote(file.assignPath()) + ")"
                                : quote(file.assignPath()))
                        .append(", ")
                        .append(file.recordLength())
                        .append(", ")
                        .append(file.keyOffset())
                        .append(", ")
                        .append(file.keyLength());
                for (Ast.AlternateKeyDefinition alternate : file.alternateKeys()) {
                    source.append(", new CobolIndexedFile.AlternateKey(")
                            .append(alternate.offset())
                            .append(", ")
                            .append(alternate.length())
                            .append(", ")
                            .append(alternate.duplicates())
                            .append(")");
                }
                source.append(")")
                        .append(file.optional() ? ".asOptional()" : "");
                appendSharedFileSuffix(source, file);
                source.append(";\n");
            } else {
                source.append("    private final CobolSequentialFile ")
                        .append(fileFieldName(file.name()))
                        .append(" = ");
                appendSharedFilePrefix(source, file);
                source.append("new CobolSequentialFile(")
                        .append(file.assignFromEnvironment()
                                ? "CobolRuntime.resolveFileName(" + quote(file.assignPath()) + ")"
                                : quote(file.assignPath()))
                        .append(", ")
                        .append(file.recordLength())
                        .append(", ")
                        .append(file.organization() == Ast.Organization.LINE_SEQUENTIAL)
                        .append(", ")
                        .append(charsetExpression(encodingContext))
                        .append(", ")
                        .append(file.varying())
                        .append(", ")
                        .append(file.varyingMin())
                        .append(", ")
                        .append(file.varyingMax())
                        .append(")")
                        .append(file.optional() ? ".asOptional()" : "");
                appendSharedFileSuffix(source, file);
                source.append(";\n");
            }
        }
        source.append("    private final java.util.Map<String, String> __alters = ")
                .append("new java.util.HashMap<>();\n");
        source.append("    private boolean __completed;\n");
        source.append("    private int __callParameterCount;\n");
        source.append("    private boolean __reportStarted;\n");
        source.append(
                "    private final java.util.Map<String, SqlRuntime.Cursor> __sqlCursors = "
                        + "new java.util.HashMap<>();\n");
        source.append(
                "    private final java.util.Map<String, SqlRuntime.Dynamic> __sqlDynamic = "
                        + "new java.util.HashMap<>();\n");
        if (!program.sortFiles().isEmpty()) {
            source.append("    private CobolSort.Work __sortWork;\n");
        }
        source.append("\n");

        source.append("    public ").append(className).append("() {\n");
        source.append("        super(").append(program.recordSize()).append(");\n");
        source.append("        __initializeState();\n");
        source.append("    }\n\n");
        source.append("    protected void __initializeState() {\n");
        if (program.collatingSequence().isEmpty()) {
            source.append("        CobolCollating.clear();\n");
        } else {
            source.append("        CobolCollating.install(java.util.List.of(");
            for (int i = 0; i < program.collatingSequence().size(); i++) {
                if (i > 0) {
                    source.append(", ");
                }
                source.append(quote(program.collatingSequence().get(i)));
            }
            source.append("));\n");
        }
        source.append("        record.reset(").append(workingStorageLength(program)).append(");\n");
        for (Ast.DataItem item : declaredItems()) {
            boolean scalarElement = item.elementary() && item.effectiveOccurs() <= 1;
            boolean conditionGroup = !item.elementary()
                    && item.effectiveOccurs() <= 1
                    && (isConditionTarget(program, item) || isScalarGroup(item));
            if (!scalarElement && !conditionGroup) {
                continue;
            }
            source.append("        ").append(fieldName(item)).append(" = ");
            source.append(addExpression(item, encodingContext)).append(";\n");
        }
        for (Ast.DataItem item : declaredItems()) {
            if (item.effectiveOccurs() <= 1) {
                continue;
            }
            source.append("        ").append(fieldName(item)).append(" = ");
            source.append(addExpression(item, encodingContext)).append(";\n");
        }
        for (Ast.DataItem item : program.dataItems()) {
            if (item.elementary()
                    && item.value() != null
                    && item.effectiveOccurs() == 1) {
                source.append("        ").append(valueGuardPrefix(item))
                        .append(initialization(item)).append("\n");
            }
        }
        for (Ast.DataItem item : program.dataItems()) {
            if (item.elementary() || item.value() == null
                    || item.effectiveOccurs() != 1) {
                continue;
            }
            String guard = valueGuardPrefix(item);
            if (!guard.isEmpty()) {
                source.append("        ").append(guard).append("{\n");
            }
            String groupValue = item.value();
            if ("\u0001".equals(groupValue)) {
                groupValue = "0";
            }
            if ("\uFFFF".equals(groupValue)) {
                source.append("        ").append(fieldName(item))
                        .append(".fill((byte) 0xFF);\n");
            } else if ("\u0000".equals(groupValue)) {
                source.append("        ").append(fieldName(item))
                        .append(".fill((byte) 0);\n");
            } else if ("\uFFFE".equals(groupValue)) {
                source.append("        ").append(fieldName(item))
                        .append(".fill((byte) '\"');\n");
            } else if (item.valueAll()) {
                source.append("        ").append(fieldName(item))
                        .append(".setStringRaw(").append(quote(groupValue))
                        .append(".repeat(").append(item.length()).append("));\n");
            } else {
                source.append("        ").append(fieldName(item))
                        .append(".setStringRaw(").append(quote(groupValue))
                        .append(");\n");
            }
            if (!guard.isEmpty()) {
                source.append("        }\n");
            }
        }
        for (Ast.DataItem item : program.dataItems()) {
            if (!item.elementary() || item.value() == null) {
                continue;
            }
            if (item.tableDimensions().size() > 1) {
                emitMultiTableValue(source, item);
                continue;
            }
            int count;
            if (item.occurs() > 1 && item.tableDimensions().isEmpty()) {
                count = item.occurs();
            } else if (item.effectiveOccurs() > 1
                    && item.tableDimensions().size() == 1) {
                count = item.effectiveOccurs();
            } else {
                continue;
            }
            String guard = valueGuardPrefix(item);
            if (!guard.isEmpty()) {
                source.append("        ").append(guard).append("{\n");
            }
            for (int index = 1; index <= count; index++) {
                String target = fieldName(item) + ".at(" + index + ")";
                source.append("        ").append(initialization(target, item)).append("\n");
            }
            if (!guard.isEmpty()) {
                source.append("        }\n");
            }
        }
        source.append("        f_NUMBER_OF_CALL_PARAMETERS.setDecimal(")
                .append("BigDecimal.valueOf(__callParameterCount));\n");
        source.append("    }\n\n");

        int firstIndex = 0;
        for (int i = 0; i < program.paragraphs().size(); i++) {
            if (program.paragraphs().get(i).name().equalsIgnoreCase("MAIN")) {
                firstIndex = i;
                break;
            }
        }
        source.append("    @Override\n");
        source.append("    public void run() {\n");
        source.append("        CobolRuntime.enterProgram(this);\n");
        source.append("        __debugEntry = \"START PROGRAM\";\n");
        source.append("        try {\n");
        if (program.initial()) {
            int workingLength = workingStorageLength(program);
            if (workingLength < program.recordSize()) {
                int linkageLength = program.recordSize() - workingLength;
                source.append("        byte[] __linkage = record.readBytes(")
                        .append(workingLength).append(", ")
                        .append(linkageLength).append(");\n");
                source.append("        __initializeState();\n");
                source.append("        record.writeBytes(")
                        .append(workingLength).append(", ")
                        .append(linkageLength).append(", __linkage);\n");
            } else {
                source.append("        __initializeState();\n");
            }
        }
        source.append("        __execute(").append(firstIndex).append(");\n");
        source.append("        } finally {\n");
        source.append("            CobolRuntime.leaveProgram();\n");
        source.append("        }\n");
        source.append("    }\n\n");
        source.append("    protected void __execute(int __start) {\n");
        source.append("        int __index = __start;\n");
        if (!program.paragraphs().isEmpty()) {
            source.append("        try {\n");
            source.append("            while (__index < ").append(program.paragraphs().size()).append(") {\n");
            source.append("                try {\n");
            source.append("                    switch (__index) {\n");
            for (int i = 0; i < program.paragraphs().size(); i++) {
                source.append("                        case ").append(i).append(" -> ")
                        .append(paragraphMethod(program.paragraphs().get(i)))
                        .append("();\n");
            }
            source.append("                        default -> throw new IllegalStateException(")
                    .append("\"Invalid paragraph index: \" + __index);\n");
            source.append("                    }\n");
            source.append("                    __index++;\n");
            source.append("                } catch (CobolGotoException e) {\n");
            source.append("                    __index = switch (e.target()) {\n");
            for (int i = 0; i < program.paragraphs().size(); i++) {
                source.append("                        case ")
                        .append(quote(paragraphKey(program.paragraphs().get(i))))
                        .append(" -> ").append(i).append(";\n");
            }
            for (Ast.Section section : program.sections()) {
                if (hasParagraph(program, section.name())) {
                    continue;
                }
                source.append("                        case ")
                        .append(quote(section.name().toUpperCase(Locale.ROOT)))
                        .append(" -> ").append(procedureStartIndex(program, section.name()))
                        .append(";\n");
            }
            source.append("                        default -> throw new IllegalStateException(")
                    .append("\"Unknown GO TO target: \" + e.target(), e);\n");
            source.append("                    };\n");
            source.append("                } catch (CobolExitSectionException e) {\n");
            source.append("                    __index = switch (e.section()) {\n");
            for (Ast.Section section : program.sections()) {
                source.append("                        case ").append(quote(section.name()))
                        .append(" -> ").append(procedureEndIndex(program, section.name()) + 1)
                        .append(";\n");
            }
            source.append("                        default -> __index + 1;\n");
            source.append("                    };\n");
            source.append("                } catch (CobolExitPerformException")
                    .append(" | CobolExitPerformCycleException e) {\n");
            source.append("                    __index++;\n");
            source.append("                }\n");
            source.append("            }\n");
            source.append("        } catch (CobolStopRunException e) {\n");
            source.append("            // STOP RUN\n");
            source.append("        }\n");
        }
        source.append("        __completed = true;\n");
        source.append("    }\n\n");
        if (!program.paragraphs().isEmpty()) {
            source.append("    protected int __paragraphIndex(String name) {\n");
            source.append("        return switch (name.toUpperCase(java.util.Locale.ROOT)) {\n");
            for (int i = 0; i < program.paragraphs().size(); i++) {
                source.append("            case ")
                        .append(quote(paragraphKey(program.paragraphs().get(i))))
                        .append(" -> ").append(i).append(";\n");
            }
            for (Ast.Section section : program.sections()) {
                if (hasParagraph(program, section.name())) {
                    continue;
                }
                source.append("            case ")
                        .append(quote(section.name().toUpperCase(Locale.ROOT)))
                        .append(" -> ").append(procedureStartIndex(program, section.name()))
                        .append(";\n");
            }
            source.append("            default -> -1;\n");
            source.append("        };\n");
            source.append("    }\n\n");
            source.append("    /**\n");
            source.append("     * Runs the paragraphs of PERFORM from..to. GO TO inside the range stays\n");
            source.append("     * inside it; a GO TO outside the range leaves the PERFORM.\n");
            source.append("     */\n");
            source.append("    protected void __performRange(int __from, int __to) {\n");
            source.append("        int __index = __from;\n");
            source.append("        try {\n");
            source.append("            while (__index <= __to) {\n");
            source.append("                try {\n");
            source.append("                    switch (__index) {\n");
            for (int i = 0; i < program.paragraphs().size(); i++) {
                source.append("                        case ").append(i).append(" -> ")
                        .append(paragraphMethod(program.paragraphs().get(i)))
                        .append("();\n");
            }
            source.append("                        default -> throw new IllegalStateException(")
                    .append("\"Invalid paragraph index: \" + __index);\n");
            source.append("                    }\n");
            source.append("                    __index++;\n");
            source.append("                } catch (CobolGotoException e) {\n");
            source.append("                    int __target = __paragraphIndex(e.target());\n");
            source.append("                    if (__target < __from || __target > __to) {\n");
            source.append("                        throw e;\n");
            source.append("                    }\n");
            source.append("                    __index = __target;\n");
            source.append("                }\n");
            source.append("            }\n");
            source.append("        } catch (CobolExitPerformException")
                    .append(" | CobolExitPerformCycleException")
                    .append(" | CobolExitSectionException e) {\n");
            source.append("            // EXIT PERFORM / EXIT SECTION ends the performed range\n");
            source.append("        }\n");
            source.append("    }\n\n");
            source.append("    /**\n");
            source.append("     * Runs a PERFORM THRU whose THRU paragraph physically precedes the\n");
            source.append("     * start paragraph. Execution begins at __from and returns after the\n");
            source.append("     * __to paragraph has been executed.\n");
            source.append("     */\n");
            source.append("    protected void __performRangeReversed(int __from, int __to) {\n");
            source.append("        int __index = __from;\n");
            source.append("        try {\n");
            source.append("            while (true) {\n");
            source.append("                try {\n");
            source.append("                    switch (__index) {\n");
            for (int i = 0; i < program.paragraphs().size(); i++) {
                source.append("                        case ").append(i).append(" -> ")
                        .append(paragraphMethod(program.paragraphs().get(i)))
                        .append("();\n");
            }
            source.append("                        default -> throw new IllegalStateException(")
                    .append("\"Invalid paragraph index: \" + __index);\n");
            source.append("                    }\n");
            source.append("                    if (__index == __to) {\n");
            source.append("                        break;\n");
            source.append("                    }\n");
            source.append("                    __index++;\n");
            source.append("                    if (__index >= ")
                    .append(program.paragraphs().size()).append(") {\n");
            source.append("                        break;\n");
            source.append("                    }\n");
            source.append("                } catch (CobolGotoException e) {\n");
            source.append("                    int __target = __paragraphIndex(e.target());\n");
            source.append("                    if (__target < 0) {\n");
            source.append("                        throw new IllegalStateException(")
                    .append("\"Unknown GO TO target: \" + e.target(), e);\n");
            source.append("                    }\n");
            source.append("                    __index = __target;\n");
            source.append("                }\n");
            source.append("            }\n");
            source.append("        } catch (CobolExitPerformException")
                    .append(" | CobolExitPerformCycleException")
                    .append(" | CobolExitSectionException e) {\n");
            source.append("            // EXIT PERFORM / EXIT SECTION ends the performed range\n");
            source.append("        }\n");
            source.append("    }\n\n");
        }
        source.append("    protected void __setCallParameterCount(int count) {\n");
        source.append("        __callParameterCount = count;\n");
        source.append("        f_NUMBER_OF_CALL_PARAMETERS.setDecimal(BigDecimal.valueOf(count));\n");
        source.append("    }\n\n");

        List<Ast.DataItem> callParameters = program.linkageItems();
        if (!program.procedureUsing().isEmpty()) {
            callParameters = new ArrayList<>();
            for (String parameter : program.procedureUsing()) {
                callParameters.add(findDataItem(program, parameter));
            }
        }
        if (!callParameters.isEmpty() || program.procedureReturning() != null) {
            source.append("    @Override\n");
            source.append("    public void run(CobolCall __call) {\n");
            source.append("        f_NUMBER_OF_CALL_PARAMETERS.setDecimal(")
                    .append("BigDecimal.valueOf(__call.argumentCount()));\n");
            for (int i = 0; i < callParameters.size(); i++) {
                Ast.DataItem item = callParameters.get(i);
                source.append("        if (__call.argumentCount() > ").append(i).append(") {\n");
                source.append("            record.writeBytes(")
                        .append(item.offset()).append(", ")
                        .append(item.length()).append(", ")
                        .append("__call.argument(").append(i).append(").bytes());\n");
                source.append("        }\n");
            }
            source.append("        run();\n");
            for (int i = 0; i < callParameters.size(); i++) {
                Ast.DataItem item = callParameters.get(i);
                source.append("        if (__call.argumentCount() > ").append(i).append(") {\n");
                source.append("            __call.argument(").append(i).append(").setBytes(")
                        .append("record.readBytes(").append(item.offset()).append(", ")
                        .append(item.length()).append("));\n");
                source.append("        }\n");
            }
            if (program.procedureReturning() != null) {
                Ast.DataItem item = findDataItem(program, program.procedureReturning());
                source.append("        if (__call.returnValue() == null) {\n");
                source.append("            __call.setReturnValue(record.readBytes(")
                        .append(item.offset()).append(", ")
                        .append(item.length()).append("));\n");
                source.append("        }\n");
            }
            source.append("    }\n\n");
        }

        source.append("    private void __goTo(String paragraph, String target, boolean sectionEntry) {\n");
        source.append("        __debugEntry = \"\";\n");
        source.append("        __debugSectionEntry = sectionEntry;\n");
        source.append("        throw new CobolGotoException(__alters.getOrDefault(")
                .append("paragraph.toUpperCase(java.util.Locale.ROOT), target));\n");
        source.append("    }\n\n");

        source.append("    private void __runParagraph(int __index) {\n");
        source.append("        switch (__index) {\n");
        for (int i = 0; i < program.paragraphs().size(); i++) {
            source.append("            case ").append(i).append(" -> ")
                    .append(paragraphMethod(program.paragraphs().get(i))).append("();\n");
        }
        source.append("            default -> throw new IllegalStateException(")
                .append("\"Invalid paragraph index: \" + __index);\n");
        source.append("        }\n");
        source.append("    }\n\n");

        boolean hasReturnCode = false;
        for (Ast.DataItem item : program.dataItems()) {
            if (item.name().equalsIgnoreCase("RETURN-CODE")) {
                hasReturnCode = true;
                break;
            }
        }
        if (hasReturnCode) {
            source.append("    @Override\n");
            source.append("    public int returnCode() {\n");
            source.append("        return (int) f_RETURN_CODE.getLong();\n");
            source.append("    }\n\n");
        }

        for (Ast.Paragraph paragraph : program.paragraphs()) {
            source.append("    private void ").append(paragraphMethod(paragraph)).append("() {\n");
            emitSegmentReset(source, program, paragraph);
            emitDebugEntry(source, program, paragraph);
            source.append("        try {\n");
            emitParagraphStatements(
                    source, program, paragraphKey(paragraph), paragraph.statements(), 3);
            source.append("        } catch (CobolExitParagraphException e) {\n");
            source.append("            // EXIT PARAGRAPH\n");
            source.append("        }\n");
            if (hasDebugging(program)) {
                source.append("        __debugEntry = \"FALL THROUGH\";\n");
                source.append("        __debugSectionEntry = ")
                        .append(nextSectionDiffers(program, paragraph)).append(";\n");
            }
            source.append("    }\n\n");
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            for (Ast.Paragraph paragraph : declarative.paragraphs()) {
                source.append("    private void ").append(paragraphMethod(paragraph))
                        .append("() {\n");
                source.append("        try {\n");
                emitParagraphStatements(
                        source, program, paragraphKey(paragraph), paragraph.statements(), 3);
                source.append("        } catch (CobolExitParagraphException e) {\n");
                source.append("            // EXIT PARAGRAPH\n");
                source.append("        }\n");
                source.append("    }\n\n");
            }
        }

        emitDebugProcedureMethod(source, program);
        emitDebugReferenceMethod(source, program);

        if (!allFiles().isEmpty()) {
            source.append("    @Override\n");
            source.append("    public void close() {\n");
            for (Ast.FileDefinition file : allFiles()) {
                source.append("        ").append(fileFieldName(file.name()))
                        .append(file.organization() == Ast.Organization.INDEXED
                                ? ".close(__completed);\n" : ".close();\n");
            }
            source.append("    }\n\n");
        }

        if (!program.declaratives().isEmpty()) {
            emitGlobalDeclarativeOverride(source, program);
        }

        source.append("    public static void main(String[] args) {\n");
        source.append("        CobolRuntime.setCommandLine(args);\n");
        source.append("        new ").append(className).append("().run();\n");
        source.append("    }\n");
        source.append("}\n");

        try {
            Files.createDirectories(outputDirectory);
            Path javaFile = outputDirectory.resolve(className + ".java");
            String sourceText = source.toString();
            Files.writeString(javaFile, sourceText, StandardCharsets.UTF_8);
            List<EntryPointSource> entryPoints =
                    emitEntryPointSources(program, className, outputDirectory);
            List<Path> additionalFiles = entryPoints.stream()
                    .map(EntryPointSource::javaFile)
                    .toList();
            String qualifiedName = "io.github.naofum.jcobol.generated." + className;
            List<String> classNames = new ArrayList<>();
            classNames.add(qualifiedName);
            for (EntryPointSource entryPoint : entryPoints) {
                classNames.add("io.github.naofum.jcobol.generated."
                        + entryPoint.className());
            }
            return new GeneratedSource(
                    qualifiedName, javaFile, sourceText, additionalFiles,
                    buildSourceMap(program, sourceText, javaFile), classNames);
        } catch (IOException e) {
            throw new CompilerException("Cannot write generated Java source", e);
        }
    }

    private SourceMap buildSourceMap(
            Ast.Program program, String sourceText, Path javaFile) {
        List<SourceMap.Entry> entries = new ArrayList<>();
        int line = 1;
        int lineStart = 0;
        int scanned = 0;
        for (PendingSourceMap pending : pendingSourceMaps) {
            int offset = Math.min(pending.offset(), sourceText.length());
            while (scanned < offset) {
                if (sourceText.charAt(scanned) == '\n') {
                    line++;
                    lineStart = scanned + 1;
                }
                scanned++;
            }
            Ast.SourceLocation location = pending.location();
            entries.add(new SourceMap.Entry(
                    line,
                    offset - lineStart + 1,
                    location.file(),
                    location.line(),
                    location.column(),
                    pending.paragraph()));
        }
        return new SourceMap(
                program.programId(), javaFile, entries);
    }

    private List<EntryPointSource> emitEntryPointSources(
            Ast.Program program, String mainClass, Path outputDirectory)
            throws IOException {
        List<EntryPointSource> files = new ArrayList<>();
        Set<String> written = new HashSet<>();
        for (Ast.EntryPoint entry : program.entryPoints()) {
            String entryClass = sanitizeClassName(entry.name());
            if (entryClass.equals(mainClass) || !written.add(entryClass)) {
                continue;
            }
            int entryIndex = paragraphIndex(program, entry.paragraph());
            StringBuilder wrapper = new StringBuilder(LICENSE_HEADER);
            wrapper.append("package io.github.naofum.jcobol.generated;\n\n");
            wrapper.append("import io.github.naofum.jcobol.runtime.*;\n");
            wrapper.append("import java.math.BigDecimal;\n\n");
            wrapper.append("public final class ").append(entryClass)
                    .append(" extends ").append(mainClass).append(" {\n\n");
            wrapper.append("    @Override\n");
            wrapper.append("    public void run() {\n");
            if (program.initial()) {
                int workingLength = workingStorageLength(program);
                if (workingLength < program.recordSize()) {
                    int linkageLength = program.recordSize() - workingLength;
                    wrapper.append("        byte[] __linkage = record.readBytes(")
                            .append(workingLength).append(", ")
                            .append(linkageLength).append(");\n");
                    wrapper.append("        __initializeState();\n");
                    wrapper.append("        record.writeBytes(")
                            .append(workingLength).append(", ")
                            .append(linkageLength).append(", __linkage);\n");
                } else {
                    wrapper.append("        __initializeState();\n");
                }
            }
            wrapper.append("        __execute(").append(entryIndex).append(");\n");
            wrapper.append("    }\n\n");
            wrapper.append("    @Override\n");
            wrapper.append("    public void run(CobolCall __call) {\n");
            wrapper.append("        __setCallParameterCount(__call.argumentCount());\n");
            for (int i = 0; i < entry.using().size(); i++) {
                Ast.DataItem item = findField(entry.using().get(i), List.of());
                wrapper.append("        if (__call.argumentCount() > ").append(i)
                        .append(") {\n");
                wrapper.append("            record.writeBytes(").append(item.offset())
                        .append(", ").append(item.length())
                        .append(", __call.argument(").append(i).append(").bytes());\n");
                wrapper.append("        }\n");
            }
            wrapper.append("        run();\n");
            for (int i = 0; i < entry.using().size(); i++) {
                Ast.DataItem item = findField(entry.using().get(i), List.of());
                wrapper.append("        if (__call.argumentCount() > ").append(i)
                        .append(") {\n");
                wrapper.append("            __call.argument(").append(i)
                        .append(").setBytes(record.readBytes(").append(item.offset())
                        .append(", ").append(item.length()).append("));\n");
                wrapper.append("        }\n");
            }
            wrapper.append("    }\n");
            wrapper.append("}\n");
            Path file = outputDirectory.resolve(entryClass + ".java");
            Files.writeString(file, wrapper.toString(), StandardCharsets.UTF_8);
            files.add(new EntryPointSource(entryClass, file));
        }
        return files;
    }

    private record EntryPointSource(String className, Path javaFile) {
    }

    private static boolean nextSectionDiffers(
            Ast.Program program, Ast.Paragraph paragraph) {
        List<Ast.Paragraph> paragraphs = program.paragraphs();
        for (int index = 0; index < paragraphs.size(); index++) {
            if (paragraphs.get(index) != paragraph) {
                continue;
            }
            if (index + 1 >= paragraphs.size()) {
                return false;
            }
            String current = paragraph.section() == null
                    ? "" : paragraph.section();
            String next = paragraphs.get(index + 1).section() == null
                    ? "" : paragraphs.get(index + 1).section();
            return !current.equalsIgnoreCase(next);
        }
        return false;
    }

    private static boolean isSectionTarget(
            Ast.Program program, String reference) {
        for (Ast.Section section : program.sections()) {
            if (section.name().equalsIgnoreCase(reference)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasDebugging(Ast.Program program) {
        if (!program.debuggingMode()) {
            return false;
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            if (declarative.debugging() && !declarative.paragraphs().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void emitDebugEntry(
            StringBuilder source, Ast.Program program, Ast.Paragraph paragraph) {
        if (!hasDebugging(program)) {
            return;
        }
        String contents = "__debugEntry";
        boolean sectionEntry = false;
        if (paragraph.section() != null) {
            boolean named = false;
            boolean wildcard = false;
            for (Ast.Declarative declarative : program.declaratives()) {
                if (!declarative.debugging()) {
                    continue;
                }
                if (declarative.allProcedures()) {
                    wildcard = true;
                }
                for (String procedure : declarative.procedures()) {
                    if (procedure.equalsIgnoreCase(paragraph.section())) {
                        named = true;
                    }
                }
            }
            if (named || wildcard) {
                for (Ast.Section section : program.sections()) {
                    if (section.name().equalsIgnoreCase(paragraph.section())
                            && section.startParagraph()
                                    .equalsIgnoreCase(paragraph.name())) {
                        sectionEntry = true;
                        break;
                    }
                }
            }
        }
        if (sectionEntry) {
            source.append("        if (__debugSectionEntry) {\n");
            source.append("            __debugProcedure(")
                    .append(quote(paragraph.section().toUpperCase(Locale.ROOT)))
                    .append(", ").append(contents).append(");\n");
            source.append("        }\n");
        }
        source.append("        __debugProcedure(")
                .append(quote(paragraph.name().toUpperCase(Locale.ROOT)))
                .append(", ").append(contents).append(");\n");
    }

    private void emitDebugProcedureMethod(
            StringBuilder source, Ast.Program program) {
        if (!hasDebugging(program)) {
            return;
        }
        source.append("    private void __debugProcedure(String __name, String __entry) {\n");
        source.append("        if (!CobolRuntime.debuggingEnabled()) {\n");
        source.append("            return;\n");
        source.append("        }\n");
        source.append("        String __contents = __entry == null ? \"\" : __entry;\n");
        for (Ast.Declarative declarative : program.declaratives()) {
            if (!declarative.debugging() || declarative.paragraphs().isEmpty()) {
                continue;
            }
            if (declarative.allProcedures()) {
                source.append("        {\n");
            } else {
                StringBuilder condition = new StringBuilder();
                for (String procedure : declarative.procedures()) {
                    if (condition.length() > 0) {
                        condition.append(" || ");
                    }
                    condition.append("__name.equals(")
                            .append(quote(procedure.toUpperCase(Locale.ROOT)))
                            .append(")");
                }
                for (String reference : declarative.references()) {
                    if (condition.length() > 0) {
                        condition.append(" || ");
                    }
                    condition.append("__name.equals(")
                            .append(quote(reference.toUpperCase(Locale.ROOT)))
                            .append(")");
                }
                source.append("        if (")
                        .append(condition.length() == 0 ? "false" : condition)
                        .append(") {\n");
            }
            source.append("            f_DEBUG_LINE.setDecimal(BigDecimal.ZERO);\n");
            source.append("            f_DEBUG_NAME.setString(__name);\n");
            source.append("            f_DEBUG_CONTENTS.setString(__contents);\n");
            emitDeclarativeBody(source, "            ", program, declarative);
            source.append("            return;\n");
            source.append("        }\n");
        }
        source.append("    }\n\n");
        source.append("    private String __debugTarget(String __paragraph) {\n");
        source.append("        String __target = __alters.get(__paragraph);\n");
        source.append("        if (__target == null) {\n");
        source.append("            return \"\";\n");
        source.append("        }\n");
        source.append("        int __slash = __target.lastIndexOf('/');\n");
        source.append("        return __slash >= 0 ? __target.substring(__slash + 1) : __target;\n");
        source.append("    }\n\n");
    }

    private boolean debugNamesRecord(Ast.Program program, String record) {
        if (!hasDebugging(program)) {
            return false;
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            if (!declarative.debugging()) {
                continue;
            }
            for (String procedure : declarative.procedures()) {
                if (procedure.equalsIgnoreCase(record)) {
                    return true;
                }
            }
            for (String reference : declarative.references()) {
                if (reference.equalsIgnoreCase(record)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void emitExecCics(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String paragraphName,
            Ast.ExecCics execCics) {
        io.github.naofum.jcobol.compiler.cics.CicsStatement statement =
                execCics.statement();
        var kind = statement.kind();
        if (kind == io.github.naofum.jcobol.compiler.cics.CicsStatement.Kind.HANDLE_CONDITION) {
            emitCicsHandlers(source, prefix, program, statement);
            return;
        }
        if (kind == io.github.naofum.jcobol.compiler.cics.CicsStatement.Kind.HANDLE_ABEND) {
            source.append(prefix).append("CicsRuntime.handleAbend(")
                    .append(cicsName(program, statement.name()))
                    .append(");\n");
            return;
        }
        if (kind == io.github.naofum.jcobol.compiler.cics.CicsStatement.Kind.RETURN) {
            source.append(prefix).append("CicsRuntime.returnTransaction(")
                    .append(cicsName(program, statement.name()))
                    .append(", ")
                    .append(statement.commarea() == null
                            ? "null"
                            : cicsDataArea(program, statement.commarea()))
                    .append(");\n");
            return;
        }
        if (kind == io.github.naofum.jcobol.compiler.cics.CicsStatement.Kind.ABEND) {
            source.append(prefix).append("CicsRuntime.abend(")
                    .append(cicsName(program, statement.name()))
                    .append(");\n");
            return;
        }
        String result = "__cics" + callCounter++;
        source.append(prefix).append("CicsResult ").append(result)
                .append(" = ").append(cicsCall(program, statement))
                .append(";\n");
        Ast.DataItem eibResp = findDataItemOrNull(program, "EIBRESP");
        if (eibResp != null) {
            source.append(prefix).append(fieldName(eibResp))
                    .append(".setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".resp()));\n");
        }
        Ast.DataItem eibResp2 = findDataItemOrNull(program, "EIBRESP2");
        if (eibResp2 != null) {
            source.append(prefix).append(fieldName(eibResp2))
                    .append(".setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".resp2()));\n");
        }
        if (statement.resp() != null) {
            source.append(prefix)
                    .append(cicsDataArea(program, statement.resp()))
                    .append(".setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".resp()));\n");
        }
        if (statement.resp2() != null) {
            source.append(prefix)
                    .append(cicsDataArea(program, statement.resp2()))
                    .append(".setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".resp2()));\n");
        }
        if (!statement.noHandle()
                && statement.resp() == null
                && statement.resp2() == null) {
            source.append(prefix).append("if (").append(result)
                    .append(".resp() != 0) {\n");
            source.append(prefix)
                    .append("    CicsRuntime.Handler __cicsHandler = ")
                    .append("CicsRuntime.handle(").append(result)
                    .append(".resp());\n");
            source.append(prefix)
                    .append("    if (__cicsHandler != null) {\n");
            source.append(prefix)
                    .append("        __goTo(").append(quote(paragraphName))
                    .append(", __cicsHandler.paragraphKey(), ")
                    .append("__cicsHandler.section());\n");
            source.append(prefix).append("    } else {\n");
            source.append(prefix)
                    .append("        CicsRuntime.abend(")
                    .append("CicsRuntime.conditionName(")
                    .append(result).append(".resp()));\n");
            source.append(prefix).append("    }\n");
            source.append(prefix).append("}\n");
        }
    }

    private String cicsCall(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement statement) {
        var kind = statement.kind();
        return switch (kind) {
            case WEB_RECEIVE -> "CicsRuntime.webReceive("
                    + cicsDataArea(program, statement.target()) + ")";
            case WEB_SEND -> {
                StringBuilder call = new StringBuilder("CicsRuntime.webSend(")
                        .append(cicsDataArea(program, statement.source()));
                if (statement.statusCode() != null
                        || statement.statusText() != null) {
                    call.append(", ")
                            .append(cicsStatusCode(program, statement.statusCode()))
                            .append(", ")
                            .append(cicsStatusText(program, statement.statusText()));
                }
                yield call.append(')').toString();
            }
            case WEB_READ_HEADER -> "CicsRuntime.webReadHeader("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.target()) + ")";
            case WEB_WRITE_HEADER -> "CicsRuntime.webWriteHeader("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.source()) + ")";
            case GET_CONTAINER -> "CicsRuntime.getContainer("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.target()) + ")";
            case PUT_CONTAINER -> "CicsRuntime.putContainer("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.source()) + ")";
            case DELETE_CONTAINER -> "CicsRuntime.deleteContainer("
                    + cicsName(program, statement.name()) + ")";
            case WRITEQ_TS -> "CicsRuntime.writeQueue("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.source()) + ", "
                    + cicsItem(program,
                            statement.queueOptions().item()) + ", "
                    + statement.queueOptions().rewrite() + ", "
                    + cicsOptionalDataArea(program,
                            statement.queueOptions().numItems()) + ")";
            case READQ_TS -> "CicsRuntime.readQueue("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.target()) + ", "
                    + cicsItem(program,
                            statement.queueOptions().item()) + ", "
                    + statement.queueOptions().next() + ", "
                    + cicsOptionalDataArea(program,
                            statement.queueOptions().numItems()) + ")";
            case DELETEQ_TS -> "CicsRuntime.deleteQueue("
                    + cicsName(program, statement.name()) + ")";
            case ASSIGN -> "CicsRuntime.assign("
                    + cicsName(program, statement.name()) + ", "
                    + cicsDataArea(program, statement.target()) + ")";
            case LINK -> "CicsRuntime.link("
                    + cicsName(program, statement.name()) + ", "
                    + cicsCommarea(program, statement) + ")";
            case XCTL -> "CicsRuntime.xctl("
                    + cicsName(program, statement.name()) + ", "
                    + cicsCommarea(program, statement) + ")";
            case SYNCPOINT -> "CicsRuntime.syncpoint(false)";
            case SYNCPOINT_ROLLBACK -> "CicsRuntime.syncpoint(true)";
            default -> throw new CompilerException(
                    "Unsupported EXEC CICS command: " + kind);
        };
    }

    private String cicsCommarea(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement statement) {
        return statement.commarea() == null
                ? "null"
                : cicsDataArea(program, statement.commarea());
    }

    private String cicsItem(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement.Value value) {
        if (value == null) {
            return "null";
        }
        if (value.literal()) {
            try {
                return Integer.toString(Integer.parseInt(value.text()));
            } catch (NumberFormatException e) {
                throw new CompilerException(
                        "EXEC CICS ITEM must be numeric: " + value.text());
            }
        }
        String name = value.text().startsWith(":")
                ? value.text().substring(1) : value.text();
        var host = io.github.naofum.jcobol.compiler.cics.CicsStatement
                .HostVariable.parse(name);
        return "(int) " + fieldName(
                findField(host.name(), host.qualifiers())) + ".getLong()";
    }

    private String cicsOptionalDataArea(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable host) {
        return host == null ? "null" : cicsDataArea(program, host);
    }

    private void emitCicsHandlers(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement statement) {
        source.append(prefix).append("{\n");
        source.append(prefix)
                .append("    java.util.Map<Integer, CicsRuntime.Handler> ")
                .append("__cicsHandlers = new java.util.LinkedHashMap<>();\n");
        for (var entry : statement.conditions().entrySet()) {
            io.github.naofum.jcobol.runtime.cics.CicsCondition condition =
                    io.github.naofum.jcobol.runtime.cics.CicsCondition
                            .fromName(entry.getKey());
            if (condition == null) {
                throw new CompilerException(
                        "Unsupported EXEC CICS condition: " + entry.getKey());
            }
            String target = entry.getValue();
            source.append(prefix).append("    __cicsHandlers.put(")
                    .append(condition.resp())
                    .append(", new CicsRuntime.Handler(")
                    .append(quote(paragraphKey(program, target))).append(", ")
                    .append(isSectionTarget(program, target))
                    .append("));\n");
        }
        source.append(prefix)
                .append("    CicsRuntime.handleCondition(__cicsHandlers);\n");
        source.append(prefix).append("}\n");
    }

    private String cicsName(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement.Value value) {
        if (value == null) {
            return "null";
        }
        if (value.literal()) {
            return quote(value.text());
        }
        String name = value.text().startsWith(":")
                ? value.text().substring(1) : value.text();
        var host = io.github.naofum.jcobol.compiler.cics.CicsStatement
                .HostVariable.parse(name);
        Ast.DataItem item = findField(host.name(), host.qualifiers());
        return fieldName(item) + ".getString().stripTrailing()";
    }

    private String cicsDataArea(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable host) {
        return fieldName(findField(host.name(), host.qualifiers()));
    }

    private String cicsStatusCode(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement.Value value) {
        if (value == null) {
            return "null";
        }
        if (value.literal()) {
            try {
                return Integer.toString(Integer.parseInt(value.text()));
            } catch (NumberFormatException e) {
                throw new CompilerException(
                        "EXEC CICS STATUSCODE must be numeric: "
                                + value.text());
            }
        }
        String name = value.text().startsWith(":")
                ? value.text().substring(1) : value.text();
        var host = io.github.naofum.jcobol.compiler.cics.CicsStatement
                .HostVariable.parse(name);
        return "(int) " + fieldName(
                findField(host.name(), host.qualifiers())) + ".getLong()";
    }

    private String cicsStatusText(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.cics.CicsStatement.Value value) {
        return cicsName(program, value);
    }

    private void emitExecSql(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String paragraphName,
            Ast.ExecSql execSql) {
        var statement = execSql.statement();
        var kind = statement.kind();
        if (kind == io.github.naofum.jcobol.compiler.sql.SqlStatement.Kind.CURSOR_DECLARE
                || kind == io.github.naofum.jcobol.compiler.sql.SqlStatement.Kind.DECLARE_SECTION) {
            return;
        }
        String result = "__sql" + callCounter++;
        switch (kind) {
            case COMMIT -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = SqlRuntime.commit();\n");
            case ROLLBACK -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = SqlRuntime.rollback();\n");
            case SELECT -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = SqlRuntime.query(")
                    .append(quote(statement.sql())).append(", ")
                    .append(sqlParameters(program, statement.parameters()))
                    .append(");\n");
            case SET -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = SqlRuntime.query(")
                    .append(quote("SELECT " + statement.sql())).append(", ")
                    .append(sqlParameters(program, statement.parameters()))
                    .append(");\n");
            case CURSOR_OPEN -> {
                var declaration = findSqlCursor(program, statement.name());
                if (declaration == null) {
                    throw new CompilerException(
                            "Unknown SQL cursor: " + statement.name());
                }
                if (declaration.statement().dynamicCursor()) {
                    source.append(prefix).append("SqlRuntime.Result ")
                            .append(result).append(" = ")
                            .append(sqlCursor(statement.name()))
                            .append(".openDynamic(")
                            .append(sqlDynamic(
                                    declaration.statement().referencedStatement()))
                            .append(", ")
                            .append(sqlParameters(program, statement.parameters()))
                            .append(");\n");
                } else {
                    var binds = statement.parameters().isEmpty()
                            ? declaration.statement().parameters()
                            : statement.parameters();
                    source.append(prefix).append("SqlRuntime.Result ")
                            .append(result).append(" = ")
                            .append(sqlCursor(statement.name())).append(".open(")
                            .append(quote(declaration.statement().sql())).append(", ")
                            .append(sqlParameters(program, binds)).append(");\n");
                }
            }
            case FETCH -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = ")
                    .append(sqlCursor(statement.name())).append(".fetch();\n");
            case CURSOR_CLOSE -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = ")
                    .append(sqlCursor(statement.name())).append(".close();\n");
            case PREPARE -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = ")
                    .append(sqlDynamic(statement.name())).append(".prepare(")
                    .append(statement.parameters().isEmpty()
                            ? quote(statement.sql())
                            : sqlHostString(program, statement.parameters().get(0)))
                    .append(");\n");
            case EXECUTE -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = ")
                    .append(sqlDynamic(statement.name())).append(".execute(")
                    .append(sqlParameters(program, statement.parameters()))
                    .append(");\n");
            case EXECUTE_IMMEDIATE -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = SqlRuntime.executeImmediate(")
                    .append(statement.parameters().isEmpty()
                            ? quote(statement.sql())
                            : sqlHostString(program, statement.parameters().get(0)))
                    .append(");\n");
            default -> source.append(prefix).append("SqlRuntime.Result ")
                    .append(result).append(" = SqlRuntime.update(")
                    .append(quote(statement.sql())).append(", ")
                    .append(sqlParameters(program, statement.parameters()))
                    .append(");\n");
        }
        emitSqlStatus(source, prefix, program, result, statement);
        emitSqlWhenever(source, prefix, program, paragraphName, result,
                execSql.whenever());
        if (statement.targets().isEmpty()) {
            return;
        }
        source.append(prefix).append("try {\n");
        emitSqlTargets(source, prefix + "    ", program, result, statement.targets());
        source.append(prefix)
                .append("} catch (io.github.naofum.jcobol.encoding.CharacterConversionException")
                .append(" __conversion) {\n");
        source.append(prefix).append("    ").append(result)
                .append(" = SqlRuntime.conversionError(__conversion);\n");
        emitSqlStatus(source, prefix + "    ", program, result, statement);
        emitSqlWhenever(source, prefix + "    ", program, paragraphName, result,
                execSql.whenever());
        source.append(prefix).append("}\n");
    }

    private void emitSqlWhenever(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String paragraphName,
            String result,
            io.github.naofum.jcobol.compiler.sql.SqlWhenever whenever) {
        if (whenever == null
                || (whenever.error().kind()
                        == io.github.naofum.jcobol.compiler.sql.SqlWhenever.WheneverAction.Kind.CONTINUE
                    && whenever.notFound().kind()
                        == io.github.naofum.jcobol.compiler.sql.SqlWhenever.WheneverAction.Kind.CONTINUE
                    && whenever.warning().kind()
                        == io.github.naofum.jcobol.compiler.sql.SqlWhenever.WheneverAction.Kind.CONTINUE)) {
            return;
        }
        source.append(prefix).append("if (").append(result)
                .append(".sqlCode() < 0) {\n");
        emitSqlAction(source, prefix + "    ", program, paragraphName,
                whenever.error());
        source.append(prefix).append("} else if (").append(result)
                .append(".sqlCode() == 100) {\n");
        emitSqlAction(source, prefix + "    ", program, paragraphName,
                whenever.notFound());
        source.append(prefix).append("} else if (").append(result)
                .append(".sqlCode() > 0) {\n");
        emitSqlAction(source, prefix + "    ", program, paragraphName,
                whenever.warning());
        source.append(prefix).append("}\n");
    }

    private void emitSqlAction(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String paragraphName,
            io.github.naofum.jcobol.compiler.sql.SqlWhenever.WheneverAction action) {
        if (action == null) {
            return;
        }
        switch (action.kind()) {
            case CONTINUE -> {
            }
            case STOP -> source.append(prefix).append("CobolRuntime.stopRun();\n");
            case GOTO -> source.append(prefix).append("__goTo(")
                    .append(quote(paragraphName)).append(", ")
                    .append(quote(paragraphKey(program, action.target())))
                    .append(", ")
                    .append(isSectionTarget(program, action.target()))
                    .append(");\n");
            case PERFORM -> {
                int from = procedureStartIndex(program, action.target());
                int end = procedureEndIndex(program, action.target());
                source.append(prefix).append("try {\n");
                source.append(prefix).append("    __performRange(")
                        .append(from).append(", ").append(end).append(");\n");
                source.append(prefix)
                        .append("} catch (CobolExitPerformException")
                        .append(" | CobolExitPerformCycleException")
                        .append(" | CobolExitSectionException e) {\n");
                source.append(prefix).append("    // EXIT PERFORM / EXIT SECTION\n");
                source.append(prefix).append("}\n");
                source.append(prefix).append("__currentSegment = ")
                        .append(segmentForParagraphKey(program, paragraphName))
                        .append(";\n");
            }
        }
    }

    private void emitSqlTargets(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String result,
            List<io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable> targets) {
        source.append(prefix).append("if (").append(result).append(".hasRow()) {\n");
        source.append(prefix).append("    Object[] __row").append(result)
                .append(" = ").append(result).append(".firstRow();\n");
        source.append(prefix).append("    boolean[] __null").append(result)
                .append(" = ").append(result).append(".firstNulls();\n");
        for (int index = 0; index < targets.size(); index++) {
            var host = targets.get(index);
            String reference = sqlReference(program, host);
            source.append(prefix).append("    ").append(reference)
                    .append(".setObject(__row").append(result)
                    .append("[").append(index).append("]);\n");
            Ast.DataItem item = sqlField(program, host);
            Ast.DataItem sqlWarn1 = findDataItemOrNull(program, "SQLWARN1");
            if (sqlWarn1 != null && item.picture() != null
                    && (item.picture().isAlphanumeric()
                            || item.picture().isNational())) {
                source.append(prefix).append("    if (__row").append(result)
                        .append("[").append(index)
                        .append("] instanceof CharSequence && __row")
                        .append(result).append("[").append(index)
                        .append("].toString().length() > ")
                        .append(reference).append(".getString().length()) {\n");
                source.append(prefix).append("        ")
                        .append(fieldName(sqlWarn1))
                        .append(".setString(\"W\");\n");
                Ast.DataItem sqlWarn0 = findDataItemOrNull(program, "SQLWARN0");
                if (sqlWarn0 != null) {
                    source.append(prefix).append("        ")
                            .append(fieldName(sqlWarn0))
                            .append(".setString(\"W\");\n");
                }
                source.append(prefix).append("    }\n");
            }
            if (host.indicator() != null) {
                Ast.DataItem indicator = sqlField(program, host.indicator());
                source.append(prefix).append("    ").append(fieldName(indicator))
                        .append(".setDecimal(BigDecimal.valueOf(__null")
                        .append(result).append("[").append(index)
                        .append("] ? -1 : 0));\n");
            }
        }
        source.append(prefix).append("}\n");
    }

    private static String sqlCursor(String name) {
        return "__sqlCursors.computeIfAbsent(" + quote(name)
                + ", __k -> new SqlRuntime.Cursor())";
    }

    private static String sqlDynamic(String name) {
        return "__sqlDynamic.computeIfAbsent(" + quote(name)
                + ", __k -> new SqlRuntime.Dynamic())";
    }

    private Ast.ExecSql findSqlCursor(Ast.Program program, String name) {
        for (Ast.ExecSql declaration : program.sqlDeclarations()) {
            if (declaration.statement().name() != null
                    && declaration.statement().name().equalsIgnoreCase(name)) {
                return declaration;
            }
        }
        return null;
    }

    private String sqlHostString(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable host) {
        return sqlReference(program, host) + ".getString()";
    }

    private String sqlParameters(
            Ast.Program program,
            List<io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable> hosts) {
        StringBuilder parameters = new StringBuilder("new Object[] {");
        for (int index = 0; index < hosts.size(); index++) {
            if (index > 0) {
                parameters.append(", ");
            }
            parameters.append(sqlParameter(program, hosts.get(index)));
        }
        return parameters.append("}").toString();
    }

    private String sqlParameter(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable host) {
        Ast.DataItem item = sqlField(program, host);
        String reference = sqlReference(program, host);
        String value = item.picture() != null && item.picture().isNumeric()
                ? reference + ".getDecimal()"
                : reference + ".getString()";
        if (host.indicator() == null) {
            return value;
        }
        Ast.DataItem indicator = sqlField(program, host.indicator());
        return "SqlRuntime.parameter(" + fieldName(indicator)
                + ".getLong(), " + value + ")";
    }

    private String sqlReference(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable host) {
        Ast.DataItem item = sqlField(program, host);
        StringBuilder reference = new StringBuilder(fieldName(item));
        if (host.hasSubscript()) {
            reference.append(".at(");
            boolean first = true;
            for (io.github.naofum.jcobol.compiler.sql.SqlHostExpression.Expression
                    expression : io.github.naofum.jcobol.compiler.sql.SqlHostExpression
                            .parse(host.subscript())) {
                if (!first) {
                    reference.append(", ");
                }
                first = false;
                reference.append(sqlSubscriptCode(program, expression));
            }
            reference.append(')');
        }
        return reference.toString();
    }

    private String sqlSubscriptCode(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.sql.SqlHostExpression.Expression expression) {
        if (expression
                instanceof io.github.naofum.jcobol.compiler.sql.SqlHostExpression.Literal
                        literal) {
            return Long.toString(literal.value());
        }
        if (expression instanceof
                io.github.naofum.jcobol.compiler.sql.SqlHostExpression.Field field) {
            String indexVariable = indexVariables.get(
                    field.name().toUpperCase(Locale.ROOT));
            if (indexVariable != null) {
                return indexVariable;
            }
            return "(int) " + fieldName(
                    findField(field.name(), field.qualifiers())) + ".getLong()";
        }
        if (expression instanceof
                io.github.naofum.jcobol.compiler.sql.SqlHostExpression.Binary binary) {
            return "(" + sqlSubscriptCode(program, binary.left())
                    + " " + binary.operator() + " "
                    + sqlSubscriptCode(program, binary.right()) + ")";
        }
        throw new CompilerException(
                "Unsupported SQL host variable subscript: " + expression);
    }

    private Ast.DataItem sqlField(
            Ast.Program program,
            io.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable host) {
        return findField(host.unqualifiedName(), host.qualifiers());
    }

    private Ast.DataItem sqlField(Ast.Program program, String name) {
        String normalized = name.replace(" IN ", " OF ");
        String[] parts = normalized.split(" OF ");
        List<String> qualifiers = parts.length <= 1
                ? List.of()
                : java.util.Arrays.asList(parts).subList(1, parts.length);
        return findField(parts[0], qualifiers);
    }

    private void emitSqlStatus(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String result,
            io.github.naofum.jcobol.compiler.sql.SqlStatement statement) {
        Ast.DataItem sqlCode = findDataItemOrNull(program, "SQLCODE");
        if (sqlCode != null) {
            source.append(prefix).append(fieldName(sqlCode))
                    .append(".setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".sqlCode()));\n");
        }
        Ast.DataItem sqlState = findDataItemOrNull(program, "SQLSTATE");
        if (sqlState != null) {
            source.append(prefix).append(fieldName(sqlState))
                    .append(".setString(").append(result).append(".sqlState());\n");
        }
        Ast.DataItem sqlMessage = findDataItemOrNull(program, "SQLERRMC");
        if (sqlMessage != null) {
            source.append(prefix).append(fieldName(sqlMessage))
                    .append(".setString(").append(result).append(".message());\n");
        }
        Ast.DataItem sqlErrd = findDataItemOrNull(program, "SQLERRD");
        if (sqlErrd != null && sqlErrd.effectiveOccurs() > 1) {
            source.append(prefix).append("for (int __sqlErrd = 1; __sqlErrd <= ")
                    .append(sqlErrd.effectiveOccurs()).append("; __sqlErrd++) {\n");
            source.append(prefix).append("    ").append(fieldName(sqlErrd))
                    .append(".at(__sqlErrd).setDecimal(BigDecimal.ZERO);\n");
            source.append(prefix).append("}\n");
            source.append(prefix).append(fieldName(sqlErrd))
                    .append(".at(1).setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".generatedKey()));\n");
            source.append(prefix).append(fieldName(sqlErrd))
                    .append(".at(3).setDecimal(BigDecimal.valueOf(")
                    .append(result).append(".hasRow() ? 1 : ")
                    .append(result).append(".updateCount()));\n");
        }
        Ast.DataItem sqlCab = findDataItemOrNull(program, "SQLCABC");
        if (sqlCab != null) {
            source.append(prefix).append(fieldName(sqlCab))
                    .append(".setDecimal(BigDecimal.valueOf(136));\n");
        }
        Ast.DataItem sqlWarn1 = findDataItemOrNull(program, "SQLWARN1");
        if (sqlWarn1 != null) {
            source.append(prefix).append(fieldName(sqlWarn1))
                    .append(".setString(\" \");\n");
        }
        Ast.DataItem sqlWarn3 = findDataItemOrNull(program, "SQLWARN3");
        if (sqlWarn3 != null) {
            if (statement.targets().isEmpty()) {
                source.append(prefix).append(fieldName(sqlWarn3))
                        .append(".setString(\" \");\n");
            } else {
                source.append(prefix).append(fieldName(sqlWarn3))
                        .append(".setString(").append(result)
                        .append(".hasRow() && ")
                        .append(result).append(".firstRow().length != ")
                        .append(statement.targets().size())
                        .append(" ? \"W\" : \" \");\n");
            }
        }
        Ast.DataItem sqlWarn4 = findDataItemOrNull(program, "SQLWARN4");
        if (sqlWarn4 != null) {
            String missingWhere;
            if (statement.kind()
                    == io.github.naofum.jcobol.compiler.sql.SqlStatement.Kind.EXECUTE) {
                missingWhere = sqlDynamic(statement.name())
                        + ".updatesWithoutWhere()";
            } else {
                missingWhere = Boolean.toString(
                        statement.updatesWithoutWhere());
            }
            source.append(prefix).append(fieldName(sqlWarn4))
                    .append(".setString(")
                    .append(missingWhere).append(" ? \"W\" : \" \");\n");
        }
        Ast.DataItem sqlWarn = findDataItemOrNull(program, "SQLWARN0");
        if (sqlWarn != null) {
            StringBuilder warning = new StringBuilder("(")
                    .append(result).append(".sqlCode() > 0 && ")
                    .append(result).append(".sqlCode() != 100");
            for (String name : java.util.List.of(
                    "SQLWARN1", "SQLWARN2", "SQLWARN3", "SQLWARN4",
                    "SQLWARN5", "SQLWARN6", "SQLWARN7",
                    "SQLWARN8", "SQLWARN9", "SQLWARNA")) {
                Ast.DataItem item = findDataItemOrNull(program, name);
                if (item != null) {
                    warning.append(" || \"W\".equals(")
                            .append(fieldName(item))
                            .append(".getString()) || \"Z\".equals(")
                            .append(fieldName(item))
                            .append(".getString())");
                }
            }
            warning.append(") ? \"W\" : \" \"");
            source.append(prefix).append(fieldName(sqlWarn))
                    .append(".setString(").append(warning).append(");\n");
        }
    }

    private static Ast.DataItem findDataItemOrNull(Ast.Program program, String name) {
        for (Ast.DataItem item : program.dataItems()) {
            if (item.name().equalsIgnoreCase(name)) {
                return item;
            }
        }
        return null;
    }

    private void emitReportGenerate(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String groupName) {
        Ast.ReportGroup group = null;
        Ast.ReportDefinition report = null;
        for (Ast.ReportDefinition candidate : program.reports()) {
            for (Ast.ReportGroup candidateGroup : candidate.groups()) {
                if (candidateGroup.name().equalsIgnoreCase(groupName)) {
                    group = candidateGroup;
                    report = candidate;
                    break;
                }
            }
            if (group != null) {
                break;
            }
        }
        if (group == null || report == null) {
            throw new CompilerException("Unknown report group: " + groupName);
        }
        int first = report.firstDetail() > 0 ? report.firstDetail() : 1;
        source.append(prefix).append("if (!__reportStarted) {\n");
        source.append(prefix).append("    __reportStarted = true;\n");
        emitReportGroupLine(source, prefix + "    ", report, "PAGE_HEADING");
        source.append(prefix).append("    f_LINE_COUNTER.setDecimal(BigDecimal.valueOf(")
                .append(first).append("));\n");
        source.append(prefix).append("} else {\n");
        if (report.lastDetail() > 0) {
            source.append(prefix).append("    if ((int) f_LINE_COUNTER.getLong() >= ")
                    .append(report.lastDetail()).append(") {\n");
            emitReportGroupLine(source, prefix + "        ", report, "PAGE_FOOTING");
            source.append(prefix).append("        f_PAGE_COUNTER.setDecimal(")
                    .append("f_PAGE_COUNTER.getDecimal().add(BigDecimal.ONE));\n");
            emitReportGroupLine(source, prefix + "        ", report, "PAGE_HEADING");
            source.append(prefix).append("        f_LINE_COUNTER.setDecimal(")
                    .append("BigDecimal.valueOf(").append(first).append("));\n");
            source.append(prefix).append("    } else {\n");
            source.append(prefix).append("        f_LINE_COUNTER.setDecimal(")
                    .append("f_LINE_COUNTER.getDecimal().add(BigDecimal.ONE));\n");
            source.append(prefix).append("    }\n");
        } else {
            source.append(prefix).append("    f_LINE_COUNTER.setDecimal(")
                    .append("f_LINE_COUNTER.getDecimal().add(BigDecimal.ONE));\n");
        }
        source.append(prefix).append("}\n");
    }

    private void emitReportGroupLine(
            StringBuilder source,
            String prefix,
            Ast.ReportDefinition report,
            String type) {
        for (Ast.ReportGroup group : report.groups()) {
            if (group.type() != null && group.type().equals(type)
                    && group.line() > 0) {
                source.append(prefix).append("f_LINE_COUNTER.setDecimal(")
                        .append("BigDecimal.valueOf(").append(group.line()).append("));\n");
            }
        }
    }

    private void emitReportTerminate(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            String reportName) {
        Ast.ReportDefinition report = null;
        for (Ast.ReportDefinition candidate : program.reports()) {
            if (candidate.name().equalsIgnoreCase(reportName)) {
                report = candidate;
                break;
            }
        }
        if (report == null) {
            return;
        }
        emitReportGroupLine(source, prefix, report, "PAGE_FOOTING");
        source.append(prefix).append("__reportStarted = false;\n");
    }

    private void emitDebugRecord(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.FileDefinition file,
            String record,
            Ast.Operand from) {
        if (!debugNamesRecord(program, record)) {
            return;
        }
        String contents = from == null
                ? "new String(" + fileRecordBytes(file, file.recordLength()) + ", "
                        + charsetExpression(encodingContext) + ")"
                : "new String(" + operandBytes(from) + ", "
                        + charsetExpression(encodingContext) + ")";
        source.append(prefix).append("__debugProcedure(")
                .append(quote(record.toUpperCase(Locale.ROOT)))
                .append(", ").append(contents).append(");\n");
    }

    private boolean isFileRecordItem(Ast.Program program, Ast.DataItem item) {
        for (Ast.DataItem current = item; current != null; current = current.parent()) {
            if (current.level() != 1) {
                continue;
            }
            for (Ast.FileDefinition file : program.files()) {
                for (String record : file.recordNames()) {
                    if (record.equalsIgnoreCase(current.name())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean debugMatchesData(
            Ast.Program program,
            Ast.DataItem item,
            String qualifiedName,
            boolean receiving) {
        for (Ast.Declarative declarative : program.declaratives()) {
            if (!declarative.debugging()) {
                continue;
            }
            for (String procedure : declarative.procedures()) {
                if (procedure.equalsIgnoreCase("ALL")) {
                    continue;
                }
                if (normalizeDebugName(procedure)
                        .equals(normalizeDebugName(qualifiedName))) {
                    if (receiving) {
                        return true;
                    }
                    continue;
                }
                Ast.DataItem target = debugDataItem(program, procedure);
                if (target != null && receiving && target == item) {
                    return true;
                }
            }
            if (debugReferenceMatches(program, declarative, item, qualifiedName)) {
                return true;
            }
        }
        return false;
    }

    private boolean debugReferenceMatches(
            Ast.Program program,
            Ast.Declarative declarative,
            Ast.DataItem item,
            String qualifiedName) {
        for (String reference : declarative.references()) {
            if (reference.equalsIgnoreCase("ALL")) {
                return true;
            }
            if (normalizeDebugName(reference)
                    .equals(normalizeDebugName(qualifiedName))) {
                return true;
            }
            Ast.DataItem target = debugDataItem(program, reference);
            if (target != null && target == item) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeDebugName(String name) {
        return name.toUpperCase(Locale.ROOT)
                .replace(" IN ", " OF ").trim();
    }

    private Ast.DataItem debugDataItem(Ast.Program program, String name) {
        String normalized = name.toUpperCase(Locale.ROOT)
                .replace(" IN ", " OF ");
        String[] parts = normalized.split(" OF ", -1);
        List<String> qualifiers = parts.length <= 1
                ? List.of()
                : java.util.Arrays.asList(parts).subList(1, parts.length);
        for (Ast.DataItem item : program.dataItems()) {
            if (item.name().equalsIgnoreCase(parts[0])
                    && qualifiersMatch(item, qualifiers)) {
                return item;
            }
        }
        return null;
    }

    private static String operandQualifiedName(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            StringBuilder name = new StringBuilder(field.name());
            for (String qualifier : field.qualifiers()) {
                name.append(" OF ").append(qualifier);
            }
            return name.toString().toUpperCase(Locale.ROOT);
        }
        if (operand instanceof Ast.IndexedField indexed) {
            StringBuilder name = new StringBuilder(indexed.name());
            for (String qualifier : indexed.qualifiers()) {
                name.append(" OF ").append(qualifier);
            }
            return name.toString().toUpperCase(Locale.ROOT);
        }
        return null;
    }

    private void emitDebugFirstReference(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            List<Ast.Operand> preferred,
            List<Ast.Operand> fallback) {
        if (!hasDebugging(program)) {
            return;
        }
        for (Ast.Operand operand : preferred) {
            Ast.DataItem item = fieldLikeItem(operand);
            String qualifiedName = operandQualifiedName(operand);
            if (item != null && qualifiedName != null
                    && debugMatchesData(program, item, qualifiedName, true)) {
                emitDebugReferenceOperand(source, prefix, program, operand, true);
                return;
            }
        }
        for (Ast.Operand operand : fallback) {
            Ast.DataItem item = fieldLikeItem(operand);
            String qualifiedName = operandQualifiedName(operand);
            if (item != null && qualifiedName != null
                    && debugMatchesData(program, item, qualifiedName, false)) {
                emitDebugReferenceOperand(source, prefix, program, operand, false);
                return;
            }
        }
    }

    private void emitDebugReferenceOperand(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.Operand operand) {
        emitDebugReferenceOperand(source, prefix, program, operand, true);
    }

    private void emitDebugReferenceOperand(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.Operand operand,
            boolean receiving) {
        emitDebugReferenceOperand(source, prefix, program, operand, null, receiving);
    }

    private void emitDebugReferenceOperand(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.Operand operand,
            String contents,
            boolean receiving) {
        if (!hasDebugging(program)) {
            return;
        }
        Ast.DataItem item = fieldLikeItem(operand);
        String qualifiedName = operandQualifiedName(operand);
        if (item == null || qualifiedName == null
                || isFileRecordItem(program, item)
                || !debugMatchesData(program, item, qualifiedName, receiving)) {
            return;
        }
        String value = contents != null
                ? contents
                : (operand instanceof Ast.Field
                        ? fieldName(item) : fieldRef(operand)) + ".getString()";
        if (operand instanceof Ast.IndexedField indexed) {
            for (int index = 0;
                    index < indexed.indices().size() && index < 3; index++) {
                source.append(prefix).append("f_DEBUG_SUB_")
                        .append(index + 1).append(".setDecimal(BigDecimal.valueOf(")
                        .append(indexCode(indexed.indices().get(index)))
                        .append("));\n");
            }
        } else if (operand instanceof Ast.IndexedSlice slice) {
            for (int index = 0;
                    index < slice.indices().size() && index < 3; index++) {
                source.append(prefix).append("f_DEBUG_SUB_")
                        .append(index + 1).append(".setDecimal(BigDecimal.valueOf(")
                        .append(indexCode(slice.indices().get(index)))
                        .append("));\n");
            }
        }
        source.append(prefix).append("__debugReference(")
                .append(quote(qualifiedName)).append(", ")
                .append(value).append(", ").append(receiving).append(");\n");
    }

    private java.util.Set<String> debugItemNames(
            Ast.Program program, List<String> names) {
        java.util.Set<String> result = new java.util.LinkedHashSet<>();
        for (String name : names) {
            if (name.equalsIgnoreCase("ALL")) {
                continue;
            }
            Ast.DataItem target = debugDataItem(program, name);
            if (target == null) {
                continue;
            }
            for (Ast.DataItem item : program.dataItems()) {
                if (item == target || isDescendant(item, target)) {
                    result.add(item.name().toUpperCase(Locale.ROOT));
                }
            }
        }
        return result;
    }

    private void emitDebugReferenceMethod(
            StringBuilder source, Ast.Program program) {
        if (!hasDebugging(program)) {
            return;
        }
        source.append("    private void __debugReference(String __name, String __contents, boolean __receiving) {\n");
        source.append("        if (!CobolRuntime.debuggingEnabled()) {\n");
        source.append("            return;\n");
        source.append("        }\n");
        source.append("        String __base = __name;\n");
        source.append("        int __space = __base.indexOf(' ');\n");
        source.append("        if (__space >= 0) {\n");
        source.append("            __base = __base.substring(0, __space);\n");
        source.append("        }\n");
        for (Ast.Declarative declarative : program.declaratives()) {
            if (!declarative.debugging() || declarative.paragraphs().isEmpty()) {
                continue;
            }
            java.util.Set<String> references =
                    debugItemNames(program, declarative.references());
            boolean allReferences = declarative.references().stream()
                    .anyMatch("ALL"::equalsIgnoreCase);
            java.util.Set<String> receiving =
                    debugItemNames(program, declarative.procedures());
            if (references.isEmpty() && receiving.isEmpty() && !allReferences) {
                continue;
            }
            StringBuilder referenceCondition = new StringBuilder();
            if (allReferences) {
                referenceCondition.append("true");
            } else {
                for (String name : references) {
                    if (referenceCondition.length() > 0) {
                        referenceCondition.append(" || ");
                    }
                    referenceCondition.append("__base.equals(")
                            .append(quote(name)).append(")");
                }
            }
            StringBuilder receivingCondition = new StringBuilder();
            for (String name : receiving) {
                if (receivingCondition.length() > 0) {
                    receivingCondition.append(" || ");
                }
                receivingCondition.append("__base.equals(")
                        .append(quote(name)).append(")");
            }
            StringBuilder condition = new StringBuilder();
            if (referenceCondition.length() > 0) {
                condition.append(referenceCondition);
            }
            if (receivingCondition.length() > 0) {
                if (condition.length() > 0) {
                    condition.append(" || ");
                }
                condition.append("(__receiving && (")
                        .append(receivingCondition).append("))");
            }
            source.append("        if (").append(condition).append(") {\n");
            source.append("            f_DEBUG_LINE.setDecimal(BigDecimal.ZERO);\n");
            source.append("            f_DEBUG_NAME.setString(__name);\n");
            source.append("            f_DEBUG_CONTENTS.setString(__contents);\n");
            emitDeclarativeBody(source, "            ", program, declarative);
            source.append("            return;\n");
            source.append("        }\n");
        }
        source.append("    }\n\n");
    }

    private boolean debugNamesFile(Ast.Program program, Ast.FileDefinition file) {
        if (!hasDebugging(program)) {
            return false;
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            if (!declarative.debugging()) {
                continue;
            }
            for (String procedure : declarative.procedures()) {
                if (procedure.equalsIgnoreCase(file.name())) {
                    return true;
                }
            }
        }
        return false;
    }

    private void emitDebugFile(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.FileDefinition file) {
        emitDebugFile(source, prefix, program, file, "\"\"");
    }

    private void emitDebugFile(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.FileDefinition file,
            String contents) {
        if (!debugNamesFile(program, file)) {
            return;
        }
        source.append(prefix).append("__debugProcedure(")
                .append(quote(file.name().toUpperCase(Locale.ROOT)))
                .append(", ").append(contents).append(");\n");
    }

    private void emitSegmentReset(
            StringBuilder source, Ast.Program program, Ast.Paragraph paragraph) {
        int segment = 0;
        Ast.Section section = null;
        if (paragraph.section() != null) {
            for (Ast.Section candidate : program.sections()) {
                if (candidate.name().equalsIgnoreCase(paragraph.section())) {
                    section = candidate;
                    break;
                }
            }
            if (section != null) {
                segment = section.segment();
            }
        }
        source.append("        if (__currentSegment != ").append(segment).append(") {\n");
        source.append("            __currentSegment = ").append(segment).append(";\n");
        if (segment >= 50) {
            java.util.Set<String> altered = new java.util.LinkedHashSet<>();
            for (Ast.Paragraph member : program.paragraphs()) {
                if (member.section() == null
                        || !member.section().equalsIgnoreCase(paragraph.section())) {
                    continue;
                }
                for (Ast.Statement statement : member.statements()) {
                    if (statement instanceof Ast.Alter alter) {
                        for (Ast.AlterClause clause : alter.clauses()) {
                            altered.add(paragraphKey(program, clause.paragraph()));
                        }
                    }
                }
            }
            for (String key : altered) {
                source.append("            __alters.remove(")
                        .append(quote(key)).append(");\n");
            }
        }
        source.append("        }\n");
    }

    private void emitParagraphStatements(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            List<Ast.Statement> statements,
            int indent) {
        List<Ast.Statement> sentence = new ArrayList<>();
        int sentenceIndex = 0;
        for (Ast.Statement statement : statements) {
            if (statement instanceof Ast.SentenceEnd) {
                if (!sentence.isEmpty()) {
                    emitSentence(
                            source,
                            program,
                            paragraphName,
                            sentence,
                            sentenceIndex++,
                            indent);
                    sentence.clear();
                }
            } else {
                sentence.add(statement);
            }
        }
        if (!sentence.isEmpty()) {
            emitSentence(
                    source, program, paragraphName, sentence, sentenceIndex, indent);
        }
    }

    private void emitSentence(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            List<Ast.Statement> statements,
            int sentenceIndex,
            int indent) {
        String prefix = "    ".repeat(indent);
        String label = "__sentence_" + sanitize(paragraphName) + "_" + sentenceIndex;
        source.append(prefix).append(label).append(": {\n");
        sentenceLabels.push(label);
        emitStatements(source, program, paragraphName, statements, indent + 1);
        sentenceLabels.pop();
        source.append(prefix).append("}\n");
    }

    private void emitStatements(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            List<Ast.Statement> statements,
            int indent) {
        for (Ast.Statement statement : statements) {
            emitStatement(source, program, paragraphName, statement, indent);
        }
    }

    private void emitStatement(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.Statement statement,
            int indent) {
        Ast.SourceLocation location = program.statementLocation(statement);
        if (location != null) {
            pendingSourceMaps.add(new PendingSourceMap(
                    source.length(), location, paragraphName));
        }
        String prefix = "    ".repeat(indent);
        if (statement instanceof Ast.Entry) {
            // ENTRY is a procedure entry point; execution continues at the next statement.
        } else if (statement instanceof Ast.Display display) {
            List<String> arguments = new ArrayList<>();
            for (Ast.Operand operand : display.operands()) {
                arguments.add(displayOperand(operand));
            }
            source.append(prefix).append(display.device() == Ast.DisplayDevice.SYSERR
                    ? (display.noAdvancing()
                            ? "CobolTerminal.displayErrorNoAdvancing("
                            : "CobolTerminal.displayError(")
                    : (display.noAdvancing()
                            ? "CobolTerminal.displayNoAdvancing("
                            : "CobolTerminal.display("))
                    .append(String.join(", ", arguments)).append(");\n");
        } else if (statement instanceof Ast.Transform transform) {
            String target = fieldRef(transform.target());
            source.append(prefix).append(target).append(".setString(")
                    .append("CobolString.transform(").append(target)
                    .append(".getString(), ")
                    .append(stringOperand(transform.from())).append(", ")
                    .append(stringOperand(transform.to())).append("));\n");
        } else if (statement instanceof Ast.Move move) {
            if (move.corresponding()) {
                emitCorrespondingMove(source, prefix, move);
            } else if (move.all()) {
                for (Ast.Operand target : move.targets()) {
                    String targetCode = fieldRef(target);
                    source.append(prefix).append(targetCode).append(".setString(")
                            .append("CobolString.fill(").append(targetCode).append(", ")
                            .append(stringOperand(move.source())).append("));\n");
                }
            } else {
                for (Ast.Operand target : move.targets()) {
                    emitDebugReferenceOperand(
                            source, prefix, program, move.source(), false);
                    emitMove(source, program, move.source(), target, prefix);
                    emitDebugReferenceOperand(source, prefix, program, target);
                }
            }
        } else if (statement instanceof Ast.Add add) {
            if (add.corresponding()) {
                emitCorrespondingArithmetic(
                        source, program, paragraphName, indent, add.sources().get(0),
                        add.targets(), false, add.rounded(), add.hasOnSizeError(),
                        add.onSizeError(), add.notOnSizeError());
            } else if (!add.givingTargets().isEmpty()) {
                StringBuilder expression = new StringBuilder(
                        add.targets().isEmpty()
                                ? "java.math.BigDecimal.ZERO"
                                : decimalExpression(add.targets().get(0)));
                for (Ast.Operand addSource : add.sources()) {
                    expression.append(".add(").append(decimalExpression(addSource)).append(")");
                }
                emitMultiGivingSet(
                        source, program, paragraphName, indent,
                        add.givingTargets(), expression.toString(),
                        add.hasOnSizeError(), add.onSizeError(), add.notOnSizeError());
            } else if (add.giving() != null) {
                StringBuilder expression = new StringBuilder(
                        add.targets().isEmpty()
                                ? "java.math.BigDecimal.ZERO"
                                : decimalExpression(add.targets().get(0)));
                for (Ast.Operand addSource : add.sources()) {
                    expression.append(".add(").append(decimalExpression(addSource)).append(")");
                }
                emitArithmeticSet(
                        source, program, paragraphName, indent, arithmeticFieldRef(add.giving()),
                        expression.toString(), add.rounded(), add.hasOnSizeError(),
                        add.onSizeError(), add.notOnSizeError());
            } else {
                boolean shared = add.targets().size() > 1
                        && (add.hasOnSizeError() || !add.notOnSizeError().isEmpty());
                String error = null;
                if (shared) {
                    error = "__arithError" + callCounter++;
                    source.append(prefix).append("boolean ").append(error)
                            .append(" = false;\n");
                }
                for (int index = 0; index < add.targets().size(); index++) {
                    Ast.Operand target = add.targets().get(index);
                    boolean targetRounded = index < add.targetGivings().size()
                            ? add.targetGivings().get(index).rounded()
                            : add.rounded();
                    String fastSource = add.sources().size() == 1
                            && !add.hasOnSizeError()
                            && add.notOnSizeError().isEmpty()
                            && !targetRounded
                            && isLongFast(target)
                            ? fastArithmeticOperand(add.sources().get(0)) : null;
                    if (fastSource != null) {
                        source.append(prefix)
                                .append(arithmeticFieldRef(target))
                                .append(".add(").append(fastSource).append(");\n");
                        continue;
                    }
                    String receiver = arithmeticFieldRef(target);
                    StringBuilder expression = new StringBuilder(
                            receiver + ".getDecimal()");
                    for (Ast.Operand addSource : add.sources()) {
                        expression.append(".add(")
                                .append(decimalExpression(addSource)).append(")");
                    }
                    if (shared) {
                        emitSharedArithmeticTarget(
                                source, prefix, receiver, expression.toString(),
                                targetRounded, error);
                    } else {
                        emitArithmeticSet(
                                source, program, paragraphName, indent, receiver,
                                expression.toString(), targetRounded,
                                add.hasOnSizeError(), add.onSizeError(),
                                add.notOnSizeError());
                    }
                }
                if (shared) {
                    source.append(prefix).append("if (").append(error).append(") {\n");
                    emitStatements(
                            source, program, paragraphName,
                            add.onSizeError(), indent + 1);
                    source.append(prefix).append("} else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            add.notOnSizeError(), indent + 1);
                    source.append(prefix).append("}\n");
                }
            }
            if (!add.corresponding()) {
                List<Ast.Operand> preferred = new ArrayList<>(add.targets());
                for (Ast.ArithmeticGiving givingTarget : add.givingTargets()) {
                    preferred.add(givingTarget.target());
                }
                if (add.giving() != null) {
                    preferred.add(add.giving());
                }
                emitDebugFirstReference(
                        source, prefix, program, preferred, add.sources());
            }
        } else if (statement instanceof Ast.Subtract subtract) {
            if (subtract.corresponding()) {
                emitCorrespondingArithmetic(
                        source, program, paragraphName, indent, subtract.sources().get(0),
                        subtract.targets(), true, subtract.rounded(),
                        subtract.hasOnSizeError(), subtract.onSizeError(),
                        subtract.notOnSizeError());
            } else if (!subtract.givingTargets().isEmpty()) {
                StringBuilder expression = new StringBuilder(
                        decimalExpression(subtract.targets().get(0)));
                for (Ast.Operand subtractSource : subtract.sources()) {
                    expression.append(".subtract(")
                            .append(decimalExpression(subtractSource)).append(")");
                }
                emitMultiGivingSet(
                        source, program, paragraphName, indent,
                        subtract.givingTargets(), expression.toString(),
                        subtract.hasOnSizeError(), subtract.onSizeError(),
                        subtract.notOnSizeError());
            } else if (subtract.giving() != null) {
                StringBuilder expression = new StringBuilder(
                        decimalExpression(subtract.targets().get(0)));
                for (Ast.Operand subtractSource : subtract.sources()) {
                    expression.append(".subtract(")
                            .append(decimalExpression(subtractSource)).append(")");
                }
                emitArithmeticSet(
                        source, program, paragraphName, indent, arithmeticFieldRef(subtract.giving()),
                        expression.toString(), subtract.rounded(), subtract.hasOnSizeError(),
                        subtract.onSizeError(), subtract.notOnSizeError());
            } else {
                boolean shared = subtract.targets().size() > 1
                        && (subtract.hasOnSizeError()
                                || !subtract.notOnSizeError().isEmpty());
                String error = null;
                if (shared) {
                    error = "__arithError" + callCounter++;
                    source.append(prefix).append("boolean ").append(error)
                            .append(" = false;\n");
                }
                for (int index = 0; index < subtract.targets().size(); index++) {
                    Ast.Operand target = subtract.targets().get(index);
                    boolean targetRounded = index < subtract.targetGivings().size()
                            ? subtract.targetGivings().get(index).rounded()
                            : subtract.rounded();
                    String fastSource = subtract.sources().size() == 1
                            && !subtract.hasOnSizeError()
                            && subtract.notOnSizeError().isEmpty()
                            && !targetRounded
                            && isLongFast(target)
                            ? fastArithmeticOperand(subtract.sources().get(0)) : null;
                    if (fastSource != null) {
                        source.append(prefix)
                                .append(arithmeticFieldRef(target))
                                .append(".subtract(").append(fastSource).append(");\n");
                        continue;
                    }
                    String receiver = arithmeticFieldRef(target);
                    StringBuilder expression = new StringBuilder(
                            receiver + ".getDecimal()");
                    for (Ast.Operand subtractSource : subtract.sources()) {
                        expression.append(".subtract(")
                                .append(decimalExpression(subtractSource)).append(")");
                    }
                    if (shared) {
                        emitSharedArithmeticTarget(
                                source, prefix, receiver, expression.toString(),
                                targetRounded, error);
                    } else {
                        emitArithmeticSet(
                                source, program, paragraphName, indent, receiver,
                                expression.toString(), targetRounded,
                                subtract.hasOnSizeError(), subtract.onSizeError(),
                                subtract.notOnSizeError());
                    }
                }
                if (shared) {
                    source.append(prefix).append("if (").append(error).append(") {\n");
                    emitStatements(
                            source, program, paragraphName,
                            subtract.onSizeError(), indent + 1);
                    source.append(prefix).append("} else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            subtract.notOnSizeError(), indent + 1);
                    source.append(prefix).append("}\n");
                }
            }
        } else if (statement instanceof Ast.Multiply multiply) {
            if (!multiply.givingTargets().isEmpty()) {
                String expression = decimalExpression(multiply.receivers().get(0))
                        + ".multiply(" + decimalExpression(multiply.left()) + ")";
                emitMultiGivingSet(
                        source, program, paragraphName, indent,
                        multiply.givingTargets(), expression,
                        multiply.hasOnSizeError(), multiply.onSizeError(),
                        multiply.notOnSizeError());
            } else if (multiply.giving() != null) {
                String expression = decimalExpression(multiply.receivers().get(0))
                        + ".multiply(" + decimalExpression(multiply.left()) + ")";
                emitArithmeticSet(
                        source, program, paragraphName, indent, arithmeticFieldRef(multiply.giving()),
                        expression, multiply.rounded(), multiply.hasOnSizeError(),
                        multiply.onSizeError(), multiply.notOnSizeError());
            } else {
                boolean shared = multiply.receivers().size() > 1
                        && (multiply.hasOnSizeError()
                                || !multiply.notOnSizeError().isEmpty());
                String error = null;
                if (shared) {
                    error = "__arithError" + callCounter++;
                    source.append(prefix).append("boolean ").append(error)
                            .append(" = false;\n");
                }
                for (int index = 0; index < multiply.receivers().size(); index++) {
                    Ast.Operand receiver = multiply.receivers().get(index);
                    boolean rounded = index < multiply.receiverGivings().size()
                            ? multiply.receiverGivings().get(index).rounded()
                            : multiply.rounded();
                    String expression = decimalExpression(receiver)
                            + ".multiply(" + decimalExpression(multiply.left()) + ")";
                    if (shared) {
                        emitSharedArithmeticTarget(
                                source, prefix, arithmeticFieldRef(receiver),
                                expression, rounded, error);
                    } else {
                        emitArithmeticSet(
                                source, program, paragraphName, indent,
                                arithmeticFieldRef(receiver),
                                expression, rounded, multiply.hasOnSizeError(),
                                multiply.onSizeError(), multiply.notOnSizeError());
                    }
                }
                if (shared) {
                    source.append(prefix).append("if (").append(error).append(") {\n");
                    emitStatements(
                            source, program, paragraphName,
                            multiply.onSizeError(), indent + 1);
                    source.append(prefix).append("} else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            multiply.notOnSizeError(), indent + 1);
                    source.append(prefix).append("}\n");
                }
            }
        } else if (statement instanceof Ast.Divide divide) {
            String dividendCode = decimalExpression(divide.dividend());
            String divisorCode = decimalExpression(divide.divisors().get(0));
            String expression = divide.into()
                    ? "CobolDecimal.divide(" + divisorCode + ", " + dividendCode + ")"
                    : "CobolDecimal.divide(" + dividendCode + ", " + divisorCode + ")";
            if (divide.remainder() != null
                    && (divide.giving() != null || !divide.givingTargets().isEmpty())) {
                List<Ast.ArithmeticGiving> givings = divide.givingTargets().isEmpty()
                        ? List.of(new Ast.ArithmeticGiving(divide.giving(), divide.rounded()))
                        : divide.givingTargets();
                emitDivideGivingWithRemainder(
                        source, program, paragraphName, indent, divide, givings);
            } else if (!divide.givingTargets().isEmpty()) {
                emitMultiGivingSet(
                        source, program, paragraphName, indent,
                        divide.givingTargets(), expression,
                        divide.hasOnSizeError(), divide.onSizeError(),
                        divide.notOnSizeError());
            } else if (divide.giving() != null) {
                emitArithmeticSet(
                        source, program, paragraphName, indent,
                        arithmeticFieldRef(divide.giving()), expression,
                        divide.rounded(), divide.hasOnSizeError(),
                        divide.onSizeError(), divide.notOnSizeError());
            } else {
                String dividendReference = dividendCode;
                if (divide.divisors().size() > 1) {
                    String dividendVariable = "__divDividend" + callCounter++;
                    source.append(prefix).append("java.math.BigDecimal ")
                            .append(dividendVariable).append(" = ")
                            .append(dividendCode).append(";\n");
                    dividendReference = dividendVariable;
                }
                boolean shared = divide.remainder() == null
                        && divide.divisors().size() > 1
                        && (divide.hasOnSizeError()
                                || !divide.notOnSizeError().isEmpty());
                String error = null;
                if (shared) {
                    error = "__arithError" + callCounter++;
                    source.append(prefix).append("boolean ").append(error)
                            .append(" = false;\n");
                }
                for (int index = 0; index < divide.divisors().size(); index++) {
                    Ast.Operand divisor = divide.divisors().get(index);
                    boolean rounded = index < divide.divisorGivings().size()
                            ? divide.divisorGivings().get(index).rounded()
                            : divide.rounded();
                    String receiverExpression = "CobolDecimal.divide("
                            + decimalExpression(divisor) + ", "
                            + dividendReference + ")";
                    if (shared) {
                        emitSharedArithmeticTarget(
                                source, prefix, arithmeticFieldRef(divisor),
                                receiverExpression, rounded, error);
                    } else {
                        emitArithmeticSet(
                                source, program, paragraphName, indent,
                                arithmeticFieldRef(divisor), receiverExpression,
                                rounded, divide.hasOnSizeError(),
                                divide.onSizeError(), divide.notOnSizeError());
                    }
                }
                if (shared) {
                    source.append(prefix).append("if (").append(error).append(") {\n");
                    emitStatements(
                            source, program, paragraphName,
                            divide.onSizeError(), indent + 1);
                    source.append(prefix).append("} else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            divide.notOnSizeError(), indent + 1);
                    source.append(prefix).append("}\n");
                }
            }
            if (divide.remainder() != null
                    && divide.giving() == null && divide.givingTargets().isEmpty()) {
                String remainderExpression = divide.into()
                        ? decimalExpression(divide.divisors().get(0))
                                + ".remainder(" + decimalExpression(divide.dividend()) + ")"
                        : decimalExpression(divide.dividend())
                                + ".remainder(" + decimalExpression(divide.divisors().get(0)) + ")";
                String divisorExpression = divide.into()
                        ? decimalExpression(divide.dividend())
                        : decimalExpression(divide.divisors().get(0));
                source.append(prefix).append("if (").append(divisorExpression)
                        .append(".signum() != 0) {\n");
                source.append(prefix).append("    ").append(arithmeticFieldRef(divide.remainder()))
                        .append(".setDecimal(").append(remainderExpression).append(");\n");
                source.append(prefix).append("}\n");
            }
        } else if (statement instanceof Ast.Compute compute) {
            String fastExpression = longExpression(compute.expression());
            if (fastExpression != null
                    && isLongFast(compute.target())
                    && !compute.rounded()
                    && !compute.hasOnSizeError()
                    && compute.notOnSizeError().isEmpty()) {
                String receiver = arithmeticFieldRef(compute.target());
                source.append(prefix).append("{\n");
                source.append(prefix).append("    boolean __fast = false;\n");
                source.append(prefix).append("    try {\n");
                source.append(prefix).append("        long __value = ")
                        .append(fastExpression).append(";\n");
                source.append(prefix).append("        if (")
                        .append(receiver).append(".fitsLong(__value)) {\n");
                source.append(prefix).append("            ")
                        .append(receiver).append(".setLongFast(__value);\n");
                source.append(prefix).append("            __fast = true;\n");
                source.append(prefix).append("        }\n");
                source.append(prefix).append("    } catch (ArithmeticException e) {\n");
                source.append(prefix).append("        // arbitrary precision fallback\n");
                source.append(prefix).append("    }\n");
                source.append(prefix).append("    if (!__fast) {\n");
                source.append(prefix).append("        ").append(receiver)
                        .append(".setDecimal(")
                        .append(expression(compute.expression()))
                        .append(roundingArgument(compute.rounded()))
                        .append(");\n");
                source.append(prefix).append("    }\n");
                source.append(prefix).append("}\n");
            } else {
                emitArithmeticSet(
                        source, program, paragraphName, indent, arithmeticFieldRef(compute.target()),
                        expression(compute.expression()), compute.rounded(),
                        compute.hasOnSizeError(), compute.onSizeError(), compute.notOnSizeError());
            }
        } else if (statement instanceof Ast.If conditional) {
            source.append(prefix).append("if (").append(condition(conditional.condition()))
                    .append(") {\n");
            emitStatements(source, program, paragraphName, conditional.thenStatements(), indent + 1);
            if (!conditional.elseStatements().isEmpty()) {
                source.append(prefix).append("} else {\n");
                emitStatements(source, program, paragraphName, conditional.elseStatements(), indent + 1);
            }
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.Perform perform) {
            List<Ast.Paragraph> declarativeRange = declarativeParagraphRange(
                    program, perform.from(), perform.thru());
            if (!declarativeRange.isEmpty()) {
                int performId = callCounter++;
                String indexVar = "__declPerform" + performId;
                source.append(prefix).append("int ").append(indexVar)
                        .append(" = 0;\n");
                source.append(prefix).append("try {\n");
                source.append(prefix).append("    while (").append(indexVar)
                        .append(" >= 0 && ").append(indexVar).append(" < ")
                        .append(declarativeRange.size()).append(") {\n");
                source.append(prefix).append("        try {\n");
                source.append(prefix).append("            switch (")
                        .append(indexVar).append(") {\n");
                for (int index = 0; index < declarativeRange.size(); index++) {
                    source.append(prefix).append("                case ")
                            .append(index).append(" -> {\n");
                    source.append(prefix).append("                    ")
                            .append(paragraphMethod(declarativeRange.get(index)))
                            .append("();\n");
                    source.append(prefix).append("                    ")
                            .append(indexVar).append("++;\n");
                    source.append(prefix).append("                }\n");
                }
                source.append(prefix).append("                default -> ")
                        .append(indexVar).append(" = -1;\n");
                source.append(prefix).append("            }\n");
                source.append(prefix).append("        } catch (CobolGotoException e) {\n");
                source.append(prefix).append("            switch (e.target()) {\n");
                for (int index = 0; index < declarativeRange.size(); index++) {
                    Ast.Paragraph paragraph = declarativeRange.get(index);
                    source.append(prefix).append("                case ")
                            .append(quote(paragraphKey(paragraph)));
                    if (paragraph.section() != null) {
                        source.append(", ")
                                .append(quote(paragraph.name().toUpperCase(Locale.ROOT)));
                    }
                    source.append(" -> ").append(indexVar).append(" = ")
                            .append(index).append(";\n");
                }
                source.append(prefix).append("                default -> throw e;\n");
                source.append(prefix).append("            }\n");
                source.append(prefix).append("        }\n");
                source.append(prefix).append("    }\n");
                source.append(prefix)
                        .append("} catch (CobolExitPerformException")
                        .append(" | CobolExitPerformCycleException")
                        .append(" | CobolExitSectionException e) {\n");
                source.append(prefix).append("    // EXIT PERFORM / EXIT SECTION\n");
                source.append(prefix).append("}\n");
            } else {
                int from = procedureStartIndex(program, perform.from());
                int end;
                if (perform.thru() == null) {
                    end = sectionStarts.containsKey(perform.from().toUpperCase(Locale.ROOT))
                            ? procedureEndIndex(program, perform.from())
                            : from;
                } else {
                    end = procedureEndIndex(program, perform.thru());
                }
                source.append(prefix).append("try {\n");
                if (hasDebugging(program)) {
                    source.append(prefix).append("    __debugSectionEntry = ")
                            .append(isSectionTarget(program, perform.from()))
                            .append(";\n");
                    source.append(prefix).append("    __debugEntry = \"PERFORM LOOP\";\n");
                }
                if (end < from) {
                    source.append(prefix).append("    __performRangeReversed(")
                            .append(from).append(", ").append(end).append(");\n");
                } else {
                    source.append(prefix).append("    __performRange(")
                            .append(from).append(", ").append(end).append(");\n");
                }
                source.append(prefix)
                        .append("} catch (CobolExitPerformException")
                        .append(" | CobolExitPerformCycleException")
                        .append(" | CobolExitSectionException e) {\n");
                source.append(prefix).append("    // EXIT PERFORM / EXIT SECTION\n");
                source.append(prefix).append("}\n");
                source.append(prefix).append("__currentSegment = ")
                        .append(segmentForParagraphKey(program, paragraphName))
                        .append(";\n");
                if (hasDebugging(program)) {
                    source.append(prefix).append("__debugSectionEntry = false;\n");
                }
            }
        } else if (statement instanceof Ast.Evaluate evaluate) {
            emitEvaluate(source, program, paragraphName, evaluate, indent);
        } else if (statement instanceof Ast.EvaluateAlso evaluate) {
            emitEvaluateAlso(source, program, paragraphName, evaluate, indent);
        } else if (statement instanceof Ast.EvaluateTrue evaluate) {
            emitEvaluateTrue(source, program, paragraphName, evaluate, indent);
        } else if (statement instanceof Ast.PerformVarying varying) {
            emitVaryingLoop(
                    source,
                    program,
                    paragraphName,
                    varying.clauses(),
                    0,
                    varying.testAfter(),
                    varying.body(),
                    indent);
        } else if (statement instanceof Ast.PerformUntil until) {
            emitPerformUntil(source, program, paragraphName, until, indent);
        } else if (statement instanceof Ast.PerformTimes times) {
            int loopId = callCounter++;
            source.append(prefix).append("int __repeat").append(loopId).append(" = (int) ")
                    .append(selectorOperand(times.count())).append(";\n");
            source.append(prefix).append("for (int __n").append(loopId).append(" = 0; ")
                    .append("__n").append(loopId).append(" < __repeat").append(loopId)
                    .append("; __n").append(loopId).append("++) {\n");
            source.append(prefix).append("    try {\n");
            emitStatements(source, program, paragraphName, times.body(), indent + 2);
            source.append(prefix).append("    } catch (CobolExitPerformException e) {\n");
            source.append(prefix).append("        break;\n");
            source.append(prefix).append("    } catch (CobolExitPerformCycleException e) {\n");
            source.append(prefix).append("        continue;\n");
            source.append(prefix).append("    }\n");
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.GoTo goTo) {
            if (goTo.target().isEmpty()) {
                source.append(prefix).append("if (__alters.containsKey(")
                        .append(quote(paragraphName)).append(")) {\n");
                source.append(prefix).append("    __goTo(")
                        .append(quote(paragraphName)).append(", null, false);\n");
                source.append(prefix).append("}\n");
            } else {
                source.append(prefix).append("__goTo(")
                        .append(quote(paragraphName)).append(", ")
                        .append(quote(paragraphKey(program, goTo.target())))
                        .append(", ")
                        .append(isSectionTarget(program, goTo.target()))
                        .append(");\n");
            }
        } else if (statement instanceof Ast.Alter alter) {
            for (Ast.AlterClause clause : alter.clauses()) {
                if (hasDebugging(program)) {
                    String targetKey = paragraphKey(program, clause.target());
                    int slash = targetKey.lastIndexOf('/');
                    String display = slash >= 0
                            ? targetKey.substring(slash + 1) : targetKey;
                    String sourceName = clause.paragraph().split("\\s+")[0];
                    source.append(prefix).append("__debugProcedure(")
                            .append(quote(sourceName.toUpperCase(Locale.ROOT)))
                            .append(", ").append(quote(display)).append(");\n");
                }
                source.append(prefix).append("__alters.put(")
                        .append(quote(paragraphKey(program, clause.paragraph())))
                        .append(", ")
                        .append(quote(paragraphKey(program, clause.target())))
                        .append(");\n");
            }
        } else if (statement instanceof Ast.GoToDepending goTo) {
            emitDebugReferenceOperand(
                    source, prefix, program, goTo.selector(), false);
            if (hasDebugging(program)) {
                source.append(prefix).append("__debugEntry = \"\";\n");
            }
            source.append(prefix).append("switch ((int) ")
                    .append(selectorOperand(goTo.selector())).append(") {\n");
            for (int i = 0; i < goTo.targets().size(); i++) {
                String target = goTo.targets().get(i);
                source.append(prefix).append("    case ").append(i + 1)
                        .append(" -> __goTo(")
                        .append(quote(paragraphName)).append(", ")
                        .append(quote(paragraphKey(program, target))).append(", ")
                        .append(isSectionTarget(program, target)).append(");\n");
            }
            source.append(prefix).append("    default -> { }\n");
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.ReportInitiate initiate) {
            source.append(prefix).append("f_LINE_COUNTER.setDecimal(BigDecimal.ZERO);\n");
            source.append(prefix).append("f_PAGE_COUNTER.setDecimal(BigDecimal.ONE);\n");
            source.append(prefix).append("__reportStarted = false;\n");
        } else if (statement instanceof Ast.ReportGenerate generate) {
            emitReportGenerate(source, prefix, program, generate.group());
        } else if (statement instanceof Ast.ReportTerminate terminate) {
            emitReportTerminate(source, prefix, program, terminate.report());
        } else if (statement instanceof Ast.ExecSql execSql) {
            emitExecSql(source, prefix, program, paragraphName, execSql);
        } else if (statement instanceof Ast.ExecCics execCics) {
            emitExecCics(source, prefix, program, paragraphName, execCics);
        } else if (statement instanceof Ast.Open open) {
            for (Ast.OpenFile openFile : open.files()) {
                Ast.FileDefinition file = findFile(program, openFile.file());
                emitDebugFile(source, prefix, program, file);
                appendResetPosition(source, prefix, file);
                source.append(prefix).append("{\n");
                source.append(prefix).append("    String __status;\n");
                if (file.fileStatus() != null) {
                    source.append(prefix).append("    if (")
                            .append(fileFieldName(file.name())).append(".isOpen()) {\n");
                    source.append(prefix).append("        __status = \"41\";\n");
                    source.append(prefix).append("    } else {\n");
                    source.append(prefix).append("        __status = ")
                            .append(fileFieldName(file.name())).append(".")
                            .append(openMethod(file, openFile.mode())).append("();\n");
                    source.append(prefix).append("    }\n");
                } else {
                    source.append(prefix).append("    __status = ")
                            .append(fileFieldName(file.name())).append(".")
                            .append(openMethod(file, openFile.mode())).append("();\n");
                }
                if (file.fileStatus() != null) {
                    source.append(prefix).append("    ")
                            .append(fieldName(file.fileStatus()))
                            .append(".setBytes(__status.getBytes(")
                            .append("java.nio.charset.StandardCharsets.UTF_8));\n");
                }
                source.append(prefix).append("    if (__status.startsWith(\"0\")) {\n");
                source.append(prefix).append("        ").append(fileFieldName(file.name()))
                        .append("__mode = \"").append(openFile.mode().name()).append("\";\n");
                source.append(prefix).append("    }\n");
                if (hasDeclarative(program, file, openFile.mode()) || file.global()) {
                    source.append(prefix).append("    if (!__status.startsWith(\"0\")) {\n");
                    emitDeclarativeCall(
                            source, prefix + "        ", program, file, openFile.mode());
                    source.append(prefix).append("    }\n");
                } else if (file.fileStatus() == null) {
                    source.append(prefix).append("    if (!__status.startsWith(\"0\")) {\n");
                    source.append(prefix).append("        throw new CobolFileException(")
                            .append(quote(file.name()))
                            .append(", __status);\n");
                    source.append(prefix).append("    }\n");
                }
                source.append(prefix).append("}\n");
            }
        } else if (statement instanceof Ast.Close close) {
            for (String name : close.files()) {
                Ast.FileDefinition file = findFile(program, name);
                emitDebugFile(source, prefix, program, file);
                appendLastRead(source, prefix, file, false);
                if (close.reel()) {
                    // CLOSE ... REEL/UNIT ends the current reel but leaves the file open.
                    if (file.fileStatus() != null || hasDeclarative(program, file, null)) {
                        source.append(prefix).append("if (")
                                .append(fileFieldName(file.name())).append(".isOpen()) {\n");
                        appendStatus(source, prefix + "    ", file, "07");
                        source.append(prefix).append("} else {\n");
                        appendNotOpen(source, prefix + "    ", program, file, "42");
                        source.append(prefix).append("}\n");
                    }
                    continue;
                }
                if (file.fileStatus() != null || hasDeclarative(program, file, null)
                        || file.global()) {
                    source.append(prefix).append("if (")
                            .append(fileFieldName(file.name())).append(".isOpen()) {\n");
                    source.append(prefix).append("    ")
                            .append(fileFieldName(file.name())).append(".close();\n");
                    if (close.lock()) {
                        source.append(prefix).append("    ")
                                .append(fileFieldName(file.name())).append(".lock();\n");
                    }
                    appendStatus(source, prefix + "    ", file, "00");
                    source.append(prefix).append("} else {\n");
                    appendNotOpen(source, prefix + "    ", program, file, "42");
                    source.append(prefix).append("}\n");
                } else {
                    source.append(prefix).append(fileFieldName(file.name()))
                            .append(".close();\n");
                    if (close.lock()) {
                        source.append(prefix).append(fileFieldName(file.name()))
                                .append(".lock();\n");
                    }
                }
            }
        } else if (statement instanceof Ast.Commit) {
            for (Ast.FileDefinition file : allFiles()) {
                if (file.organization() == Ast.Organization.INDEXED) {
                    source.append(prefix).append(fileFieldName(file.name()))
                            .append(".commit();\n");
                }
            }
        } else if (statement instanceof Ast.Rollback) {
            for (Ast.FileDefinition file : allFiles()) {
                if (file.organization() == Ast.Organization.INDEXED) {
                    source.append(prefix).append(fileFieldName(file.name()))
                            .append(".rollback();\n");
                }
            }
        } else if (statement instanceof Ast.Read read) {
            Ast.FileDefinition file = findFile(program, read.file());
            emitRead(source, program, paragraphName, read, file, indent);
        } else if (statement instanceof Ast.Write write) {
            Ast.FileDefinition file = findFileByRecord(program, write.record());
            String bytes = writeRecordBytes(program, file, write.from());
            if (write.from() != null
                    && debugNamesRecord(program, write.record())) {
                source.append(prefix).append(fileStorageExpression(file))
                        .append(".writeBytes(").append(fileBaseOffset(file))
                        .append(", ").append(file.recordLength())
                        .append(", ").append(bytes).append(");\n");
            }
            emitDebugRecord(source, prefix, program, file,
                    write.record(), write.from());
            appendLastRead(source, prefix, file, false);
            source.append(prefix).append(file.organization() == Ast.Organization.SEQUENTIAL
                            || file.organization() == Ast.Organization.LINE_SEQUENTIAL
                    ? notOpenFor(file, Ast.FileMode.OUTPUT, Ast.FileMode.EXTEND)
                    : notOpenFor(file, Ast.FileMode.OUTPUT, Ast.FileMode.EXTEND,
                            Ast.FileMode.I_O));
            appendNotOpen(source, prefix + "    ", program, file, "48");
            source.append(prefix).append("} else {\n");
            if (file.organization() == Ast.Organization.RELATIVE) {
                source.append(prefix).append("{\n");
                if (file.sequentialAccess()) {
                    source.append(prefix).append("    boolean __ok = ")
                            .append(fileFieldName(file.name()))
                            .append(".writeSequential(").append(bytes).append(");\n");
                    source.append(prefix).append("    if (__ok) {\n");
                    if (file.relativeKey() != null) {
                        source.append(prefix).append("        ")
                                .append(fieldName(file.relativeKey()))
                                .append(".setDecimal(java.math.BigDecimal.valueOf(")
                                .append(fileFieldName(file.name()))
                                .append(".currentKey()));\n");
                    }
                    appendStatus(source, prefix + "        ", file, "00");
                    emitStatements(
                            source, program, paragraphName,
                            write.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    } else {\n");
                    appendStatus(source, prefix + "        ", file, "22");
                    if (write.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.OUTPUT);
                    }
                    emitStatements(
                            source, program, paragraphName,
                            write.invalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                } else {
                    source.append(prefix).append("    int __key = (int) ")
                            .append(fieldName(file.relativeKey())).append(".getLong();\n");
                    source.append(prefix).append("    boolean __ok = __key >= 1 && ")
                            .append(fileFieldName(file.name()))
                            .append(".write(__key, ").append(bytes).append(");\n");
                    source.append(prefix).append("    if (!__ok) {\n");
                    if (file.fileStatus() != null) {
                        source.append(prefix).append("        ")
                                .append(fieldName(file.fileStatus()))
                                .append(".setBytes((__key < 1 ? \"23\" : \"22\")")
                                .append(".getBytes(java.nio.charset.StandardCharsets.UTF_8));\n");
                    }
                    if (write.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.OUTPUT);
                    }
                    emitStatements(
                            source, program, paragraphName,
                            write.invalidKey(), indent + 2);
                    source.append(prefix).append("    } else {\n");
                    appendStatus(source, prefix + "        ", file, "00");
                    emitStatements(
                            source, program, paragraphName,
                            write.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                }
                source.append(prefix).append("}\n");
            } else if (file.organization() == Ast.Organization.INDEXED) {
                source.append(prefix).append("{\n");
                if (file.sequentialAccess()) {
                    source.append(prefix).append("    String __writeStatus = ")
                            .append(fileFieldName(file.name())).append(".writeSequential(")
                            .append(bytes).append(");\n");
                    if (file.fileStatus() != null) {
                        source.append(prefix).append("    ")
                                .append(fieldName(file.fileStatus()))
                                .append(".setBytes(__writeStatus.getBytes(")
                                .append("java.nio.charset.StandardCharsets.UTF_8));\n");
                    }
                    source.append(prefix).append("    if (!__writeStatus.startsWith(\"0\")) {\n");
                    if (write.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.OUTPUT);
                    }
                    emitStatements(
                            source, program, paragraphName,
                            write.invalidKey(), indent + 2);
                    source.append(prefix).append("    } else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            write.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                } else {
                    source.append(prefix).append("    boolean __ok = ")
                            .append(fileFieldName(file.name())).append(".write(")
                            .append(bytes).append(");\n");
                    source.append(prefix).append("    if (!__ok) {\n");
                    appendStatus(source, prefix + "        ", file, "22");
                    if (write.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.OUTPUT);
                    }
                    emitStatements(
                            source, program, paragraphName,
                            write.invalidKey(), indent + 2);
                    source.append(prefix).append("    } else {\n");
                    appendStatus(source, prefix + "        ", file, "00");
                    emitStatements(
                            source, program, paragraphName,
                            write.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                }
                source.append(prefix).append("}\n");
            } else if (file.varying() && !write.advancing()) {
                source.append(prefix).append("{\n");
                source.append(prefix).append("    String __writeStatus = ")
                        .append(fileFieldName(file.name())).append(".writeChecked(")
                        .append(bytes).append(");\n");
                if (file.fileStatus() != null) {
                    source.append(prefix).append("    ")
                            .append(fieldName(file.fileStatus()))
                            .append(".setBytes(__writeStatus.getBytes(")
                            .append("java.nio.charset.StandardCharsets.UTF_8));\n");
                }
                source.append(prefix).append("    if (!__writeStatus.startsWith(\"0\")) {\n");
                if (write.invalidKey().isEmpty()) {
                    emitDeclarativeCall(
                            source, prefix + "        ", program, file,
                            Ast.FileMode.OUTPUT);
                }
                emitStatements(
                        source, program, paragraphName, write.invalidKey(), indent + 2);
                source.append(prefix).append("    } else {\n");
                appendStatus(source, prefix + "        ", file, "00");
                emitStatements(
                        source, program, paragraphName,
                        write.notInvalidKey(), indent + 2);
                source.append(prefix).append("    }\n");
                source.append(prefix).append("}\n");
            } else {
                source.append(prefix).append(fileFieldName(file.name()));
                if (write.advancing()) {
                    String advancingCount = Integer.toString(write.advancingLines());
                    if (write.advancingVariable() != null) {
                        Ast.DataItem item = null;
                        for (Ast.DataItem candidate : program.dataItems()) {
                            if (candidate.name()
                                    .equalsIgnoreCase(write.advancingVariable())) {
                                item = candidate;
                                break;
                            }
                        }
                        advancingCount = item == null
                                ? "1"
                                : "((int) " + fieldName(item) + ".getLong())";
                    }
                    source.append(".writeAdvancing(").append(bytes).append(", ")
                            .append(advancingCount).append(", ")
                            .append(write.advancingBefore()).append(", ")
                            .append(write.advancingPage()).append(");\n");
                } else {
                    source.append(".write(").append(bytes).append(");\n");
                }
                appendStatus(source, prefix, file, "00");
                emitLinageWrite(source, program, file, write, indent);
                emitStatements(
                        source, program, paragraphName, write.notInvalidKey(), indent);
            }
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.Start start) {
            Ast.FileDefinition file = findFile(program, start.file());
            emitDebugFile(source, prefix, program, file);
            appendResetPosition(source, prefix, file);
            source.append(prefix).append(
                    notOpenFor(file, Ast.FileMode.INPUT, Ast.FileMode.I_O));
            appendNotOpen(source, prefix + "    ", program, file, "47");
            source.append(prefix).append("} else {\n");
            String call;
            if (file.organization() == Ast.Organization.INDEXED) {
                String startKey = start.keyField() != null
                        ? start.keyField() : file.recordKey();
                KeyRef key = keyRef(program, file, startKey);
                call = fileFieldName(file.name()) + ".start("
                        + key.index() + ", " + fileStorageExpression(file) + ".readBytes("
                        + (fileBaseOffset(file) + key.offset()) + ", "
                        + key.length() + "), CobolIndexedFile.StartComparison."
                        + start.comparison().name() + ")";
            } else if (file.organization() == Ast.Organization.RELATIVE) {
                if (file.relativeKey() == null) {
                    throw new CompilerException(
                            "START requires a RELATIVE KEY: " + file.name());
                }
                call = fileFieldName(file.name()) + ".start((int) "
                        + fieldName(file.relativeKey()) + ".getLong(), "
                        + "CobolRelativeFile.StartComparison."
                        + start.comparison().name() + ")";
            } else {
                throw new CompilerException(
                        "START is only supported for INDEXED or RELATIVE files");
            }
            source.append(prefix).append("{\n");
            source.append(prefix).append("    boolean __ok = ").append(call).append(";\n");
            source.append(prefix).append("    if (!__ok) {\n");
            appendStatus(source, prefix + "        ", file, "23");
            if (start.invalidKey().isEmpty()) {
                emitDeclarativeCall(
                        source, prefix + "        ", program, file, Ast.FileMode.I_O);
            }
            emitStatements(source, program, paragraphName, start.invalidKey(), indent + 2);
            source.append(prefix).append("    } else {\n");
            appendStatus(source, prefix + "        ", file, "00");
            emitStatements(
                    source, program, paragraphName, start.notInvalidKey(), indent + 2);
            source.append(prefix).append("    }\n");
            source.append(prefix).append("}\n");
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.Rewrite rewrite) {
            Ast.FileDefinition file = findFileByRecord(program, rewrite.record());
            emitDebugRecord(source, prefix, program, file,
                    rewrite.record(), rewrite.from());
            Ast.DataItem rewriteRecord = findDataItem(program, rewrite.record());
            int rewriteLength = rewriteRecord == null ? -1 : rewriteRecord.length();
            String bytes = rewrite.from() == null
                    ? fileRecordBytes(file,
                            rewriteLength > 0 ? rewriteLength : file.recordLength())
                    : writeRecordBytes(program, file, rewrite.from());
            source.append(prefix).append(notOpenFor(file, Ast.FileMode.I_O));
            appendNotOpen(source, prefix + "    ", program, file, "49");
            appendNoPriorRead(source, prefix, program, file);
            source.append(prefix).append("} else {\n");
            appendLastRead(source, prefix + "    ", file, false);
            if (file.organization() == Ast.Organization.INDEXED) {
                source.append(prefix).append("{\n");
                if (file.sequentialAccess()) {
                    source.append(prefix).append("    String __rewriteStatus = ")
                            .append(fileFieldName(file.name())).append(".rewriteSequential(")
                            .append(bytes).append(");\n");
                    if (file.fileStatus() != null) {
                        source.append(prefix).append("    ")
                                .append(fieldName(file.fileStatus()))
                                .append(".setBytes(__rewriteStatus.getBytes(")
                                .append("java.nio.charset.StandardCharsets.UTF_8));\n");
                    }
                    source.append(prefix).append("    if (!__rewriteStatus.startsWith(\"0\")) {\n");
                    if (rewrite.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.I_O);
                    }
                    emitStatements(
                            source, program, paragraphName,
                            rewrite.invalidKey(), indent + 2);
                    source.append(prefix).append("    } else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            rewrite.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                } else {
                    source.append(prefix).append("    boolean __ok = ")
                            .append(fileFieldName(file.name())).append(".rewrite(")
                            .append(bytes).append(");\n");
                    source.append(prefix).append("    if (!__ok) {\n");
                    appendStatus(source, prefix + "        ", file, "23");
                    if (rewrite.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.I_O);
                    }
                    emitStatements(
                            source, program, paragraphName,
                            rewrite.invalidKey(), indent + 2);
                    source.append(prefix).append("    } else {\n");
                    appendStatus(source, prefix + "        ", file, "00");
                    emitStatements(
                            source, program, paragraphName,
                            rewrite.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                }
                source.append(prefix).append("}\n");
            } else if (file.organization() == Ast.Organization.RELATIVE) {
                source.append(prefix).append("{\n");
                source.append(prefix).append("    boolean __ok = ")
                        .append(fileFieldName(file.name()));
                if (file.sequentialAccess()) {
                    source.append(".rewriteSequential(").append(bytes).append(");\n");
                } else {
                    source.append(".rewrite((int) ")
                            .append(fieldName(file.relativeKey())).append(".getLong(), ")
                            .append(bytes).append(");\n");
                }
                source.append(prefix).append("    if (!__ok) {\n");
                appendStatus(source, prefix + "        ", file, "23");
                if (rewrite.invalidKey().isEmpty()) {
                    emitDeclarativeCall(
                            source, prefix + "        ", program, file, Ast.FileMode.I_O);
                }
                emitStatements(
                        source, program, paragraphName, rewrite.invalidKey(), indent + 2);
                source.append(prefix).append("    } else {\n");
                appendStatus(source, prefix + "        ", file, "00");
                emitStatements(
                        source, program, paragraphName,
                        rewrite.notInvalidKey(), indent + 2);
                source.append(prefix).append("    }\n");
                source.append(prefix).append("}\n");
            } else if (file.organization() == Ast.Organization.SEQUENTIAL) {
                source.append(prefix).append("if (")
                        .append(fileFieldName(file.name())).append("__atEnd) {\n");
                appendStatus(source, prefix + "    ", file, "43");
                if (rewrite.invalidKey().isEmpty()) {
                    emitDeclarativeCall(
                            source, prefix + "    ", program, file, Ast.FileMode.I_O);
                }
                emitStatements(
                        source, program, paragraphName, rewrite.invalidKey(), indent + 1);
                source.append(prefix).append("} else {\n");
                if (rewriteLength > 0 && rewriteLength != file.recordLength()) {
                    source.append(prefix).append("    if (")
                            .append(rewriteLength).append(" != ")
                            .append(file.recordLength()).append(") {\n");
                    appendStatus(source, prefix + "        ", file, "44");
                    if (rewrite.invalidKey().isEmpty()) {
                        emitDeclarativeCall(
                                source, prefix + "        ", program, file,
                                Ast.FileMode.I_O);
                    }
                    emitStatements(
                            source, program, paragraphName, rewrite.invalidKey(),
                            indent + 2);
                    source.append(prefix).append("    } else {\n");
                    source.append(prefix).append("        ")
                            .append(fileFieldName(file.name()))
                            .append(".rewrite(").append(bytes).append(");\n");
                    appendStatus(source, prefix + "        ", file, "00");
                    emitStatements(
                            source, program, paragraphName,
                            rewrite.notInvalidKey(), indent + 2);
                    source.append(prefix).append("    }\n");
                } else {
                    source.append(prefix).append("    ")
                            .append(fileFieldName(file.name()))
                            .append(".rewrite(").append(bytes).append(");\n");
                    appendStatus(source, prefix + "    ", file, "00");
                    emitStatements(
                            source, program, paragraphName,
                            rewrite.notInvalidKey(), indent + 1);
                }
                source.append(prefix).append("}\n");
            } else {
                throw new CompilerException("REWRITE is not supported for this file");
            }
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.Delete delete) {
            Ast.FileDefinition file = findFile(program, delete.file());
            emitDebugFile(source, prefix, program, file);
            source.append(prefix).append(notOpenFor(file, Ast.FileMode.I_O));
            appendNotOpen(source, prefix + "    ", program, file, "49");
            appendNoPriorRead(source, prefix, program, file);
            source.append(prefix).append("} else {\n");
            appendLastRead(source, prefix + "    ", file, false);
            if (file.organization() == Ast.Organization.INDEXED) {
                source.append(prefix).append("{\n");
                source.append(prefix).append("    boolean __ok = ")
                        .append(fileFieldName(file.name())).append(".delete(")
                        .append(fileStorageExpression(file)).append(".readBytes(")
                        .append(fileBaseOffset(file) + file.keyOffset()).append(", ")
                        .append(file.keyLength()).append("));\n");
                source.append(prefix).append("    if (!__ok) {\n");
                appendStatus(source, prefix + "        ", file, "23");
                if (delete.invalidKey().isEmpty()) {
                    emitDeclarativeCall(
                            source, prefix + "        ", program, file, Ast.FileMode.I_O);
                }
                emitStatements(
                        source, program, paragraphName, delete.invalidKey(), indent + 2);
                source.append(prefix).append("    } else {\n");
                appendStatus(source, prefix + "        ", file, "00");
                emitStatements(
                        source, program, paragraphName,
                        delete.notInvalidKey(), indent + 2);
                source.append(prefix).append("    }\n");
                source.append(prefix).append("}\n");
            } else if (file.organization() == Ast.Organization.RELATIVE) {
                source.append(prefix).append("{\n");
                source.append(prefix).append("    boolean __ok = ")
                        .append(fileFieldName(file.name()));
                if (file.sequentialAccess()) {
                    source.append(".deleteSequential();\n");
                } else {
                    source.append(".delete((int) ")
                            .append(fieldName(file.relativeKey())).append(".getLong());\n");
                }
                source.append(prefix).append("    if (!__ok) {\n");
                appendStatus(source, prefix + "        ", file, "23");
                if (delete.invalidKey().isEmpty()) {
                    emitDeclarativeCall(
                            source, prefix + "        ", program, file, Ast.FileMode.I_O);
                }
                emitStatements(
                        source, program, paragraphName, delete.invalidKey(), indent + 2);
                source.append(prefix).append("    } else {\n");
                appendStatus(source, prefix + "        ", file, "00");
                emitStatements(
                        source, program, paragraphName,
                        delete.notInvalidKey(), indent + 2);
                source.append(prefix).append("    }\n");
                source.append(prefix).append("}\n");
            } else {
                throw new CompilerException("DELETE is not supported for this file");
            }
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.StringOp stringOp) {
            String overflowVariable = null;
            if (stringOp.hasOnOverflow() || !stringOp.notOnOverflow().isEmpty()) {
                overflowVariable = "__strovf" + unstringCounter++;
            }
            source.append(prefix).append("{\n");
            source.append(prefix).append("    StringBuilder __string = new StringBuilder();\n");
            for (Ast.StringPart part : stringOp.parts()) {
                source.append(prefix).append("    __string.append(");
                if (part.delimiter() == null) {
                    source.append(stringOperand(part.source()));
                } else {
                    source.append("CobolString.delimited(")
                            .append(stringOperand(part.source())).append(", ")
                            .append(stringOperand(part.delimiter())).append(")");
                }
                source.append(");\n");
            }
            if (overflowVariable != null) {
                source.append(prefix).append("    boolean ").append(overflowVariable)
                        .append(" = ");
            } else {
                source.append(prefix).append("    ");
            }
            source.append("CobolString.stringInto(")
                    .append(fieldRef(stringOp.target())).append(", ")
                    .append(stringOp.pointer() == null ? "null" : fieldRef(stringOp.pointer()))
                    .append(", __string.toString());\n");
            if (overflowVariable != null) {
                source.append(prefix).append("    if (").append(overflowVariable).append(") {\n");
                emitStatements(
                        source, program, paragraphName, stringOp.onOverflow(), indent + 2);
                source.append(prefix).append("    }");
                if (!stringOp.notOnOverflow().isEmpty()) {
                    source.append(" else {\n");
                    emitStatements(
                            source, program, paragraphName,
                            stringOp.notOnOverflow(), indent + 2);
                    source.append(prefix).append("    }");
                }
                source.append("\n");
            }
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.Unstring unstring) {
            String overflowVariable = null;
            if (unstring.hasOnOverflow() || !unstring.notOnOverflow().isEmpty()) {
                overflowVariable = "__unoverflow" + unstringCounter++;
                source.append(prefix).append("boolean ").append(overflowVariable)
                        .append(" = ");
            }
            source.append(prefix);
            if (overflowVariable != null) {
                source.append("    ");
            }
            source.append("CobolString.unstringTallying(")
                    .append(stringOperand(unstring.source())).append(", ")
                    .append("new String[] {");
            for (int i = 0; i < unstring.delimiters().size(); i++) {
                if (i > 0) {
                    source.append(", ");
                }
                source.append(stringOperand(unstring.delimiters().get(i)));
            }
            source.append("}, ")
                    .append(unstring.all()).append(", ")
                    .append(unstring.pointer() == null ? "null" : fieldRef(unstring.pointer()))
                    .append(", ")
                    .append(unstring.tallying() == null ? "null" : fieldRef(unstring.tallying()));
            for (Ast.UnstringTarget target : unstring.targets()) {
                source.append(", new CobolString.Target(")
                        .append(fieldRef(target.field())).append(", ")
                        .append(target.delimiterField() == null
                                ? "null" : fieldRef(target.delimiterField()))
                        .append(", ")
                        .append(target.countField() == null
                                ? "null" : fieldRef(target.countField()))
                        .append(")");
            }
            source.append(");\n");
            if (overflowVariable != null) {
                source.append(prefix).append("if (").append(overflowVariable).append(") {\n");
                emitStatements(
                        source, program, paragraphName, unstring.onOverflow(), indent + 1);
                source.append(prefix).append("}");
                if (!unstring.notOnOverflow().isEmpty()) {
                    source.append(" else {\n");
                    emitStatements(
                            source, program, paragraphName, unstring.notOnOverflow(), indent + 1);
                    source.append(prefix).append("}");
                }
                source.append("\n");
            }
        } else if (statement instanceof Ast.InspectTally tally) {
            source.append(prefix).append("{\n");
            source.append(prefix).append("    long[] __tally = CobolString.tallyAll(")
                    .append(inspectOperand(tally.source()));
            for (Ast.TallyCounter counter : tally.counters()) {
                source.append(",\n").append(prefix).append("            new CobolString.Tally(")
                        .append(counter.pattern() == null
                                ? "null" : stringOperand(counter.pattern()))
                        .append(", CobolString.Mode.").append(counter.mode().name())
                        .append(", ")
                        .append(counter.afterBoundary() == null
                                ? "null" : stringOperand(counter.afterBoundary()))
                        .append(", ").append(counter.afterInitial())
                        .append(", ")
                        .append(counter.beforeBoundary() == null
                                ? "null" : stringOperand(counter.beforeBoundary()))
                        .append(", ").append(counter.beforeInitial())
                        .append(")");
            }
            source.append(");\n");
            for (int i = 0; i < tally.counters().size(); i++) {
                Ast.TallyCounter counter = tally.counters().get(i);
                source.append(prefix).append("    ").append(fieldRef(counter.target()))
                        .append(".setLong(").append(fieldRef(counter.target()))
                        .append(".getLong() + __tally[").append(i).append("]);\n");
            }
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.InspectTallyReplace combined) {
            emitStatement(source, program, paragraphName, combined.tally(), indent);
            emitStatement(source, program, paragraphName, combined.replace(), indent);
        } else if (statement instanceof Ast.InspectReplace replace) {
            if (!isFieldComparisonOperand(replace.source())) {
                throw new CompilerException("INSPECT REPLACING requires a data item");
            }
            String reference = fieldRef(replace.source());
            source.append(prefix).append(reference).append(".setString(")
                    .append("CobolString.replacing(")
                    .append(inspectOperand(replace.source()));
            for (Ast.InspectReplacement replacement : replace.replacements()) {
                source.append(",\n").append(prefix).append("        new CobolString.Replacement(")
                        .append(replacement.from() == null
                                ? "null" : stringOperand(replacement.from())).append(", ")
                        .append(stringOperand(replacement.to())).append(", ")
                        .append("CobolString.ReplaceMode.").append(replacement.mode().name())
                        .append(", ")
                        .append(replacement.afterBoundary() == null
                                ? "null" : stringOperand(replacement.afterBoundary()))
                        .append(", ").append(replacement.afterInitial())
                        .append(", ")
                        .append(replacement.beforeBoundary() == null
                                ? "null" : stringOperand(replacement.beforeBoundary()))
                        .append(", ").append(replacement.beforeInitial())
                        .append(")");
            }
            source.append("));\n");
        } else if (statement instanceof Ast.InspectConvert convert) {
            if (!isFieldComparisonOperand(convert.source())) {
                throw new CompilerException("INSPECT CONVERTING requires a data item");
            }
            String reference = fieldRef(convert.source());
            source.append(prefix).append(reference).append(".setString(")
                    .append("CobolString.converting(")
                    .append(inspectOperand(convert.source())).append(", ")
                    .append(stringOperand(convert.from())).append(", ")
                    .append(stringOperand(convert.to())).append(", ")
                    .append(convert.afterBoundary() == null
                            ? "null" : stringOperand(convert.afterBoundary()))
                    .append(", ").append(convert.afterInitial())
                    .append(", ")
                    .append(convert.beforeBoundary() == null
                            ? "null" : stringOperand(convert.beforeBoundary()))
                    .append(", ").append(convert.beforeInitial())
                    .append("));\n");
        } else if (statement instanceof Ast.Sort sort) {
            Ast.SortFileDefinition sortFile = findSortFile(program, sort.sortFile());
            source.append(prefix).append("__sortWork = CobolSort.work(")
                    .append(sortFile.recordLength())
                    .append(sortKeyArguments(program, sortFile, sort.keys()))
                    .append(");\n");
            if (sort.inputProcedure() != null) {
                if (hasDebugging(program)) {
                    source.append(prefix).append("__debugEntry = \"SORT INPUT\";\n");
                    source.append(prefix).append("__debugSectionEntry = ")
                            .append(isSectionTarget(program, sort.inputProcedure()))
                            .append(";\n");
                }
                emitParagraphRange(
                        source, program, sort.inputProcedure(), sort.inputThru(), indent);
            } else {
                for (String usingName : sort.usingFiles()) {
                    Ast.FileDefinition using = findFile(program, usingName);
                    source.append(prefix).append("CobolSort.load(__sortWork, ")
                            .append(fileFieldName(using.name())).append(");\n");
                }
            }
            source.append(prefix).append("CobolSort.sort(__sortWork);\n");
            if (sort.outputProcedure() != null) {
                if (hasDebugging(program)) {
                    source.append(prefix).append("__debugEntry = \"SORT OUTPUT\";\n");
                    source.append(prefix).append("__debugSectionEntry = ")
                            .append(isSectionTarget(program, sort.outputProcedure()))
                            .append(";\n");
                }
                emitParagraphRange(
                        source, program, sort.outputProcedure(), sort.outputThru(), indent);
            } else {
                for (String givingName : sort.givingFiles()) {
                    Ast.FileDefinition giving = findFile(program, givingName);
                    source.append(prefix).append("CobolSort.store(__sortWork, ")
                            .append(fileFieldName(giving.name())).append(");\n");
                }
            }
            source.append(prefix).append("CobolSort.end(__sortWork);\n");
        } else if (statement instanceof Ast.ReleaseRecord release) {
            Ast.SortFileDefinition sortFile =
                    findSortFileByRecord(program, release.record());
            String bytes = release.from() == null
                    ? "record.readBytes(" + sortFile.recordOffset() + ", "
                            + sortFile.recordLength() + ")"
                    : operandBytes(release.from());
            source.append(prefix).append("CobolSort.release(__sortWork, ")
                    .append(bytes).append(");\n");
        } else if (statement instanceof Ast.ReturnRecord record) {
            Ast.SortFileDefinition sortFile = findSortFile(program, record.sortFile());
            int id = callCounter++;
            String returned = "__returned" + id;
            source.append(prefix).append("byte[] ").append(returned)
                    .append(" = CobolSort.next(__sortWork);\n");
            source.append(prefix).append("if (").append(returned).append(" == null) {\n");
            emitStatements(
                    source, program, paragraphName, record.atEnd(), indent + 1);
            source.append(prefix).append("} else {\n");
            source.append(prefix).append("    record.writeBytes(")
                    .append(sortFile.recordOffset()).append(", ")
                    .append(sortFile.recordLength()).append(", ")
                    .append(returned).append(");\n");
            if (record.into() != null) {
                emitAssignBytes(
                        source, record.into(), returned, prefix + "    ");
            }
            emitStatements(
                    source, program, paragraphName, record.notAtEnd(), indent + 1);
            source.append(prefix).append("}\n");
        } else if (statement instanceof Ast.Merge merge) {
            Ast.SortFileDefinition sortFile = findSortFile(program, merge.sortFile());
            if (merge.outputProcedure() != null) {
                source.append(prefix).append("__sortWork = CobolSort.work(")
                        .append(sortFile.recordLength())
                        .append(sortKeyArguments(program, sortFile, merge.keys()))
                        .append(");\n");
                source.append(prefix)
                        .append("CobolSort.mergeWork(__sortWork, java.util.List.of(");
                for (int i = 0; i < merge.usingFiles().size(); i++) {
                    if (i > 0) {
                        source.append(", ");
                    }
                    Ast.FileDefinition using = findFile(program, merge.usingFiles().get(i));
                    source.append(fileFieldName(using.name()));
                }
                source.append("));\n");
                source.append(prefix).append("CobolSort.sort(__sortWork);\n");
                if (hasDebugging(program)) {
                    source.append(prefix).append("__debugEntry = \"MERGE OUTPUT\";\n");
                    source.append(prefix).append("__debugSectionEntry = ")
                            .append(isSectionTarget(program, merge.outputProcedure()))
                            .append(";\n");
                }
                emitParagraphRange(
                        source, program, merge.outputProcedure(),
                        merge.outputThru(), indent);
                source.append(prefix).append("CobolSort.end(__sortWork);\n");
            } else {
                source.append(prefix).append("__sortWork = CobolSort.work(")
                        .append(sortFile.recordLength())
                        .append(sortKeyArguments(program, sortFile, merge.keys()))
                        .append(");\n");
                source.append(prefix)
                        .append("CobolSort.mergeWork(__sortWork, java.util.List.of(");
                for (int i = 0; i < merge.usingFiles().size(); i++) {
                    if (i > 0) {
                        source.append(", ");
                    }
                    Ast.FileDefinition using = findFile(program, merge.usingFiles().get(i));
                    source.append(fileFieldName(using.name()));
                }
                source.append("));\n");
                source.append(prefix).append("CobolSort.sort(__sortWork);\n");
                for (String givingName : merge.givingFiles()) {
                    Ast.FileDefinition giving = findFile(program, givingName);
                    source.append(prefix).append("CobolSort.store(__sortWork, ")
                            .append(fileFieldName(giving.name())).append(");\n");
                }
                source.append(prefix).append("CobolSort.end(__sortWork);\n");
            }
        } else if (statement instanceof Ast.Search search) {
            emitSearch(source, program, paragraphName, search, indent);
        } else if (statement instanceof Ast.Call call) {
            emitCall(source, program, paragraphName, call, indent);
        } else if (statement instanceof Ast.SetCondition setCondition) {
            emitSetCondition(source, setCondition, indent);
        } else if (statement instanceof Ast.SetSequence sequence) {
            for (Ast.Statement clause : sequence.clauses()) {
                emitStatement(source, program, paragraphName, clause, indent);
            }
        } else if (statement instanceof Ast.SetIndex setIndex) {
            emitSetIndex(source, setIndex, indent);
        } else if (statement instanceof Ast.Initialize initialize) {
            emitInitialize(source, initialize, indent);
        } else if (statement instanceof Ast.Accept accept) {
            if (accept.source() == Ast.AcceptSource.ENVIRONMENT) {
                source.append(prefix).append("CobolTerminal.acceptEnvironment(")
                        .append(fieldRef(accept.target())).append(", ")
                        .append(stringOperand(accept.environment())).append(");\n");
            } else {
                source.append(prefix).append("CobolTerminal.accept(")
                        .append(fieldRef(accept.target())).append(", ")
                        .append("CobolTerminal.AcceptSource.").append(accept.source().name())
                        .append(");\n");
            }
        } else if (statement instanceof Ast.Cancel cancel) {
            for (Ast.Operand target : cancel.programs()) {
                source.append(prefix).append("CobolRuntime.cancel(")
                        .append(stringOperand(target)).append(");\n");
            }
        } else if (statement instanceof Ast.GoBack goBack) {
            if (goBack.returnValue() == null) {
                source.append(prefix).append("CobolRuntime.goBack();\n");
            } else {
                source.append(prefix).append("CobolRuntime.goBack(")
                        .append(fieldRef(goBack.returnValue())).append(".getBytes());\n");
            }
        } else if (statement instanceof Ast.StopRun stopRun) {
            if (stopRun.returnValue() != null) {
                source.append(prefix).append("f_RETURN_CODE.setDecimal(")
                        .append(decimalExpression(stopRun.returnValue())).append(");\n");
            }
            source.append(prefix).append("CobolRuntime.stopRun();\n");
        } else if (statement instanceof Ast.StopLiteral stop) {
            source.append(prefix).append("CobolTerminal.display(")
                    .append(displayOperand(stop.value())).append(");\n");
            source.append(prefix).append("CobolRuntime.readLine();\n");
        } else if (statement instanceof Ast.Continue) {
            source.append(prefix).append("// CONTINUE\n");
        } else if (statement instanceof Ast.ExitParagraph) {
            source.append(prefix).append("CobolRuntime.exitParagraph();\n");
        } else if (statement instanceof Ast.ExitSection) {
            Ast.Section section = sectionContaining(program, paragraphName);
            if (section == null) {
                throw new CompilerException(
                        "EXIT SECTION outside a section: " + paragraphName);
            }
            source.append(prefix).append("CobolRuntime.exitSection(")
                    .append(quote(section.name())).append(");\n");
        } else if (statement instanceof Ast.ExitPerform exitPerform) {
            source.append(prefix).append(exitPerform.cycle()
                    ? "CobolRuntime.exitPerformCycle();\n"
                    : "CobolRuntime.exitPerform();\n");
        } else if (statement instanceof Ast.SentenceEnd) {
            // sentence boundary marker
        } else if (statement instanceof Ast.NextSentence) {
            if (sentenceLabels.isEmpty()) {
                throw new CompilerException("NEXT SENTENCE outside a sentence");
            }
            source.append(prefix).append("if (CobolRuntime.nextSentence()) {\n");
            source.append(prefix).append("    break ").append(sentenceLabels.peek()).append(";\n");
            source.append(prefix).append("}\n");
        } else {
            throw new CompilerException("Unsupported statement in JavaEmitter: " + statement);
        }
    }

    private void emitDebugConditionReferences(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.Condition condition) {
        if (!hasDebugging(program) || condition == null) {
            return;
        }
        if (condition instanceof Ast.And and) {
            emitDebugConditionReferences(source, prefix, program, and.left());
            emitDebugConditionReferences(source, prefix, program, and.right());
        } else if (condition instanceof Ast.Or or) {
            emitDebugConditionReferences(source, prefix, program, or.left());
            emitDebugConditionReferences(source, prefix, program, or.right());
        } else if (condition instanceof Ast.Not not) {
            emitDebugConditionReferences(source, prefix, program, not.condition());
        } else if (condition instanceof Ast.Comparison comparison) {
            emitDebugReferenceOperand(
                    source, prefix, program, comparison.left(), true);
            emitDebugReferenceOperand(
                    source, prefix, program, comparison.right(), true);
        } else if (condition instanceof Ast.SignCondition sign) {
            emitDebugReferenceOperand(source, prefix, program, sign.operand(), true);
        } else if (condition instanceof Ast.ClassCondition classCondition) {
            emitDebugReferenceOperand(
                    source, prefix, program, classCondition.operand(), true);
        } else if (condition instanceof Ast.UserClassCondition userClass) {
            emitDebugReferenceOperand(source, prefix, program, userClass.operand(), true);
        }
    }

    private void emitPerformUntil(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.PerformUntil until,
            int indent) {
        String prefix = "    ".repeat(indent);
        if (until.testAfter()) {
            source.append(prefix).append("do {\n");
        } else {
            source.append(prefix).append("while (true) {\n");
            emitDebugConditionReferences(
                    source, prefix + "    ", program, until.until());
            source.append(prefix).append("    if (")
                    .append(condition(until.until())).append(") {\n");
            source.append(prefix).append("        break;\n");
            source.append(prefix).append("    }\n");
        }
        source.append(prefix).append("    try {\n");
        emitStatements(source, program, paragraphName, until.body(), indent + 2);
        source.append(prefix).append("    } catch (CobolExitPerformException e) {\n");
        source.append(prefix).append("        break;\n");
        source.append(prefix).append("    } catch (CobolExitPerformCycleException e) {\n");
        source.append(prefix).append("        // continue to the next iteration\n");
        source.append(prefix).append("    }\n");
        if (until.testAfter()) {
            source.append(prefix).append("} while (!(")
                    .append(condition(until.until())).append("));\n");
        } else {
            source.append(prefix).append("}\n");
        }
    }

    private void emitVaryingLoop(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            List<Ast.VaryingClause> clauses,
            int index,
            boolean testAfter,
            List<Ast.Statement> body,
            int indent) {
        if (testAfter) {
            if (index == 0) {
                emitVaryingAfter(
                        source, program, paragraphName, clauses, body, indent);
            }
            return;
        }
        String prefix = "    ".repeat(indent);
        if (index == 0) {
            for (Ast.VaryingClause clause : clauses) {
                emitVaryingInitialization(source, program, clause, indent);
            }
        }
        Ast.VaryingClause clause = clauses.get(index);
        source.append(prefix).append("while (true) {\n");
        emitDebugConditionReferences(
                source, prefix + "    ", program, clause.until());
        source.append(prefix).append("    if (")
                .append(condition(clause.until())).append(") {\n");
        source.append(prefix).append("        break;\n");
        source.append(prefix).append("    }\n");

        source.append(prefix).append("    try {\n");
        if (index + 1 < clauses.size()) {
            emitVaryingLoop(
                    source,
                    program,
                    paragraphName,
                    clauses,
                    index + 1,
                    testAfter,
                    body,
                    indent + 2);
        } else {
            emitStatements(source, program, paragraphName, body, indent + 2);
        }
        source.append(prefix).append("    } catch (CobolExitPerformException e) {\n");
        source.append(prefix).append("        break;\n");
        source.append(prefix).append("    } catch (CobolExitPerformCycleException e) {\n");
        source.append(prefix).append("        // continue to the increment\n");
        source.append(prefix).append("    }\n");

        emitVaryingIncrement(source, program, clause, indent + 1);
        for (int i = index + 1; i < clauses.size(); i++) {
            emitVaryingInitialization(source, program, clauses.get(i), indent + 1);
        }
        source.append(prefix).append("}\n");
    }

    private void emitVaryingAfter(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            List<Ast.VaryingClause> clauses,
            List<Ast.Statement> body,
            int indent) {
        String prefix = "    ".repeat(indent);
        for (Ast.VaryingClause clause : clauses) {
            emitVaryingInitialization(source, program, clause, indent);
        }
        source.append(prefix).append("while (true) {\n");
        source.append(prefix).append("    try {\n");
        emitStatements(source, program, paragraphName, body, indent + 2);
        source.append(prefix).append("    } catch (CobolExitPerformException e) {\n");
        source.append(prefix).append("        break;\n");
        source.append(prefix).append("    } catch (CobolExitPerformCycleException e) {\n");
        source.append(prefix).append("        // continue to the condition test\n");
        source.append(prefix).append("    }\n");
        String inner = "    ".repeat(indent + 1);
        for (int i = clauses.size() - 1; i >= 0; i--) {
            Ast.VaryingClause clause = clauses.get(i);
            emitDebugConditionReferences(source, inner, program, clause.until());
            source.append(inner).append("if (!(")
                    .append(condition(clause.until())).append(")) {\n");
            emitVaryingIncrement(source, program, clause, indent + 2);
            for (int j = i + 1; j < clauses.size(); j++) {
                emitVaryingInitialization(source, program, clauses.get(j), indent + 2);
            }
            source.append(inner).append("    continue;\n");
            source.append(inner).append("}\n");
        }
        source.append(inner).append("break;\n");
        source.append(prefix).append("}\n");
    }

    private void emitVaryingInitialization(
            StringBuilder source,
            Ast.Program program,
            Ast.VaryingClause clause,
            int indent) {
        String prefix = "    ".repeat(indent);
        String indexVariable = varyingIndexVariable(clause);
        if (indexVariable != null) {
            source.append(prefix).append(indexVariable).append(" = (int) ")
                    .append(selectorOperand(clause.from())).append(";\n");
        } else {
            source.append(prefix).append(fieldRef(clause.target())).append(".setDecimal(")
                    .append(expression(new Ast.Value(clause.from()))).append(");\n");
        }
        emitDebugReferenceOperand(source, prefix, program, clause.target());
    }

    private void emitVaryingIncrement(
            StringBuilder source,
            Ast.Program program,
            Ast.VaryingClause clause,
            int indent) {
        String prefix = "    ".repeat(indent);
        String indexVariable = varyingIndexVariable(clause);
        if (indexVariable != null) {
            source.append(prefix).append(indexVariable).append(" += (int) ")
                    .append(selectorOperand(clause.by())).append(";\n");
        } else {
            String fastSource = isLongFast(clause.target())
                    ? fastArithmeticOperand(clause.by()) : null;
            if (fastSource != null) {
                source.append(prefix).append(fieldRef(clause.target()))
                        .append(".add(").append(fastSource).append(");\n");
            } else {
                source.append(prefix).append(fieldRef(clause.target())).append(".add(")
                        .append(arithmeticOperand(clause.by())).append(");\n");
            }
        }
        emitDebugReferenceOperand(source, prefix, program, clause.target());
    }

    private String varyingIndexVariable(Ast.VaryingClause clause) {
        return clause.target() instanceof Ast.Field field
                ? indexVariables.get(field.name().toUpperCase(Locale.ROOT))
                : null;
    }

    private void emitEvaluate(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.Evaluate evaluate,
            int indent) {
        String prefix = "    ".repeat(indent);
        List<Ast.WhenClause> clauses = evaluate.whens();
        Ast.WhenClause other = null;
        boolean first = true;

        for (Ast.WhenClause clause : clauses) {
            if (clause.other()) {
                other = clause;
                continue;
            }
            source.append(prefix).append(first ? "if (" : "else if (");
            source.append(comparisonCondition(evaluate.subject(), clause));
            source.append(") {\n");
            emitStatements(source, program, paragraphName, clause.body(), indent + 1);
            source.append(prefix).append("}\n");
            first = false;
        }

        if (other != null) {
            if (first) {
                emitStatements(source, program, paragraphName, other.body(), indent);
            } else {
                source.append(prefix).append("else {\n");
                emitStatements(source, program, paragraphName, other.body(), indent + 1);
                source.append(prefix).append("}\n");
            }
        }
    }

    private void emitEvaluateAlso(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.EvaluateAlso evaluate,
            int indent) {
        String prefix = "    ".repeat(indent);
        boolean first = true;
        Ast.AlsoWhenClause other = null;
        for (Ast.AlsoWhenClause clause : evaluate.whens()) {
            if (clause.other()) {
                other = clause;
                continue;
            }
            StringBuilder predicate = new StringBuilder();
            for (int i = 0; i < clause.items().size(); i++) {
                if (predicate.length() > 0) {
                    predicate.append(" && ");
                }
                Ast.AlsoWhenItem item = clause.items().get(i);
                if (item.any()) {
                    predicate.append("true");
                } else if (evaluate.subjects().get(i).truth()) {
                    boolean expected = evaluate.subjects().get(i).truthValue();
                    if (item.negated()) {
                        expected = !expected;
                    }
                    String conditionCode = condition(item.condition());
                    predicate.append(expected
                            ? conditionCode : "!(" + conditionCode + ")");
                } else {
                    predicate.append(evaluateAlsoItem(
                            evaluate.subjects().get(i).operand(), item));
                }
            }
            source.append(prefix).append(first ? "if (" : "} else if (")
                    .append(predicate).append(") {\n");
            emitStatements(source, program, paragraphName, clause.body(), indent + 1);
            first = false;
        }
        if (other != null) {
            if (first) {
                emitStatements(source, program, paragraphName, other.body(), indent);
            } else {
                source.append(prefix).append("} else {\n");
                emitStatements(source, program, paragraphName, other.body(), indent + 1);
                source.append(prefix).append("}\n");
            }
        } else if (!first) {
            source.append(prefix).append("}\n");
        }
    }

    private String evaluateAlsoItem(Ast.Operand subject, Ast.AlsoWhenItem item) {
        if (item.any()) {
            return "true";
        }
        String subjectCode = comparisonOperand(subject);
        String valueCode = comparisonOperand(item.value());
        String comparison;
        if (item.thru() == null) {
            comparison = compareOperands(
                    subjectCode, subject, valueCode, item.value(), "==");
        } else {
            comparison = compareOperands(
                    subjectCode, subject, valueCode, item.value(), ">=")
                    + " && " + compareOperands(
                            subjectCode, subject,
                            comparisonOperand(item.thru()), item.thru(), "<=");
        }
        return item.negated() ? "!(" + comparison + ")" : comparison;
    }

    private void emitEvaluateTrue(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.EvaluateTrue evaluate,
            int indent) {
        String prefix = "    ".repeat(indent);
        Ast.TrueWhenClause other = null;
        boolean first = true;

        for (Ast.TrueWhenClause clause : evaluate.whens()) {
            if (clause.other()) {
                other = clause;
                continue;
            }
            source.append(prefix).append(first ? "if (" : "else if (");
            source.append(condition(clause.condition()));
            source.append(") {\n");
            emitStatements(source, program, paragraphName, clause.body(), indent + 1);
            source.append(prefix).append("}\n");
            first = false;
        }

        if (other != null) {
            if (first) {
                emitStatements(source, program, paragraphName, other.body(), indent);
            } else {
                source.append(prefix).append("else {\n");
                emitStatements(source, program, paragraphName, other.body(), indent + 1);
                source.append(prefix).append("}\n");
            }
        }
    }

    private String comparisonCondition(Ast.Operand subject, Ast.WhenClause clause) {
        String subjectCode = comparisonOperand(subject);
        String value = comparisonOperand(clause.value());
        String comparison;
        if (clause.thru() == null) {
            comparison = compareOperands(
                    subjectCode, subject, value, clause.value(), "==");
        } else {
            String thru = comparisonOperand(clause.thru());
            comparison = compareOperands(
                    subjectCode, subject, value, clause.value(), ">=")
                    + " && " + compareOperands(
                            subjectCode, subject, thru, clause.thru(), "<=");
        }
        return clause.negated() ? "!(" + comparison + ")" : comparison;
    }

    private String compareOperands(
            String leftCode, Ast.Operand left,
            String rightCode, Ast.Operand right,
            String operator) {
        if (isFieldComparisonOperand(left) || !isFieldComparisonOperand(right)) {
            return leftCode + ".compareTo(" + rightCode + ") " + operator + " 0";
        }
        return rightCode + ".compareTo(" + leftCode + ") "
                + reverseOperator(operator) + " 0";
    }

    private static String reverseOperator(String operator) {
        return switch (operator) {
            case ">" -> "<";
            case "<" -> ">";
            case ">=" -> "<=";
            case "<=" -> ">=";
            default -> operator;
        };
    }

    private void emitLinageWrite(
            StringBuilder source,
            Ast.Program program,
            Ast.FileDefinition file,
            Ast.Write write,
            int indent) {
        if (!file.linage()) {
            return;
        }
        Ast.DataItem counter = findDataItem(program, "LINAGE-COUNTER");
        if (counter == null) {
            return;
        }
        String prefix = "    ".repeat(indent);
        int id = callCounter++;
        String next = "__next" + id;
        String eop = "__eop" + id;
        String advance;
        if (write.advancingPage()) {
            advance = "0";
        } else if (write.advancingVariable() != null) {
            Ast.DataItem item = findDataItem(program, write.advancingVariable());
            advance = item == null ? "1"
                    : "((int) " + fieldName(item) + ".getLong())";
        } else {
            advance = Integer.toString(Math.max(1, write.advancingLines()));
        }
        source.append(prefix).append("int ").append(next).append(" = ");
        if (write.advancingPage()) {
            source.append("1;\n");
        } else {
            source.append("(int) ").append(fieldName(counter))
                    .append(".getLong() + ").append(advance).append(";\n");
        }
        String limit = null;
        if (file.linagePageName() != null) {
            Ast.DataItem item = findDataItem(program, file.linagePageName());
            if (item != null) {
                limit = "((int) " + fieldName(item) + ".getLong())";
            }
        }
        if (limit == null) {
            limit = Integer.toString(file.linagePageSize() > 0
                    ? file.linagePageSize() : file.linageFooting());
        }
        source.append(prefix).append("boolean ").append(eop).append(" = ")
                .append(write.advancingPage() ? "false" : next + " > " + limit)
                .append(";\n");
        source.append(prefix).append("if (").append(eop).append(") {\n");
        source.append(prefix).append("    ").append(next)
                .append(" = 1;\n");
        source.append(prefix).append("}\n");
        source.append(prefix).append(fieldName(counter))
                .append(".setDecimal(java.math.BigDecimal.valueOf(")
                .append(next).append("));\n");
        source.append(prefix).append("if (").append(eop).append(") {\n");
        emitStatements(source, program, "LINAGE", write.endOfPage(), indent + 1);
        source.append(prefix).append("} else {\n");
        emitStatements(source, program, "LINAGE", write.notEndOfPage(), indent + 1);
        source.append(prefix).append("}\n");
    }

    private void emitRead(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.Read read,
            Ast.FileDefinition file,
            int indent) {
        String prefix = "    ".repeat(indent);
        boolean relative = file.organization() == Ast.Organization.RELATIVE;
        boolean indexed = file.organization() == Ast.Organization.INDEXED;
        boolean next = read.next();
        boolean previous = read.previous();
        boolean sequentialRead = file.sequentialAccess()
                && !next && !previous
                && (!indexed || read.keyField() == null);
        appendLastRead(source, prefix, file, false);
        source.append(prefix).append(
                notOpenFor(file, Ast.FileMode.INPUT, Ast.FileMode.I_O));
        appendNotOpen(source, prefix + "    ", program, file, "47");
        source.append(prefix).append("} else {\n");
        source.append(prefix).append("{\n");
        String atEnd = fileFieldName(file.name()) + "__atEnd";
        boolean positional = !(!(sequentialRead || next || previous)
                && (indexed || relative));
        source.append(prefix).append("    boolean __afterEnd = ")
                .append(positional ? atEnd : "false").append(";\n");
        source.append(prefix).append("    byte[] __record = __afterEnd ? null : ")
                .append(fileFieldName(file.name())).append(".");
        if (indexed && (next || sequentialRead)) {
            source.append("readNext()");
        } else if (indexed && previous) {
            source.append("readPrevious()");
        } else if (indexed) {
            KeyRef key = read.keyField() == null
                    ? new KeyRef(0, file.keyOffset(), file.keyLength())
                    : keyRef(program, file, read.keyField());
            source.append("read(").append(key.index()).append(", ")
                    .append(fileStorageExpression(file)).append(".readBytes(")
                    .append(fileBaseOffset(file) + key.offset()).append(", ")
                    .append(key.length()).append("))");
        } else if (relative) {
            if (next || sequentialRead) {
                source.append("readNext()");
            } else if (previous) {
                source.append("readPrevious()");
            } else {
                source.append("read((int) ").append(fieldName(file.relativeKey()))
                        .append(".getLong())");
            }
        } else {
            source.append(previous ? "readPrevious()" : "read()");
        }
        source.append(";\n");

        List<Ast.Statement> errorStatements;
        String failureStatus;
        boolean keyRead = !sequentialRead
                && ((indexed && !next && !previous)
                        || (relative && !next && !previous));
        if (keyRead) {
            errorStatements = read.invalidKey().isEmpty() ? read.atEnd() : read.invalidKey();
            failureStatus = "23";
        } else {
            errorStatements = read.atEnd().isEmpty() ? read.invalidKey() : read.atEnd();
            failureStatus = relative && sequentialRead
                    ? fileFieldName(file.name()) + ".lastReadStatus()"
                    : "10";
        }
        List<Ast.Statement> successStatements = keyRead
                ? read.notInvalidKey()
                : read.notAtEnd();
        Ast.FileMode declarativeMode = null;
        if (hasDeclarative(program, file, Ast.FileMode.INPUT)) {
            declarativeMode = Ast.FileMode.INPUT;
        } else if (hasDeclarative(program, file, Ast.FileMode.I_O)) {
            declarativeMode = Ast.FileMode.I_O;
        } else if (file.global()) {
            declarativeMode = Ast.FileMode.INPUT;
        }
        boolean invokeDeclarative =
                errorStatements.isEmpty() && declarativeMode != null;

        if (errorStatements.isEmpty()) {
            source.append(prefix).append("    if (__record != null) {\n");
            appendStatus(source, prefix + "        ", file, "00");
            appendLastRead(source, prefix + "        ", file, true);
            source.append(prefix).append("        ").append(atEnd).append(" = false;\n");
            emitReadSuccess(source, program, read, file, prefix + "        ");
            emitStatements(
                    source, program, paragraphName, successStatements, indent + 2);
            source.append(prefix).append("    } else {\n");
            appendReadFailure(source, prefix + "        ", file, keyRead, failureStatus);
            if (invokeDeclarative) {
                emitDeclarativeCall(
                        source, prefix + "        ", program, file, declarativeMode);
            }
            source.append(prefix).append("    }\n");
        } else {
            source.append(prefix).append("    if (__record == null) {\n");
            appendReadFailure(source, prefix + "        ", file, keyRead, failureStatus);
            if (declarativeMode != null) {
                source.append(prefix).append("        if (__afterEnd) {\n");
                emitDeclarativeCall(
                        source, prefix + "            ", program, file, declarativeMode);
                source.append(prefix).append("        }\n");
            }
            emitStatements(source, program, paragraphName, errorStatements, indent + 2);
            source.append(prefix).append("    } else {\n");
            appendStatus(source, prefix + "        ", file, "00");
            appendLastRead(source, prefix + "        ", file, true);
            source.append(prefix).append("        ").append(atEnd).append(" = false;\n");
            emitReadSuccess(source, program, read, file, prefix + "        ");
            emitStatements(
                    source, program, paragraphName, successStatements, indent + 2);
            source.append(prefix).append("    }\n");
        }
        source.append(prefix).append("}\n");
        source.append(prefix).append("}\n");
    }

    private static String openMethod(Ast.FileDefinition file, Ast.FileMode mode) {
        return switch (mode) {
            case INPUT -> "openInput";
            case OUTPUT -> "openOutput";
            case EXTEND -> "openExtend";
            case I_O -> {
                if (file.organization() == Ast.Organization.LINE_SEQUENTIAL) {
                    throw new CompilerException(
                            "OPEN I-O is not supported for LINE SEQUENTIAL files");
                }
                yield file.organization() == Ast.Organization.SEQUENTIAL
                        ? "openInputOutput" : "openIO";
            }
        };
    }

    private static Ast.Declarative findDeclarative(
            Ast.Program program, Ast.FileDefinition file, Ast.FileMode mode) {
        for (Ast.Declarative declarative : program.declaratives()) {
            if (declarative.paragraphs().isEmpty()) {
                continue;
            }
            for (String name : declarative.files()) {
                if (name.equalsIgnoreCase(file.name())) {
                    return declarative;
                }
            }
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            if (!declarative.paragraphs().isEmpty()
                    && mode != null
                    && declarative.modes().contains(mode)) {
                return declarative;
            }
        }
        return null;
    }

    private static boolean hasDeclarative(
            Ast.Program program, Ast.FileDefinition file, Ast.FileMode mode) {
        return findDeclarative(program, file, mode) != null;
    }

    private void emitGlobalDeclarativeOverride(
            StringBuilder source, Ast.Program program) {
        List<Ast.Declarative> globals = new ArrayList<>();
        for (Ast.Declarative declarative : program.declaratives()) {
            if (declarative.global() && !declarative.paragraphs().isEmpty()) {
                globals.add(declarative);
            }
        }
        if (globals.isEmpty()) {
            return;
        }
        source.append("    @Override\n");
        source.append("    public boolean invokeGlobalDeclarative(String __file, String __mode) {\n");
        for (Ast.Declarative declarative : globals) {
            List<String> conditions = new ArrayList<>();
            if (!declarative.files().isEmpty()) {
                StringBuilder files = new StringBuilder("(");
                for (int i = 0; i < declarative.files().size(); i++) {
                    if (i > 0) {
                        files.append(" || ");
                    }
                    files.append("__file.equalsIgnoreCase(")
                            .append(quote(declarative.files().get(i))).append(")");
                }
                files.append(")");
                conditions.add(files.toString());
            }
            if (!declarative.modes().isEmpty()) {
                StringBuilder modes = new StringBuilder("(");
                for (int i = 0; i < declarative.modes().size(); i++) {
                    if (i > 0) {
                        modes.append(" || ");
                    }
                    modes.append("__mode.equals(")
                            .append(quote(declarative.modes().get(i).name()))
                            .append(")");
                }
                modes.append(")");
                conditions.add(modes.toString());
            }
            source.append("        if (")
                    .append(conditions.isEmpty()
                            ? "true" : String.join(" && ", conditions))
                    .append(") {\n");
            emitDeclarativeBody(source, "            ", program, declarative);
            source.append("            return true;\n");
            source.append("        }\n");
        }
        source.append("        return false;\n");
        source.append("    }\n\n");
    }

    private void emitDeclarativeCall(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.FileDefinition file,
            Ast.FileMode mode) {
        Ast.Declarative declarative = findDeclarative(program, file, mode);
        if (declarative == null) {
            source.append(prefix).append("CobolRuntime.invokeGlobalDeclarative(")
                    .append(quote(file.name())).append(", ")
                    .append(quote(mode == null ? "" : mode.name())).append(");\n");
            return;
        }
        if (hasDebugging(program)) {
            source.append(prefix).append("__debugProcedure(")
                    .append(quote(declarative.sectionName().toUpperCase(Locale.ROOT)))
                    .append(", \"USE PROCEDURE\");\n");
        }
        emitDeclarativeBody(source, prefix, program, declarative);
    }

    private void emitDeclarativeBody(
            StringBuilder source,
            String prefix,
            Ast.Program program,
            Ast.Declarative declarative) {
        List<Ast.Paragraph> all = new ArrayList<>();
        List<Integer> sectionEnds = new ArrayList<>();
        for (Ast.Declarative section : program.declaratives()) {
            int end = all.size() + section.paragraphs().size();
            all.addAll(section.paragraphs());
            for (int i = 0; i < section.paragraphs().size(); i++) {
                sectionEnds.add(end);
            }
        }
        List<Ast.Paragraph> paragraphs = declarative.paragraphs();
        int start = all.indexOf(paragraphs.get(0));
        if (start < 0) {
            return;
        }
        String index = "__decl" + callCounter++;
        String limit = "__declEnd" + callCounter++;
        source.append(prefix).append("if (__declarativeDepth == 0) {\n");
        source.append(prefix).append("__declarativeDepth++;\n");
        source.append(prefix).append("try {\n");
        source.append(prefix).append("int ").append(index).append(" = ")
                .append(start).append(";\n");
        source.append(prefix).append("int ").append(limit).append(" = ")
                .append(sectionEnds.get(start)).append(";\n");
        source.append(prefix).append("while (").append(index).append(" >= 0 && ")
                .append(index).append(" < ").append(limit).append(") {\n");
        source.append(prefix).append("    try {\n");
        source.append(prefix).append("        switch (").append(index).append(") {\n");
        for (int i = 0; i < all.size(); i++) {
            source.append(prefix).append("            case ").append(i).append(" -> {\n");
            source.append(prefix).append("                ")
                    .append(paragraphMethod(all.get(i))).append("();\n");
            source.append(prefix).append("                ").append(index)
                    .append("++;\n");
            source.append(prefix).append("            }\n");
        }
        source.append(prefix).append("            default -> ").append(index)
                .append(" = -1;\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("    } catch (CobolGotoException e) {\n");
        source.append(prefix).append("        switch (e.target()) {\n");
        for (int i = 0; i < all.size(); i++) {
            source.append(prefix).append("            case \"")
                    .append(paragraphKey(all.get(i)))
                    .append("\" -> {\n");
            source.append(prefix).append("                ").append(index)
                    .append(" = ").append(i).append(";\n");
            source.append(prefix).append("                ").append(limit)
                    .append(" = ").append(sectionEnds.get(i)).append(";\n");
            source.append(prefix).append("            }\n");
        }
        source.append(prefix).append("            default -> throw e;\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("    } catch (CobolExitSectionException e) {\n");
        source.append(prefix).append("        ").append(index).append(" = -1;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
        source.append(prefix).append("} finally {\n");
        source.append(prefix).append("__declarativeDepth--;\n");
        source.append(prefix).append("}\n");
        source.append(prefix).append("}\n");
    }

    private void emitSearch(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.Search search,
            int indent) {
        Ast.DataItem table = findDataItem(program, search.table());
        String prefix = "    ".repeat(indent);
        String indexVariable = indexVariables.get(
                table.occursIndex().toUpperCase(Locale.ROOT));
        if (indexVariable == null) {
            throw new CompilerException("Unknown index name: " + table.occursIndex());
        }
        if (search.all()) {
            emitSearchAll(
                    source, program, paragraphName, search, table, indexVariable, indent);
        } else {
            String varyingVariable = null;
            String varyingField = null;
            if (search.varying() != null) {
                varyingVariable = indexVariables.get(
                        search.varying().toUpperCase(Locale.ROOT));
                if (varyingVariable == null) {
                    Ast.DataItem varyingItem = findOptionalField(search.varying());
                    if (varyingItem == null || varyingItem.picture() == null
                            || !varyingItem.picture().isNumeric()) {
                        throw new CompilerException(
                                "Unknown SEARCH VARYING index: " + search.varying());
                    }
                    varyingField = fieldName(varyingItem);
                }
                for (String own : table.occursIndexes()) {
                    if (own.equalsIgnoreCase(search.varying())) {
                        indexVariable = varyingVariable;
                        break;
                    }
                }
            }
            source.append(prefix).append("{\n");
            source.append(prefix).append("    boolean __found = false;\n");
            source.append(prefix).append("    if (").append(indexVariable).append(" < 1) {\n");
            source.append(prefix).append("        ").append(indexVariable).append(" = 1;\n");
            source.append(prefix).append("    }\n");
            source.append(prefix).append("    for (; ")
                    .append(indexVariable).append(" <= ").append(tableCountExpression(table))
                    .append("; ").append(indexVariable).append("++");
            if (varyingVariable != null && !varyingVariable.equals(indexVariable)) {
                source.append(", ").append(varyingVariable).append("++");
            }
            source.append(") {\n");
            if (varyingField != null) {
                source.append(prefix).append("        ").append(varyingField)
                        .append(".setDecimal(java.math.BigDecimal.valueOf(")
                        .append(indexVariable).append("));\n");
            }
            source.append(prefix).append("        if (")
                    .append(condition(search.when())).append(") {\n");
            emitStatements(source, program, paragraphName, search.body(), indent + 3);
            source.append(prefix).append("            __found = true;\n");
            source.append(prefix).append("            break;\n");
            source.append(prefix).append("        }\n");
            source.append(prefix).append("    }\n");
            if (!search.atEnd().isEmpty()) {
                source.append(prefix).append("    if (!__found) {\n");
                emitStatements(source, program, paragraphName, search.atEnd(), indent + 2);
                source.append(prefix).append("    }\n");
            }
            source.append(prefix).append("}\n");
        }
    }

    private void emitSearchAll(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.Search search,
            Ast.DataItem table,
            String indexVariable,
            int indent) {
        List<Ast.Comparison> comparisons = searchAllComparisons(
                normalizeSearchAllCondition(search.when(), table), table);
        String prefix = "    ".repeat(indent);
        source.append(prefix).append("{\n");
        source.append(prefix).append("    boolean __found = false;\n");
        source.append(prefix).append("    int __low = 1;\n");
        source.append(prefix).append("    int __high = ")
                .append(tableCountExpression(table)).append(";\n");
        source.append(prefix).append("    while (__low <= __high) {\n");
        source.append(prefix).append("        int __mid = (__low + __high) >>> 1;\n");
        source.append(prefix).append("        ").append(indexVariable).append(" = __mid;\n");
        source.append(prefix).append("        int __cmp = 0;\n");
        source.append(prefix).append("        do {\n");
        for (int i = 0; i < comparisons.size(); i++) {
            Ast.Operand value = searchAllComparisonValue(comparisons.get(i), table);
            String keyReference = searchAllKeyReference(
                    comparisons.get(i), table, "__mid");
            source.append(prefix).append("            int __c").append(i).append(" = ")
                    .append(keyReference).append(".compareTo(")
                    .append(comparisonOperand(value)).append(");\n");
            source.append(prefix).append("            if (__c").append(i).append(" != 0) {\n");
            source.append(prefix).append("                __cmp = ");
            if (!table.occursKeyAscendingFlags().get(i)) {
                source.append("-");
            }
            source.append("__c").append(i).append(";\n");
            source.append(prefix).append("                break;\n");
            source.append(prefix).append("            }\n");
        }
        source.append(prefix).append("        } while (false);\n");
        source.append(prefix).append("        if (__cmp == 0) {\n");
        source.append(prefix).append("            __found = true;\n");
        source.append(prefix).append("            break;\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("        if (__cmp < 0) {\n");
        source.append(prefix).append("            __low = __mid + 1;\n");
        source.append(prefix).append("        } else {\n");
        source.append(prefix).append("            __high = __mid - 1;\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("    }\n");
        if (!search.atEnd().isEmpty()) {
            source.append(prefix).append("    if (!__found) {\n");
            emitStatements(source, program, paragraphName, search.atEnd(), indent + 2);
            source.append(prefix).append("    }\n");
        }
        if (!search.body().isEmpty()) {
            source.append(prefix).append("    if (__found) {\n");
            emitStatements(source, program, paragraphName, search.body(), indent + 2);
            source.append(prefix).append("    }\n");
        }
        source.append(prefix).append("}\n");
    }

    private String tableCountExpression(Ast.DataItem table) {
        int count = table.occurs() > 1 ? table.occurs() : table.effectiveOccurs();
        if (table.dependingOn() == null) {
            return Integer.toString(count);
        }
        return "Math.min(Math.max((int) " + fieldName(table.dependingOn())
                + ".getLong(), 0), " + count + ")";
    }

    private Ast.Condition normalizeSearchAllCondition(
            Ast.Condition condition, Ast.DataItem table) {
        if (condition instanceof Ast.And and) {
            return new Ast.And(
                    normalizeSearchAllCondition(and.left(), table),
                    normalizeSearchAllCondition(and.right(), table));
        }
        Ast.DataItem conditionItem;
        List<Ast.Expression> indices;
        List<String> qualifiers;
        if (condition instanceof Ast.IndexedConditionName indexed) {
            conditionItem = findField(indexed.name(), indexed.qualifiers());
            indices = indexed.indices();
            qualifiers = indexed.qualifiers();
        } else if (condition instanceof Ast.ConditionName name) {
            conditionItem = findField(name.name(), name.qualifiers());
            indices = List.<Ast.Expression>of(
                    new Ast.Value(new Ast.Field(table.occursIndex(), List.of())));
            qualifiers = List.of();
        } else {
            return condition;
        }
        if (conditionItem == null || conditionItem.level() != 88
                || conditionItem.conditionValues().isEmpty()) {
            return condition;
        }
        Ast.DataItem target = conditionItem.parent();
        Ast.ConditionValue conditionValue = conditionItem.conditionValues().get(0);
        Ast.Operand value = target.picture() != null && target.picture().isNumeric()
                ? new Ast.NumericLiteral(new java.math.BigDecimal(conditionValue.from()))
                : new Ast.StringLiteral(conditionValue.from());
        return new Ast.Comparison(
                new Ast.IndexedField(target.name(), indices, qualifiers), "=", value);
    }

    private static List<Ast.Comparison> searchAllComparisons(
            Ast.Condition when, Ast.DataItem table) {
        List<Ast.Comparison> comparisons = new ArrayList<>();
        collectAndComparisons(when, comparisons);
        if (comparisons.isEmpty() || table.occursKeys().isEmpty()) {
            throw new CompilerException(
                    "SEARCH ALL requires key equality conditions");
        }
        List<Ast.Comparison> ordered = new ArrayList<>();
        for (String key : table.occursKeys()) {
            for (Ast.Comparison comparison : comparisons) {
                if (searchAllValue(comparison, table, key) != null) {
                    ordered.add(comparison);
                    break;
                }
            }
        }
        if (ordered.isEmpty()) {
            throw new CompilerException(
                    "SEARCH ALL key must be " + table.occursKeys().get(0)
                            + "(" + table.occursIndex() + ")");
        }
        if (ordered.size() != comparisons.size()) {
            throw new CompilerException(
                    "SEARCH ALL WHEN contains an unknown key comparison");
        }
        return ordered;
    }

    private static Ast.Operand searchAllComparisonValue(
            Ast.Comparison comparison, Ast.DataItem table) {
        if (comparison.left() instanceof Ast.IndexedField left
                && usesSearchIndex(left, table)) {
            return comparison.right();
        }
        if (comparison.right() instanceof Ast.IndexedField right
                && usesSearchIndex(right, table)) {
            return comparison.left();
        }
        throw new CompilerException("SEARCH ALL key requires the table index");
    }

    private static void collectAndComparisons(
            Ast.Condition condition, List<Ast.Comparison> comparisons) {
        if (condition instanceof Ast.And and) {
            collectAndComparisons(and.left(), comparisons);
            collectAndComparisons(and.right(), comparisons);
            return;
        }
        if (!(condition instanceof Ast.Comparison comparison)) {
            throw new CompilerException(
                    "SEARCH ALL requires key equality comparisons joined by AND");
        }
        comparisons.add(comparison);
    }

    private String searchAllKeyReference(
            Ast.Comparison comparison, Ast.DataItem table, String searchIndexExpression) {
        Ast.IndexedField field = null;
        if (comparison.left() instanceof Ast.IndexedField left
                && usesSearchIndex(left, table)) {
            field = left;
        } else if (comparison.right() instanceof Ast.IndexedField right
                && usesSearchIndex(right, table)) {
            field = right;
        }
        if (field == null) {
            throw new CompilerException("SEARCH ALL key requires the table index");
        }
        Ast.DataItem item = findField(field.name(), field.qualifiers());
        StringBuilder arguments = new StringBuilder();
        for (Ast.Expression index : field.indices()) {
            if (arguments.length() > 0) {
                arguments.append(", ");
            }
            arguments.append(isSearchIndexExpression(index, table)
                    ? searchIndexExpression : indexCode(index));
        }
        return fieldName(item) + ".at(" + arguments + ")";
    }

    private static boolean isSearchIndexExpression(
            Ast.Expression expression, Ast.DataItem table) {
        return expression instanceof Ast.Value value
                && value.operand() instanceof Ast.Field field
                && field.name().equalsIgnoreCase(table.occursIndex());
    }

    private static Ast.Operand searchAllValue(
            Ast.Comparison comparison, Ast.DataItem table, String keyName) {
        if (comparison.left() instanceof Ast.IndexedField left
                && left.name().equalsIgnoreCase(keyName)
                && usesSearchIndex(left, table)) {
            return comparison.right();
        }
        if (comparison.right() instanceof Ast.IndexedField right
                && right.name().equalsIgnoreCase(keyName)
                && usesSearchIndex(right, table)) {
            return comparison.left();
        }
        return null;
    }

    private static boolean usesSearchIndex(Ast.IndexedField field, Ast.DataItem table) {
        for (Ast.Expression expression : field.indices()) {
            if (isSearchIndexExpression(expression, table)) {
                return true;
            }
        }
        return false;
    }

    private void emitCall(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            Ast.Call call,
            int indent) {
        int callId = callCounter++;
        String prefix = "    ".repeat(indent);
        String callVariable = "__call" + callId;
        String okVariable = "__ok" + callId;
        source.append(prefix).append("{\n");
        for (int i = 0; i < call.using().size(); i++) {
            if (call.using().get(i).operand() instanceof Ast.IndexedField
                    || call.using().get(i).operand() instanceof Ast.IndexedSlice
                    || call.using().get(i).operand() instanceof Ast.ReferenceModification) {
                source.append(prefix).append("    CobolField __arg").append(callId)
                        .append("_").append(i).append(" = ")
                        .append(fieldRef(call.using().get(i).operand())).append(";\n");
            }
        }
        if (call.returning() instanceof Ast.IndexedField indexedReturn) {
            source.append(prefix).append("    CobolField __ret").append(callId)
                    .append(" = ").append(fieldRef(indexedReturn)).append(";\n");
        }
        source.append(prefix).append("    CobolCall ").append(callVariable)
                .append(" = new CobolCall(").append(stringOperand(call.program()));
        for (int i = 0; i < call.using().size(); i++) {
            source.append(",\n").append(prefix).append("        ")
                    .append(callArgumentExpression(
                            program, call.using().get(i), callId, i));
        }
        source.append(");\n");

        if (!call.hasOnException()) {
            source.append(prefix).append("    CobolRuntime.call(")
                    .append(callVariable).append(");\n");
            emitReturnCode(source, prefix + "    ", callVariable);
            emitCallReturn(source, call, callVariable, callId, prefix + "    ");
            emitStatements(
                    source, program, paragraphName, call.notOnException(), indent + 1);
        } else if (call.notOnException().isEmpty()) {
            source.append(prefix).append("    try {\n");
            source.append(prefix).append("        CobolRuntime.call(")
                    .append(callVariable).append(");\n");
            emitReturnCode(source, prefix + "        ", callVariable);
            emitCallReturn(source, call, callVariable, callId, prefix + "        ");
            source.append(prefix).append("    } catch (CobolCallException __callError")
                    .append(callId).append(") {\n");
            emitStatements(
                    source, program, paragraphName, call.onException(), indent + 2);
            source.append(prefix).append("    }\n");
        } else {
            source.append(prefix).append("    boolean ").append(okVariable)
                    .append(" = true;\n");
            source.append(prefix).append("    try {\n");
            source.append(prefix).append("        CobolRuntime.call(")
                    .append(callVariable).append(");\n");
            emitReturnCode(source, prefix + "        ", callVariable);
            emitCallReturn(source, call, callVariable, callId, prefix + "        ");
            source.append(prefix).append("    } catch (CobolCallException __callError")
                    .append(callId).append(") {\n");
            source.append(prefix).append("        ").append(okVariable).append(" = false;\n");
            emitStatements(
                    source, program, paragraphName, call.onException(), indent + 2);
            source.append(prefix).append("    }\n");
            source.append(prefix).append("    if (").append(okVariable).append(") {\n");
            emitStatements(
                    source, program, paragraphName, call.notOnException(), indent + 2);
            source.append(prefix).append("    }\n");
        }
        source.append(prefix).append("}\n");
    }

    private static void emitReturnCode(
            StringBuilder source, String indent, String callVariable) {
        source.append(indent).append("f_RETURN_CODE.setDecimal(BigDecimal.valueOf(")
                .append(callVariable).append(".returnCode()));\n");
    }

    private void emitCallReturn(
            StringBuilder source,
            Ast.Call call,
            String callVariable,
            int callId,
            String indent) {
        if (call.returning() == null) {
            return;
        }
        String target = call.returning() instanceof Ast.IndexedField
                ? "__ret" + callId
                : fieldName(((Ast.Field) call.returning()).name());
        source.append(indent).append("if (").append(callVariable)
                .append(".returnValue() != null) {\n");
        source.append(indent).append("    ").append(target).append(".setBytes(")
                .append(callVariable).append(".returnValue());\n");
        source.append(indent).append("}\n");
    }

    private void emitSetCondition(
            StringBuilder source, Ast.SetCondition setCondition, int indent) {
        String prefix = "    ".repeat(indent);
        for (String conditionName : setCondition.conditions()) {
            Integer switchIndex = switchNumber(currentProgram, conditionName);
            if (switchIndex != null) {
                boolean value = setCondition.truth();
                if (isOffSwitchCondition(currentProgram, conditionName)) {
                    value = !value;
                }
                source.append(prefix).append("CobolRuntime.setSwitch(")
                        .append(switchIndex).append(", ").append(value).append(");\n");
                continue;
            }
            Ast.DataItem condition = findDataItem(currentProgram, conditionName);
            Ast.DataItem target = condition.parent();
            if (!setCondition.truth()) {
                if (target.picture() != null && target.picture().isNumeric()) {
                    source.append(prefix).append(fieldName(target))
                            .append(".setDecimal(BigDecimal.ZERO);\n");
                } else {
                    source.append(prefix).append(fieldName(target))
                            .append(".initialize();\n");
                }
                continue;
            }
            Ast.ConditionValue value = condition.conditionValues().get(0);
            if (target.picture() != null && target.picture().isNumeric()) {
                source.append(prefix).append(fieldName(target))
                        .append(".setDecimal(new BigDecimal(")
                        .append(quote(value.from())).append("));\n");
            } else {
                source.append(prefix).append(fieldName(target))
                        .append(".setString(").append(quote(value.from())).append(");\n");
            }
        }
    }

    private void emitSetIndex(
            StringBuilder source, Ast.SetIndex setIndex, int indent) {
        String prefix = "    ".repeat(indent);
        for (Ast.Operand target : setIndex.targets()) {
            String indexVariable = null;
            if (target instanceof Ast.Field field) {
                indexVariable =
                        indexVariables.get(field.name().toUpperCase(Locale.ROOT));
            }
            if (indexVariable != null) {
                source.append(prefix).append(indexVariable);
                switch (setIndex.mode()) {
                    case TO -> source.append(" = (int) ");
                    case UP -> source.append(" += (int) ");
                    case DOWN -> source.append(" -= (int) ");
                }
                source.append(selectorOperand(setIndex.value())).append(";\n");
                continue;
            }
            String reference = fieldRef(target);
            String value = "java.math.BigDecimal.valueOf("
                    + selectorOperand(setIndex.value()) + ")";
            switch (setIndex.mode()) {
                case TO -> source.append(prefix).append(reference)
                        .append(".setDecimal(").append(value).append(");\n");
                case UP -> source.append(prefix).append(reference)
                        .append(".setDecimal(").append(reference)
                        .append(".getDecimal().add(").append(value).append("));\n");
                case DOWN -> source.append(prefix).append(reference)
                        .append(".setDecimal(").append(reference)
                        .append(".getDecimal().subtract(").append(value).append("));\n");
            }
        }
    }

    private void emitInitialize(
            StringBuilder source, Ast.Initialize initialize, int indent) {
        String prefix = "    ".repeat(indent);
        Map<String, Ast.InitializeReplacement> replacements = new LinkedHashMap<>();
        for (Ast.InitializeReplacement replacement : initialize.replacements()) {
            replacements.put(
                    replacement.category().toUpperCase(Locale.ROOT), replacement);
        }
        List<Ast.Operand> targets = initialize.targets().isEmpty()
                ? List.of(initialize.target()) : initialize.targets();
        for (Ast.Operand currentTarget : targets) {
        if (currentTarget instanceof Ast.Field field) {
            Ast.DataItem target = findField(field);
            if (target.elementary()) {
                emitInitializeValue(
                        source, prefix, target, fieldName(target), replacements);
                continue;
            }
            if (target.level() == 66) {
                int start = target.offset();
                int end = target.offset() + target.length();
                for (Ast.DataItem item : currentProgram.dataItems()) {
                    if (!item.elementary()
                            || item.offset() < start
                            || item.offset() + item.length() > end
                            || isRedefinesSubordinate(item)
                            || (!initialize.withFiller() && isFillerItem(item))) {
                        continue;
                    }
                    emitInitializeValue(
                            source, prefix, item, fieldName(item), replacements);
                }
                continue;
            }
            for (Ast.DataItem item : currentProgram.dataItems()) {
                if (item.elementary()
                        && isDescendant(item, target)
                        && !isRedefinesSubordinate(item)
                        && (initialize.withFiller() || !isFillerItem(item))) {
                    emitInitializeValue(
                            source, prefix, item, fieldName(item), replacements);
                }
            }
            continue;
        }
        if (currentTarget instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = findField(indexed.name(), indexed.qualifiers());
            if (!item.elementary()) {
                if (indexed.indices().size() != 1) {
                    throw new CompilerException(
                            "INITIALIZE group table element requires one subscript: "
                                    + indexed.name());
                }
                String index = indexCode(indexed.indices().get(0));
                for (Ast.DataItem child : currentProgram.dataItems()) {
                    if (!child.elementary()
                            || !isDescendant(child, item)
                            || isRedefinesSubordinate(child)
                            || (!initialize.withFiller() && isFillerItem(child))) {
                        continue;
                    }
                    if (child.tableDimensions().size() > 1) {
                        throw new CompilerException(
                                "INITIALIZE group table element does not support "
                                        + "nested OCCURS: " + child.name());
                    }
                    emitInitializeValue(
                            source, prefix, child,
                            fieldName(child) + ".at(" + index + ")",
                            replacements);
                }
                continue;
            }
            emitInitializeValue(
                    source, prefix, item, fieldRef(indexed), replacements);
            continue;
        }
        throw new CompilerException(
                "INITIALIZE target must be a data item: " + currentTarget);
        }
    }

    private static boolean isRedefinesSubordinate(Ast.DataItem item) {
        for (Ast.DataItem current = item;
                current != null; current = current.parent()) {
            if (current.redefines() != null) {
                return true;
            }
        }
        return false;
    }

    private void emitInitializeValue(
            StringBuilder source,
            String prefix,
            Ast.DataItem item,
            String reference,
            Map<String, Ast.InitializeReplacement> replacements) {
        String category;
        if (item.picture().numericEdited()) {
            category = "NUMERIC-EDITED";
        } else if (item.picture().alphanumericEdited()) {
            category = "ALPHANUMERIC-EDITED";
        } else if (item.alphabetic()) {
            category = "ALPHABETIC";
        } else {
            category = switch (item.picture().kind()) {
                case ALPHANUMERIC -> "ALPHANUMERIC";
                case NATIONAL -> "NATIONAL";
                case NUMERIC -> "NUMERIC";
            };
        }
        Ast.InitializeReplacement replacement = replacements.get(category);
        if (replacement == null) {
            if (!replacements.isEmpty()) {
                return;
            }
            source.append(prefix).append(reference).append(".initialize();\n");
        } else if (replacement.identifier()) {
            source.append(prefix).append(reference).append(".setFrom(")
                    .append(fieldRef(new Ast.Field(replacement.value(), List.of())))
                    .append(");\n");
        } else if (item.picture().isNumeric()) {
            source.append(prefix).append(reference).append(".setDecimal(new BigDecimal(")
                    .append(quote(replacement.value())).append("));\n");
        } else {
            source.append(prefix).append(reference).append(".setString(")
                    .append(quote(replacement.value())).append(");\n");
        }
    }

    private static void appendStatus(
            StringBuilder source, String prefix, Ast.FileDefinition file, String status) {
        if (file.fileStatus() != null) {
            source.append(prefix).append(fieldName(file.fileStatus()))
                    .append(".setBytes(\"").append(status)
                    .append("\".getBytes(java.nio.charset.StandardCharsets.UTF_8));\n");
        }
    }

    private void appendNotOpen(
            StringBuilder source, String prefix, Ast.Program program,
            Ast.FileDefinition file, String status) {
        boolean declarative = hasDeclarative(program, file, null) || file.global();
        if (file.fileStatus() != null) {
            source.append(prefix).append(fieldName(file.fileStatus()))
                    .append(".setBytes(\"").append(status)
                    .append("\".getBytes(java.nio.charset.StandardCharsets.UTF_8));\n");
        } else if (!declarative) {
            source.append(prefix).append("throw new CobolFileException(")
                    .append(quote(file.name())).append(", \"").append(status).append("\");\n");
        }
        if (declarative) {
            emitDeclarativeCall(source, prefix, program, file, null);
        }
    }

    private void appendReadFailure(
            StringBuilder source, String prefix, Ast.FileDefinition file,
            boolean keyRead, String failureStatus) {
        if (keyRead) {
            appendStatus(source, prefix, file, failureStatus);
            return;
        }
        if (file.fileStatus() != null) {
            String statusExpression = failureStatus.matches("\\d+")
                    ? quote(failureStatus) : failureStatus;
            source.append(prefix).append(fieldName(file.fileStatus()))
                    .append(".setBytes((__afterEnd ? \"46\" : ")
                    .append(statusExpression)
                    .append(").getBytes(java.nio.charset.StandardCharsets.UTF_8));\n");
        }
        source.append(prefix).append(fileFieldName(file.name())).append("__atEnd = true;\n");
    }

    private static void appendLastRead(
            StringBuilder source, String prefix, Ast.FileDefinition file, boolean value) {
        source.append(prefix).append(fileFieldName(file.name())).append("__lastRead = ")
                .append(value).append(";\n");
    }

    private static void appendResetPosition(
            StringBuilder source, String prefix, Ast.FileDefinition file) {
        appendLastRead(source, prefix, file, false);
        source.append(prefix).append(fileFieldName(file.name())).append("__atEnd = false;\n");
    }

    private void appendNoPriorRead(
            StringBuilder source, String prefix, Ast.Program program, Ast.FileDefinition file) {
        if (!file.sequentialAccess()) {
            return;
        }
        source.append(prefix).append("} else if (!").append(fileFieldName(file.name()))
                .append("__lastRead) {\n");
        appendStatus(source, prefix + "    ", file, "43");
        emitDeclarativeCall(source, prefix + "    ", program, file, Ast.FileMode.I_O);
    }

    private static String notOpenFor(Ast.FileDefinition file, Ast.FileMode... modes) {
        String name = fileFieldName(file.name());
        if (isSharedFile(file)) {
            return "if (!" + name + ".isOpen()) {\n";
        }
        StringBuilder condition = new StringBuilder("if (!").append(name).append(".isOpen()");
        condition.append(" || !(");
        for (int i = 0; i < modes.length; i++) {
            if (i > 0) {
                condition.append(" || ");
            }
            condition.append(name).append("__mode.equals(\"").append(modes[i].name())
                    .append("\")");
        }
        return condition.append(")) {\n").toString();
    }

    private String writeRecordBytes(
            Ast.Program program, Ast.FileDefinition file, Ast.Operand from) {
        if (file.varying() && file.dependingOn() != null) {
            Ast.DataItem lengthItem = findDataItem(program, file.dependingOn());
            String length = lengthItem == null
                    ? String.valueOf(file.recordLength())
                    : "((int) " + fieldName(lengthItem) + ".getLong())";
            if (from == null) {
                return fileStorageExpression(file) + ".readBytes("
                        + fileBaseOffset(file) + ", " + length + ")";
            }
            return "CobolRuntime.padRecord(" + operandBytes(from) + ", "
                    + length + ")";
        }
        if (from == null) {
            return fileRecordBytes(file, file.recordLength());
        }
        return "CobolRuntime.padRecord(" + operandBytes(from) + ", "
                + file.recordLength() + ")";
    }

    private void emitReadSuccess(
            StringBuilder source,
            Ast.Program program,
            Ast.Read read,
            Ast.FileDefinition file,
            String prefix) {
        if (debugNamesFile(program, file)) {
            emitDebugFile(source, prefix, program, file,
                    "new String(__record, " + charsetExpression(encodingContext) + ")");
        }
        if (!file.varying()) {
            source.append(prefix).append(fileStorageExpression(file)).append(".writeBytes(")
                    .append(fileBaseOffset(file)).append(", __record);\n");
            emitReadInto(source, program, read, file, prefix);
            return;
        }
        source.append(prefix).append(fileStorageExpression(file)).append(".writeBytes(")
                .append(fileBaseOffset(file)).append(", ")
                .append(file.recordLength()).append(", __record);\n");
        if (file.dependingOn() != null) {
            Ast.DataItem lengthItem = findDataItem(program, file.dependingOn());
            if (lengthItem != null) {
                source.append(prefix).append(fieldName(lengthItem))
                        .append(".setDecimal(java.math.BigDecimal.valueOf(__record.length));\n");
            }
        }
        emitReadInto(source, program, read, file, prefix, "__record");
    }

    private void emitReadInto(
            StringBuilder source,
            Ast.Program program,
            Ast.Read read,
            Ast.FileDefinition file,
            String indent) {
        emitReadInto(source, program, read, file, indent, null);
    }

    private void emitReadInto(
            StringBuilder source,
            Ast.Program program,
            Ast.Read read,
            Ast.FileDefinition file,
            String indent,
            String recordBytes) {
        if (file.organization() == Ast.Organization.RELATIVE && file.relativeKey() != null) {
            source.append(indent).append(fieldName(file.relativeKey()))
                    .append(".setDecimal(java.math.BigDecimal.valueOf(")
                    .append(fileFieldName(file.name())).append(".currentKey()));\n");
        }
        if (read.into() == null) {
            return;
        }
        String bytes = recordBytes != null
                ? recordBytes
                : fileRecordBytes(file, file.recordLength());
        Ast.Operand target = read.into();
        if (target instanceof Ast.Field field) {
            Ast.DataItem item = findField(field);
            if (item.elementary()) {
                source.append(indent).append(fieldName(item))
                        .append(".setBytes(").append(bytes).append(");\n");
            } else {
                source.append(indent).append(storageExpression(item)).append(".writeBytes(")
                        .append(offsetExpression(item)).append(", ")
                        .append(item.length()).append(", ")
                        .append(bytes).append(");\n");
            }
            return;
        }
        if (target instanceof Ast.IndexedField
                || target instanceof Ast.IndexedSlice
                || target instanceof Ast.ReferenceModification) {
            source.append(indent).append(fieldRef(target))
                    .append(".setBytes(").append(bytes).append(");\n");
            return;
        }
        throw new CompilerException("READ INTO requires a data item: " + target);
    }

    private void emitAssignBytes(
            StringBuilder source, Ast.Operand target, String bytes, String indent) {
        if (target instanceof Ast.Field field) {
            Ast.DataItem item = findField(field);
            if (item.elementary()) {
                source.append(indent).append(fieldName(item))
                        .append(".setBytes(").append(bytes).append(");\n");
            } else {
                source.append(indent).append(storageExpression(item)).append(".writeBytes(")
                        .append(offsetExpression(item)).append(", ")
                        .append(item.length()).append(", ")
                        .append(bytes).append(");\n");
            }
            return;
        }
        if (target instanceof Ast.IndexedField
                || target instanceof Ast.IndexedSlice
                || target instanceof Ast.ReferenceModification) {
            source.append(indent).append(fieldRef(target))
                    .append(".setBytes(").append(bytes).append(");\n");
            return;
        }
        throw new CompilerException("Expected a data item: " + target);
    }

    private static boolean isDescendant(Ast.DataItem item, Ast.DataItem ancestor) {
        for (Ast.DataItem parent = item.parent(); parent != null; parent = parent.parent()) {
            if (parent == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static int workingStorageLength(Ast.Program program) {
        int start = program.recordSize();
        for (Ast.DataItem item : program.linkageItems()) {
            start = Math.min(start, item.offset());
        }
        return start;
    }

    private static boolean isScalarGroup(Ast.DataItem item) {
        return !item.elementary()
                && item.effectiveOccurs() <= 1
                && item.level() != 88;
    }

    private static boolean isFillerItem(Ast.DataItem item) {
        for (Ast.DataItem current = item; current != null; current = current.parent()) {
            if (current.filler()) {
                return true;
            }
        }
        return false;
    }

    private void emitCorrespondingMove(
            StringBuilder source, String prefix, Ast.Move move) {
        Ast.DataItem sourceGroup = findField((Ast.Field) move.source());
        for (Ast.Operand target : move.targets()) {
            Ast.DataItem targetGroup;
            String targetSuffix = "";
            if (target instanceof Ast.Field targetField) {
                targetGroup = findField(targetField);
            } else {
                Ast.IndexedField indexed = (Ast.IndexedField) target;
                targetGroup = findField(indexed.name(), indexed.qualifiers());
                StringBuilder arguments = new StringBuilder();
                for (Ast.Expression index : indexed.indices()) {
                    if (arguments.length() > 0) {
                        arguments.append(", ");
                    }
                    arguments.append(indexCode(index));
                }
                targetSuffix = ".at(" + arguments + ")";
            }
            for (Ast.DataItem targetItem : currentProgram.dataItems()) {
                if (targetItem.level() == 88 || targetItem.level() == 66
                        || !isDescendant(targetItem, targetGroup)
                        || isUnderRedefines(targetItem, targetGroup)) {
                    continue;
                }
                Ast.DataItem sourceItem = findCorrespondingItem(
                        sourceGroup, targetItem, targetGroup);
                if (sourceItem == null
                        || isUnderRedefines(sourceItem, sourceGroup)) {
                    continue;
                }
                if (!targetItem.elementary() && !sourceItem.elementary()) {
                    continue;
                }
                if (sourceItem.occurs() > 1 || targetItem.occurs() > 1) {
                    continue;
                }
                if (targetItem.elementary()) {
                    source.append(prefix).append(fieldName(targetItem))
                            .append(targetSuffix).append(".setFrom(")
                            .append(fieldName(sourceItem)).append(");\n");
                } else {
                    source.append(prefix).append(fieldName(targetItem))
                            .append(targetSuffix).append(".setBytes(")
                            .append(fieldName(sourceItem)).append(".getBytes());\n");
                }
            }
        }
    }

    private void emitCorrespondingTableMove(
            StringBuilder source,
            String prefix,
            Ast.DataItem target,
            Ast.DataItem sourceItem) {
        if (target.occurs() != sourceItem.occurs()) {
            return;
        }
        if (target.tableDimensions().size() > 1
                || sourceItem.tableDimensions().size() > 1) {
            throw new CompilerException(
                    "MOVE CORRESPONDING does not support nested OCCURS: "
                            + target.name());
        }
        int id = callCounter++;
        String index = "__corrIndex" + id;
        source.append(prefix).append("for (int ").append(index).append(" = 1; ")
                .append(index).append(" <= ").append(target.occurs())
                .append("; ").append(index).append("++) {\n");
        source.append(prefix).append("    ").append(fieldName(target))
                .append(".at(").append(index).append(").setFrom(")
                .append(fieldName(sourceItem)).append(".at(").append(index)
                .append("));\n");
        source.append(prefix).append("}\n");
    }

    private Ast.DataItem findCorrespondingItem(
            Ast.DataItem group, Ast.DataItem targetItem, Ast.DataItem targetGroup) {
        for (Ast.DataItem item : currentProgram.dataItems()) {
            if (item.level() != 88
                    && item.level() != 66
                    && isDescendant(item, group)
                    && item.name().equalsIgnoreCase(targetItem.name())
                    && sameCorrespondingPath(item, group, targetItem, targetGroup)) {
                return item;
            }
        }
        return null;
    }

    private static boolean isUnderRedefines(
            Ast.DataItem item, Ast.DataItem root) {
        for (Ast.DataItem current = item;
                current != null && current != root;
                current = current.parent()) {
            if (current.redefines() != null && !current.redefines().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static boolean sameCorrespondingPath(
            Ast.DataItem item, Ast.DataItem group,
            Ast.DataItem targetItem, Ast.DataItem targetGroup) {
        List<String> sourcePath = relativePath(item, group);
        List<String> targetPath = relativePath(targetItem, targetGroup);
        if (sourcePath.size() != targetPath.size()) {
            return false;
        }
        for (int index = 0; index < sourcePath.size(); index++) {
            if (!sourcePath.get(index).equalsIgnoreCase(targetPath.get(index))) {
                return false;
            }
        }
        return true;
    }

    private static List<String> relativePath(Ast.DataItem item, Ast.DataItem group) {
        List<String> path = new ArrayList<>();
        for (Ast.DataItem current = item.parent();
                current != null && current != group;
                current = current.parent()) {
            path.add(0, current.name());
        }
        return path;
    }

    private void emitMove(
            StringBuilder source,
            Ast.Program program,
            Ast.Operand moveSource,
            Ast.Operand target,
            String prefix) {
        Ast.DataItem targetItem = fieldLikeItem(target);
        Ast.DataItem sourceItem = fieldLikeItem(moveSource);
        if (targetItem != null) {
            Ast.DataItem renamed = singleRenamesTarget(targetItem);
            if (renamed != null) {
                target = new Ast.Field(renamed.name(), List.of());
                targetItem = renamed;
            }
        }
        if (sourceItem != null) {
            Ast.DataItem renamed = singleRenamesTarget(sourceItem);
            if (renamed != null) {
                moveSource = new Ast.Field(renamed.name(), List.of());
                sourceItem = renamed;
            }
        }
        boolean targetGroup = targetItem != null && !targetItem.elementary();
        boolean sourceGroup = sourceItem != null && !sourceItem.elementary();

        if (targetGroup) {
            if (moveSource instanceof Ast.NumericLiteral literal
                    && literal.zeroFigurative()) {
                source.append(prefix).append(storageExpression(targetItem)).append(".fill(")
                        .append(offsetExpression(targetItem)).append(", ")
                        .append(targetItem.length()).append(", (byte) '0');\n");
                return;
            }
            if (moveSource instanceof Ast.SpecialLiteral literal) {
                String fillValue = switch (literal.kind()) {
                    case LOW_VALUE -> "(byte) 0";
                    case HIGH_VALUE -> "(byte) 0xFF";
                    case QUOTE -> "(byte) '\"'";
                };
                source.append(prefix).append(storageExpression(targetItem)).append(".fill(")
                        .append(offsetExpression(targetItem)).append(", ")
                        .append(targetItem.length()).append(", ")
                        .append(fillValue).append(");\n");
                return;
            }
            source.append(prefix).append(fieldRef(target)).append(".setBytes(")
                    .append(groupMoveBytes(moveSource, sourceItem, sourceGroup))
                    .append(");\n");
            return;
        }

        String targetCode = fieldRef(target);
        if (sourceGroup) {
            if (targetItem != null && targetItem.picture() != null
                    && targetItem.picture().alphanumericEdited()) {
                source.append(prefix).append(targetCode).append(".setStringRaw(")
                        .append(fieldRef(moveSource)).append(".getString());\n");
            } else if (targetItem != null && targetItem.picture() != null
                    && !targetItem.picture().isNumeric()
                    && !targetItem.picture().edited()) {
                source.append(prefix).append(targetCode).append(".setString(")
                        .append(fieldRef(moveSource)).append(".getString());\n");
            } else {
                source.append(prefix).append(targetCode).append(".setBytes(")
                        .append(fieldRef(moveSource)).append(".getBytes());\n");
            }
            return;
        }
        if (moveSource instanceof Ast.Field
                || moveSource instanceof Ast.IndexedField
                || moveSource instanceof Ast.IndexedSlice
                || moveSource instanceof Ast.ReferenceModification) {
            source.append(prefix).append(targetCode).append(".setFrom(")
                    .append(fieldRef(moveSource)).append(");\n");
        } else if (moveSource instanceof Ast.SpecialLiteral literal) {
            if (targetItem != null && targetItem.picture() != null
                    && targetItem.picture().alphanumericEdited()) {
                byte fillValue = switch (literal.kind()) {
                    case LOW_VALUE -> (byte) 0;
                    case HIGH_VALUE -> (byte) 0xFF;
                    case QUOTE -> (byte) '"';
                };
                source.append(prefix).append(targetCode)
                        .append(".fillAlphanumericEdited((byte) ")
                        .append(fillValue).append(");\n");
            } else {
                switch (literal.kind()) {
                    case LOW_VALUE -> source.append(prefix).append(targetCode)
                            .append(".fill((byte) 0);\n");
                    case HIGH_VALUE -> source.append(prefix).append(targetCode)
                            .append(".fill((byte) 0xFF);\n");
                    case QUOTE -> source.append(prefix).append(targetCode)
                            .append(".fill((byte) '\"');\n");
                }
            }
        } else if (moveSource instanceof Ast.StringLiteral literal) {
            source.append(prefix).append(targetCode).append(".setString(")
                    .append(quote(literal.value())).append(");\n");
        } else if (moveSource instanceof Ast.NumericLiteral literal) {
            if (targetItem != null && targetItem.picture() != null
                    && !targetItem.picture().isNumeric()
                    && !targetItem.picture().edited()) {
                if (literal.zeroFigurative()
                        && (targetItem.picture().kind() == Picture.Kind.ALPHANUMERIC
                                || targetItem.picture().kind() == Picture.Kind.NATIONAL)) {
                    source.append(prefix).append(targetCode).append(".setString(\"0\".repeat(")
                            .append(targetItem.picture().characterLength()).append("));\n");
                } else {
                    String literalText = literal.text();
                    if (literalText.startsWith("-") || literalText.startsWith("+")) {
                        literalText = literalText.substring(1);
                    }
                    source.append(prefix).append(targetCode).append(".setString(")
                            .append(quote(literalText)).append(");\n");
                }
            } else {
                source.append(prefix).append(targetCode).append(".setDecimal(new BigDecimal(")
                        .append(quote(literal.value().toPlainString())).append("));\n");
            }
        } else if (moveSource instanceof Ast.FunctionCall function) {
            boolean textualTarget = targetItem != null
                    && targetItem.picture() != null
                    && !targetItem.picture().isNumeric()
                    && !targetItem.picture().edited();
            String functionName = function.name().toUpperCase(Locale.ROOT);
            boolean numericFunction = functionResultIsNumeric(function);
            if (numericFunction && !textualTarget) {
                source.append(prefix).append(targetCode).append(".setDecimal(")
                        .append(functionDecimal(function)).append(");\n");
            } else if (textualTarget && numericFunction
                    && (functionName.equals("DATE-OF-INTEGER")
                            || functionName.equals("DAY-OF-INTEGER"))) {
                source.append(prefix).append(targetCode).append(".setString(")
                        .append(functionString(function)).append(");\n");
            } else if (textualTarget && numericFunction) {
                source.append(prefix).append(targetCode).append(".setString(")
                        .append("new java.math.BigDecimal(")
                        .append(functionDecimal(function))
                        .append(").toPlainString());\n");
            } else {
                source.append(prefix).append(targetCode).append(".setString(")
                        .append(functionString(function)).append(");\n");
            }
        } else {
            throw new CompilerException("Unsupported MOVE source: " + moveSource);
        }
    }

    private Ast.DataItem fieldLikeItem(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            return findField(field);
        }
        if (operand instanceof Ast.IndexedField indexed) {
            return findField(indexed.name(), indexed.qualifiers());
        }
        if (operand instanceof Ast.IndexedSlice slice) {
            return findField(slice.name(), slice.qualifiers());
        }
        if (operand instanceof Ast.ReferenceModification reference) {
            return findField(reference.name(), reference.qualifiers());
        }
        return null;
    }

    private String groupMoveBytes(
            Ast.Operand moveSource, Ast.DataItem sourceItem, boolean sourceGroup) {
        if (sourceGroup) {
            return fieldRef(moveSource) + ".getBytes()";
        }
        String charset = charsetExpression(encodingContext);
        if (moveSource instanceof Ast.Field
                || moveSource instanceof Ast.IndexedField
                || moveSource instanceof Ast.IndexedSlice
                || moveSource instanceof Ast.ReferenceModification) {
            return fieldRef(moveSource) + ".getBytes()";
        }
        if (moveSource instanceof Ast.StringLiteral literal) {
            return quote(literal.value()) + ".getBytes(" + charset + ")";
        }
        if (moveSource instanceof Ast.NumericLiteral literal) {
            String text = literal.text();
            if (text.startsWith("-") || text.startsWith("+")) {
                text = text.substring(1);
            }
            return quote(text) + ".getBytes(" + charset + ")";
        }
        if (moveSource instanceof Ast.FunctionCall function) {
            if (functionResultIsNumeric(function)) {
                return functionDecimal(function) + ".toPlainString().getBytes(" + charset + ")";
            }
            return functionString(function) + ".getBytes(" + charset + ")";
        }
        throw new CompilerException("Unsupported MOVE source: " + moveSource);
    }

    private void emitCorrespondingArithmetic(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            int indent,
            Ast.Operand sourceOperand,
            List<Ast.Operand> targets,
            boolean subtract,
            boolean rounded,
            boolean hasOnSizeError,
            List<Ast.Statement> onSizeError,
            List<Ast.Statement> notOnSizeError) {
        String verb = subtract ? "SUBTRACT" : "ADD";
        Ast.DataItem sourceGroup = findField((Ast.Field) sourceOperand);
        Map<Ast.DataItem, Ast.DataItem> pairs = new LinkedHashMap<>();
        for (Ast.Operand target : targets) {
            Ast.DataItem targetGroup = findField((Ast.Field) target);
            for (Ast.DataItem targetItem : program.dataItems()) {
                if (targetItem.level() == 88
                        || !targetItem.elementary()
                        || !isDescendant(targetItem, targetGroup)) {
                    continue;
                }
                Ast.DataItem sourceItem = findCorrespondingItem(
                        sourceGroup, targetItem, targetGroup);
                if (sourceItem == null) {
                    continue;
                }
                if (targetItem.effectiveOccurs() > 1
                        || sourceItem.effectiveOccurs() > 1) {
                    continue;
                }
                if (!sourceItem.picture().isNumeric()
                        || (!targetItem.picture().isNumeric()
                                && !targetItem.picture().edited())) {
                    throw new CompilerException(
                            verb + " CORRESPONDING requires numeric corresponding items: "
                                    + targetItem.name());
                }
                pairs.put(targetItem, sourceItem);
            }
        }
        String prefix = "    ".repeat(indent);
        String operation = subtract ? "subtract" : "add";
        if (!hasOnSizeError && notOnSizeError.isEmpty()) {
            for (Map.Entry<Ast.DataItem, Ast.DataItem> pair : pairs.entrySet()) {
                emitCorrespondingArithmeticPair(
                        source, prefix, pair, operation, rounded, null, null, 0);
            }
            return;
        }
        int id = callCounter++;
        String mode = rounded ? "RoundingMode.HALF_UP" : "RoundingMode.DOWN";
        String sizeError = "__corrSizeError" + id;
        source.append(prefix).append("{\n");
        source.append(prefix).append("    boolean ").append(sizeError)
                .append(" = false;\n");
        for (Map.Entry<Ast.DataItem, Ast.DataItem> pair : pairs.entrySet()) {
            emitCorrespondingArithmeticPair(
                    source, prefix + "    ", pair, operation, rounded,
                    sizeError, mode, id);
        }
        source.append(prefix).append("    if (").append(sizeError).append(") {\n");
        emitStatements(source, program, paragraphName, onSizeError, indent + 2);
        source.append(prefix).append("    } else {\n");
        emitStatements(source, program, paragraphName, notOnSizeError, indent + 2);
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private void emitCorrespondingArithmeticPair(
            StringBuilder source,
            String prefix,
            Map.Entry<Ast.DataItem, Ast.DataItem> pair,
            String operation,
            boolean rounded,
            String sizeError,
            String mode,
            int id) {
        Ast.DataItem targetItem = pair.getKey();
        Ast.DataItem sourceItem = pair.getValue();
        if (targetItem.effectiveOccurs() > 1 || sourceItem.effectiveOccurs() > 1) {
            emitCorrespondingArithmeticLoop(
                    source, prefix, targetItem, sourceItem, operation, rounded,
                    sizeError, mode, id);
            return;
        }
        String target = fieldName(targetItem);
        if (sizeError == null) {
            source.append(prefix).append(target).append(".setDecimal(")
                    .append(target).append(".getDecimal().").append(operation)
                    .append("(").append(fieldName(sourceItem))
                    .append(".getDecimal())").append(roundingArgument(rounded))
                    .append(");\n");
            return;
        }
        source.append(prefix).append("{\n");
        source.append(prefix).append("    BigDecimal __corrValue").append(id)
                .append(" = ").append(target).append(".getDecimal().")
                .append(operation).append("(").append(fieldName(sourceItem))
                .append(".getDecimal());\n");
        source.append(prefix).append("    if (").append(target)
                .append(".fits(__corrValue").append(id).append(", ")
                .append(mode).append(")) {\n");
        source.append(prefix).append("        ").append(target)
                .append(".setDecimal(__corrValue").append(id).append(", ")
                .append(mode).append(");\n");
        source.append(prefix).append("    } else {\n");
        source.append(prefix).append("        ").append(sizeError)
                .append(" = true;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private void emitCorrespondingArithmeticLoop(
            StringBuilder source,
            String prefix,
            Ast.DataItem target,
            Ast.DataItem sourceItem,
            String operation,
            boolean rounded,
            String sizeError,
            String mode,
            int id) {
        if (target.effectiveOccurs() != sourceItem.effectiveOccurs()) {
            throw new CompilerException(
                    "CORRESPONDING arithmetic requires matching OCCURS counts: "
                            + target.name());
        }
        if (target.tableDimensions().size() > 1
                || sourceItem.tableDimensions().size() > 1) {
            throw new CompilerException(
                    "CORRESPONDING arithmetic does not support nested OCCURS: "
                            + target.name());
        }
        int loopId = callCounter++;
        String index = "__corrIndex" + loopId;
        String targetRef = fieldName(target) + ".at(" + index + ")";
        String sourceRef = fieldName(sourceItem) + ".at(" + index + ")";
        source.append(prefix).append("for (int ").append(index).append(" = 1; ")
                .append(index).append(" <= ").append(target.effectiveOccurs())
                .append("; ").append(index).append("++) {\n");
        if (sizeError == null) {
            source.append(prefix).append("    ").append(targetRef)
                    .append(".setDecimal(").append(targetRef)
                    .append(".getDecimal().").append(operation)
                    .append("(").append(sourceRef).append(".getDecimal())")
                    .append(roundingArgument(rounded)).append(");\n");
        } else {
            source.append(prefix).append("    BigDecimal __corrValue").append(id)
                    .append(" = ").append(targetRef).append(".getDecimal().")
                    .append(operation).append("(").append(sourceRef)
                    .append(".getDecimal());\n");
            source.append(prefix).append("    if (").append(targetRef)
                    .append(".fits(__corrValue").append(id).append(", ")
                    .append(mode).append(")) {\n");
            source.append(prefix).append("        ").append(targetRef)
                    .append(".setDecimal(__corrValue").append(id).append(", ")
                    .append(mode).append(");\n");
            source.append(prefix).append("    } else {\n");
            source.append(prefix).append("        ").append(sizeError)
                    .append(" = true;\n");
            source.append(prefix).append("    }\n");
        }
        source.append(prefix).append("}\n");
    }

    private String callArgumentExpression(
            Ast.Program program, Ast.CallArgument argument, int callId, int index) {
        String mode = argument.byValue()
                ? "CobolCall.Mode.VALUE"
                : argument.byContent()
                        ? "CobolCall.Mode.CONTENT"
                        : "CobolCall.Mode.REFERENCE";
        boolean noWriteBack = argument.byContent() || argument.byValue();
        if (argument.operand() instanceof Ast.IndexedField
                || argument.operand() instanceof Ast.IndexedSlice
                || argument.operand() instanceof Ast.ReferenceModification) {
            String variable = "__arg" + callId + "_" + index;
            if (noWriteBack) {
                return "new CobolCall.Argument(" + variable + ".getBytes(), " + mode + ")";
            }
            return "new CobolCall.Argument(" + variable + ".getBytes(), " + mode
                    + ", " + variable + "::setBytes)";
        }
        Ast.DataItem item = findField((Ast.Field) argument.operand());
        if (item.elementary()) {
            String reference = fieldName(item);
            if (noWriteBack) {
                return "new CobolCall.Argument(" + reference + ".getBytes(), " + mode + ")";
            }
            return "new CobolCall.Argument(" + reference + ".getBytes(), " + mode
                    + ", " + reference + "::setBytes)";
        }
        String read = storageBytes(item);
        if (noWriteBack) {
            return "new CobolCall.Argument(" + read + ", " + mode + ")";
        }
        return "new CobolCall.Argument(" + read + ", " + mode
                + ", __v -> " + storageExpression(item) + ".writeBytes("
                + offsetExpression(item) + ", "
                + item.length() + ", __v))";
    }

    private static Ast.DataItem findDataItem(Ast.Program program, String name) {
        String normalized = name.toUpperCase(Locale.ROOT)
                .replace(" OF ", ".").replace(" IN ", ".");
        String[] parts = normalized.split("\\.", -1);
        if (parts.length > 1) {
            java.util.List<String> qualifiers = java.util.List.of(
                    java.util.Arrays.copyOfRange(parts, 1, parts.length));
            for (Ast.DataItem item : program.dataItems()) {
                if (item.name().equalsIgnoreCase(parts[0])
                        && qualifiersMatch(item, qualifiers)) {
                    return item;
                }
            }
            throw new CompilerException("Unknown COBOL field: " + name);
        }
        for (Ast.DataItem item : program.dataItems()) {
            if (item.name().equalsIgnoreCase(name)) {
                return item;
            }
        }
        throw new CompilerException("Unknown COBOL field: " + name);
    }

    private Ast.DataItem findField(Ast.Field field) {
        return findField(field.name(), field.qualifiers());
    }

    private Ast.DataItem findField(String name, List<String> qualifiers) {
        Ast.DataItem match = null;
        for (Ast.DataItem item : currentProgram.dataItems()) {
            if (!item.name().equalsIgnoreCase(name)
                    || !qualifiersMatch(item, qualifiers)) {
                continue;
            }
            if (match != null && qualifiers.isEmpty()) {
                throw new CompilerException(
                        "Ambiguous COBOL field requires qualification: " + name);
            }
            match = item;
        }
        if (match == null) {
            for (Ast.DataItem item : inheritedItems) {
                if (item.name().equalsIgnoreCase(name)
                        && qualifiersMatch(item, qualifiers)) {
                    match = item;
                    break;
                }
            }
        }
        if (match == null) {
            throw new CompilerException("Unknown COBOL field: " + name);
        }
        return match;
    }

    private List<Ast.FileDefinition> allFiles() {
        List<Ast.FileDefinition> result = new java.util.ArrayList<>();
        for (Ast.FileDefinition file : currentProgram.files()) {
            boolean inherited = inheritedFiles.stream()
                    .anyMatch(other -> other.name().equalsIgnoreCase(file.name())
                            && file.recordName() == null);
            if (!inherited) {
                result.add(file);
            }
        }
        for (Ast.FileDefinition file : inheritedFiles) {
            boolean present = result.stream()
                    .anyMatch(other -> other.name().equalsIgnoreCase(file.name()));
            if (!present) {
                result.add(file);
            }
        }
        return result;
    }

    private List<Ast.DataItem> declaredItems() {
        List<Ast.DataItem> items = new java.util.ArrayList<>(currentProgram.dataItems());
        for (Ast.DataItem inherited : inheritedItems) {
            boolean shadowed = items.stream()
                    .anyMatch(item -> item.name().equalsIgnoreCase(inherited.name()));
            if (!shadowed) {
                items.add(inherited);
            }
        }
        return items;
    }

    private static List<String> ancestorQualifiers(Ast.DataItem item) {
        List<String> qualifiers = new java.util.ArrayList<>();
        for (Ast.DataItem parent = item.parent();
                parent != null; parent = parent.parent()) {
            qualifiers.add(parent.name());
        }
        return qualifiers;
    }

    private static boolean qualifiersMatch(
            Ast.DataItem item, List<String> qualifiers) {
        int index = 0;
        for (Ast.DataItem parent = item.parent();
                parent != null && index < qualifiers.size();
                parent = parent.parent()) {
            if (parent.name().equalsIgnoreCase(qualifiers.get(index))) {
                index++;
            }
        }
        return index == qualifiers.size();
    }

    private static Ast.SortFileDefinition findSortFile(Ast.Program program, String name) {
        for (Ast.SortFileDefinition sortFile : program.sortFiles()) {
            if (sortFile.name().equalsIgnoreCase(name)) {
                return sortFile;
            }
        }
        throw new CompilerException("Unknown COBOL sort file: " + name);
    }

    private static Ast.SortFileDefinition findSortFileByRecord(
            Ast.Program program, String record) {
        for (Ast.SortFileDefinition sortFile : program.sortFiles()) {
            if (sortFile.recordName() != null
                    && sortFile.recordName().equalsIgnoreCase(record)) {
                return sortFile;
            }
        }
        throw new CompilerException("Unknown sort record: " + record);
    }

    private String operandBytes(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = findField(field);
            if (item.elementary() || item.effectiveOccurs() <= 1) {
                return fieldName(item) + ".getBytes()";
            }
            return storageBytes(item);
        }
        if (operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand) + ".getBytes()";
        }
        throw new CompilerException("Expected a data item: " + operand);
    }

    private void emitMultiTableValue(StringBuilder source, Ast.DataItem item) {
        List<Ast.TableDimension> dimensions = item.tableDimensions();
        StringBuilder prefix = new StringBuilder("        ");
        for (int dimension = 0; dimension < dimensions.size(); dimension++) {
            String index = "__v" + dimension;
            source.append(prefix).append("for (int ").append(index)
                    .append(" = 1; ").append(index).append(" <= ")
                    .append(dimensions.get(dimension).occurs()).append("; ")
                    .append(index).append("++) {\n");
            prefix.append("    ");
        }
        StringBuilder arguments = new StringBuilder();
        for (int dimension = 0; dimension < dimensions.size(); dimension++) {
            if (arguments.length() > 0) {
                arguments.append(", ");
            }
            arguments.append("__v").append(dimension);
        }
        String target = fieldName(item) + ".at(" + arguments + ")";
        if (item.valueAll()) {
            source.append(prefix).append(target).append(".initializeString(")
                    .append(quote(item.value())).append(".repeat(")
                    .append(item.picture().characterLength()).append("));\n");
        } else if (item.picture().isNumeric()) {
            source.append(prefix).append(target).append(".initializeDecimal(new BigDecimal(")
                    .append(quote(item.value())).append("));\n");
        } else if (item.picture().edited()) {
            source.append(prefix).append(target).append(".initializeEdited(")
                    .append(quote(item.value())).append(");\n");
        } else {
            source.append(prefix).append(target).append(".initializeString(")
                    .append(quote(item.value())).append(");\n");
        }
        for (int dimension = dimensions.size() - 1; dimension >= 0; dimension--) {
            prefix.setLength(prefix.length() - 4);
            source.append(prefix).append("}\n");
        }
    }

    private void emitParagraphRange(
            StringBuilder source,
            Ast.Program program,
            String from,
            String thru,
            int indent) {
        String prefix = "    ".repeat(indent);
        List<Ast.Paragraph> paragraphs = new ArrayList<>();
        int start = procedureStartIndex(program, from);
        if (thru == null) {
            if (sectionStarts.containsKey(from.toUpperCase(Locale.ROOT))) {
                int end = procedureEndIndex(program, from);
                for (int i = start; i <= end; i++) {
                    paragraphs.add(program.paragraphs().get(i));
                }
            } else {
                paragraphs.add(program.paragraphs().get(paragraphIndex(program, from)));
            }
        } else {
            int end = procedureEndIndex(program, thru);
            if (end < start) {
                throw new CompilerException(
                        "Paragraph range is reversed: " + from + " THRU " + thru);
            }
            for (int i = start; i <= end; i++) {
                paragraphs.add(program.paragraphs().get(i));
            }
        }
        String index = "__range" + callCounter++;
        String external = "__external" + callCounter++;
        source.append(prefix).append("int ").append(index).append(" = 0;\n");
        source.append(prefix).append("int ").append(external).append(" = -1;\n");
        source.append(prefix).append("while (true) {\n");
        source.append(prefix).append("    if (").append(external).append(" >= 0) {\n");
        source.append(prefix).append("        int __target = ").append(external)
                .append(";\n");
        source.append(prefix).append("        ").append(external).append(" = -1;\n");
        source.append(prefix).append("        try {\n");
        source.append(prefix).append("            __runParagraph(__target);\n");
        source.append(prefix).append("            break;\n");
        source.append(prefix).append("        } catch (CobolGotoException e) {\n");
        source.append(prefix).append("            int __next = __paragraphIndex(e.target());\n");
        source.append(prefix).append("            if (__next < 0) {\n");
        source.append(prefix).append("                throw e;\n");
        source.append(prefix).append("            }\n");
        source.append(prefix).append("            int __relative = __next - ")
                .append(start).append(";\n");
        source.append(prefix).append("            if (__relative >= 0 && __relative < ")
                .append(paragraphs.size()).append(") {\n");
        source.append(prefix).append("                ").append(index)
                .append(" = __relative;\n");
        source.append(prefix).append("            } else {\n");
        source.append(prefix).append("                ").append(external)
                .append(" = __next;\n");
        source.append(prefix).append("            }\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("        continue;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (").append(index).append(" < 0 || ")
                .append(index).append(" >= ").append(paragraphs.size())
                .append(") {\n");
        source.append(prefix).append("        break;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    try {\n");
        source.append(prefix).append("        switch (").append(index).append(") {\n");
        for (int i = 0; i < paragraphs.size(); i++) {
            source.append(prefix).append("            case ").append(i).append(" -> {\n");
            source.append(prefix).append("                ")
                    .append(paragraphMethod(paragraphs.get(i))).append("();\n");
            source.append(prefix).append("                ").append(index)
                    .append("++;\n");
            source.append(prefix).append("            }\n");
        }
        source.append(prefix).append("            default -> ").append(index)
                .append(" = -1;\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("    } catch (CobolGotoException e) {\n");
        source.append(prefix).append("        switch (e.target()) {\n");
        for (int i = 0; i < paragraphs.size(); i++) {
            source.append(prefix).append("            case \"")
                    .append(paragraphKey(paragraphs.get(i)))
                    .append("\" -> ").append(index).append(" = ").append(i)
                    .append(";\n");
        }
        Set<String> rangeSections = new HashSet<>();
        for (int i = 0; i < paragraphs.size(); i++) {
            String section = paragraphs.get(i).section();
            if (section == null) {
                continue;
            }
            String upper = section.toUpperCase(Locale.ROOT);
            if (rangeSections.add(upper)) {
                source.append(prefix).append("            case \"").append(upper)
                        .append("\" -> ").append(index).append(" = ").append(i)
                        .append(";\n");
            }
        }
        source.append(prefix).append("            default -> ").append(external)
                .append(" = __paragraphIndex(e.target());\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("    } catch (CobolExitSectionException e) {\n");
        source.append(prefix).append("        // EXIT SECTION\n");
        source.append(prefix).append("        ").append(index).append(" = -1;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private String sortKeyArguments(
            Ast.Program program, Ast.SortFileDefinition sortFile, List<Ast.SortKey> keys) {
        StringBuilder result = new StringBuilder();
        for (Ast.SortKey key : keys) {
            String[] parts = key.field().split("(?i)\\s+(?:OF|IN)\\s+");
            List<String> qualifiers = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                qualifiers.add(parts[i]);
            }
            Ast.DataItem item = findField(parts[0], qualifiers);
            if (item == null) {
                throw new CompilerException("Unknown sort key: " + key.field());
            }
            result.append(", new CobolSort.Key(")
                    .append(item.offset() - sortFile.recordOffset()).append(", ")
                    .append(item.length()).append(", ")
                    .append(key.ascending()).append(", ")
                    .append(fieldName(item)).append(")");
        }
        return result.toString();
    }

    private static Ast.Section sectionContaining(
            Ast.Program program, String paragraphName) {
        int index = paragraphIndex(program, paragraphName);
        for (Ast.Section section : program.sections()) {
            int start = paragraphIndex(
                    program, section.startParagraph() + " OF " + section.name());
            int end = paragraphIndex(
                    program, section.endParagraph() + " OF " + section.name());
            if (index >= start && index <= end) {
                return section;
            }
        }
        return null;
    }

    private int procedureStartIndex(Ast.Program program, String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (sectionStarts.containsKey(upper)) {
            return paragraphIndex(
                    program, sectionStarts.get(upper) + " OF " + name);
        }
        return paragraphIndex(program, name);
    }

    private int procedureEndIndex(Ast.Program program, String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (sectionEnds.containsKey(upper)) {
            return paragraphIndex(
                    program, sectionEnds.get(upper) + " OF " + name);
        }
        return paragraphIndex(program, name);
    }

    private static boolean hasParagraph(Ast.Program program, String name) {
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            if (paragraph.name().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static int paragraphIndex(Ast.Program program, String reference) {
        String key = paragraphKey(program, reference);
        for (int i = 0; i < program.paragraphs().size(); i++) {
            if (paragraphKey(program.paragraphs().get(i)).equalsIgnoreCase(key)) {
                return i;
            }
        }
        throw new CompilerException("Unknown paragraph: " + reference);
    }

    private Ast.FileDefinition findFile(Ast.Program program, String name) {
        for (Ast.FileDefinition file : allFiles()) {
            if (file.name().equalsIgnoreCase(name)) {
                return file;
            }
        }
        throw new CompilerException("Unknown COBOL file: " + name);
    }

    private Ast.FileDefinition findFileByRecord(Ast.Program program, String record) {
        for (Ast.FileDefinition file : allFiles()) {
            for (String recordName : file.recordNames()) {
                if (recordName.equalsIgnoreCase(record)) {
                    return file;
                }
            }
        }
        throw new CompilerException("WRITE record is not defined by an FD: " + record);
    }

    private record KeyRef(int index, int offset, int length) {
    }

    private KeyRef keyRef(
            Ast.Program program, Ast.FileDefinition file, String fieldName) {
        if (file.recordKey() != null && sameKeyName(file.recordKey(), fieldName)) {
            return new KeyRef(0, file.keyOffset(), file.keyLength());
        }
        for (int i = 0; i < file.alternateKeys().size(); i++) {
            Ast.AlternateKeyDefinition alternate = file.alternateKeys().get(i);
            if (sameKeyName(alternate.field(), fieldName)) {
                return new KeyRef(i + 1, alternate.offset(), alternate.length());
            }
        }
        Ast.DataItem item = findDataItem(program, fieldName);
        if (item != null) {
            Ast.DataItem primaryKey = file.recordKey() == null
                    ? null : findDataItem(program, file.recordKey());
            if (isWithinKey(item, primaryKey)) {
                return new KeyRef(
                        0, item.offset() - file.recordOffset(), item.length());
            }
            for (int i = 0; i < file.alternateKeys().size(); i++) {
                Ast.DataItem alternateItem = findDataItem(
                        program, file.alternateKeys().get(i).field());
                if (isWithinKey(item, alternateItem)) {
                    return new KeyRef(
                            i + 1, item.offset() - file.recordOffset(), item.length());
                }
            }
        }
        throw new CompilerException(
                "Field is not a key of file " + file.name() + ": " + fieldName);
    }

    private static boolean isWithinKey(Ast.DataItem item, Ast.DataItem key) {
        return key != null
                && item.offset() >= key.offset()
                && item.offset() + item.length() <= key.offset() + key.length();
    }

    private static boolean sameKeyName(String left, String right) {
        String a = left.toUpperCase(Locale.ROOT)
                .replace(" OF ", ".").replace(" IN ", ".");
        String b = right.toUpperCase(Locale.ROOT)
                .replace(" OF ", ".").replace(" IN ", ".");
        return a.equals(b);
    }

    private String multiTableExpression(
            Ast.DataItem item, EncodingContext encodingContext, String baseExpression) {
        StringBuilder occursArray = new StringBuilder("new int[] {");
        StringBuilder strideArray = new StringBuilder("new int[] {");
        StringBuilder limitArray = new StringBuilder(
                "new java.util.function.IntSupplier[] {");
        List<Ast.TableDimension> dimensions = item.tableDimensions();
        for (int i = 0; i < dimensions.size(); i++) {
            if (i > 0) {
                occursArray.append(", ");
                strideArray.append(", ");
                limitArray.append(", ");
            }
            Ast.TableDimension dimension = dimensions.get(i);
            occursArray.append(dimension.occurs());
            strideArray.append(dimension.stride());
            limitArray.append(dimension.dependingOn() == null
                    ? "null"
                    : "() -> (int) " + fieldName(dimension.dependingOn()) + ".getLong()");
        }
        occursArray.append("}");
        strideArray.append("}");
        limitArray.append("}");
        return "record.addMultiTable(" + baseExpression + ", " + occursArray + ", "
                + strideArray + ", " + limitArray + ")";
    }

    private static boolean isGroupTable(Ast.DataItem item) {
        if (item.elementary() || item.occurs() <= 1) {
            return false;
        }
        for (Ast.DataItem parent = item.parent(); parent != null; parent = parent.parent()) {
            if (parent.occurs() > 1) {
                return false;
            }
        }
        return true;
    }

    private static boolean isConditionTarget(Ast.Program program, Ast.DataItem item) {
        if (item.elementary()) {
            return false;
        }
        for (Ast.DataItem candidate : program.dataItems()) {
            if (candidate.level() == 88 && candidate.parent() == item) {
                return true;
            }
        }
        return false;
    }

    private String activeLengthExpression(Ast.DataItem group) {
        StringBuilder delta = new StringBuilder();
        for (Ast.DataItem item : currentProgram.dataItems()) {
            if (item.level() == 88 || item.dependingOn() == null || item.occurs() <= 1
                    || !isDescendant(item, group)) {
                continue;
            }
            Ast.DataItem depending = null;
            for (Ast.DataItem candidate : currentProgram.dataItems()) {
                if (candidate.level() != 88
                        && candidate.name().equalsIgnoreCase(item.dependingOn())) {
                    depending = candidate;
                    break;
                }
            }
            if (depending == null) {
                continue;
            }
            int stride = item.occursStride() > 0 ? item.occursStride() : item.length();
            if (delta.length() > 0) {
                delta.append(" + ");
            }
            delta.append("(").append(item.occurs()).append(" - Math.max(")
                    .append(item.occursMin()).append(", Math.min(")
                    .append(item.occurs()).append(", (int) ")
                    .append(fieldName(depending)).append(".getLong()))) * ")
                    .append(stride);
        }
        if (delta.length() == 0) {
            return null;
        }
        return group.length() + " - (" + delta + ")";
    }

    private static boolean isSharedFile(Ast.FileDefinition file) {
        return file.external() || file.global();
    }

    private static String sharedFileKey(Ast.FileDefinition file) {
        return "FD:" + file.name().toUpperCase(Locale.ROOT);
    }

    private static void appendSharedFilePrefix(
            StringBuilder source, Ast.FileDefinition file) {
        if (isSharedFile(file)) {
            source.append("CobolExternalStorage.file(")
                    .append(quote(sharedFileKey(file))).append(", () -> ");
        }
    }

    private static void appendSharedFileSuffix(
            StringBuilder source, Ast.FileDefinition file) {
        if (isSharedFile(file)) {
            source.append(")");
        }
    }

    private static String valueGuardPrefix(Ast.DataItem item) {
        if (item.sharedKey() == null) {
            return "";
        }
        return "if (CobolExternalStorage.claim("
                + quote(item.sharedKey() + ":VALUE:"
                        + item.name().toUpperCase(Locale.ROOT))
                + ")) ";
    }

    private String storageExpression(Ast.DataItem item) {
        if (item.sharedKey() == null) {
            return "record";
        }
        return "CobolExternalStorage.record(" + quote(item.sharedKey())
                + ", " + item.sharedSize() + ")";
    }

    private String storageBytes(Ast.DataItem item) {
        return storageExpression(item) + ".readBytes(" + offsetExpression(item)
                + ", " + item.length() + ")";
    }

    private String fileStorageExpression(Ast.FileDefinition file) {
        if (isSharedFile(file)) {
            return "CobolExternalStorage.record(" + quote(sharedFileKey(file))
                    + ", " + file.recordLength() + ")";
        }
        return "record";
    }

    private int fileBaseOffset(Ast.FileDefinition file) {
        return isSharedFile(file) ? 0 : file.recordOffset();
    }

    private String fileRecordBytes(Ast.FileDefinition file, int length) {
        return fileStorageExpression(file) + ".readBytes("
                + fileBaseOffset(file) + ", " + length + ")";
    }

    private String addExpression(Ast.DataItem item, EncodingContext encodingContext) {
        String expression = addExpressionLocal(item, encodingContext);
        if (item.sharedKey() == null) {
            return expression;
        }
        String shared = expression.replace("record.",
                "CobolExternalStorage.record(" + quote(item.sharedKey())
                        + ", " + item.sharedSize() + ").");
        return "CobolExternalStorage.field("
                + quote(item.sharedKey() + ":" + recordFieldName(item))
                + ", () -> " + shared + ")";
    }

    private String addExpressionLocal(
            Ast.DataItem item, EncodingContext encodingContext) {
        if (item.picture() == null) {
            String expression;
            List<Ast.TableDimension> groupDimensions = item.tableDimensions();
            if (groupDimensions.size() > 1) {
                expression = multiTableExpression(item, encodingContext,
                        "record.addAlphanumeric(" + quote(recordFieldName(item)) + ", "
                                + offsetExpression(item) + ", " + item.length() + ", "
                                + charsetExpression(encodingContext) + ")");
            } else {
                int occurs = item.effectiveOccurs();
                if (occurs <= 1) {
                    expression = "record.addAlphanumeric(" + quote(recordFieldName(item)) + ", "
                            + offsetExpression(item) + ", " + item.length() + ", "
                            + charsetExpression(encodingContext) + ")";
                } else {
                    String dependingOn = item.dependingOn() != null
                            ? item.dependingOn()
                            : item.tableParent() == null
                                    ? null : item.tableParent().dependingOn();
                    String limitArgument = dependingOn == null
                            ? ""
                            : ", () -> (int) " + fieldName(dependingOn) + ".getLong()";
                    int stride = item.occursStride() > 0 ? item.occursStride() : item.length();
                    expression = "record.addAlphanumericTable("
                            + quote(recordFieldName(item)) + ", "
                            + offsetExpression(item) + ", " + item.length() + ", " + occurs
                            + ", " + stride + limitArgument + ", "
                            + charsetExpression(encodingContext) + ")";
                }
            }
            String activeLength = activeLengthExpression(item);
            if (activeLength != null && item.effectiveOccurs() <= 1) {
                expression = "(" + expression + ").withActiveLength(() -> "
                        + activeLength + ")";
            }
            return expression;
        }
        if (item.picture().edited() || item.picture().alphanumericEdited()) {
            if (item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "OCCURS is not supported for edited pictures: " + item.name());
            }
            return "record.addEdited(" + quote(recordFieldName(item)) + ", "
                    + offsetExpression(item) + ", " + item.length() + ", "
                    + quote(item.picture().editPattern()) + ", "
                    + charsetExpression(encodingContext) + ", "
                    + quote(String.valueOf(item.picture().currencySymbol())) + ", "
                    + item.picture().decimalComma() + ")"
                    + (item.blankWhenZero() ? ".asBlankWhenZero()" : "");
        }
        String name = quote(recordFieldName(item));
        Picture picture = item.picture();
        int occurs = item.effectiveOccurs();
        int stride = item.occursStride() > 0 ? item.occursStride() : item.length();
        List<Ast.TableDimension> dimensions = item.tableDimensions();
        if (dimensions.size() > 1) {
            StringBuilder occursArray = new StringBuilder("new int[] {");
            StringBuilder strideArray = new StringBuilder("new int[] {");
            StringBuilder limitArray = new StringBuilder(
                    "new java.util.function.IntSupplier[] {");
            for (int i = 0; i < dimensions.size(); i++) {
                if (i > 0) {
                    occursArray.append(", ");
                    strideArray.append(", ");
                    limitArray.append(", ");
                }
                Ast.TableDimension dimension = dimensions.get(i);
                occursArray.append(dimension.occurs());
                strideArray.append(dimension.stride());
                limitArray.append(dimension.dependingOn() == null
                        ? "null"
                        : "() -> (int) " + fieldName(dimension.dependingOn()) + ".getLong()");
            }
            occursArray.append("}");
            strideArray.append("}");
            limitArray.append("}");
            return "record.addMultiTable("
                    + baseAddExpression(item, encodingContext) + ", "
                    + occursArray + ", " + strideArray + ", " + limitArray + ")";
        }
        String dependingOn = item.dependingOn();
        if (dependingOn == null && item.tableParent() != null) {
            dependingOn = item.tableParent().dependingOn();
        }
        String limitArgument = dependingOn == null
                ? ""
                : ", () -> (int) " + fieldName(dependingOn) + ".getLong()";
        if (occurs > 1) {
            return switch (picture.kind()) {
                case ALPHANUMERIC -> "record.addAlphanumericTable(" + name + ", "
                        + offsetExpression(item) + ", " + item.length() + ", " + occurs
                        + ", " + stride + limitArgument + ", "
                        + charsetExpression(encodingContext) + ")"
                        + (item.justifiedRight() ? ".asJustifiedRight()" : "");
                case NATIONAL -> (encodingContext.nationalCodec()
                        instanceof Cp932FixedNationalCodec
                        ? "record.addNationalTableCp932(" + name + ", "
                                + offsetExpression(item) + ", "
                                + picture.characterLength() + ", " + occurs + ", "
                                + stride + limitArgument + ")"
                        : "record.addNationalTableUtf16Be(" + name + ", "
                                + offsetExpression(item) + ", "
                                + picture.characterLength() + ", " + occurs + ", "
                                + stride + limitArgument + ")")
                        + (item.justifiedRight() ? ".asJustifiedRight()" : "");
                case NUMERIC -> {
                    String signArgument = picture.signPosition()
                                    != Picture.SignPosition.EMBEDDED
                            ? ", Picture.SignPosition." + picture.signPosition().name()
                            : "";
                    String base = "record.";
                    String usage = switch (item.usage()) {
                        case DISPLAY -> "addNumericDisplayTable(";
                        case COMP -> "addNumericBinaryTable(";
                        case COMP_5 -> "addNumericBinary5Table(";
                        case INDEX -> "addNumericBinary5Table(";
                        case COMP_3 -> "addNumericPackedTable(";
                        case COMP_1, COMP_2 -> throw new CompilerException(
                                "Floating-point OCCURS is not supported: " + item.name());
                        case NATIONAL -> throw new CompilerException(
                                "Invalid numeric OCCURS usage: " + item.name());
                    };
                    yield base + usage + name + ", "
                            + offsetExpression(item) + ", " + picture.digits() + ", "
                            + picture.scale() + ", " + picture.signed() + ", "
                            + occurs + ", " + stride + limitArgument
                            + (item.usage() == Usage.DISPLAY ? signArgument : "")
                            + ")"
                            + (item.blankWhenZero() ? ".asBlankWhenZero()" : "");
                }
            };
        }
        return baseAddExpression(item, encodingContext);
    }

    private String baseAddExpression(Ast.DataItem item, EncodingContext encodingContext) {
        String name = quote(recordFieldName(item));
        Picture picture = item.picture();
        return switch (picture.kind()) {
            case ALPHANUMERIC -> "record.addAlphanumeric(" + name + ", " + offsetExpression(item)
                    + ", " + item.length() + ", " + charsetExpression(encodingContext) + ")"
                    + (item.justifiedRight() ? ".asJustifiedRight()" : "");
            case NATIONAL -> (encodingContext.nationalCodec() instanceof Cp932FixedNationalCodec
                    ? "record.addNationalCp932(" + name + ", " + offsetExpression(item)
                            + ", " + picture.characterLength() + ")"
                    : "record.addNationalUtf16Be(" + name + ", " + offsetExpression(item)
                            + ", " + picture.characterLength() + ")")
                    + (item.justifiedRight() ? ".asJustifiedRight()" : "");
            case NUMERIC -> switch (item.usage()) {
                case DISPLAY -> "record.addNumericDisplay(" + name + ", " + offsetExpression(item)
                        + ", " + picture.digits() + ", " + picture.scale() + ", "
                        + picture.signed()
                        + (picture.signPosition() != Picture.SignPosition.EMBEDDED
                                || picture.scaling() != 0
                                ? ", Picture.SignPosition." + picture.signPosition().name()
                                : "")
                        + (picture.scaling() != 0 ? ", " + picture.scaling() : "")
                        + ")"
                        + (item.blankWhenZero() ? ".asBlankWhenZero()" : "");
                case COMP_3 -> "record.addNumericPacked(" + name + ", " + offsetExpression(item)
                        + ", " + picture.digits() + ", " + picture.scale() + ", "
                        + picture.signed()
                        + (picture.scaling() != 0 ? ", " + picture.scaling() : "") + ")";
                case COMP -> "record.addNumericBinary(" + name + ", " + offsetExpression(item)
                        + ", " + picture.digits() + ", " + picture.scale() + ", "
                        + picture.signed()
                        + (picture.scaling() != 0 ? ", " + picture.scaling() : "") + ")";
                case COMP_5 -> "record.addNumericBinary5(" + name + ", " + offsetExpression(item)
                        + ", " + picture.digits() + ", " + picture.scale() + ", "
                        + picture.signed()
                        + (picture.scaling() != 0 ? ", " + picture.scaling() : "") + ")";
                case INDEX -> "record.addNumericBinary5(" + name + ", " + offsetExpression(item)
                        + ", " + picture.digits() + ", " + picture.scale() + ", "
                        + picture.signed() + ")";
                case COMP_1 -> "record.addNumericFloat(" + name + ", "
                        + offsetExpression(item) + ")";
                case COMP_2 -> "record.addNumericDouble(" + name + ", "
                        + offsetExpression(item) + ")";
                case NATIONAL -> throw new CompilerException("Invalid numeric usage");
            };
        };
    }

    private String offsetExpression(Ast.DataItem item) {
        int offset = item.sharedKey() == null
                ? item.offset() : item.offset() - item.sharedOffset();
        return String.valueOf(offset);
    }

    private static String charsetExpression(EncodingContext encodingContext) {
        if (encodingContext.dataCharset().equals(StandardCharsets.UTF_8)) {
            return "java.nio.charset.StandardCharsets.UTF_8";
        }
        return "java.nio.charset.Charset.forName(\""
                + encodingContext.dataCharset().name() + "\")";
    }

    private String initialization(Ast.DataItem item) {
        return initialization(fieldName(item), item);
    }

    private String initialization(String target, Ast.DataItem item) {
        String value = item.value();
        boolean zeroValue = "\u0001".equals(value);
        if (zeroValue) {
            value = "0";
        }
        if (item.valueAll()) {
            if ("\uFFFF".equals(value)) {
                return target + ".fill((byte) 0xFF);";
            }
            if ("\u0000".equals(value)) {
                return target + ".fill((byte) 0);";
            }
            if ("\uFFFE".equals(value)) {
                return target + ".fill((byte) '\"');";
            }
            return target + ".initializeString(" + quote(value)
                    + ".repeat(" + item.picture().characterLength() + "));";
        }
        if (item.picture().isNumeric()) {
            return target + ".initializeDecimal(new BigDecimal(" + quote(value) + "));";
        }
        if (item.picture().edited()) {
            char symbol = item.picture().currencySymbol();
            if (value.indexOf(' ') >= 0
                    || value.indexOf(symbol) >= 0) {
                return target + ".initializeString(" + quote(value) + ");";
            }
            return target + ".initializeEdited(" + quote(value) + ");";
        }
        if (zeroValue) {
            return target + ".fill((byte) '0');";
        }
        if ("\uFFFF".equals(value)) {
            return target + ".fill((byte) 0xFF);";
        }
        if ("\u0000".equals(value)) {
            return target + ".fill((byte) 0);";
        }
        if ("\uFFFE".equals(value)) {
            return target + ".fill((byte) '\"');";
        }
        return target + ".initializeString(" + quote(value) + ");";
    }

    private String displayOperand(Ast.Operand operand) {
        if (operand instanceof Ast.SpecialLiteral literal) {
            return quote(switch (literal.kind()) {
                case LOW_VALUE -> "\u0000";
                case HIGH_VALUE -> "\uFFFD";
                case QUOTE -> "\"";
            });
        }
        if (operand instanceof Ast.AllLiteral literal) {
            return quote(literal.value());
        }
        if (operand instanceof Ast.StringLiteral literal) {
            return quote(literal.value());
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return quote(literal.text());
        }
        if (operand instanceof Ast.Field field) {
            String indexVariable = indexVariables.get(field.name().toUpperCase(Locale.ROOT));
            if (indexVariable != null) {
                return indexVariable;
            }
            Ast.DataItem item = findField(field);
            if (!item.elementary()) {
                return "new String(" + storageBytes(item) + ", "
                        + charsetExpression(encodingContext) + ")";
            }
            return fieldName(item);
        }
        if (operand instanceof Ast.IndexedField) {
            return fieldRef(operand);
        }
        if (operand instanceof Ast.IndexedSlice) {
            return fieldRef(operand);
        }
        if (operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand);
        }
        if (operand instanceof Ast.FunctionCall function) {
            return functionResultIsNumeric(function)
                    ? functionDecimal(function)
                    : functionString(function);
        }
        throw new CompilerException("Unsupported DISPLAY operand: " + operand);
    }

    private String fieldRef(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            return fieldName(findField(field));
        }
        if (operand instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = findField(indexed.name(), indexed.qualifiers());
            StringBuilder arguments = new StringBuilder();
            List<Ast.Expression> indices = item.tableDimensions().size() > 1
                    ? indexed.indices()
                    : List.of(indexed.index());
            for (Ast.Expression index : indices) {
                if (arguments.length() > 0) {
                    arguments.append(", ");
                }
                arguments.append(indexCode(index));
            }
            return fieldName(item) + ".at(" + arguments + ")";
        }
        if (operand instanceof Ast.IndexedSlice slice) {
            Ast.DataItem item = findField(slice.name(), slice.qualifiers());
            StringBuilder arguments = new StringBuilder();
            List<Ast.Expression> indices = item.tableDimensions().size() > 1
                    ? slice.indices()
                    : List.of(slice.indices().get(0));
            for (Ast.Expression index : indices) {
                if (arguments.length() > 0) {
                    arguments.append(", ");
                }
                arguments.append(indexCode(index));
            }
            return fieldName(item) + ".at(" + arguments + ")"
                    + (slice.length() == null
                            ? ".sliceFrom(" + indexCode(slice.start()) + ")"
                            : ".slice(" + indexCode(slice.start()) + ", "
                                    + indexCode(slice.length()) + ")");
        }
        if (operand instanceof Ast.ReferenceModification reference) {
            Ast.DataItem item = findField(reference.name(), reference.qualifiers());
            if (reference.length() == null) {
                return fieldName(item) + ".sliceFrom("
                        + indexCode(reference.start()) + ")";
            }
            return fieldName(item) + ".slice(" + indexCode(reference.start())
                    + ", " + indexCode(reference.length()) + ")";
        }
        throw new CompilerException("Expected a data item: " + operand);
    }

    private String indexCode(Ast.Expression expression) {
        if (expression instanceof Ast.Value value) {
            if (value.operand() instanceof Ast.NumericLiteral literal) {
                return Long.toString(literal.value().longValue());
            }
            if (value.operand() instanceof Ast.Field field) {
                String indexVariable = indexVariables.get(
                        field.name().toUpperCase(Locale.ROOT));
                if (indexVariable != null) {
                    return indexVariable;
                }
                return "(int) " + fieldName(findField(field)) + ".getLong()";
            }
        }
        if (expression instanceof Ast.Binary binary) {
            return "(" + indexCode(binary.left()) + " " + binary.operator() + " "
                    + indexCode(binary.right()) + ")";
        }
        throw new CompilerException("Unsupported subscript: " + expression);
    }

    private String selectorOperand(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            String indexVariable = indexVariables.get(field.name().toUpperCase(Locale.ROOT));
            if (indexVariable != null) {
                return "(long) " + indexVariable;
            }
        }
        if (operand instanceof Ast.Field field
                && findOptionalField(field.name()) == null) {
            throw new CompilerException("Unknown COBOL field: " + field.name());
        }
        if (operand instanceof Ast.Field || operand instanceof Ast.IndexedField) {
            return fieldRef(operand) + ".getLong()";
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return literal.value().longValue() + "L";
        }
        throw new CompilerException("GO TO DEPENDING ON requires a numeric selector");
    }

    private String stringOperand(Ast.Operand operand) {
        if (operand instanceof Ast.SpecialLiteral literal) {
            return quote(switch (literal.kind()) {
                case LOW_VALUE -> "\u0000";
                case HIGH_VALUE -> "\uFFFD";
                case QUOTE -> "\"";
            });
        }
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand) + ".getString()";
        }
        if (operand instanceof Ast.FunctionCall function) {
            return functionString(function);
        }
        if (operand instanceof Ast.StringLiteral literal) {
            return quote(literal.value());
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return quote(literal.text());
        }
        throw new CompilerException("Unsupported string operand: " + operand);
    }

    private String inspectOperand(Ast.Operand operand) {
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand) + ".inspectString()";
        }
        return stringOperand(operand);
    }

    private void emitSharedArithmeticTarget(
            StringBuilder source,
            String prefix,
            String receiver,
            String expression,
            boolean rounded,
            String error) {
        String mode = rounded ? "RoundingMode.HALF_UP" : "RoundingMode.DOWN";
        int id = callCounter++;
        String value = "__arithValue" + id;
        source.append(prefix).append("{\n");
        source.append(prefix).append("    BigDecimal ").append(value).append(" = null;\n");
        source.append(prefix).append("    try {\n");
        source.append(prefix).append("        ").append(value).append(" = ")
                .append(expression).append(";\n");
        source.append(prefix).append("    } catch (CobolSizeErrorException e) {\n");
        source.append(prefix).append("        ").append(error).append(" = true;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (").append(value).append(" != null) {\n");
        source.append(prefix).append("        if (!").append(receiver).append(".fits(")
                .append(value).append(", ").append(mode).append(")) {\n");
        source.append(prefix).append("            ").append(error).append(" = true;\n");
        source.append(prefix).append("        } else {\n");
        source.append(prefix).append("            ").append(receiver)
                .append(".setDecimal(").append(value).append(", ")
                .append(mode).append(");\n");
        source.append(prefix).append("        }\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private void emitArithmeticSet(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            int indent,
            String receiver,
            String resultExpression,
            boolean rounded,
            boolean hasOnSizeError,
            List<Ast.Statement> onSizeError,
            List<Ast.Statement> notOnSizeError) {
        String prefix = "    ".repeat(indent);
        if (!hasOnSizeError && notOnSizeError.isEmpty()) {
            source.append(prefix).append(receiver).append(".setDecimal(")
                    .append(resultExpression).append(roundingArgument(rounded))
                    .append(");\n");
            return;
        }
        int id = callCounter++;
        String mode = rounded ? "RoundingMode.HALF_UP" : "RoundingMode.DOWN";
        String value = "__arith" + id;
        String error = "__sizeError" + id;
        source.append(prefix).append("{\n");
        source.append(prefix).append("    BigDecimal ").append(value).append(" = null;\n");
        source.append(prefix).append("    boolean ").append(error).append(" = false;\n");
        source.append(prefix).append("    try {\n");
        source.append(prefix).append("        ").append(value).append(" = ")
                .append(resultExpression).append(";\n");
        source.append(prefix).append("    } catch (CobolSizeErrorException e) {\n");
        source.append(prefix).append("        ").append(error).append(" = true;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (!").append(error).append(" && ")
                .append(receiver).append(".fits(")
                .append(value).append(", ").append(mode).append(")) {\n");
        source.append(prefix).append("        ").append(receiver).append(".setDecimal(")
                .append(value).append(", ").append(mode).append(");\n");
        emitStatements(
                source, program, paragraphName, notOnSizeError, indent + 2);
        source.append(prefix).append("    } else {\n");
        emitStatements(
                source, program, paragraphName, onSizeError, indent + 2);
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private void emitMultiGivingSet(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            int indent,
            List<Ast.ArithmeticGiving> givings,
            String resultExpression,
            boolean hasOnSizeError,
            List<Ast.Statement> onSizeError,
            List<Ast.Statement> notOnSizeError) {
        String prefix = "    ".repeat(indent);
        if (givings.size() == 1) {
            Ast.ArithmeticGiving giving = givings.get(0);
            emitArithmeticSet(
                    source, program, paragraphName, indent,
                    arithmeticFieldRef(giving.target()), resultExpression,
                    giving.rounded(), hasOnSizeError, onSizeError, notOnSizeError);
            return;
        }
        if (!hasOnSizeError && notOnSizeError.isEmpty()) {
            String value = "__arith" + callCounter++;
            source.append(prefix).append("BigDecimal ").append(value)
                    .append(" = ").append(resultExpression).append(";\n");
            for (Ast.ArithmeticGiving giving : givings) {
                source.append(prefix).append(arithmeticFieldRef(giving.target()))
                        .append(".setDecimal(").append(value)
                        .append(roundingArgument(giving.rounded())).append(");\n");
            }
            return;
        }
        int id = callCounter++;
        String value = "__arith" + id;
        String error = "__sizeError" + id;
        source.append(prefix).append("{\n");
        source.append(prefix).append("    BigDecimal ").append(value).append(" = null;\n");
        source.append(prefix).append("    boolean ").append(error).append(" = false;\n");
        source.append(prefix).append("    try {\n");
        source.append(prefix).append("        ").append(value).append(" = ")
                .append(resultExpression).append(";\n");
        source.append(prefix).append("    } catch (CobolSizeErrorException e) {\n");
        source.append(prefix).append("        ").append(error).append(" = true;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (!").append(error).append(") {\n");
        for (Ast.ArithmeticGiving giving : givings) {
            String mode = giving.rounded()
                    ? "RoundingMode.HALF_UP" : "RoundingMode.DOWN";
            source.append(prefix).append("        if (!")
                    .append(arithmeticFieldRef(giving.target()))
                    .append(".fits(").append(value).append(", ").append(mode)
                    .append(")) {\n");
            source.append(prefix).append("            ").append(error)
                    .append(" = true;\n");
            source.append(prefix).append("        }\n");
        }
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (!").append(error).append(") {\n");
        for (Ast.ArithmeticGiving giving : givings) {
            source.append(prefix).append("        ")
                    .append(arithmeticFieldRef(giving.target()))
                    .append(".setDecimal(").append(value)
                    .append(roundingArgument(giving.rounded())).append(");\n");
        }
        emitStatements(
                source, program, paragraphName, notOnSizeError, indent + 2);
        source.append(prefix).append("    } else {\n");
        emitStatements(
                source, program, paragraphName, onSizeError, indent + 2);
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private void emitDivideGivingWithRemainder(
            StringBuilder source,
            Ast.Program program,
            String paragraphName,
            int indent,
            Ast.Divide divide,
            List<Ast.ArithmeticGiving> givings) {
        String prefix = "    ".repeat(indent);
        int id = callCounter++;
        String dividendValue = "__divDividend" + id;
        String divisorValue = "__divDivisor" + id;
        String quotientValue = "__divQuotient" + id;
        String error = "__divError" + id;
        String dividendExpression = divide.into()
                ? decimalExpression(divide.divisors().get(0))
                : decimalExpression(divide.dividend());
        String divisorExpression = divide.into()
                ? decimalExpression(divide.dividend())
                : decimalExpression(divide.divisors().get(0));
        source.append(prefix).append("{\n");
        source.append(prefix).append("    BigDecimal ").append(dividendValue)
                .append(" = ").append(dividendExpression).append(";\n");
        source.append(prefix).append("    BigDecimal ").append(divisorValue)
                .append(" = ").append(divisorExpression).append(";\n");
        source.append(prefix).append("    BigDecimal ").append(quotientValue)
                .append(" = null;\n");
        source.append(prefix).append("    boolean ").append(error).append(" = false;\n");
        source.append(prefix).append("    try {\n");
        source.append(prefix).append("        ").append(quotientValue)
                .append(" = CobolDecimal.divide(").append(dividendValue)
                .append(", ").append(divisorValue).append(");\n");
        source.append(prefix).append("    } catch (CobolSizeErrorException e) {\n");
        source.append(prefix).append("        ").append(error).append(" = true;\n");
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (!").append(error).append(") {\n");
        for (Ast.ArithmeticGiving giving : givings) {
            String mode = giving.rounded()
                    ? "RoundingMode.HALF_UP" : "RoundingMode.DOWN";
            source.append(prefix).append("        if (!")
                    .append(arithmeticFieldRef(giving.target()))
                    .append(".fits(").append(quotientValue).append(", ").append(mode)
                    .append(")) {\n");
            source.append(prefix).append("            ").append(error)
                    .append(" = true;\n");
            source.append(prefix).append("        }\n");
        }
        source.append(prefix).append("    }\n");
        source.append(prefix).append("    if (!").append(error).append(") {\n");
        for (Ast.ArithmeticGiving giving : givings) {
            String mode = giving.rounded()
                    ? "RoundingMode.HALF_UP" : "RoundingMode.DOWN";
            source.append(prefix).append("        ")
                    .append(arithmeticFieldRef(giving.target()))
                    .append(".setDecimal(").append(quotientValue).append(", ")
                    .append(mode).append(");\n");
        }
        source.append(prefix).append("        ")
                .append(arithmeticFieldRef(divide.remainder()))
                .append(".setDecimal(").append(dividendValue)
                .append(".subtract(").append(divisorValue).append(".multiply(")
                .append(quotientValue).append(".setScale(")
                .append(arithmeticFieldRef(givings.get(0).target()))
                .append(".picture().scale(), RoundingMode.DOWN))));\n");
        emitStatements(
                source, program, paragraphName, divide.notOnSizeError(), indent + 2);
        source.append(prefix).append("    } else {\n");
        emitStatements(
                source, program, paragraphName, divide.onSizeError(), indent + 2);
        source.append(prefix).append("    }\n");
        source.append(prefix).append("}\n");
    }

    private static String roundingArgument(boolean rounded) {
        return rounded ? ", RoundingMode.HALF_UP" : "";
    }

    private boolean isLongFast(Ast.DataItem item) {
        if (item == null || item.picture() == null
                || item.picture().edited()
                || !item.picture().isNumeric()
                || item.picture().scale() != 0
                || item.picture().scaling() != 0
                || item.picture().digits() > 18) {
            return false;
        }
        return switch (item.usage()) {
            case DISPLAY, COMP_3 -> true;
            case COMP, COMP_5, INDEX -> {
                int length = item.picture().byteLength(item.usage());
                yield length == 2 || length == 4 || length == 8;
            }
            default -> false;
        };
    }

    private boolean isLongFast(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = findOptionalField(field.name());
            return item != null && isLongFast(item);
        }
        if (operand instanceof Ast.IndexedField indexed) {
            return isLongFast(findField(
                    indexed.name(), indexed.qualifiers()));
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return literal.value().scale() == 0
                    && literal.value().precision() <= 18;
        }
        return false;
    }

    private String longExpression(Ast.Expression expression) {
        if (expression instanceof Ast.Value value) {
            return longOperand(value.operand());
        }
        if (expression instanceof Ast.Binary binary
                && (binary.operator() == '+'
                        || binary.operator() == '-'
                        || binary.operator() == '*')) {
            String left = longExpression(binary.left());
            String right = longExpression(binary.right());
            if (left == null || right == null) {
                return null;
            }
            String operation = switch (binary.operator()) {
                case '+' -> "Math.addExact";
                case '-' -> "Math.subtractExact";
                default -> "Math.multiplyExact";
            };
            return operation + "(" + left + ", " + right + ")";
        }
        return null;
    }

    private String longOperand(Ast.Operand operand) {
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField) {
            return isLongFast(operand)
                    ? fieldRef(operand) + ".getLongFast()" : null;
        }
        if (operand instanceof Ast.NumericLiteral literal
                && literal.value().scale() == 0
                && literal.value().precision() <= 18) {
            return literal.value().toPlainString() + "L";
        }
        if (operand instanceof Ast.ArithmeticOperand arithmetic) {
            return longExpression(arithmetic.expression());
        }
        return null;
    }

    private String fastArithmeticOperand(Ast.Operand operand) {
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField) {
            return isLongFast(operand) ? fieldRef(operand) : null;
        }
        if (operand instanceof Ast.NumericLiteral literal
                && literal.value().scale() == 0
                && literal.value().precision() <= 18) {
            return literal.value().toPlainString() + "L";
        }
        return null;
    }

    private String decimalExpression(Ast.Operand operand) {
        if (operand instanceof Ast.ArithmeticOperand arithmetic) {
            return expression(arithmetic.expression());
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = findOptionalField(field.name());
            if (item != null) {
                Ast.DataItem target = singleRenamesTarget(item);
                if (target != null) {
                    return fieldName(target) + ".getDecimal()";
                }
            }
        }
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand) + ".getDecimal()";
        }
        if (operand instanceof Ast.FunctionCall function) {
            return functionDecimal(function);
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return "new BigDecimal(" + quote(literal.value().toPlainString()) + ")";
        }
        throw new CompilerException("Arithmetic requires a numeric operand: " + operand);
    }

    private String arithmeticFieldRef(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = findOptionalField(field.name());
            if (item != null) {
                Ast.DataItem target = singleRenamesTarget(item);
                if (target != null) {
                    return fieldName(target);
                }
            }
        }
        return fieldRef(operand);
    }

    private Ast.DataItem singleRenamesTarget(Ast.DataItem item) {
        if (item.level() != 66 || item.renamesFrom() == null) {
            return null;
        }
        if (item.renamesThru() != null
                && !item.renamesThru().equalsIgnoreCase(item.renamesFrom())) {
            return null;
        }
        for (Ast.DataItem candidate : currentProgram.dataItems()) {
            if (candidate.elementary()
                    && candidate.name().equalsIgnoreCase(item.renamesFrom())) {
                return candidate;
            }
        }
        return null;
    }

    private String arithmeticOperand(Ast.Operand operand) {
        if (operand instanceof Ast.ArithmeticOperand arithmetic) {
            return expression(arithmetic.expression());
        }
        if (operand instanceof Ast.Field field) {
            String indexVariable = indexVariables.get(field.name().toUpperCase(Locale.ROOT));
            if (indexVariable != null) {
                return "java.math.BigDecimal.valueOf(" + indexVariable + ")";
            }
        }
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand);
        }
        if (operand instanceof Ast.FunctionCall function) {
            return functionDecimal(function);
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return "new BigDecimal(" + quote(literal.value().toPlainString()) + ")";
        }
        throw new CompilerException("Arithmetic requires a numeric operand: " + operand);
    }

    private String expression(Ast.Expression expression) {
        if (expression instanceof Ast.Value value) {
            if (value.operand() instanceof Ast.FunctionCall function) {
                return functionDecimal(function);
            }
            if (value.operand() instanceof Ast.Field field) {
                String indexVariable = indexVariables.get(
                        field.name().toUpperCase(Locale.ROOT));
                if (indexVariable != null) {
                    return "java.math.BigDecimal.valueOf(" + indexVariable + ")";
                }
                return fieldName(findField(field)) + ".getDecimal()";
            }
            if (value.operand() instanceof Ast.IndexedField indexed) {
                return fieldRef(indexed) + ".getDecimal()";
            }
            if (value.operand() instanceof Ast.NumericLiteral literal) {
                return "new BigDecimal(" + quote(literal.value().toPlainString()) + ")";
            }
            throw new CompilerException("COMPUTE requires a numeric operand: " + value.operand());
        }
        Ast.Binary binary = (Ast.Binary) expression;
        String left = expression(binary.left());
        String right = expression(binary.right());
        return switch (binary.operator()) {
            case '+' -> "(" + left + ").add(" + right + ")";
            case '-' -> "(" + left + ").subtract(" + right + ")";
            case '*' -> "(" + left + ").multiply(" + right + ")";
            case '/' -> "CobolDecimal.divide(" + left + ", " + right + ")";
            case '^' -> "CobolDecimal.pow(" + left + ", " + right + ")";
            default -> throw new CompilerException("Unsupported operator: " + binary.operator());
        };
    }

    private String condition(Ast.Condition condition) {
        if (condition instanceof Ast.Comparison comparison) {
            String operator = switch (comparison.operator()) {
                case "=" -> "==";
                case "<>" -> "!=";
                case ">" -> ">";
                case "<" -> "<";
                case ">=" -> ">=";
                case "<=" -> "<=";
                default -> throw new CompilerException(
                        "Unsupported comparison operator: " + comparison.operator());
            };
            if (isIndexOperand(comparison.left()) || isIndexOperand(comparison.right())) {
                return indexComparisonOperand(comparison.left()) + " " + operator + " "
                        + indexComparisonOperand(comparison.right());
            }
            if (comparison.left() instanceof Ast.AllLiteral all) {
                String other = stringComparisonOperand(comparison.right());
                return "CobolCollating.compare(CobolRuntime.allLiteral("
                        + quote(all.value()) + ", "
                        + operandByteLength(comparison.right()) + "), " + other
                        + ") " + operator + " 0";
            }
            if (comparison.right() instanceof Ast.AllLiteral all) {
                String other = stringComparisonOperand(comparison.left());
                return "CobolCollating.compare(" + other
                        + ", CobolRuntime.allLiteral("
                        + quote(all.value()) + ", " + operandByteLength(comparison.left())
                        + ")) " + operator + " 0";
            }
            if (comparison.left() instanceof Ast.SpecialLiteral special) {
                String other = stringComparisonOperand(comparison.right());
                return "CobolCollating.compare(CobolRuntime.specialString(\""
                        + special.kind() + "\", "
                        + operandByteLength(comparison.right()) + "), " + other
                        + ") " + operator + " 0";
            }
            if (comparison.right() instanceof Ast.SpecialLiteral special) {
                String other = stringComparisonOperand(comparison.left());
                return "CobolCollating.compare(" + other
                        + ", CobolRuntime.specialString(\""
                        + special.kind() + "\", " + operandByteLength(comparison.left())
                        + ")) " + operator + " 0";
            }
            String left = comparisonOperand(comparison.left());
            String right = comparisonOperand(comparison.right());
            if (isFieldComparisonOperand(comparison.left())) {
                return left + ".compareTo(" + right + ") " + operator + " 0";
            }
            if (isFieldComparisonOperand(comparison.right())) {
                String reversed = switch (operator) {
                    case ">" -> "<";
                    case "<" -> ">";
                    case ">=" -> "<=";
                    case "<=" -> ">=";
                    default -> operator;
                };
                return right + ".compareTo(" + left + ") " + reversed + " 0";
            }
            return left + ".compareTo(" + right + ") " + operator + " 0";
        }
        if (condition instanceof Ast.And and) {
            return "(" + condition(and.left()) + " && " + condition(and.right()) + ")";
        }
        if (condition instanceof Ast.Or or) {
            return "(" + condition(or.left()) + " || " + condition(or.right()) + ")";
        }
        if (condition instanceof Ast.Not not) {
            return "!(" + condition(not.condition()) + ")";
        }
        if (condition instanceof Ast.ClassCondition classCondition) {
            return "CobolRuntime.classTest("
                    + classOperand(classCondition.operand()) + ", \""
                    + classCondition.kind().name().replace('_', '-') + "\")";
        }
        if (condition instanceof Ast.UserClassCondition userClassCondition) {
            Ast.UserClass definition = currentProgram.userClasses().stream()
                    .filter(candidate -> candidate.name().equalsIgnoreCase(
                            userClassCondition.className()))
                    .findFirst()
                    .orElseThrow(() -> new CompilerException(
                            "Unknown class: " + userClassCondition.className()));
            StringBuilder ranges = new StringBuilder();
            for (Ast.ClassRange range : definition.ranges()) {
                if (ranges.length() > 0) {
                    ranges.append(", ");
                }
                ranges.append(quote(range.from())).append(", ")
                        .append(quote(range.to()));
            }
            return "CobolRuntime.userClassTest("
                    + classOperand(userClassCondition.operand())
                    + ", new String[]{" + ranges + "})";
        }
        if (condition instanceof Ast.SignCondition signCondition) {
            String operator = switch (signCondition.sign()) {
                case "POSITIVE" -> "> 0";
                case "NEGATIVE" -> "< 0";
                default -> "== 0";
            };
            return decimalExpression(signCondition.operand()) + ".signum() " + operator;
        }
        if (condition instanceof Ast.IndexedConditionName name) {
            Ast.DataItem item = findField(name.name(), name.qualifiers());
            Ast.DataItem target = item.parent();
            String reference = fieldRef(new Ast.IndexedField(
                    target.name(), name.indices(), ancestorQualifiers(target)));
            StringBuilder expression = new StringBuilder();
            for (Ast.ConditionValue value : item.conditionValues()) {
                if (expression.length() > 0) {
                    expression.append(" || ");
                }
                if (value.to() == null) {
                    expression.append(
                            conditionValueComparison(reference, target, value.from(),
                                    value.repeated(), "== 0"));
                } else {
                    expression.append("(")
                            .append(conditionValueComparison(
                                    reference, target, value.from(),
                                    value.repeated(), ">= 0"))
                            .append(" && ")
                            .append(conditionValueComparison(
                                    reference, target, value.to(),
                                    value.repeated(), "<= 0"))
                            .append(")");
                }
            }
            return "(" + expression + ")";
        }
        if (condition instanceof Ast.ConditionName name) {
            Integer switchIndex = switchNumber(currentProgram, name.name());
            if (switchIndex != null) {
                String expression = "CobolRuntime.switchState(" + switchIndex + ")";
                return isOffSwitchCondition(currentProgram, name.name())
                        ? "(! " + expression + ")" : expression;
            }
            Ast.DataItem item = findField(name.name(), name.qualifiers());
            Ast.DataItem target = item.parent();
            StringBuilder expression = new StringBuilder();
            for (Ast.ConditionValue value : item.conditionValues()) {
                if (expression.length() > 0) {
                    expression.append(" || ");
                }
                if (value.to() == null) {
                    expression.append(conditionValueComparison(
                            target, value.from(), value.repeated(), "== 0"));
                } else {
                    expression.append("(")
                            .append(conditionValueComparison(
                                    target, value.from(), value.repeated(), ">= 0"))
                            .append(" && ")
                            .append(conditionValueComparison(
                                    target, value.to(), value.repeated(), "<= 0"))
                            .append(")");
                }
            }
            return "(" + expression + ")";
        }
        throw new CompilerException("Unsupported condition: " + condition);
    }

    private boolean isIndexOperand(Ast.Operand operand) {
        return operand instanceof Ast.Field field
                && indexVariables.containsKey(field.name().toUpperCase(Locale.ROOT));
    }

    private String indexComparisonOperand(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            String indexVariable = indexVariables.get(field.name().toUpperCase(Locale.ROOT));
            if (indexVariable != null) {
                return indexVariable;
            }
            return "(int) " + fieldName(findField(field)) + ".getLong()";
        }
        if (operand instanceof Ast.IndexedField) {
            return "(int) " + fieldRef(operand) + ".getLong()";
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return Long.toString(literal.value().longValue());
        }
        throw new CompilerException(
                "Index comparison requires numeric operands: " + operand);
    }

    private String dateWindow(Ast.FunctionCall function) {
        return function.arguments().size() > 1
                ? decimalExpression(function.arguments().get(1))
                : "new BigDecimal(\"50\")";
    }

    private String functionString(Ast.FunctionCall function) {
        String name = function.name().toUpperCase(Locale.ROOT);
        String argument = function.arguments().isEmpty()
                ? null
                : stringOperand(function.arguments().get(0));
        return switch (name) {
            case "UPPER-CASE" -> "CobolIntrinsic.upperCase(" + argument + ")";
            case "LOWER-CASE" -> "CobolIntrinsic.lowerCase(" + argument + ")";
            case "TRIM" -> {
                if (function.arguments().size() == 1) {
                    yield "CobolIntrinsic.trim(" + argument + ")";
                }
                if (!(function.arguments().get(1) instanceof Ast.StringLiteral mode)) {
                    throw new CompilerException("TRIM mode must be LEADING or TRAILING");
                }
                yield mode.value().equalsIgnoreCase("LEADING")
                        ? "CobolIntrinsic.trimLeading(" + argument + ")"
                        : "CobolIntrinsic.trimTrailing(" + argument + ")";
            }
            case "REVERSE" -> "CobolIntrinsic.reverse(" + argument + ")";
            case "CONCATENATE" -> "CobolIntrinsic.concatenate("
                    + stringArguments(function) + ")";
            case "DISPLAY-OF", "NATIONAL-OF" -> argument;
            case "CURRENT-DATE" -> "CobolIntrinsic.currentDate()";
            case "WHEN-COMPILED" -> quote(whenCompiled);
            case "CHAR" -> "CobolIntrinsic.character("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "DATE-OF-INTEGER" -> "CobolIntrinsic.dateOfInteger("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "DAY-OF-INTEGER" -> "CobolIntrinsic.dayOfInteger("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "SUBSTITUTE" -> "CobolIntrinsic.substitute("
                    + stringArguments(function) + ")";
            case "MAX" -> "CobolIntrinsic.maxText(" + stringArguments(function) + ")";
            case "MIN" -> "CobolIntrinsic.minText(" + stringArguments(function) + ")";
            case "HEX-OF" -> "CobolIntrinsic.hexOf(" + argument + ")";
            case "HEX-TO-CHAR" -> "CobolIntrinsic.hexToChar(" + argument + ")";
            default -> throw new CompilerException(
                    "Function does not return text: " + function.name());
        };
    }

    private String functionDecimal(Ast.FunctionCall function) {
        String name = function.name().toUpperCase(Locale.ROOT);
        return switch (name) {
            case "LENGTH" -> "java.math.BigDecimal.valueOf(CobolIntrinsic.length("
                    + stringOperand(function.arguments().get(0)) + "))";
            case "STORED-CHAR-LENGTH" ->
                    "java.math.BigDecimal.valueOf(CobolIntrinsic.storedCharLength("
                            + stringOperand(function.arguments().get(0)) + "))";
            case "LENGTH-OF" -> "java.math.BigDecimal.valueOf("
                    + lengthOfOperand(function.arguments().get(0)) + ")";
            case "BYTE-LENGTH" -> "java.math.BigDecimal.valueOf("
                    + lengthOfOperand(function.arguments().get(0)) + ")";
            case "NUMVAL" -> "CobolIntrinsic.numval("
                    + stringOperand(function.arguments().get(0)) + ")";
            case "NUMVAL-C" -> "CobolIntrinsic.numvalc("
                    + stringOperand(function.arguments().get(0))
                    + (function.arguments().size() > 1
                            ? ", " + stringOperand(function.arguments().get(1)) : "")
                    + ")";
            case "ABS" -> "CobolIntrinsic.abs("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "MAX" -> "CobolIntrinsic.max(" + decimalArguments(function) + ")";
            case "MIN" -> "CobolIntrinsic.min(" + decimalArguments(function) + ")";
            case "MOD" -> "CobolIntrinsic.mod("
                    + decimalExpression(function.arguments().get(0)) + ", "
                    + decimalExpression(function.arguments().get(1)) + ")";
            case "REM" -> "CobolIntrinsic.rem("
                    + decimalExpression(function.arguments().get(0)) + ", "
                    + decimalExpression(function.arguments().get(1)) + ")";
            case "SQRT" -> "CobolIntrinsic.sqrt("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "E" -> "CobolIntrinsic.e()";
            case "PI" -> "CobolIntrinsic.pi()";
            case "LOG" -> "CobolIntrinsic.log("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "LOG10" -> "CobolIntrinsic.log10("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "EXP" -> "CobolIntrinsic.exp("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "SIN" -> "CobolIntrinsic.sin("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "COS" -> "CobolIntrinsic.cos("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "TAN" -> "CobolIntrinsic.tan("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "ASIN" -> "CobolIntrinsic.asin("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "ACOS" -> "CobolIntrinsic.acos("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "ATAN" -> "CobolIntrinsic.atan("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "INTEGER" -> "CobolIntrinsic.integer("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "INTEGER-PART" -> "CobolIntrinsic.integerPart("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "SIGN" -> "CobolIntrinsic.sign("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "ORD" -> "CobolIntrinsic.ord("
                    + stringOperand(function.arguments().get(0)) + ")";
            case "RANDOM" -> function.arguments().isEmpty()
                    ? "java.math.BigDecimal.valueOf(CobolIntrinsic.random())"
                    : "java.math.BigDecimal.valueOf(CobolIntrinsic.random("
                            + decimalExpression(function.arguments().get(0)) + "))";
            case "FACTORIAL" -> "CobolIntrinsic.factorial("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "SUM" -> "CobolIntrinsic.sum(" + decimalArguments(function) + ")";
            case "MEAN" -> "CobolIntrinsic.mean(" + decimalArguments(function) + ")";
            case "MEDIAN" -> "CobolIntrinsic.median(" + decimalArguments(function) + ")";
            case "RANGE" -> "CobolIntrinsic.range(" + decimalArguments(function) + ")";
            case "ORD-MAX" -> allArgumentsNumeric(function)
                    ? "java.math.BigDecimal.valueOf(CobolIntrinsic.ordMax("
                            + decimalArguments(function) + "))"
                    : "java.math.BigDecimal.valueOf(CobolIntrinsic.ordMaxText("
                            + stringArguments(function) + "))";
            case "ORD-MIN" -> allArgumentsNumeric(function)
                    ? "java.math.BigDecimal.valueOf(CobolIntrinsic.ordMin("
                            + decimalArguments(function) + "))"
                    : "java.math.BigDecimal.valueOf(CobolIntrinsic.ordMinText("
                            + stringArguments(function) + "))";
            case "ANNUITY" -> "CobolIntrinsic.annuity("
                    + decimalExpression(function.arguments().get(0)) + ", "
                    + decimalExpression(function.arguments().get(1)) + ")";
            case "PRESENT-VALUE" -> "CobolIntrinsic.presentValue("
                    + decimalArguments(function) + ")";
            case "VARIANCE" -> "CobolIntrinsic.variance("
                    + decimalArguments(function) + ")";
            case "STANDARD-DEVIATION" -> "CobolIntrinsic.standardDeviation("
                    + decimalArguments(function) + ")";
            case "MIDRANGE" -> "CobolIntrinsic.midrange("
                    + decimalArguments(function) + ")";
            case "DATE-OF-INTEGER" -> "new java.math.BigDecimal(CobolIntrinsic.dateOfInteger("
                    + decimalExpression(function.arguments().get(0)) + "))";
            case "DAY-OF-INTEGER" -> "new java.math.BigDecimal(CobolIntrinsic.dayOfInteger("
                    + decimalExpression(function.arguments().get(0)) + "))";
            case "INTEGER-OF-DATE" -> "CobolIntrinsic.integerOfDate("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "INTEGER-OF-DAY" -> "CobolIntrinsic.integerOfDay("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "DATE-TO-YYYYMMDD" -> "CobolIntrinsic.dateToYyyymmdd("
                    + decimalExpression(function.arguments().get(0)) + ", "
                    + dateWindow(function) + ")";
            case "DAY-TO-YYYYDDD" -> "CobolIntrinsic.dayToYyyyddd("
                    + decimalExpression(function.arguments().get(0)) + ", "
                    + dateWindow(function) + ")";
            case "YEAR-TO-YYYY" -> "CobolIntrinsic.yearToYyyy("
                    + decimalExpression(function.arguments().get(0)) + ", "
                    + dateWindow(function) + ")";
            case "TEST-NUMVAL" -> "CobolIntrinsic.testNumval("
                    + stringOperand(function.arguments().get(0)) + ")";
            case "TEST-NUMVAL-C" -> "CobolIntrinsic.testNumvalc("
                    + stringOperand(function.arguments().get(0)) + ")";
            case "TEST-DATE-YYYYMMDD" -> "CobolIntrinsic.testDateYyyymmdd("
                    + decimalExpression(function.arguments().get(0)) + ")";
            case "TEST-DAY-YYYYDDD" -> "CobolIntrinsic.testDayYyyyddd("
                    + decimalExpression(function.arguments().get(0)) + ")";
            default -> throw new CompilerException(
                    "Function does not return a number: " + function.name());
        };
    }

    private String decimalArguments(Ast.FunctionCall function) {
        StringBuilder result = new StringBuilder();
        for (Ast.Operand argument : function.arguments()) {
            if (result.length() > 0) {
                result.append(", ");
            }
            if (argument instanceof Ast.AllSubscript all) {
                Ast.DataItem item = findField(all.name(), all.qualifiers());
                result.append(fieldName(item)).append(".decimalValues()");
            } else {
                result.append(decimalExpression(argument));
            }
        }
        return result.toString();
    }

    private String stringArguments(Ast.FunctionCall function) {
        StringBuilder result = new StringBuilder();
        for (Ast.Operand argument : function.arguments()) {
            if (result.length() > 0) {
                result.append(", ");
            }
            if (argument instanceof Ast.AllSubscript all) {
                Ast.DataItem item = findField(all.name(), all.qualifiers());
                result.append(fieldName(item)).append(".textValues()");
            } else {
                result.append(stringOperand(argument));
            }
        }
        return result.toString();
    }

    private String lengthOfOperand(Ast.Operand operand) {
        Ast.DataItem item;
        if (operand instanceof Ast.Field field) {
            item = findField(field);
        } else if (operand instanceof Ast.IndexedField indexed) {
            item = findField(indexed.name(), indexed.qualifiers());
        } else {
            throw new CompilerException(
                    "LENGTH OF requires a data item: " + operand);
        }
        return Integer.toString(item.length());
    }

    private boolean allArgumentsNumeric(Ast.FunctionCall function) {
        for (Ast.Operand argument : function.arguments()) {
            if (!numericFunctionArgument(argument)) {
                return false;
            }
        }
        return true;
    }

    private boolean functionResultIsNumeric(Ast.FunctionCall function) {
        String name = function.name().toUpperCase(Locale.ROOT);
        if (name.equals("MAX") || name.equals("MIN")) {
            return allArgumentsNumeric(function);
        }
        return functionIsNumeric(name);
    }

    private boolean numericFunctionArgument(Ast.Operand argument) {
        if (argument instanceof Ast.ArithmeticOperand
                || argument instanceof Ast.NumericLiteral) {
            return true;
        }
        if (argument instanceof Ast.AllSubscript all) {
            Ast.DataItem item = findField(all.name(), all.qualifiers());
            return item.picture() != null && item.picture().isNumeric();
        }
        if (argument instanceof Ast.Field field) {
            Ast.DataItem item = findOptionalField(field.name());
            return item != null && item.picture() != null
                    && item.picture().isNumeric();
        }
        if (argument instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = findField(indexed.name(), indexed.qualifiers());
            return item.picture() != null && item.picture().isNumeric();
        }
        if (argument instanceof Ast.FunctionCall nested) {
            return functionResultIsNumeric(nested);
        }
        return false;
    }

    private static boolean functionIsNumeric(String name) {
        return switch (name.toUpperCase(Locale.ROOT)) {
            case "LENGTH", "LENGTH-OF", "BYTE-LENGTH", "STORED-CHAR-LENGTH",
                    "NUMVAL", "NUMVAL-C", "ABS", "MAX", "MIN", "MOD", "REM", "SQRT",
                    "LOG", "LOG10", "EXP", "SIN", "COS", "TAN", "ASIN", "ACOS", "ATAN",
                    "E", "PI", "INTEGER", "INTEGER-PART", "SIGN", "ORD", "RANDOM", "FACTORIAL", "SUM", "MEAN",
                    "ANNUITY", "PRESENT-VALUE", "VARIANCE", "STANDARD-DEVIATION",
                    "MEDIAN", "RANGE", "MIDRANGE", "ORD-MAX", "ORD-MIN",
                    "INTEGER-OF-DATE", "DATE-TO-YYYYMMDD", "DAY-TO-YYYYDDD",
                    "YEAR-TO-YYYY", "DATE-OF-INTEGER", "DAY-OF-INTEGER",
                    "INTEGER-OF-DAY", "TEST-NUMVAL", "TEST-NUMVAL-C",
                    "TEST-DATE-YYYYMMDD", "TEST-DAY-YYYYDDD" -> true;
            default -> false;
        };
    }

    private String conditionValueComparison(
            Ast.DataItem target, String value, boolean repeated, String operator) {
        return conditionValueComparison(
                fieldName(target), target, value, repeated, operator);
    }

    private String conditionValueComparison(
            String reference, Ast.DataItem target, String value,
            boolean repeated, String operator) {
        if (target.picture() == null) {
            if (repeated) {
                return reference + ".getString().compareTo(CobolRuntime.allLiteral("
                        + quote(value) + ", " + target.length() + ")) " + operator;
            }
            return reference + ".getString().compareTo(" + quote(value) + ") " + operator;
        }
        if (target.picture().isNumeric()) {
            return reference + ".getDecimal().compareTo(new BigDecimal("
                    + quote(value) + ")) " + operator;
        }
        if (repeated) {
            return reference + ".getString().compareTo(CobolRuntime.allLiteral("
                    + quote(value) + ", " + target.length() + ")) " + operator;
        }
        return reference + ".compareTo(" + quote(value) + ") " + operator;
    }

    private int operandByteLength(Ast.Operand operand) {
        if (operand instanceof Ast.Field field) {
            return findField(field).length();
        }
        if (operand instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = findField(indexed.name(), indexed.qualifiers());
            return item.length();
        }
        if (operand instanceof Ast.StringLiteral literal) {
            return literal.value().length();
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return literal.value().toPlainString().length();
        }
        return 1;
    }

    private static Integer switchNumber(Ast.Program program, String name) {
        String key = name.toUpperCase(Locale.ROOT);
        Integer index = program.switchNames().get(key);
        if (index != null) {
            return index;
        }
        index = program.switchOnConditions().get(key);
        if (index != null) {
            return index;
        }
        return program.switchOffConditions().get(key);
    }

    private static boolean isOffSwitchCondition(Ast.Program program, String name) {
        String key = name.toUpperCase(Locale.ROOT);
        return program.switchOffConditions().containsKey(key)
                && !program.switchOnConditions().containsKey(key)
                && !program.switchNames().containsKey(key);
    }

    private Ast.DataItem findOptionalField(String name) {
        for (Ast.DataItem item : currentProgram.dataItems()) {
            if (item.name().equalsIgnoreCase(name)) {
                return item;
            }
        }
        return null;
    }

    private static boolean isFieldComparisonOperand(Ast.Operand operand) {
        return operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification;
    }

    private String classOperand(Ast.Operand operand) {
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand) + ".classString()";
        }
        return stringComparisonOperand(operand);
    }

    private String stringComparisonOperand(Ast.Operand operand) {
        if (operand instanceof Ast.ArithmeticOperand arithmetic) {
            return expression(arithmetic.expression()) + ".toPlainString()";
        }
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand) + ".getString()";
        }
        if (operand instanceof Ast.StringLiteral literal) {
            return quote(literal.value());
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return quote(literal.value().toPlainString());
        }
        if (operand instanceof Ast.FunctionCall function) {
            return functionString(function);
        }
        throw new CompilerException("Unsupported comparison operand: " + operand);
    }

    private String comparisonOperand(Ast.Operand operand) {
        if (operand instanceof Ast.ArithmeticOperand arithmetic) {
            return expression(arithmetic.expression());
        }
        if (operand instanceof Ast.Field
                || operand instanceof Ast.IndexedField
                || operand instanceof Ast.IndexedSlice
                || operand instanceof Ast.ReferenceModification) {
            return fieldRef(operand);
        }
        if (operand instanceof Ast.NumericLiteral literal) {
            return "new BigDecimal(" + quote(literal.value().toPlainString()) + ")";
        }
        if (operand instanceof Ast.StringLiteral literal) {
            return quote(literal.value());
        }
        if (operand instanceof Ast.FunctionCall function) {
            return functionResultIsNumeric(function)
                    ? functionDecimal(function)
                    : functionString(function);
        }
        throw new CompilerException("Unsupported comparison operand: " + operand);
    }

    private static String fieldName(String name) {
        return "f_" + sanitize(name);
    }

    private int fieldOccurrence(Ast.DataItem item) {
        int occurrence = 0;
        for (Ast.DataItem other : declaredItems()) {
            if (other == item) {
                return occurrence;
            }
            if (other.name().equalsIgnoreCase(item.name())) {
                occurrence++;
            }
        }
        throw new CompilerException("Unknown COBOL field: " + item.name());
    }

    private String fieldName(Ast.DataItem item) {
        int occurrence = fieldOccurrence(item);
        String base = fieldName(item.name());
        return occurrence == 0 ? base : base + "__" + (occurrence + 1);
    }

    private String recordFieldName(Ast.DataItem item) {
        int occurrence = fieldOccurrence(item);
        return occurrence == 0
                ? item.name()
                : item.name() + "#" + (occurrence + 1);
    }

    private static String fileFieldName(String name) {
        return "file_" + sanitize(name);
    }

    private static String paragraphMethod(Ast.Paragraph paragraph) {
        String suffix = paragraph.section() == null
                ? paragraph.name()
                : paragraph.section() + "_" + paragraph.name();
        return "para_" + sanitize(suffix);
    }

    private String paragraphMethod(Ast.Program program, String reference) {
        return paragraphMethod(
                program.paragraphs().get(paragraphIndex(program, reference)));
    }

    private static Ast.Paragraph findDeclarativeParagraph(
            Ast.Program program, String name) {
        for (Ast.Declarative declarative : program.declaratives()) {
            for (Ast.Paragraph paragraph : declarative.paragraphs()) {
                if (paragraph.name().equalsIgnoreCase(name)) {
                    return paragraph;
                }
            }
        }
        return null;
    }

    private static List<Ast.Paragraph> declarativeParagraphRange(
            Ast.Program program, String from, String thru) {
        for (Ast.Declarative declarative : program.declaratives()) {
            List<Ast.Paragraph> paragraphs = declarative.paragraphs();
            int start = -1;
            int end = -1;
            for (int i = 0; i < paragraphs.size(); i++) {
                String name = paragraphs.get(i).name();
                if (name.equalsIgnoreCase(from)) {
                    start = i;
                    if (thru == null) {
                        end = i;
                    }
                }
                if (thru != null && name.equalsIgnoreCase(thru)) {
                    end = i;
                }
            }
            if (start >= 0 && end >= start) {
                return new ArrayList<>(paragraphs.subList(start, end + 1));
            }
        }
        return List.of();
    }

    private static String paragraphKey(Ast.Paragraph paragraph) {
        return paragraph.section() == null
                ? paragraph.name().toUpperCase(Locale.ROOT)
                : (paragraph.section() + "/" + paragraph.name())
                        .toUpperCase(Locale.ROOT);
    }

    private static int segmentForParagraphKey(Ast.Program program, String key) {
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            if (!paragraphKey(paragraph).equalsIgnoreCase(key)) {
                continue;
            }
            if (paragraph.section() == null) {
                return 0;
            }
            for (Ast.Section section : program.sections()) {
                if (section.name().equalsIgnoreCase(paragraph.section())) {
                    return section.segment();
                }
            }
            return 0;
        }
        return 0;
    }

    private static String paragraphKey(Ast.Program program, String reference) {
        String upper = reference.toUpperCase(Locale.ROOT);
        int separator = upper.indexOf(" OF ");
        if (separator < 0) {
            separator = upper.indexOf(" IN ");
        }
        if (separator >= 0) {
            return upper.substring(separator + 4) + "/"
                    + upper.substring(0, separator);
        }
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            if (paragraph.name().equalsIgnoreCase(upper)) {
                return paragraphKey(paragraph);
            }
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            for (Ast.Paragraph paragraph : declarative.paragraphs()) {
                if (paragraph.name().equalsIgnoreCase(upper)) {
                    return paragraphKey(paragraph);
                }
            }
        }
        return upper;
    }

    private static String sanitizeClassName(String name) {
        String className = sanitize(name);
        if (Character.isDigit(className.charAt(0))) {
            className = "P_" + className;
        }
        return className;
    }

    private static String sanitize(String name) {
        String result = name.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        if (result.isEmpty()) {
            result = "ITEM";
        }
        if (Character.isDigit(result.charAt(0))) {
            result = "_" + result;
        }
        return result;
    }

    private static String quote(String value) {
        StringBuilder result = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\n' -> result.append("\\n");
                case '\r' -> result.append("\\r");
                case '\t' -> result.append("\\t");
                default -> result.append(character);
            }
        }
        return result.append('"').toString();
    }
}
