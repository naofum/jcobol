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
package com.github.naofum.jcobol.compiler.semantics;

import com.github.naofum.jcobol.compiler.CompilerException;
import com.github.naofum.jcobol.compiler.ast.Ast;
import com.github.naofum.jcobol.runtime.Picture;
import com.github.naofum.jcobol.runtime.Usage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Assigns byte offsets and validates field references for the PoC.
 */
public final class SemanticAnalyzer {

    private static Set<String> switchConditionNames = Set.of();

    public void analyze(Ast.Program program) {
        analyze(program, List.of(), List.of());
    }

    public void analyze(Ast.Program program, List<Ast.DataItem> inheritedItems) {
        analyze(program, inheritedItems, List.of());
    }

    public void analyze(
            Ast.Program program,
            List<Ast.DataItem> inheritedItems,
            List<Ast.FileDefinition> inheritedFiles) {
        Set<String> switches = new HashSet<>();
        switches.addAll(program.switchNames().keySet());
        switches.addAll(program.switchOnConditions().keySet());
        switches.addAll(program.switchOffConditions().keySet());
        switchConditionNames = switches;
        Map<String, Ast.DataItem> symbols = new SymbolTable();
        Map<String, Ast.FileDefinition> files = new HashMap<>();
        Map<String, Ast.SortFileDefinition> sortFiles = new HashMap<>();
        Map<String, String> recordToFile = new HashMap<>();
        Set<String> paragraphNames = new HashSet<>();
        for (Ast.Paragraph paragraph : program.paragraphs()) {
            paragraphNames.add(paragraph.name().toUpperCase(Locale.ROOT));
            paragraphNames.add(paragraphKey(paragraph));
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            paragraphNames.add(
                    declarative.sectionName().toUpperCase(Locale.ROOT));
            for (Ast.Paragraph paragraph : declarative.paragraphs()) {
                paragraphNames.add(paragraph.name().toUpperCase(Locale.ROOT));
            }
        }
        for (Ast.Section section : program.sections()) {
            paragraphNames.add(section.name().toUpperCase(Locale.ROOT));
        }
        for (Ast.FileDefinition file : program.files()) {
            String fileKey = file.name().toUpperCase(Locale.ROOT);
            if (files.putIfAbsent(fileKey, file) != null) {
                throw new CompilerException("Duplicate SELECT: " + file.name());
            }
        }
        for (Ast.FileDefinition file : inheritedFiles) {
            files.put(file.name().toUpperCase(Locale.ROOT), file);
        }
        for (Ast.SortFileDefinition sortFile : program.sortFiles()) {
            String key = sortFile.name().toUpperCase(Locale.ROOT);
            if (sortFiles.putIfAbsent(key, sortFile) != null) {
                throw new CompilerException("Duplicate SD: " + sortFile.name());
            }
        }

        List<Ast.DataItem> dataItems = program.dataItems();
        attachParents(dataItems, symbols);
        LayoutResult layout = layoutBlock(dataItems, 0, 0, 0, symbols);
        for (int index = 0; index < dataItems.size(); index++) {
            Ast.DataItem item = dataItems.get(index);
            if (item.level() == 66) {
                layoutRenames(dataItems, index, item, symbols);
            }
        }
        program.setRecordSize(layout.cursor());
        for (Ast.DataItem inherited : inheritedItems) {
            put(symbols, inherited.name().toUpperCase(Locale.ROOT), inherited);
        }
        // Several 01 records under one FD are alternative descriptions of the same record
        // area, so they start at the same offset.
        alignFileRecords(program, dataItems, symbols);
        // SAME RECORD AREA / SAME SORT AREA make the listed files share one storage area.
        alignSameRecordAreas(program, dataItems, symbols, files, sortFiles);
        applyInheritedTables(dataItems);
        validateOccursKeys(dataItems, symbols);
        validateDependingOn(dataItems, symbols);

        for (Ast.FileDefinition file : program.files()) {
            if (file.recordName() == null) {
                // A SELECT whose FD lives in an excluded (P-card) population block.
                // No procedure code refers to it; keep a minimal phantom definition.
                file.setRecordOffset(0);
                file.setRecordLength(1);
                continue;
            }
            List<String> recordNames = file.recordNames().isEmpty()
                    ? List.of(file.recordName()) : file.recordNames();
            Ast.DataItem primaryRecord = symbols.get(
                    file.recordName().toUpperCase(Locale.ROOT));
            if (primaryRecord == null) {
                throw new CompilerException("Unknown FD record: " + file.recordName());
            }
            int recordOffset = -1;
            int recordLength = 0;
            for (String recordName : recordNames) {
                Ast.DataItem record = symbols.get(recordName.toUpperCase(Locale.ROOT));
                if (record == null) {
                    throw new CompilerException("Unknown FD record: " + recordName);
                }
                if (record.level() != 1) {
                    throw new CompilerException(
                            "FD record must be level 01: " + recordName);
                }
                if (recordOffset < 0) {
                    recordOffset = record.offset();
                }
                recordLength = Math.max(recordLength, record.length());
            }
            file.setRecordOffset(recordOffset);
            file.setRecordLength(recordLength);
            if (file.varying() && file.varyingMax() <= 0) {
                file.setVarying(true, file.varyingMin(), file.recordLength(),
                        file.dependingOn());
            }
            if (file.recordLength() < 1) {
                throw new CompilerException("FD record has no length: " + file.recordName());
            }
            if (file.fileStatus() != null) {
                Ast.DataItem status = symbols.get(
                        file.fileStatus().toUpperCase(Locale.ROOT));
                if (status == null) {
                    throw new CompilerException("Unknown FILE STATUS: " + file.fileStatus());
                }
                if (status.effectiveOccurs() > 1) {
                    throw new CompilerException(
                            "FILE STATUS cannot be an OCCURS table: " + file.fileStatus());
                }
                if (status.length() < 2) {
                    throw new CompilerException(
                            "FILE STATUS must be at least 2 bytes: " + file.fileStatus());
                }
            }
            if (file.organization() == Ast.Organization.RELATIVE) {
                if (file.relativeKey() == null) {
                    if (file.sequentialAccess()) {
                        // A relative key is optional for sequential access.
                    } else {
                        throw new CompilerException(
                                "RELATIVE file requires RELATIVE KEY: " + file.name());
                    }
                } else {
                    Ast.DataItem key = lookup(symbols, file.relativeKey());
                    if (key == null) {
                        throw new CompilerException("Unknown RELATIVE KEY: " + file.relativeKey());
                    }
                    if (!key.elementary() || !key.picture().isNumeric()) {
                        throw new CompilerException(
                                "RELATIVE KEY must be numeric: " + file.relativeKey());
                    }
                }
            } else if (file.relativeKey() != null) {
                throw new CompilerException(
                        "RELATIVE KEY requires ORGANIZATION RELATIVE: " + file.name());
            }
            if (file.organization() == Ast.Organization.INDEXED) {
                if (file.recordKey() == null) {
                    throw new CompilerException(
                            "INDEXED file requires RECORD KEY: " + file.name());
                }
                Ast.DataItem key = lookup(symbols, file.recordKey());
                if (key == null) {
                    throw new CompilerException("Unknown RECORD KEY: " + file.recordKey());
                }
                if (key.effectiveOccurs() > 1) {
                    throw new CompilerException(
                            "RECORD KEY cannot be an OCCURS table: " + file.recordKey());
                }
                if (key.offset() < primaryRecord.offset()
                        || key.offset() + key.length()
                                > primaryRecord.offset() + primaryRecord.length()) {
                    throw new CompilerException(
                            "RECORD KEY is outside the record: " + file.recordKey());
                }
                file.setKeyOffset(key.offset() - primaryRecord.offset());
                file.setKeyLength(key.length());
                for (Ast.AlternateKeyDefinition alternate : file.alternateKeys()) {
                    Ast.DataItem alternateItem = lookup(symbols, alternate.field());
                    if (alternateItem == null) {
                        throw new CompilerException(
                                "Unknown ALTERNATE RECORD KEY: " + alternate.field());
                    }
                    if (alternateItem.effectiveOccurs() > 1) {
                        throw new CompilerException(
                                "ALTERNATE RECORD KEY cannot be an OCCURS table: "
                                        + alternate.field());
                    }
                    if (alternateItem.offset() < primaryRecord.offset()
                            || alternateItem.offset() + alternateItem.length()
                                    > primaryRecord.offset() + primaryRecord.length()) {
                        throw new CompilerException(
                                "ALTERNATE RECORD KEY is outside the record: "
                                        + alternate.field());
                    }
                    alternate.setOffset(
                            alternateItem.offset() - primaryRecord.offset());
                    alternate.setLength(alternateItem.length());
                }
            } else if (file.recordKey() != null) {
                throw new CompilerException(
                        "RECORD KEY requires ORGANIZATION INDEXED: " + file.name());
            }
            if (!file.alternateKeys().isEmpty()
                    && file.organization() != Ast.Organization.INDEXED) {
                throw new CompilerException(
                        "ALTERNATE RECORD KEY requires ORGANIZATION INDEXED: " + file.name());
            }
            for (String recordName : file.recordNames().isEmpty()
                    ? List.of(file.recordName()) : file.recordNames()) {
                recordToFile.put(recordName.toUpperCase(Locale.ROOT), file.name());
            }
        }

        for (Ast.SortFileDefinition sortFile : sortFiles.values()) {
            if (sortFile.recordName() == null) {
                throw new CompilerException("SD record is missing for sort file: " + sortFile.name());
            }
            List<String> recordNames = sortFile.recordNames().isEmpty()
                    ? List.of(sortFile.recordName()) : sortFile.recordNames();
            int recordOffset = -1;
            int recordLength = 0;
            for (String recordName : recordNames) {
                Ast.DataItem record = symbols.get(recordName.toUpperCase(Locale.ROOT));
                if (record == null) {
                    throw new CompilerException("Unknown SD record: " + recordName);
                }
                if (recordOffset < 0) {
                    recordOffset = record.offset();
                }
                recordLength = Math.max(recordLength, record.length());
            }
            sortFile.setRecordOffset(recordOffset);
            sortFile.setRecordLength(recordLength);
            if (sortFile.recordLength() < 1) {
                throw new CompilerException("SD record has no length: " + sortFile.recordName());
            }
        }

        markSharedStorage(program);
        for (Ast.ExecSql declaration : program.sqlDeclarations()) {
            validateExecSql(declaration, symbols);
        }

        for (Ast.Paragraph paragraph : program.paragraphs()) {
            try {
                validateStatements(
                        paragraph.statements(), symbols, paragraphNames, files, recordToFile,
                        sortFiles);
            } catch (CompilerException e) {
                throw new CompilerException(
                        e.getMessage() + " [paragraph " + paragraph.name() + "]");
            }
        }
        for (Ast.Declarative declarative : program.declaratives()) {
            if (declarative.debugging()) {
                for (Ast.Paragraph paragraph : declarative.paragraphs()) {
                    validateStatements(
                            paragraph.statements(), symbols, paragraphNames,
                            files, recordToFile, sortFiles);
                }
                continue;
            }
            for (String file : declarative.files()) {
                if (!files.containsKey(file.toUpperCase(Locale.ROOT))) {
                    throw new CompilerException(
                            "Unknown declarative file: " + file);
                }
            }
            for (Ast.Paragraph paragraph : declarative.paragraphs()) {
                validateStatements(
                        paragraph.statements(), symbols, paragraphNames,
                        files, recordToFile, sortFiles);
            }
        }
        for (String parameter : program.procedureUsing()) {
            Ast.DataItem item = symbols.get(parameter.toUpperCase(Locale.ROOT));
            if (item == null) {
                throw new CompilerException(
                        "Unknown PROCEDURE DIVISION USING item: " + parameter);
            }
            if (!program.linkageItems().contains(item)) {
                throw new CompilerException(
                        "PROCEDURE DIVISION USING must reference LINKAGE: " + parameter);
            }
        }
        if (program.procedureReturning() != null) {
            Ast.DataItem item = symbols.get(
                    program.procedureReturning().toUpperCase(Locale.ROOT));
            if (item == null) {
                throw new CompilerException(
                        "Unknown PROCEDURE DIVISION RETURNING item: "
                                + program.procedureReturning());
            }
            if (!item.elementary() || item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "PROCEDURE DIVISION RETURNING must be an elementary item: "
                                + program.procedureReturning());
            }
        }
        for (Ast.EntryPoint entry : program.entryPoints()) {
            requireParagraph(entry.paragraph(), paragraphNames);
            for (String using : entry.using()) {
                Ast.DataItem item = symbols.get(using.toUpperCase(Locale.ROOT));
                if (item == null) {
                    throw new CompilerException("Unknown ENTRY USING item: " + using);
                }
                if (!program.linkageItems().contains(item)) {
                    throw new CompilerException(
                            "ENTRY USING must reference LINKAGE: " + using);
                }
            }
        }
    }

    private record LayoutResult(int nextIndex, int cursor) {
    }

    /**
     * Marks items that live in the run-unit shared storage: EXTERNAL data, GLOBAL data and
     * records of EXTERNAL / GLOBAL files. Descendants inherit the key and size of their root.
     */
    private static void markSharedStorage(Ast.Program program) {
        for (Ast.FileDefinition file : program.files()) {
            if (!file.external() && !file.global()) {
                continue;
            }
            String key = "FD:" + file.name().toUpperCase(Locale.ROOT);
            List<String> recordNames = file.recordNames().isEmpty()
                    ? List.of(file.recordName()) : file.recordNames();
            for (String recordName : recordNames) {
                for (Ast.DataItem item : program.dataItems()) {
                    if (item.parent() == null && item.name().equalsIgnoreCase(recordName)) {
                        item.setSharedKey(key);
                        item.setSharedSize(file.recordLength());
                        item.setSharedOffset(file.recordOffset());
                    }
                }
            }
        }
        for (Ast.DataItem item : program.dataItems()) {
            if (item.parent() != null) {
                continue;
            }
            if (item.external()) {
                item.setSharedKey("EXTERNAL:" + item.name().toUpperCase(Locale.ROOT));
                item.setSharedSize(item.offset() + item.length());
                item.setSharedOffset(0);
            } else if (item.global()) {
                item.setSharedKey(program.programId().toUpperCase(Locale.ROOT)
                        + ":" + item.name().toUpperCase(Locale.ROOT));
                item.setSharedSize(item.offset() + item.length());
                item.setSharedOffset(0);
            }
        }
        for (Ast.DataItem item : program.dataItems()) {
            if (item.sharedKey() != null) {
                continue;
            }
            Ast.DataItem root = item;
            while (root.parent() != null) {
                root = root.parent();
            }
            if (root.sharedKey() != null) {
                item.setSharedKey(root.sharedKey());
                item.setSharedSize(root.sharedSize());
                item.setSharedOffset(root.sharedOffset());
            }
        }
    }

    private static void alignFileRecords(
            Ast.Program program, List<Ast.DataItem> dataItems,
            Map<String, Ast.DataItem> symbols) {
        boolean changed = false;
        for (Ast.FileDefinition file : program.files()) {
            changed |= alignRecords(file.recordNames(), dataItems, symbols);
        }
        for (Ast.SortFileDefinition sortFile : program.sortFiles()) {
            changed |= alignRecords(sortFile.recordNames(), dataItems, symbols);
        }
        if (changed) {
            int end = 0;
            for (Ast.DataItem item : dataItems) {
                end = Math.max(end, item.offset() + item.length());
            }
            program.setRecordSize(end);
        }
    }

    private static boolean alignRecords(
            List<String> recordNames,
            List<Ast.DataItem> dataItems,
            Map<String, Ast.DataItem> symbols) {
        List<Ast.DataItem> records = new ArrayList<>();
        for (String recordName : recordNames) {
            Ast.DataItem item = symbols.get(recordName.toUpperCase(Locale.ROOT));
            if (item != null) {
                records.add(item);
            }
        }
        if (records.size() < 2) {
            return false;
        }
        int base = records.get(0).offset();
        boolean changed = false;
        for (int i = 1; i < records.size(); i++) {
            int delta = base - records.get(i).offset();
            if (delta == 0) {
                continue;
            }
            for (Ast.DataItem item : dataItems) {
                if (item == records.get(i) || isDescendant(item, records.get(i))) {
                    item.setOffset(item.offset() + delta);
                }
            }
            changed = true;
        }
        return changed;
    }

    private static void alignSameRecordAreas(
            Ast.Program program,
            List<Ast.DataItem> dataItems,
            Map<String, Ast.DataItem> symbols,
            Map<String, Ast.FileDefinition> files,
            Map<String, Ast.SortFileDefinition> sortFiles) {
        boolean changed = false;
        for (List<String> group : program.sameRecordAreas()) {
            Ast.DataItem base = null;
            for (String name : group) {
                List<Ast.DataItem> records =
                        recordItems(name, symbols, files, sortFiles);
                if (records.isEmpty()) {
                    continue;
                }
                if (base == null) {
                    base = records.get(0);
                    continue;
                }
                int delta = base.offset() - records.get(0).offset();
                if (delta == 0) {
                    continue;
                }
                for (Ast.DataItem record : records) {
                    for (Ast.DataItem item : dataItems) {
                        if (item == record || isDescendant(item, record)) {
                            item.setOffset(item.offset() + delta);
                        }
                    }
                }
                changed = true;
            }
        }
        if (changed) {
            int end = 0;
            for (Ast.DataItem item : dataItems) {
                end = Math.max(end, item.offset() + item.length());
            }
            program.setRecordSize(end);
        }
    }

    private static List<Ast.DataItem> recordItems(
            String name,
            Map<String, Ast.DataItem> symbols,
            Map<String, Ast.FileDefinition> files,
            Map<String, Ast.SortFileDefinition> sortFiles) {
        String upper = name.toUpperCase(Locale.ROOT);
        List<String> recordNames = List.of();
        Ast.FileDefinition file = files.get(upper);
        if (file != null) {
            recordNames = file.recordNames().isEmpty()
                    ? List.of(file.recordName()) : file.recordNames();
        } else {
            Ast.SortFileDefinition sortFile = sortFiles.get(upper);
            if (sortFile != null) {
                recordNames = sortFile.recordNames().isEmpty()
                        ? List.of(sortFile.recordName()) : sortFile.recordNames();
            }
        }
        List<Ast.DataItem> records = new ArrayList<>();
        for (String recordName : recordNames) {
            if (recordName == null) {
                continue;
            }
            Ast.DataItem item = symbols.get(recordName.toUpperCase(Locale.ROOT));
            if (item != null) {
                records.add(item);
            }
        }
        return records;
    }

    private static void attachParents(
            List<Ast.DataItem> items, Map<String, Ast.DataItem> symbols) {
        List<Ast.DataItem> stack = new ArrayList<>();
        Ast.DataItem lastData = null;
        for (Ast.DataItem item : items) {
            if (item.level() == 88) {
                if (lastData == null) {
                    throw new CompilerException(
                            "Level 88 has no preceding data item: " + item.name());
                }
                item.setParent(lastData);
                put(symbols, item.name().toUpperCase(Locale.ROOT), item);
                continue;
            }
            while (!stack.isEmpty()
                    && (item.level() == 77
                            || stack.get(stack.size() - 1).level() >= item.level())) {
                stack.remove(stack.size() - 1);
            }
            if (!stack.isEmpty()) {
                item.setParent(stack.get(stack.size() - 1));
            }
            put(symbols, item.name().toUpperCase(Locale.ROOT), item);
            if (item.picture() == null && item.level() != 77 && item.level() != 66) {
                stack.add(item);
            }
            lastData = item;
        }
    }

    private static LayoutResult layoutBlock(
            List<Ast.DataItem> items,
            int start,
            int parentLevel,
            int cursor,
            Map<String, Ast.DataItem> symbols) {
        int index = start;
        while (index < items.size()) {
            Ast.DataItem item = items.get(index);
            if (item.level() == 88) {
                Ast.DataItem target = item.parent();
                item.setOffset(target == null ? 0 : target.offset());
                item.setLength(0);
                index++;
                continue;
            }
            if (item.level() == 66) {
                index++;
                continue;
            }
            if (item.level() <= parentLevel) {
                break;
            }
            if (item.level() == 77 && parentLevel > 0) {
                break;
            }
            Ast.DataItem redefined = resolveRedefines(items, index, item, symbols);
            if (redefined != null) {
                item.setOffset(redefined.offset());
            } else {
                item.setOffset(cursor);
            }
            if (item.picture() == null) {
                LayoutResult child = layoutBlock(
                        items, index + 1, item.level(), item.offset(), symbols);
                int elementLength = child.cursor() - item.offset();
                if (elementLength < 1) {
                    throw new CompilerException(
                            "Group item has no length: " + item.name());
                }
                item.setLength(elementLength);
                index = child.nextIndex();
                if (redefined != null) {
                    int redefinedLength = elementLength * item.occurs();
                    cursor = Math.max(cursor, redefined.offset() + redefinedLength);
                } else {
                    cursor += elementLength * item.occurs();
                }
            } else {
                if (item.picture().isNumeric() && !item.usageClause()) {
                    for (Ast.DataItem parent = item.parent();
                            parent != null; parent = parent.parent()) {
                        if (parent.picture() == null && parent.usageClause()) {
                            if (parent.usage() != Usage.DISPLAY) {
                                item.setUsage(parent.usage());
                            }
                            break;
                        }
                    }
                }
                if (item.picture().isNumeric() && item.picture().signed()
                        && !item.signClause()) {
                    for (Ast.DataItem parent = item.parent();
                            parent != null; parent = parent.parent()) {
                        if (parent.picture() == null
                                && parent.signPosition()
                                        != Picture.SignPosition.EMBEDDED) {
                            item.setPicture(item.picture().withSignPosition(
                                    parent.signPosition()));
                            break;
                        }
                    }
                }
                item.setLength(item.picture().byteLength(item.usage()));
                index++;
                if (redefined != null) {
                    int redefinedLength = item.length() * item.occurs();
                    cursor = Math.max(cursor, redefined.offset() + redefinedLength);
                } else {
                    int stride = item.length();
                    if (item.synchronizedStorage()) {
                        int boundary = alignmentFor(item);
                        if (boundary > 1) {
                            int aligned = (cursor + boundary - 1) / boundary * boundary;
                            item.setOffset(aligned);
                            cursor = aligned;
                            if (item.occurs() > 1) {
                                stride = (item.length() + boundary - 1)
                                        / boundary * boundary;
                                item.setOccursStride(stride);
                            }
                        }
                    }
                    if (item.occurs() > 1) {
                        cursor += stride * (item.occurs() - 1) + item.length();
                    } else {
                        cursor += item.length();
                    }
                }
            }
        }
        return new LayoutResult(index, cursor);
    }

    private static int alignmentFor(Ast.DataItem item) {
        return switch (item.usage()) {
            case COMP_1 -> 4;
            case COMP_2 -> 8;
            case COMP, COMP_5 -> {
                int digits = item.picture().digits();
                yield digits <= 4 ? 2 : digits <= 9 ? 4 : 8;
            }
            case INDEX -> 4;
            default -> 1;
        };
    }

    private static void layoutRenames(
            List<Ast.DataItem> items,
            int itemIndex,
            Ast.DataItem item,
            Map<String, Ast.DataItem> symbols) {
        Ast.DataItem from = resolveRenamesTarget(item.renamesFrom(), symbols);
        if (from == null) {
            throw new CompilerException(
                    "Unknown RENAMES target: " + item.renamesFrom());
        }
        Ast.DataItem thru = item.renamesThru() == null
                ? from
                : resolveRenamesTarget(item.renamesThru(), symbols);
        if (thru == null) {
            throw new CompilerException(
                    "Unknown RENAMES THRU target: " + item.renamesThru());
        }
        int fromIndex = items.indexOf(from);
        int thruIndex = items.indexOf(thru);
        if (fromIndex < 0 || fromIndex >= itemIndex
                || thruIndex < 0 || thruIndex >= itemIndex) {
            throw new CompilerException(
                    "RENAMES targets must precede the level 66 item: " + item.name());
        }
        if (rootOf(from) != rootOf(item) || rootOf(thru) != rootOf(item)) {
            throw new CompilerException(
                    "RENAMES targets must be in the same record: " + item.name());
        }
        if (thru.offset() < from.offset()) {
            throw new CompilerException(
                    "RENAMES THRU target precedes the start: " + item.name());
        }
        item.setOffset(from.offset());
        int end = thru.offset() + thru.length();
        if (end <= from.offset()) {
            throw new CompilerException(
                    "RENAMES range has no length: " + item.name());
        }
        item.setLength(end - from.offset());
    }

    private static Ast.DataItem rootOf(Ast.DataItem item) {
        Ast.DataItem current = item;
        while (current.parent() != null) {
            current = current.parent();
        }
        return current;
    }

    private static Ast.DataItem resolveRedefines(
            List<Ast.DataItem> items,
            int itemIndex,
            Ast.DataItem item,
            Map<String, Ast.DataItem> symbols) {
        if (item.redefines() == null) {
            return null;
        }
        Ast.DataItem target = null;
        for (int i = itemIndex - 1; i >= 0; i--) {
            Ast.DataItem candidate = items.get(i);
            if (candidate.name().equalsIgnoreCase(item.redefines())) {
                target = candidate;
                break;
            }
        }
        if (target == null) {
            if (symbols.containsKey(item.redefines().toUpperCase(Locale.ROOT))) {
                throw new CompilerException(
                        "REDEFINES target must precede the item: " + item.name());
            }
            throw new CompilerException("Unknown REDEFINES target: " + item.redefines());
        }
        if (target == item) {
            throw new CompilerException("Item cannot REDEFINE itself: " + item.name());
        }
        if (target.level() != item.level() || target.parent() != item.parent()) {
            throw new CompilerException(
                    "REDEFINES must refer to the same level: " + item.name());
        }
        if (target.effectiveOccurs() > 1) {
            throw new CompilerException(
                    "REDEFINES target cannot be an OCCURS table: " + target.name());
        }
        return target;
    }

    private static boolean hasOccurringAncestor(Ast.DataItem item) {
        for (Ast.DataItem parent = item.parent(); parent != null; parent = parent.parent()) {
            if (parent.occurs() > 1) {
                return true;
            }
        }
        return false;
    }

    private static void applyInheritedTables(List<Ast.DataItem> items) {
        for (Ast.DataItem item : items) {
            if (item.level() == 88) {
                continue;
            }
            List<Ast.DataItem> tables = new ArrayList<>();
            for (Ast.DataItem parent = item.parent(); parent != null; parent = parent.parent()) {
                if (parent.occurs() > 1) {
                    tables.add(parent);
                }
            }
            if (tables.isEmpty()) {
                if (item.occurs() > 1) {
                    item.addTableDimension(new Ast.TableDimension(
                            item.occurs(), item.length(), item.occursIndex(),
                            item.dependingOn()));
                    item.setOccursStride(item.length());
                }
                continue;
            }
            java.util.Collections.reverse(tables);
            int product = 1;
            for (Ast.DataItem table : tables) {
                item.addTableDimension(new Ast.TableDimension(
                        table.occurs(), table.length(), table.occursIndex(),
                        table.dependingOn()));
                product *= table.occurs();
            }
            if (item.occurs() > 1) {
                item.addTableDimension(new Ast.TableDimension(
                        item.occurs(), item.length(), item.occursIndex(),
                        item.dependingOn()));
            }
            item.setInheritedOccurs(product);
            item.setOccursStride(item.occurs() > 1
                    ? item.length() : tables.get(tables.size() - 1).length());
            item.setTableParent(tables.get(tables.size() - 1));
        }
    }

    private static void validateOccursKeys(
            List<Ast.DataItem> items, Map<String, Ast.DataItem> symbols) {
        for (Ast.DataItem item : items) {
            if (item.occursKey() == null) {
                continue;
            }
            if (item.effectiveOccurs() < 2) {
                throw new CompilerException(
                        "OCCURS KEY requires OCCURS: " + item.name());
            }
            Ast.DataItem key = symbols.get(item.occursKey().toUpperCase(Locale.ROOT));
            if (key == null) {
                throw new CompilerException("Unknown OCCURS KEY: " + item.occursKey());
            }
            if (item.elementary()) {
                if (key != item) {
                    throw new CompilerException(
                            "OCCURS KEY must be the table item: " + item.occursKey());
                }
            } else if (!isDescendant(key, item)) {
                throw new CompilerException(
                        "OCCURS KEY is outside the table: " + item.occursKey());
            }
            if (key.offset() < item.offset()
                    || key.offset() + key.length() > item.offset() + item.length()) {
                throw new CompilerException(
                        "OCCURS KEY is outside the table: " + item.occursKey());
            }
        }
    }

    private static void validateDependingOn(
            List<Ast.DataItem> items, Map<String, Ast.DataItem> symbols) {
        for (Ast.DataItem item : items) {
            if (item.dependingOn() == null) {
                continue;
            }
            if (item.effectiveOccurs() < 2) {
                throw new CompilerException(
                        "OCCURS DEPENDING ON requires OCCURS: " + item.name());
            }
            Ast.DataItem counter = symbols.get(
                    item.dependingOn().toUpperCase(Locale.ROOT));
            if (counter == null) {
                throw new CompilerException(
                        "Unknown OCCURS DEPENDING ON field: " + item.dependingOn());
            }
            if (!counter.elementary()
                    || !counter.picture().isNumeric()
                    || counter.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "OCCURS DEPENDING ON requires a numeric elementary item: "
                                + item.dependingOn());
            }
            if (counter == item || isDescendant(counter, item)) {
                throw new CompilerException(
                        "OCCURS DEPENDING ON cannot use a field inside the table: "
                                + item.dependingOn());
            }
        }
    }

    private static Ast.DataItem resolveRenamesTarget(
            String spec, Map<String, Ast.DataItem> symbols) {
        String[] parts = spec.split("\\.");
        String name = parts[0];
        List<String> qualifiers = new ArrayList<>();
        for (int i = 1; i < parts.length; i++) {
            qualifiers.add(parts[i]);
        }
        return resolveName(name, qualifiers, symbols);
    }

    private static boolean isDescendant(Ast.DataItem item, Ast.DataItem ancestor) {
        for (Ast.DataItem parent = item.parent(); parent != null; parent = parent.parent()) {
            if (parent == ancestor) {
                return true;
            }
        }
        return false;
    }

    private static void put(Map<String, Ast.DataItem> symbols, String name, Ast.DataItem item) {
        if (symbols instanceof SymbolTable table) {
            table.candidates.computeIfAbsent(name, key -> new ArrayList<>()).add(item);
            symbols.putIfAbsent(name, item);
            StringBuilder qualified = new StringBuilder(name);
            for (Ast.DataItem parent = item.parent();
                    parent != null; parent = parent.parent()) {
                qualified.append('.').append(parent.name().toUpperCase(Locale.ROOT));
            }
            if (qualified.length() > name.length()) {
                table.qualified
                        .computeIfAbsent(qualified.toString(), key -> new ArrayList<>())
                        .add(item);
            }
            return;
        }
        Ast.DataItem existing = symbols.putIfAbsent(name, item);
        if (existing != null) {
            boolean subordinateDuplicate = existing.picture() != null
                    && item.picture() != null
                    && existing.parent() != null
                    && item.parent() != null
                    && existing.parent() != item.parent();
            if (!subordinateDuplicate) {
                throw new CompilerException("Duplicate COBOL data item: " + name);
            }
            symbols.put("?" + name, existing);
        }
        StringBuilder qualified = new StringBuilder(name);
        for (Ast.DataItem parent = item.parent();
                parent != null; parent = parent.parent()) {
            qualified.append('.').append(parent.name().toUpperCase(Locale.ROOT));
            symbols.putIfAbsent(qualified.toString(), item);
        }
    }

    private static final class SymbolTable extends HashMap<String, Ast.DataItem> {

        private final Map<String, List<Ast.DataItem>> candidates = new HashMap<>();
        private final Map<String, List<Ast.DataItem>> qualified = new HashMap<>();
    }

    private static void validateStatements(
            Iterable<Ast.Statement> statements,
            Map<String, Ast.DataItem> symbols,
            Set<String> paragraphNames,
            Map<String, Ast.FileDefinition> files,
            Map<String, String> recordToFile,
            Map<String, Ast.SortFileDefinition> sortFiles) {
        for (Ast.Statement statement : statements) {
            if (statement instanceof Ast.ExecSql execSql) {
                validateExecSql(execSql, symbols);
                continue;
            }
            if (statement instanceof Ast.ExecCics execCics) {
                validateExecCics(execCics, symbols);
                continue;
            }
            if (statement instanceof Ast.Display display) {
                for (Ast.Operand operand : display.operands()) {
                    if (operand instanceof Ast.Field field) {
                        if (isIndexName(field.name(), symbols)) {
                            continue;
                        }
                        Ast.DataItem item = resolveField(field, symbols);
                        if (item == null) {
                            throw new CompilerException(
                                    "Unknown COBOL field: " + field.name());
                        }
                        if (!item.elementary()) {
                            if (item.level() == 88) {
                                throw new CompilerException(
                                        "Condition name cannot be displayed: "
                                                + field.name());
                            }
                            if (item.effectiveOccurs() > 1) {
                                throw new CompilerException(
                                        "Subscript required for OCCURS item: "
                                                + field.name());
                            }
                            continue;
                        }
                    }
                    validateOperand(operand, symbols);
                }
            } else if (statement instanceof Ast.Transform transform) {
                validateTransformTarget(transform.target(), symbols);
                validateOperand(transform.from(), symbols);
                validateOperand(transform.to(), symbols);
            } else if (statement instanceof Ast.Move move) {
                if (move.corresponding()) {
                    validateCorrespondingMove(move, symbols);
                } else {
                    validateMoveSource(move.source(), symbols);
                    for (Ast.Operand target : move.targets()) {
                        validateMoveTarget(target, symbols);
                    }
                }
                if (!move.corresponding() && move.all()) {
                    if (!(move.source() instanceof Ast.StringLiteral)) {
                        throw new CompilerException(
                                "MOVE ALL requires a character literal");
                    }
                    for (Ast.Operand target : move.targets()) {
                        String name = target instanceof Ast.Field field
                                ? field.name()
                                : ((Ast.IndexedField) target).name();
                        Ast.DataItem item = symbols.get(name.toUpperCase(Locale.ROOT));
                        if (item == null
                                || (item.picture() != null
                                        && !item.picture().isAlphanumeric()
                                        && !item.picture().isNational()
                                        && !(item.picture().isNumeric()
                                                && item.usage()
                                                        == com.github.naofum.jcobol.runtime
                                                                .Usage.DISPLAY))) {
                            throw new CompilerException(
                                    "MOVE ALL requires an alphanumeric target: " + name);
                        }
                    }
                }
            } else if (statement instanceof Ast.Add add) {
                if (add.corresponding()) {
                    validateCorrespondingArithmetic(
                            add.sources().get(0), add.targets(), symbols, "ADD");
                } else {
                    for (Ast.Operand sourceOperand : add.sources()) {
                        validateOperand(sourceOperand, symbols);
                    }
                    for (Ast.Operand target : add.targets()) {
                        if (add.giving() != null) {
                            validateOperand(target, symbols);
                        } else {
                            validateArithmeticReceiver(target, symbols);
                        }
                    }
                    if (add.giving() != null) {
                        validateArithmeticReceiver(add.giving(), symbols);
                    }
                    for (Ast.ArithmeticGiving giving : add.givingTargets()) {
                        validateArithmeticReceiver(giving.target(), symbols);
                    }
                }
                validateStatements(
                        add.onSizeError(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        add.notOnSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.Subtract subtract) {
                if (subtract.corresponding()) {
                    validateCorrespondingArithmetic(
                            subtract.sources().get(0), subtract.targets(), symbols, "SUBTRACT");
                } else {
                    for (Ast.Operand sourceOperand : subtract.sources()) {
                        validateOperand(sourceOperand, symbols);
                    }
                    for (Ast.Operand target : subtract.targets()) {
                        if (subtract.giving() != null) {
                            validateOperand(target, symbols);
                        } else {
                            validateArithmeticReceiver(target, symbols);
                        }
                    }
                    if (subtract.giving() != null) {
                        validateArithmeticReceiver(subtract.giving(), symbols);
                    }
                    for (Ast.ArithmeticGiving giving : subtract.givingTargets()) {
                        validateArithmeticReceiver(giving.target(), symbols);
                    }
                }
                validateStatements(
                        subtract.onSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
                validateStatements(
                        subtract.notOnSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.Multiply multiply) {
                validateOperand(multiply.left(), symbols);
                if (multiply.giving() == null && multiply.givingTargets().isEmpty()) {
                    for (Ast.Operand receiver : multiply.receivers()) {
                        validateArithmeticReceiver(receiver, symbols);
                    }
                } else {
                    validateOperand(multiply.receivers().get(0), symbols);
                    if (multiply.giving() != null) {
                        validateArithmeticReceiver(multiply.giving(), symbols);
                    }
                    for (Ast.ArithmeticGiving giving : multiply.givingTargets()) {
                        validateArithmeticReceiver(giving.target(), symbols);
                    }
                }
                validateStatements(
                        multiply.onSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
                validateStatements(
                        multiply.notOnSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.Divide divide) {
                validateOperand(divide.dividend(), symbols);
                boolean hasGiving = divide.giving() != null
                        || !divide.givingTargets().isEmpty();
                if (divide.into()) {
                    for (Ast.Operand divisor : divide.divisors()) {
                        if (hasGiving) {
                            validateOperand(divisor, symbols);
                        } else {
                            validateArithmeticReceiver(divisor, symbols);
                        }
                    }
                    if (divide.giving() != null) {
                        validateArithmeticReceiver(divide.giving(), symbols);
                    }
                    for (Ast.ArithmeticGiving giving : divide.givingTargets()) {
                        validateArithmeticReceiver(giving.target(), symbols);
                    }
                } else {
                    validateOperand(divide.divisors().get(0), symbols);
                    if (divide.giving() != null) {
                        validateArithmeticReceiver(divide.giving(), symbols);
                    }
                    for (Ast.ArithmeticGiving giving : divide.givingTargets()) {
                        validateArithmeticReceiver(giving.target(), symbols);
                    }
                }
                if (divide.remainder() != null) {
                    validateArithmeticReceiver(divide.remainder(), symbols);
                }
                validateStatements(
                        divide.onSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
                validateStatements(
                        divide.notOnSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.Compute compute) {
                validateArithmeticReceiver(compute.target(), symbols);
                validateExpression(compute.expression(), symbols);
                validateStatements(
                        compute.onSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
                validateStatements(
                        compute.notOnSizeError(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.If conditional) {
                validateCondition(conditional.condition(), symbols);
                validateStatements(
                        conditional.thenStatements(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        conditional.elseStatements(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.Evaluate evaluate) {
                validateOperand(evaluate.subject(), symbols);
                boolean otherSeen = false;
                for (Ast.WhenClause clause : evaluate.whens()) {
                    if (clause.other()) {
                        if (otherSeen) {
                            throw new CompilerException("Duplicate WHEN OTHER clause");
                        }
                        otherSeen = true;
                    } else {
                        validateOperand(clause.value(), symbols);
                        if (clause.thru() != null) {
                            validateOperand(clause.thru(), symbols);
                        }
                    }
                    validateStatements(
                            clause.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
                }
            } else if (statement instanceof Ast.EvaluateAlso evaluate) {
                for (Ast.AlsoSubject subject : evaluate.subjects()) {
                    if (!subject.truth()) {
                        validateOperand(subject.operand(), symbols);
                    }
                }
                boolean otherSeen = false;
                for (Ast.AlsoWhenClause clause : evaluate.whens()) {
                    if (clause.other()) {
                        if (otherSeen) {
                            throw new CompilerException("Duplicate WHEN OTHER clause");
                        }
                        otherSeen = true;
                    } else {
                        if (clause.items().size() != evaluate.subjects().size()) {
                            throw new CompilerException(
                                    "EVALUATE ALSO WHEN item count mismatch");
                        }
                        for (int i = 0; i < clause.items().size(); i++) {
                            Ast.AlsoWhenItem item = clause.items().get(i);
                            if (item.any()) {
                                continue;
                            }
                            if (evaluate.subjects().get(i).truth()) {
                                if (item.condition() == null) {
                                    throw new CompilerException(
                                            "EVALUATE TRUE ALSO requires a condition");
                                }
                                validateCondition(item.condition(), symbols);
                                continue;
                            }
                            if (item.condition() != null) {
                                throw new CompilerException(
                                        "Condition is not allowed for a value subject");
                            }
                            if (item.any()) {
                                continue;
                            }
                            validateOperand(item.value(), symbols);
                            if (item.thru() != null) {
                                validateOperand(item.thru(), symbols);
                            }
                        }
                    }
                    validateStatements(
                            clause.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
                }
            } else if (statement instanceof Ast.EvaluateTrue evaluate) {
                boolean otherSeen = false;
                for (Ast.TrueWhenClause clause : evaluate.whens()) {
                    if (clause.other()) {
                        if (otherSeen) {
                            throw new CompilerException("Duplicate WHEN OTHER clause");
                        }
                        otherSeen = true;
                    } else {
                        validateCondition(clause.condition(), symbols);
                    }
                    validateStatements(
                            clause.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
                }
            } else if (statement instanceof Ast.Perform perform) {
                requireParagraph(perform.from(), paragraphNames);
                if (perform.thru() != null) {
                    requireParagraph(perform.thru(), paragraphNames);
                }
            } else if (statement instanceof Ast.PerformVarying varying) {
                for (Ast.VaryingClause clause : varying.clauses()) {
                    if (!isIndexName(clause.field(), symbols)) {
                        validateField(clause.target(), symbols);
                    }
                    validateOperand(clause.from(), symbols);
                    validateOperand(clause.by(), symbols);
                    validateCondition(clause.until(), symbols);
                }
                validateStatements(
                        varying.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.PerformUntil until) {
                validateCondition(until.until(), symbols);
                validateStatements(
                        until.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.PerformTimes times) {
                validateNumericOperand(times.count(), symbols);
                validateStatements(
                        times.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.GoTo goTo) {
                if (!goTo.target().isEmpty()) {
                    requireParagraph(goTo.target(), paragraphNames);
                }
            } else if (statement instanceof Ast.GoToDepending goTo) {
                for (String target : goTo.targets()) {
                    requireParagraph(target, paragraphNames);
                }
                validateOperand(goTo.selector(), symbols);
            } else if (statement instanceof Ast.Alter alter) {
                for (Ast.AlterClause clause : alter.clauses()) {
                    requireParagraph(clause.paragraph(), paragraphNames);
                    requireParagraph(clause.target(), paragraphNames);
                }
            } else if (statement instanceof Ast.Open open) {
                for (Ast.OpenFile openFile : open.files()) {
                    requireFile(openFile.file(), files);
                }
            } else if (statement instanceof Ast.Close close) {
                for (String name : close.files()) {
                    requireFile(name, files);
                }
            } else if (statement instanceof Ast.Read read) {
                Ast.FileDefinition file = requireFile(read.file(), files);
                if (read.keyField() != null) {
                    if (file.organization() != Ast.Organization.INDEXED) {
                        throw new CompilerException(
                                "READ KEY IS requires an INDEXED file: " + file.name());
                    }
                    validateFileKey(file, read.keyField(), symbols);
                }
                if (read.into() != null) {
                    validateMoveTarget(read.into(), symbols);
                }
                validateStatements(read.atEnd(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(read.invalidKey(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(read.notAtEnd(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(read.notInvalidKey(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.Write write) {
                String record = write.record().toUpperCase(Locale.ROOT);
                if (!recordToFile.containsKey(record)) {
                    throw new CompilerException("WRITE record is not defined by an FD: " + write.record());
                }
                if (write.from() != null) {
                    validateMoveSource(write.from(), symbols);
                }
                if (write.advancing()) {
                    Ast.FileDefinition file = requireFile(recordToFile.get(record), files);
                    if (file.organization() != Ast.Organization.LINE_SEQUENTIAL
                            && file.organization() != Ast.Organization.SEQUENTIAL) {
                        throw new CompilerException(
                                "ADVANCING requires a sequential file: " + file.name());
                    }
                }
                validateStatements(
                        write.invalidKey(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        write.notInvalidKey(), symbols, paragraphNames, files,
                        recordToFile, sortFiles);
            } else if (statement instanceof Ast.Start start) {
                Ast.FileDefinition file = requireFile(start.file(), files);
                String keyName = start.keyField();
                if (keyName == null) {
                    keyName = file.organization() == Ast.Organization.INDEXED
                            ? file.recordKey() : file.relativeKey();
                }
                if (file.organization() == Ast.Organization.INDEXED) {
                    if (keyName == null) {
                        throw new CompilerException(
                                "START requires an INDEXED key: " + file.name());
                    }
                    validateFileKey(file, keyName, symbols);
                } else if (file.organization() == Ast.Organization.RELATIVE) {
                    Ast.DataItem key = lookup(symbols, keyName);
                    if (key == null) {
                        throw new CompilerException(
                                "Unknown START key: " + start.keyField());
                    }
                    if (file.relativeKey() == null
                            || !sameKeyName(file.relativeKey(), keyName)) {
                        throw new CompilerException(
                                "START key must be RELATIVE KEY: " + keyName);
                    }
                    if (!key.elementary() || !key.picture().isNumeric()) {
                        throw new CompilerException(
                                "START key must be numeric: " + keyName);
                    }
                } else {
                    throw new CompilerException(
                            "START is only supported for INDEXED or RELATIVE files");
                }
                validateStatements(
                        start.invalidKey(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        start.notInvalidKey(), symbols, paragraphNames, files,
                        recordToFile, sortFiles);
            } else if (statement instanceof Ast.Rewrite rewrite) {
                String record = rewrite.record().toUpperCase(Locale.ROOT);
                if (!recordToFile.containsKey(record)) {
                    throw new CompilerException(
                            "REWRITE record is not defined by an FD: " + rewrite.record());
                }
                if (rewrite.from() != null) {
                    validateMoveSource(rewrite.from(), symbols);
                }
                validateStatements(
                        rewrite.invalidKey(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        rewrite.notInvalidKey(), symbols, paragraphNames, files,
                        recordToFile, sortFiles);
            } else if (statement instanceof Ast.Delete delete) {
                requireFile(delete.file(), files);
                validateStatements(
                        delete.invalidKey(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        delete.notInvalidKey(), symbols, paragraphNames, files,
                        recordToFile, sortFiles);
            } else if (statement instanceof Ast.Call call) {
                validateCallProgram(call.program(), symbols);
                for (Ast.CallArgument argument : call.using()) {
                    validateCallArgument(argument.operand(), symbols);
                }
                if (call.returning() != null) {
                    validateCallReturning(call.returning(), symbols);
                }
                validateStatements(
                        call.onException(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        call.notOnException(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.StopLiteral stop) {
                validateOperand(stop.value(), symbols);
            } else if (statement instanceof Ast.Commit) {
                // INDEXED files commit in the generated program.
            } else if (statement instanceof Ast.Rollback) {
                // INDEXED files roll back in the generated program.
            } else if (statement instanceof Ast.GoBack goBack) {
                if (goBack.returnValue() != null) {
                    validateCallReturning(goBack.returnValue(), symbols);
                }
            } else if (statement instanceof Ast.Accept accept) {
                validateAcceptTarget(accept.target(), symbols);
                if (accept.environment() != null) {
                    validateOperand(accept.environment(), symbols);
                }
            } else if (statement instanceof Ast.Cancel cancel) {
                for (Ast.Operand program : cancel.programs()) {
                    validateCallProgram(program, symbols);
                }
            } else if (statement instanceof Ast.SetCondition setCondition) {
                for (String condition : setCondition.conditions()) {
                    if (!isSwitchName(condition)) {
                        conditionTarget(condition, symbols);
                    }
                }
            } else if (statement instanceof Ast.SetSequence sequence) {
                validateStatements(sequence.clauses(), symbols, paragraphNames, files,
                        recordToFile, sortFiles);
            } else if (statement instanceof Ast.SetIndex setIndex) {
                for (Ast.Operand target : setIndex.targets()) {
                    if (target instanceof Ast.Field field) {
                        String index = field.name();
                        if (!isIndexName(index, symbols)
                                && !isIndexDataItem(index, symbols)
                                && !isNumericDataItem(index, symbols)) {
                            throw new CompilerException("Unknown index name: " + index);
                        }
                    } else if (target instanceof Ast.IndexedField indexed) {
                        validateOperand(indexed, symbols);
                        Ast.DataItem item = resolveName(
                                indexed.name(), indexed.qualifiers(), symbols);
                        if (item == null || !item.elementary()
                                || item.picture() == null
                                || !item.picture().isNumeric()) {
                            throw new CompilerException(
                                    "SET target must be a numeric data item: "
                                            + indexed.name());
                        }
                    } else {
                        throw new CompilerException(
                                "SET target must be an index name or numeric data item");
                    }
                }
                validateSetIndexValue(setIndex.value(), symbols);
            } else if (statement instanceof Ast.Initialize initialize) {
                List<Ast.Operand> initializeTargets = initialize.targets().isEmpty()
                        ? List.of(initialize.target()) : initialize.targets();
                for (Ast.Operand initializeTarget : initializeTargets) {
                    Ast.DataItem item;
                    if (initializeTarget instanceof Ast.Field field) {
                        item = resolveField(field, symbols);
                        if (item == null) {
                            throw new CompilerException(
                                    "Unknown INITIALIZE target: " + field.name());
                        }
                    } else if (initializeTarget instanceof Ast.IndexedField indexed) {
                        validateOperand(indexed, symbols);
                        item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
                    } else {
                        throw new CompilerException(
                                "INITIALIZE target must be a data item: "
                                        + initializeTarget);
                    }
                    if (item.level() == 88) {
                        throw new CompilerException(
                                "Cannot INITIALIZE a condition name: " + initializeTarget);
                    }
                }
                for (Ast.InitializeReplacement replacement : initialize.replacements()) {
                    String category = replacement.category().toUpperCase(Locale.ROOT);
                    if (!category.equals("ALPHANUMERIC")
                            && !category.equals("ALPHANUMERIC-EDITED")
                            && !category.equals("ALPHABETIC")
                            && !category.equals("NUMERIC")
                            && !category.equals("NUMERIC-EDITED")
                            && !category.equals("NATIONAL")) {
                        throw new CompilerException(
                                "Unsupported INITIALIZE category: " + replacement.category());
                    }
                }
            } else if (statement instanceof Ast.Sort sort) {
                Ast.SortFileDefinition sortFile = requireSortFile(sort.sortFile(), sortFiles);
                for (String using : sort.usingFiles()) {
                    requireSequential(requireFile(using, files), "SORT USING");
                }
                for (String giving : sort.givingFiles()) {
                    requireSequential(requireFile(giving, files), "SORT GIVING");
                }
                if (sort.inputProcedure() != null) {
                    requireParagraph(sort.inputProcedure(), paragraphNames);
                    if (sort.inputThru() != null) {
                        requireParagraph(sort.inputThru(), paragraphNames);
                    }
                }
                if (sort.outputProcedure() != null) {
                    requireParagraph(sort.outputProcedure(), paragraphNames);
                    if (sort.outputThru() != null) {
                        requireParagraph(sort.outputThru(), paragraphNames);
                    }
                }
                validateSortKeys(sort.keys(), symbols, sortFile);
            } else if (statement instanceof Ast.ReleaseRecord release) {
                requireSortFileByRecord(release.record(), sortFiles);
                if (release.from() != null) {
                    validateMoveSource(release.from(), symbols);
                }
            } else if (statement instanceof Ast.ReturnRecord record) {
                requireSortFile(record.sortFile(), sortFiles);
                if (record.into() != null) {
                    validateMoveTarget(record.into(), symbols);
                }
                validateStatements(
                        record.atEnd(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        record.notAtEnd(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.Merge merge) {
                Ast.SortFileDefinition sortFile = requireSortFile(merge.sortFile(), sortFiles);
                for (String using : merge.usingFiles()) {
                    requireSequential(requireFile(using, files), "MERGE USING");
                }
                for (String giving : merge.givingFiles()) {
                    requireSequential(requireFile(giving, files), "MERGE GIVING");
                }
                if (merge.outputProcedure() != null) {
                    requireParagraph(merge.outputProcedure(), paragraphNames);
                    if (merge.outputThru() != null) {
                        requireParagraph(merge.outputThru(), paragraphNames);
                    }
                }
                validateSortKeys(merge.keys(), symbols, sortFile);
            } else if (statement instanceof Ast.Search search) {
                Ast.DataItem table = symbols.get(search.table().toUpperCase(Locale.ROOT));
                if (table == null) {
                    throw new CompilerException("Unknown SEARCH table: " + search.table());
                }
                if (table.effectiveOccurs() < 2 || table.occursIndex() == null) {
                    throw new CompilerException(
                            "SEARCH requires OCCURS ... INDEXED BY: " + search.table());
                }
                if (search.varying() != null
                        && !isIndexName(search.varying(), symbols)
                        && !isNumericDataItem(search.varying(), symbols)) {
                    throw new CompilerException(
                            "Unknown SEARCH VARYING index: " + search.varying());
                }
                if (search.all()) {
                    if (table.occursKey() == null) {
                        throw new CompilerException(
                                "SEARCH ALL requires ASCENDING/DESCENDING KEY: "
                                        + search.table());
                    }
                    validateSearchAllCondition(search, table, symbols);
                }
                validateCondition(search.when(), symbols);
                validateStatements(
                        search.atEnd(), symbols, paragraphNames, files, recordToFile, sortFiles);
                validateStatements(
                        search.body(), symbols, paragraphNames, files, recordToFile, sortFiles);
            } else if (statement instanceof Ast.StringOp stringOp) {
                for (Ast.StringPart part : stringOp.parts()) {
                    validateComparisonOperand(part.source(), symbols);
                    if (part.delimiter() != null) {
                        validateOperand(part.delimiter(), symbols);
                    }
                }
                validateAcceptTarget(stringOp.target(), symbols);
                if (stringOp.pointer() != null) {
                    validateField(stringOp.pointer(), symbols);
                }
                validateStatements(
                        stringOp.onOverflow(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
                validateStatements(
                        stringOp.notOnOverflow(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.Unstring unstring) {
                validateComparisonOperand(unstring.source(), symbols);
                for (Ast.Operand delimiter : unstring.delimiters()) {
                    validateOperand(delimiter, symbols);
                }
                for (Ast.UnstringTarget target : unstring.targets()) {
                    validateAcceptTarget(target.field(), symbols);
                    if (target.delimiterField() != null) {
                        validateField(target.delimiterField(), symbols);
                    }
                    if (target.countField() != null) {
                        validateField(target.countField(), symbols);
                    }
                }
                if (unstring.pointer() != null) {
                    validateField(unstring.pointer(), symbols);
                }
                if (unstring.tallying() != null) {
                    validateField(unstring.tallying(), symbols);
                }
                validateStatements(
                        unstring.onOverflow(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
                validateStatements(
                        unstring.notOnOverflow(),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.InspectTally tally) {
                validateComparisonOperand(tally.source(), symbols);
                for (Ast.TallyCounter counter : tally.counters()) {
                    validateField(counter.target(), symbols);
                    if (counter.pattern() != null) {
                        validateOperand(counter.pattern(), symbols);
                    }
                    if (counter.afterBoundary() != null) {
                        validateOperand(counter.afterBoundary(), symbols);
                    }
                    if (counter.beforeBoundary() != null) {
                        validateOperand(counter.beforeBoundary(), symbols);
                    }
                }
            } else if (statement instanceof Ast.InspectTallyReplace combined) {
                validateStatements(
                        List.of(combined.tally(), combined.replace()),
                        symbols,
                        paragraphNames,
                        files,
                        recordToFile,
                        sortFiles);
            } else if (statement instanceof Ast.InspectReplace replace) {
                validateComparisonOperand(replace.source(), symbols);
                for (Ast.InspectReplacement replacement : replace.replacements()) {
                    if (replacement.from() != null) {
                        validateOperand(replacement.from(), symbols);
                    }
                    validateOperand(replacement.to(), symbols);
                    if (replacement.afterBoundary() != null) {
                        validateOperand(replacement.afterBoundary(), symbols);
                    }
                    if (replacement.beforeBoundary() != null) {
                        validateOperand(replacement.beforeBoundary(), symbols);
                    }
                }
            } else if (statement instanceof Ast.InspectConvert convert) {
                validateComparisonOperand(convert.source(), symbols);
                validateOperand(convert.from(), symbols);
                validateOperand(convert.to(), symbols);
                if (convert.afterBoundary() != null) {
                    validateOperand(convert.afterBoundary(), symbols);
                }
                if (convert.beforeBoundary() != null) {
                    validateOperand(convert.beforeBoundary(), symbols);
                }
            }
        }
    }

    private static void validateExecCics(
            Ast.ExecCics execCics, Map<String, Ast.DataItem> symbols) {
        com.github.naofum.jcobol.compiler.cics.CicsStatement statement =
                execCics.statement();
        List<com.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable>
                hosts = new ArrayList<>();
        addCicsHost(hosts, statement.target());
        addCicsHost(hosts, statement.source());
        addCicsHost(hosts, statement.resp());
        addCicsHost(hosts, statement.resp2());
        addCicsHost(hosts, statement.commarea());
        for (var host : hosts) {
            Ast.DataItem item = resolveName(
                    host.name(), host.qualifiers(), symbols);
            if (item == null) {
                throw new CompilerException(
                        "Unknown EXEC CICS data area: " + host.name(),
                        execCics.line(), 1);
            }
            if (item.level() == 88) {
                throw new CompilerException(
                        "EXEC CICS data area must not be a condition: "
                                + host.name(),
                        execCics.line(), 1);
            }
        }
        requireCicsNumeric(statement.resp(), "RESP", symbols, execCics.line());
        requireCicsNumeric(statement.resp2(), "RESP2", symbols, execCics.line());
        switch (statement.kind()) {
            case WEB_RECEIVE -> requireCicsTarget(statement, execCics.line());
            case WEB_SEND -> requireCicsSource(statement, execCics.line());
            case WEB_READ_HEADER -> {
                requireCicsName(statement, execCics.line());
                requireCicsTarget(statement, execCics.line());
            }
            case WEB_WRITE_HEADER -> {
                requireCicsName(statement, execCics.line());
                requireCicsSource(statement, execCics.line());
            }
            case GET_CONTAINER -> {
                requireCicsName(statement, execCics.line());
                requireCicsTarget(statement, execCics.line());
            }
            case PUT_CONTAINER -> {
                requireCicsName(statement, execCics.line());
                requireCicsSource(statement, execCics.line());
            }
            case DELETE_CONTAINER -> requireCicsName(statement, execCics.line());
            case ASSIGN -> requireCicsTarget(statement, execCics.line());
            case HANDLE_CONDITION -> {
                if (statement.conditions().isEmpty()) {
                    throw new CompilerException(
                            "HANDLE CONDITION requires at least one condition",
                            execCics.line(), 1);
                }
            }
            default -> {
            }
        }
    }

    private static void addCicsHost(
            List<com.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable>
                    hosts,
            com.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable host) {
        if (host != null) {
            hosts.add(host);
        }
    }

    private static void requireCicsNumeric(
            com.github.naofum.jcobol.compiler.cics.CicsStatement.HostVariable host,
            String option,
            Map<String, Ast.DataItem> symbols,
            int line) {
        if (host == null) {
            return;
        }
        Ast.DataItem item = resolveName(host.name(), host.qualifiers(), symbols);
        if (item == null || !item.elementary()
                || item.picture() == null || !item.picture().isNumeric()) {
            throw new CompilerException(
                    "EXEC CICS " + option + " must be numeric: " + host.name(),
                    line, 1);
        }
    }

    private static void requireCicsTarget(
            com.github.naofum.jcobol.compiler.cics.CicsStatement statement,
            int line) {
        if (statement.target() == null) {
            throw new CompilerException(
                    "EXEC CICS requires INTO(data-area)", line, 1);
        }
    }

    private static void requireCicsSource(
            com.github.naofum.jcobol.compiler.cics.CicsStatement statement,
            int line) {
        if (statement.source() == null) {
            throw new CompilerException(
                    "EXEC CICS requires FROM(data-area)", line, 1);
        }
    }

    private static void requireCicsName(
            com.github.naofum.jcobol.compiler.cics.CicsStatement statement,
            int line) {
        if (statement.name() == null) {
            throw new CompilerException(
                    "EXEC CICS requires a name", line, 1);
        }
    }

    private static void validateExecSql(
            Ast.ExecSql execSql, Map<String, Ast.DataItem> symbols) {
        List<com.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable> hosts =
                new ArrayList<>(execSql.statement().parameters());
        hosts.addAll(execSql.statement().targets());
        for (var host : hosts) {
            Ast.DataItem item = resolveSqlHost(host, symbols);
            if (item == null) {
                throw new CompilerException(
                        "Unknown SQL host variable: " + host.name());
            }
            if (item.level() == 88) {
                throw new CompilerException(
                        "SQL host variable must not be a condition: "
                                + host.name());
            }
            if (host.hasSubscript()) {
                validateSqlSubscript(host.subscript(), symbols);
            } else if (item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "Subscript required for SQL host variable: "
                                + host.name());
            }
            if (host.indicator() != null) {
                Ast.DataItem indicator = symbols.get(
                        host.indicator().toUpperCase(Locale.ROOT));
                if (indicator == null) {
                    throw new CompilerException(
                            "Unknown SQL indicator variable: "
                                    + host.indicator());
                }
                if (!indicator.elementary()
                        || !indicator.picture().isNumeric()) {
                    throw new CompilerException(
                            "SQL indicator must be numeric: "
                                    + host.indicator());
                }
            }
        }
    }

    private static Ast.DataItem resolveSqlHost(
            com.github.naofum.jcobol.compiler.sql.SqlStatement.HostVariable host,
            Map<String, Ast.DataItem> symbols) {
        Ast.Field field = new Ast.Field(host.unqualifiedName(), host.qualifiers());
        return resolveField(field, symbols);
    }

    private static void validateSqlSubscript(
            String subscript, Map<String, Ast.DataItem> symbols) {
        for (com.github.naofum.jcobol.compiler.sql.SqlHostExpression.Expression expression
                : com.github.naofum.jcobol.compiler.sql.SqlHostExpression.parse(subscript)) {
            validateSqlSubscriptExpression(expression, symbols);
        }
    }

    private static void validateSqlSubscriptExpression(
            com.github.naofum.jcobol.compiler.sql.SqlHostExpression.Expression expression,
            Map<String, Ast.DataItem> symbols) {
        if (expression
                instanceof com.github.naofum.jcobol.compiler.sql.SqlHostExpression.Literal) {
            return;
        }
        if (expression instanceof
                com.github.naofum.jcobol.compiler.sql.SqlHostExpression.Field field) {
            if (isIndexName(field.name(), symbols)) {
                return;
            }
            Ast.DataItem item = resolveName(field.name(), field.qualifiers(), symbols);
            if (item == null) {
                throw new CompilerException(
                        "Unknown SQL host variable subscript: " + field.name());
            }
            if (item.usage() == Usage.INDEX
                    || (item.picture() != null && item.picture().isNumeric())) {
                return;
            }
            throw new CompilerException(
                    "SQL host variable subscript must be numeric: "
                            + field.name());
        }
        if (expression instanceof
                com.github.naofum.jcobol.compiler.sql.SqlHostExpression.Binary binary) {
            validateSqlSubscriptExpression(binary.left(), symbols);
            validateSqlSubscriptExpression(binary.right(), symbols);
            return;
        }
        throw new CompilerException("Invalid SQL host variable subscript");
    }

    private static Ast.FileDefinition requireFile(
            String name, Map<String, Ast.FileDefinition> files) {
        Ast.FileDefinition file = files.get(name.toUpperCase(Locale.ROOT));
        if (file == null) {
            throw new CompilerException("Unknown COBOL file: " + name);
        }
        return file;
    }

    private static void validateArithmeticReceiver(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (!(operand instanceof Ast.Field) && !(operand instanceof Ast.IndexedField)) {
            throw new CompilerException("Arithmetic receiver must be a data item");
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item != null && item.level() == 66
                    && singleRenamesTarget(item, symbols) != null) {
                return;
            }
        }
        validateOperand(operand, symbols);
    }

    private static Ast.DataItem singleRenamesTarget(
            Ast.DataItem item, Map<String, Ast.DataItem> symbols) {
        if (item.level() != 66 || item.renamesFrom() == null) {
            return null;
        }
        if (item.renamesThru() != null
                && !item.renamesThru().equalsIgnoreCase(item.renamesFrom())) {
            return null;
        }
        Ast.DataItem target = symbols.get(item.renamesFrom().toUpperCase(Locale.ROOT));
        return target != null && target.elementary() ? target : null;
    }

    private static void validateCallReturning(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (!(operand instanceof Ast.Field) && !(operand instanceof Ast.IndexedField)) {
            throw new CompilerException("CALL RETURNING requires a data item");
        }
        validateOperand(operand, symbols);
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null || !item.elementary() || item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "CALL RETURNING requires an elementary item: " + field.name());
            }
        }
    }

    private static void validateCallProgram(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.StringLiteral literal) {
            if (literal.value().isBlank()) {
                throw new CompilerException("CALL requires a program name");
            }
            return;
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            if (!item.elementary() || item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "CALL program name must be an elementary item: " + field.name());
            }
            return;
        }
        throw new CompilerException("CALL requires a program name literal or field");
    }

    private static void validateCallArgument(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            if (item.level() == 88) {
                throw new CompilerException(
                        "Condition name cannot be passed to CALL: " + field.name());
            }
            if (item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "Subscript required for OCCURS item: " + field.name());
            }
            return;
        }
        if (operand instanceof Ast.IndexedField) {
            validateOperand(operand, symbols);
            return;
        }
        if (operand instanceof Ast.ReferenceModification) {
            validateOperand(operand, symbols);
            return;
        }
        throw new CompilerException("CALL USING requires a data item");
    }

    private static void validateFileKey(
            Ast.FileDefinition file, String fieldName, Map<String, Ast.DataItem> symbols) {
        Ast.DataItem item = lookup(symbols, fieldName);
        if (item == null) {
            throw new CompilerException("Unknown COBOL field: " + fieldName);
        }
        if (item.level() == 88 || item.effectiveOccurs() > 1) {
            throw new CompilerException("Invalid file key item: " + fieldName);
        }
        if (file.recordKey() != null && sameKeyName(file.recordKey(), fieldName)) {
            return;
        }
        for (Ast.AlternateKeyDefinition alternate : file.alternateKeys()) {
            if (sameKeyName(alternate.field(), fieldName)) {
                return;
            }
        }
        Ast.DataItem primaryKey = file.recordKey() == null
                ? null : lookup(symbols, file.recordKey());
        if (isWithinKey(item, primaryKey)) {
            return;
        }
        for (Ast.AlternateKeyDefinition alternate : file.alternateKeys()) {
            Ast.DataItem alternateItem = lookup(symbols, alternate.field());
            if (isWithinKey(item, alternateItem)) {
                return;
            }
        }
        throw new CompilerException(
                "Field is not a key of file " + file.name() + ": " + fieldName);
    }

    private static Ast.DataItem lookup(
            Map<String, Ast.DataItem> symbols, String name) {
        if (name == null) {
            return null;
        }
        String normalized = normalizeKeyName(name);
        if (symbols instanceof SymbolTable table) {
            List<Ast.DataItem> candidates = table.qualified.get(normalized);
            if (candidates != null && !candidates.isEmpty()) {
                return candidates.get(0);
            }
            for (Map.Entry<String, List<Ast.DataItem>> entry
                    : table.qualified.entrySet()) {
                if (entry.getKey().startsWith(normalized + ".")
                        && !entry.getValue().isEmpty()) {
                    return entry.getValue().get(0);
                }
            }
        }
        Ast.DataItem item = symbols.get(normalized);
        if (item != null) {
            return item;
        }
        return symbols.get(name.toUpperCase(Locale.ROOT));
    }

    private static String normalizeKeyName(String name) {
        return name.toUpperCase(Locale.ROOT)
                .replace(" OF ", ".").replace(" IN ", ".");
    }

    private static boolean sameKeyName(String left, String right) {
        return normalizeKeyName(left).equals(normalizeKeyName(right));
    }

    private static boolean isWithinKey(Ast.DataItem item, Ast.DataItem key) {
        return key != null
                && item.offset() >= key.offset()
                && item.offset() + item.length() <= key.offset() + key.length();
    }

    private static Ast.SortFileDefinition requireSortFile(
            String name, Map<String, Ast.SortFileDefinition> sortFiles) {
        Ast.SortFileDefinition file = sortFiles.get(name.toUpperCase(Locale.ROOT));
        if (file == null) {
            throw new CompilerException("Unknown COBOL sort file: " + name);
        }
        return file;
    }

    private static Ast.SortFileDefinition requireSortFileByRecord(
            String record, Map<String, Ast.SortFileDefinition> sortFiles) {
        for (Ast.SortFileDefinition file : sortFiles.values()) {
            if (file.recordName() != null
                    && file.recordName().equalsIgnoreCase(record)) {
                return file;
            }
        }
        throw new CompilerException("Unknown sort record: " + record);
    }

    private static void requireParagraph(
            String name, Set<String> paragraphNames) {
        if (!paragraphNames.contains(name.toUpperCase(Locale.ROOT))
                && !paragraphNames.contains(paragraphKey(name))) {
            throw new CompilerException("Unknown paragraph: " + name);
        }
    }

    private static String paragraphKey(Ast.Paragraph paragraph) {
        return paragraph.section() == null
                ? paragraph.name().toUpperCase(Locale.ROOT)
                : (paragraph.section() + "/" + paragraph.name())
                        .toUpperCase(Locale.ROOT);
    }

    private static String paragraphKey(String reference) {
        String upper = reference.toUpperCase(Locale.ROOT);
        int separator = upper.indexOf(" OF ");
        if (separator < 0) {
            separator = upper.indexOf(" IN ");
        }
        if (separator < 0) {
            return upper;
        }
        return upper.substring(separator + 4) + "/" + upper.substring(0, separator);
    }

    private static void requireSequential(Ast.FileDefinition file, String context) {
        if (file.organization() != Ast.Organization.SEQUENTIAL
                && file.organization() != Ast.Organization.LINE_SEQUENTIAL) {
            throw new CompilerException(context + " requires a sequential file: " + file.name());
        }
    }

    private static void validateSortKeys(
            List<Ast.SortKey> keys,
            Map<String, Ast.DataItem> symbols,
            Ast.SortFileDefinition sortFile) {
        for (Ast.SortKey key : keys) {
            String[] parts = key.field().split("(?i)\\s+(?:OF|IN)\\s+");
            List<String> qualifiers = new ArrayList<>();
            for (int i = 1; i < parts.length; i++) {
                qualifiers.add(parts[i]);
            }
            Ast.DataItem item = resolveName(parts[0], qualifiers, symbols);
            if (item == null) {
                throw new CompilerException("Unknown sort key: " + key.field());
            }
            if (!item.elementary()) {
                throw new CompilerException("Sort key must be elementary: " + key.field());
            }
            if (item.offset() < sortFile.recordOffset()
                    || item.offset() + item.length()
                            > sortFile.recordOffset() + sortFile.recordLength()) {
                throw new CompilerException(
                        "Sort key is outside the SD record: " + key.field());
            }
        }
    }

    private static void validateExpression(
            Ast.Expression expression, Map<String, Ast.DataItem> symbols) {
        if (expression instanceof Ast.Value value) {
            if (value.operand() instanceof Ast.Field field
                    && isIndexName(field.name(), symbols)) {
                return;
            }
            validateOperand(value.operand(), symbols);
        } else if (expression instanceof Ast.Binary binary) {
            validateExpression(binary.left(), symbols);
            validateExpression(binary.right(), symbols);
        }
    }

    private static void validateSearchAllCondition(
            Ast.Search search, Ast.DataItem table, Map<String, Ast.DataItem> symbols) {
        List<String> keys = table.occursKeys();
        if (keys.isEmpty()) {
            throw new CompilerException(
                    "SEARCH ALL requires ASCENDING KEY or DESCENDING KEY on the table");
        }
        List<Ast.Comparison> comparisons = new ArrayList<>();
        flattenAndComparisons(
                normalizeSearchAllCondition(search.when(), table, symbols), comparisons);
        int matched = 0;
        for (String keyName : keys) {
            Ast.Comparison comparison = null;
            for (Ast.Comparison candidate : comparisons) {
                if (searchAllKeyValue(candidate, keyName, table) != null) {
                    comparison = candidate;
                    break;
                }
            }
            if (comparison == null) {
                continue;
            }
            matched++;
            if (!comparison.operator().equals("=")) {
                throw new CompilerException(
                        "SEARCH ALL requires an equal comparison: " + comparison.operator());
            }
            Ast.Operand value = searchAllKeyValue(comparison, keyName, table);
            if (value == null) {
                throw new CompilerException(
                        "SEARCH ALL key must be " + keyName + "(" + table.occursIndex() + ")");
            }
            if (value instanceof Ast.Field field
                    && field.name().equalsIgnoreCase(table.occursIndex())) {
                throw new CompilerException(
                        "SEARCH ALL value cannot be the index itself: " + field.name());
            }
            if (value instanceof Ast.IndexedField valueIndexed
                    && valueIndexed.index() instanceof Ast.Value valueIndex
                    && valueIndex.operand() instanceof Ast.Field valueIndexField
                    && valueIndexField.name().equalsIgnoreCase(table.occursIndex())) {
                throw new CompilerException(
                        "SEARCH ALL value cannot depend on the search index: "
                                + valueIndexed.name());
            }
            validateOperand(value, symbols);
        }
        if (matched == 0) {
            throw new CompilerException(
                    "SEARCH ALL key must be " + keys.get(0) + "(" + table.occursIndex() + ")");
        }
        if (matched != comparisons.size()) {
            throw new CompilerException(
                    "SEARCH ALL WHEN contains an unknown key comparison");
        }
    }

    private static Ast.Condition normalizeSearchAllCondition(
            Ast.Condition condition, Ast.DataItem table,
            Map<String, Ast.DataItem> symbols) {
        if (condition instanceof Ast.And and) {
            return new Ast.And(
                    normalizeSearchAllCondition(and.left(), table, symbols),
                    normalizeSearchAllCondition(and.right(), table, symbols));
        }
        Ast.DataItem conditionItem;
        List<Ast.Expression> indices;
        List<String> qualifiers;
        if (condition instanceof Ast.IndexedConditionName indexed) {
            conditionItem = resolveName(indexed.name(), indexed.qualifiers(), symbols);
            indices = indexed.indices();
            qualifiers = indexed.qualifiers();
        } else if (condition instanceof Ast.ConditionName name) {
            conditionItem = resolveName(name.name(), name.qualifiers(), symbols);
            indices = List.<Ast.Expression>of(
                    new Ast.Value(new Ast.Field(table.occursIndex(), List.of())));
            qualifiers = name.qualifiers();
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
                new Ast.IndexedField(
                        target.name(), indices, uniqueQualifiers(target)), "=", value);
    }

    private static List<String> uniqueQualifiers(Ast.DataItem item) {
        List<String> qualifiers = new ArrayList<>();
        for (Ast.DataItem parent = item.parent();
                parent != null; parent = parent.parent()) {
            qualifiers.add(parent.name());
        }
        return qualifiers;
    }

    private static void flattenAndComparisons(
            Ast.Condition condition, List<Ast.Comparison> comparisons) {
        if (condition instanceof Ast.And and) {
            flattenAndComparisons(and.left(), comparisons);
            flattenAndComparisons(and.right(), comparisons);
            return;
        }
        if (!(condition instanceof Ast.Comparison comparison)) {
            throw new CompilerException(
                    "SEARCH ALL requires key equality comparisons joined by AND");
        }
        comparisons.add(comparison);
    }

    private static Ast.Operand searchAllKeyValue(
            Ast.Comparison comparison, String keyName, Ast.DataItem table) {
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
            if (expression instanceof Ast.Value indexedValue
                    && indexedValue.operand() instanceof Ast.Field indexField
                    && indexField.name().equalsIgnoreCase(table.occursIndex())) {
                return true;
            }
        }
        return false;
    }

    private static void validateCondition(
            Ast.Condition condition, Map<String, Ast.DataItem> symbols) {
        if (condition instanceof Ast.Comparison comparison) {
            if (!(comparison.left() instanceof Ast.Field left
                    && isIndexName(left.name(), symbols))) {
                validateComparisonOperand(comparison.left(), symbols);
            }
            if (!(comparison.right() instanceof Ast.Field right
                    && isIndexName(right.name(), symbols))) {
                validateComparisonOperand(comparison.right(), symbols);
            }
        } else if (condition instanceof Ast.And and) {
            validateCondition(and.left(), symbols);
            validateCondition(and.right(), symbols);
        } else if (condition instanceof Ast.Or or) {
            validateCondition(or.left(), symbols);
            validateCondition(or.right(), symbols);
        } else if (condition instanceof Ast.Not not) {
            validateCondition(not.condition(), symbols);
        } else if (condition instanceof Ast.ConditionName name) {
            if (!isSwitchName(name.name())) {
                conditionTarget(name.name(), symbols);
            }
        } else if (condition instanceof Ast.IndexedConditionName name) {
            Ast.DataItem conditionItem =
                    symbols.get(name.name().toUpperCase(Locale.ROOT));
            if (conditionItem == null || conditionItem.level() != 88) {
                throw new CompilerException("Unknown condition name: " + name.name());
            }
            for (Ast.Expression index : name.indices()) {
                validateExpression(index, symbols);
            }
        } else if (condition instanceof Ast.ClassCondition classCondition) {
            validateComparisonOperand(classCondition.operand(), symbols);
        } else if (condition instanceof Ast.UserClassCondition userClassCondition) {
            validateComparisonOperand(userClassCondition.operand(), symbols);
        } else if (condition instanceof Ast.SignCondition signCondition) {
            validateComparisonOperand(signCondition.operand(), symbols);
        } else {
            throw new CompilerException("Unsupported condition: " + condition);
        }
    }

    private static void validateComparisonOperand(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.AllLiteral) {
            return;
        }
        if (operand instanceof Ast.ArithmeticOperand arithmetic) {
            validateExpression(arithmetic.expression(), symbols);
            return;
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            if (item.level() != 88 && !item.elementary()) {
                return;
            }
            validateOperand(operand, symbols);
            return;
        }
        if (operand instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = resolveName(
                    indexed.name(), indexed.qualifiers(), symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + indexed.name());
            }
            if (item.level() != 88 && !item.elementary()) {
                for (Ast.Expression index : indexed.indices()) {
                    validateExpression(index, symbols);
                }
                return;
            }
            validateOperand(operand, symbols);
            return;
        }
        validateOperand(operand, symbols);
    }

    private static void validateTransformTarget(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (!(operand instanceof Ast.Field) && !(operand instanceof Ast.IndexedField)) {
            throw new CompilerException("TRANSFORM target must be a data item");
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            if (item.level() != 88 && item.elementary()
                    && !item.picture().isAlphanumeric()
                    && !item.picture().isNational()) {
                throw new CompilerException(
                        "TRANSFORM target must be alphanumeric: " + field.name());
            }
            return;
        }
        Ast.IndexedField indexed = (Ast.IndexedField) operand;
        Ast.DataItem item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
        if (item == null) {
            throw new CompilerException("Unknown COBOL field: " + indexed.name());
        }
        if (item.level() != 88 && item.elementary()
                && !item.picture().isAlphanumeric()
                && !item.picture().isNational()) {
            throw new CompilerException(
                    "TRANSFORM target must be alphanumeric: " + indexed.name());
        }
        for (Ast.Expression index : indexed.indices()) {
            validateExpression(index, symbols);
        }
    }

    private static void validateNumericOperand(
            Ast.Operand value, Map<String, Ast.DataItem> symbols) {
        if (value instanceof Ast.NumericLiteral) {
            return;
        }
        if (value instanceof Ast.Field || value instanceof Ast.IndexedField) {
            validateOperand(value, symbols);
            String name = value instanceof Ast.Field field
                    ? field.name()
                    : ((Ast.IndexedField) value).name();
            Ast.DataItem item = symbols.get(name.toUpperCase(Locale.ROOT));
            if (item == null || !item.picture().isNumeric()) {
                throw new CompilerException("Numeric operand required: " + name);
            }
            return;
        }
        throw new CompilerException("Numeric operand required");
    }

    private static void validateSetIndexValue(
            Ast.Operand value, Map<String, Ast.DataItem> symbols) {
        if (value instanceof Ast.NumericLiteral) {
            return;
        }
        if (value instanceof Ast.Field || value instanceof Ast.IndexedField) {
            String name = value instanceof Ast.Field field
                    ? field.name()
                    : ((Ast.IndexedField) value).name();
            if (isIndexName(name, symbols) || isIndexDataItem(name, symbols)) {
                return;
            }
            validateOperand(value, symbols);
            Ast.DataItem item = symbols.get(name.toUpperCase(Locale.ROOT));
            if (item == null || item.picture() == null || !item.picture().isNumeric()) {
                throw new CompilerException(
                        "SET index requires a numeric value: " + name);
            }
            return;
        }
        throw new CompilerException("SET index requires a numeric value");
    }

    private static boolean isSwitchName(String name) {
        return switchConditionNames.contains(name.toUpperCase(Locale.ROOT));
    }

    private static Ast.DataItem conditionTarget(
            String conditionName, Map<String, Ast.DataItem> symbols) {
        Ast.DataItem item = symbols.get(conditionName.toUpperCase(Locale.ROOT));
        if (item == null || item.level() != 88) {
            throw new CompilerException("Unknown condition name: " + conditionName);
        }
        Ast.DataItem target = item.parent();
        if (target == null || target.effectiveOccurs() > 1) {
            throw new CompilerException(
                    "Condition name must be subordinate to a non-table data item: "
                            + conditionName);
        }
        return target;
    }

    private static boolean isNumericDataItem(
            String name, Map<String, Ast.DataItem> symbols) {
        Ast.DataItem item = symbols.get(name.toUpperCase(Locale.ROOT));
        return item != null && item.elementary() && item.picture() != null
                && item.picture().isNumeric();
    }

    private static boolean isIndexDataItem(
            String name, Map<String, Ast.DataItem> symbols) {
        Ast.DataItem item = symbols.get(name.toUpperCase(Locale.ROOT));
        return item != null && item.usage() == com.github.naofum.jcobol.runtime.Usage.INDEX;
    }

    private static boolean isIndexName(String name, Map<String, Ast.DataItem> symbols) {
        if (symbols instanceof SymbolTable table) {
            for (List<Ast.DataItem> items : table.candidates.values()) {
                for (Ast.DataItem item : items) {
                    for (String index : item.occursIndexes()) {
                        if (index.equalsIgnoreCase(name)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }
        for (Ast.DataItem item : symbols.values()) {
            for (String index : item.occursIndexes()) {
                if (index.equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void validateTarget(Ast.Operand target, Map<String, Ast.DataItem> symbols) {
        if (!(target instanceof Ast.Field)
                && !(target instanceof Ast.IndexedField)
                && !(target instanceof Ast.IndexedSlice)
                && !(target instanceof Ast.ReferenceModification)) {
            throw new CompilerException("MOVE target must be a data item");
        }
        validateOperand(target, symbols);
    }

    private static void validateMoveSource(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            if (!item.elementary()) {
                if (item.level() == 88) {
                    throw new CompilerException(
                            "Condition name cannot be used in MOVE: " + field.name());
                }
                if (item.effectiveOccurs() > 1) {
                    throw new CompilerException(
                            "MOVE group item cannot be an OCCURS table: " + field.name());
                }
                return;
            }
        }
        validateOperand(operand, symbols);
    }

    private static void validateMoveTarget(
            Ast.Operand target, Map<String, Ast.DataItem> symbols) {
        if (target instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            if (!item.elementary()) {
                if (item.level() == 88) {
                    throw new CompilerException(
                            "Condition name cannot be used in MOVE: " + field.name());
                }
                if (item.effectiveOccurs() > 1) {
                    throw new CompilerException(
                            "MOVE group item cannot be an OCCURS table: " + field.name());
                }
                return;
            }
        }
        validateTarget(target, symbols);
    }

    private static void validateCorrespondingMove(
            Ast.Move move, Map<String, Ast.DataItem> symbols) {
        if (!(move.source() instanceof Ast.Field sourceField)) {
            throw new CompilerException(
                    "MOVE CORRESPONDING requires a group item as source");
        }
        Ast.DataItem source = resolveField(sourceField, symbols);
        if (source == null || source.elementary()) {
            throw new CompilerException(
                    "MOVE CORRESPONDING source must be a group item: "
                            + sourceField.name());
        }
        for (Ast.Operand target : move.targets()) {
            Ast.DataItem targetItem;
            String targetName;
            if (target instanceof Ast.Field targetField) {
                targetItem = resolveField(targetField, symbols);
                targetName = targetField.name();
            } else if (target instanceof Ast.IndexedField indexed) {
                validateOperand(indexed, symbols);
                targetItem = resolveName(
                        indexed.name(), indexed.qualifiers(), symbols);
                targetName = indexed.name();
            } else {
                throw new CompilerException(
                        "MOVE CORRESPONDING requires a group item as target");
            }
            if (targetItem == null || targetItem.elementary()) {
                throw new CompilerException(
                        "MOVE CORRESPONDING target must be a group item: "
                                + targetName);
            }
        }
    }

    private static void validateCorrespondingArithmetic(
            Ast.Operand sourceOperand,
            List<Ast.Operand> targets,
            Map<String, Ast.DataItem> symbols,
            String verb) {
        if (!(sourceOperand instanceof Ast.Field sourceField)) {
            throw new CompilerException(
                    verb + " CORRESPONDING requires a group item as source");
        }
        Ast.DataItem source = resolveField(sourceField, symbols);
        if (source == null || source.elementary()) {
            throw new CompilerException(
                    verb + " CORRESPONDING source must be a group item: "
                            + sourceField.name());
        }
        for (Ast.Operand target : targets) {
            if (!(target instanceof Ast.Field targetField)) {
                throw new CompilerException(
                        verb + " CORRESPONDING requires group items as targets");
            }
            Ast.DataItem targetItem = resolveField(targetField, symbols);
            if (targetItem == null || targetItem.elementary()) {
                throw new CompilerException(
                        verb + " CORRESPONDING target must be a group item: "
                                + targetField.name());
            }
        }
    }

    private static void validateOperand(Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.Field field) {
            validateField(field, symbols);
        } else if (operand instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + indexed.name());
            }
            if (item.effectiveOccurs() < 2) {
                throw new CompilerException("Field is not an OCCURS table: " + indexed.name());
            }
            int dimensions = item.tableDimensions().isEmpty()
                    ? 1 : item.tableDimensions().size();
            if (indexed.indices().size() != dimensions) {
                throw new CompilerException(
                        "Subscript count mismatch for " + indexed.name()
                                + ": expected " + dimensions + ", got "
                                + indexed.indices().size());
            }
            for (Ast.Expression index : indexed.indices()) {
                if (dimensions == 1
                        && index instanceof Ast.Value value
                        && value.operand() instanceof Ast.Field indexField
                        && isIndexName(indexField.name(), symbols)) {
                    continue;
                }
                validateExpression(index, symbols);
            }
        } else if (operand instanceof Ast.IndexedSlice slice) {
            Ast.DataItem item = resolveName(slice.name(), slice.qualifiers(), symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + slice.name());
            }
            if (item.effectiveOccurs() < 2) {
                throw new CompilerException(
                        "Field is not an OCCURS table: " + slice.name());
            }
            int dimensions = item.tableDimensions().isEmpty()
                    ? 1 : item.tableDimensions().size();
            if (slice.indices().size() != dimensions) {
                throw new CompilerException(
                        "Subscript count mismatch for " + slice.name()
                                + ": expected " + dimensions);
            }
            for (Ast.Expression index : slice.indices()) {
                if (dimensions == 1
                        && index instanceof Ast.Value value
                        && value.operand() instanceof Ast.Field indexField
                        && isIndexName(indexField.name(), symbols)) {
                    continue;
                }
                validateExpression(index, symbols);
            }
            if (!item.picture().isAlphanumeric() && !item.picture().isNational()
                    && !(item.picture().isNumeric()
                            && item.usage() == com.github.naofum.jcobol.runtime.Usage.DISPLAY)) {
                throw new CompilerException(
                        "Reference modification requires an alphanumeric item: "
                                + slice.name());
            }
            validateExpression(slice.start(), symbols);
            if (slice.length() != null) {
                validateExpression(slice.length(), symbols);
            }
        } else if (operand instanceof Ast.ReferenceModification reference) {
            Ast.DataItem item = resolveName(reference.name(), reference.qualifiers(), symbols);
            if (item == null) {
                throw new CompilerException("Unknown COBOL field: " + reference.name());
            }
            if (!item.elementary() || item.effectiveOccurs() > 1) {
                throw new CompilerException(
                        "Reference modification requires a non-table elementary item: "
                                + reference.name());
            }
            if (!item.picture().isAlphanumeric() && !item.picture().isNational()
                    && !(item.picture().isNumeric()
                            && item.usage() == com.github.naofum.jcobol.runtime.Usage.DISPLAY)) {
                throw new CompilerException(
                        "Reference modification requires an alphanumeric item: "
                                + reference.name());
            }
            validateExpression(reference.start(), symbols);
            if (reference.length() != null) {
                validateExpression(reference.length(), symbols);
            }
        } else if (operand instanceof Ast.AllSubscript all) {
            if (resolveName(all.name(), all.qualifiers(), symbols) == null) {
                throw new CompilerException("Unknown COBOL field: " + all.name());
            }
        } else if (operand instanceof Ast.FunctionCall function) {
            validateFunction(function, symbols);
        }
    }

    private static void validateFunction(
            Ast.FunctionCall function, Map<String, Ast.DataItem> symbols) {
        String name = function.name().toUpperCase(Locale.ROOT);
        int arguments = function.arguments().size();
        switch (name) {
            case "CURRENT-DATE", "WHEN-COMPILED", "E", "PI" -> {
                if (arguments != 0) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires no arguments");
                }
            }
            case "RANDOM" -> {
                if (arguments > 1) {
                    throw new CompilerException(
                            "FUNCTION RANDOM requires zero or one argument");
                }
                if (arguments == 1) {
                    validateNumericFunctionArgument(function.arguments().get(0), symbols);
                }
            }
            case "UPPER-CASE", "LOWER-CASE", "LENGTH", "STORED-CHAR-LENGTH",
                    "REVERSE", "NUMVAL", "ORD",
                    "HEX-OF", "HEX-TO-CHAR", "TEST-NUMVAL", "TEST-NUMVAL-C" -> {
                if (arguments != 1) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires one argument");
                }
                validateOperand(function.arguments().get(0), symbols);
            }
            case "NUMVAL-C" -> {
                if (arguments < 1 || arguments > 2) {
                    throw new CompilerException(
                            "FUNCTION NUMVAL-C requires one or two arguments");
                }
                validateOperand(function.arguments().get(0), symbols);
                if (arguments == 2) {
                    validateOperand(function.arguments().get(1), symbols);
                }
            }
            case "CONCATENATE" -> {
                if (arguments < 1) {
                    throw new CompilerException(
                            "FUNCTION CONCATENATE requires at least one argument");
                }
                for (Ast.Operand argument : function.arguments()) {
                    validateOperand(argument, symbols);
                }
            }
            case "DISPLAY-OF", "NATIONAL-OF" -> {
                if (arguments < 1 || arguments > 2) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires one or two arguments");
                }
                validateOperand(function.arguments().get(0), symbols);
                if (arguments == 2) {
                    validateOperand(function.arguments().get(1), symbols);
                }
            }
            case "LENGTH-OF", "BYTE-LENGTH" -> {
                if (arguments != 1) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires one data item");
                }
                validateLengthOfArgument(function.arguments().get(0), symbols);
            }
            case "SUBSTITUTE" -> {
                if (arguments < 3 || (arguments - 1) % 2 != 0) {
                    throw new CompilerException(
                            "FUNCTION SUBSTITUTE requires text and replacement pairs");
                }
                for (Ast.Operand argument : function.arguments()) {
                    validateOperand(argument, symbols);
                }
            }
            case "TRIM" -> {
                if (arguments < 1 || arguments > 2) {
                    throw new CompilerException(
                            "FUNCTION TRIM requires one or two arguments");
                }
                validateOperand(function.arguments().get(0), symbols);
                if (arguments == 2) {
                    if (!(function.arguments().get(1) instanceof Ast.StringLiteral mode)
                            || (!mode.value().equalsIgnoreCase("LEADING")
                                    && !mode.value().equalsIgnoreCase("TRAILING"))) {
                        throw new CompilerException(
                                "FUNCTION TRIM mode must be LEADING or TRAILING");
                    }
                }
            }
            case "ABS", "SQRT", "INTEGER", "INTEGER-PART", "SIGN", "CHAR", "FACTORIAL",
                    "LOG", "LOG10", "EXP", "SIN", "COS", "TAN", "ASIN", "ACOS", "ATAN",
                    "DATE-OF-INTEGER", "DAY-OF-INTEGER", "INTEGER-OF-DATE",
                    "INTEGER-OF-DAY", "TEST-DATE-YYYYMMDD", "TEST-DAY-YYYYDDD" -> {
                if (arguments != 1) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires one argument");
                }
                validateNumericFunctionArgument(function.arguments().get(0), symbols);
            }
            case "DATE-TO-YYYYMMDD", "DAY-TO-YYYYDDD", "YEAR-TO-YYYY" -> {
                if (arguments < 1 || arguments > 2) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires one or two arguments");
                }
                validateNumericFunctionArgument(function.arguments().get(0), symbols);
                if (arguments == 2) {
                    validateNumericFunctionArgument(function.arguments().get(1), symbols);
                }
            }
            case "MOD", "REM" -> {
                if (arguments != 2) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires two arguments");
                }
                validateNumericFunctionArgument(function.arguments().get(0), symbols);
                validateNumericFunctionArgument(function.arguments().get(1), symbols);
            }
            case "MAX", "MIN", "ORD-MAX", "ORD-MIN" -> {
                if (arguments < 1) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires at least one argument");
                }
                for (Ast.Operand argument : function.arguments()) {
                    validateOperand(argument, symbols);
                }
                boolean numeric = true;
                for (Ast.Operand argument : function.arguments()) {
                    if (!isNumericFunctionArgument(argument, symbols)) {
                        numeric = false;
                        break;
                    }
                }
                if (numeric) {
                    for (Ast.Operand argument : function.arguments()) {
                        validateNumericFunctionArgument(argument, symbols);
                    }
                }
            }
            case "SUM", "MEAN", "MEDIAN", "RANGE", "MIDRANGE" -> {
                if (arguments < 1) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires at least one argument");
                }
                for (Ast.Operand argument : function.arguments()) {
                    validateNumericFunctionArgument(argument, symbols);
                }
            }
            case "ANNUITY" -> {
                if (arguments != 2) {
                    throw new CompilerException(
                            "FUNCTION ANNUITY requires two arguments");
                }
                validateNumericFunctionArgument(function.arguments().get(0), symbols);
                validateNumericFunctionArgument(function.arguments().get(1), symbols);
            }
            case "PRESENT-VALUE" -> {
                if (arguments < 2) {
                    throw new CompilerException(
                            "FUNCTION PRESENT-VALUE requires at least two arguments");
                }
                for (Ast.Operand argument : function.arguments()) {
                    validateNumericFunctionArgument(argument, symbols);
                }
            }
            case "VARIANCE", "STANDARD-DEVIATION" -> {
                if (arguments < 1) {
                    throw new CompilerException(
                            "FUNCTION " + name + " requires at least one argument");
                }
                for (Ast.Operand argument : function.arguments()) {
                    validateNumericFunctionArgument(argument, symbols);
                }
            }
            default -> throw new CompilerException(
                    "Unsupported intrinsic function: " + function.name());
        }
    }

    private static void validateLengthOfArgument(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.Field field) {
            if (resolveField(field, symbols) == null) {
                throw new CompilerException("Unknown COBOL field: " + field.name());
            }
            return;
        }
        if (operand instanceof Ast.IndexedField indexed) {
            if (resolveName(indexed.name(), indexed.qualifiers(), symbols) == null) {
                throw new CompilerException("Unknown COBOL field: " + indexed.name());
            }
            return;
        }
        throw new CompilerException(
                "LENGTH OF requires a data item: " + operand);
    }

    private static void validateNumericFunctionArgument(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        validateOperand(operand, symbols);
        if (operand instanceof Ast.ArithmeticOperand) {
            return;
        }
        if (operand instanceof Ast.AllSubscript all) {
            Ast.DataItem item = resolveName(all.name(), all.qualifiers(), symbols);
            if (item == null || item.picture() == null
                    || !item.picture().isNumeric()) {
                throw new CompilerException(
                        "Numeric function argument required: " + all.name());
            }
            return;
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            if (item == null || !item.picture().isNumeric()) {
                throw new CompilerException(
                        "Numeric function argument required: " + field.name());
            }
        } else if (operand instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
            if (item == null || !item.picture().isNumeric()) {
                throw new CompilerException(
                        "Numeric function argument required: " + indexed.name());
            }
        } else if (operand instanceof Ast.FunctionCall nested) {
            if (!functionIsNumeric(nested.name())) {
                throw new CompilerException(
                        "Numeric function argument required: " + nested.name());
            }
        } else if (!(operand instanceof Ast.NumericLiteral)) {
            throw new CompilerException("Numeric function argument required");
        }
    }

    private static boolean isNumericFunctionArgument(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.ArithmeticOperand
                || operand instanceof Ast.NumericLiteral) {
            return true;
        }
        if (operand instanceof Ast.AllSubscript all) {
            Ast.DataItem item = resolveName(all.name(), all.qualifiers(), symbols);
            return item != null && item.picture() != null
                    && item.picture().isNumeric();
        }
        if (operand instanceof Ast.Field field) {
            Ast.DataItem item = resolveField(field, symbols);
            return item != null && item.picture() != null
                    && item.picture().isNumeric();
        }
        if (operand instanceof Ast.IndexedField indexed) {
            Ast.DataItem item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
            return item != null && item.picture() != null
                    && item.picture().isNumeric();
        }
        if (operand instanceof Ast.FunctionCall nested) {
            return functionIsNumeric(nested.name());
        }
        return false;
    }

    private static boolean functionIsNumeric(String name) {
        return switch (name.toUpperCase(Locale.ROOT)) {
            case "LENGTH", "LENGTH-OF", "BYTE-LENGTH", "STORED-CHAR-LENGTH",
                    "NUMVAL", "NUMVAL-C", "ABS", "MAX", "MIN", "MOD", "REM", "SQRT",
                    "LOG", "LOG10", "EXP", "SIN", "COS", "TAN", "ASIN", "ACOS", "ATAN",
                    "E", "PI",
                    "INTEGER", "INTEGER-PART", "SIGN", "ORD", "RANDOM", "FACTORIAL", "SUM", "MEAN",
                    "ANNUITY", "PRESENT-VALUE", "VARIANCE", "STANDARD-DEVIATION",
                    "MEDIAN", "RANGE", "MIDRANGE", "INTEGER-OF-DATE",
                    "DATE-TO-YYYYMMDD", "DAY-TO-YYYYDDD", "YEAR-TO-YYYY",
                    "DATE-OF-INTEGER", "DAY-OF-INTEGER",
                    "INTEGER-OF-DAY", "TEST-NUMVAL", "TEST-NUMVAL-C",
                    "TEST-DATE-YYYYMMDD", "TEST-DAY-YYYYDDD" -> true;
            default -> false;
        };
    }

    private static Ast.DataItem validateDataItemReference(
            String name, Map<String, Ast.DataItem> symbols) {
        Ast.DataItem item = symbols.get(name.toUpperCase(Locale.ROOT));
        if (item == null) {
            throw new CompilerException("Unknown COBOL field: " + name);
        }
        if (item.level() == 88) {
            throw new CompilerException("Condition name cannot be used as a data item: " + name);
        }
        if (item.effectiveOccurs() > 1) {
            throw new CompilerException("Subscript required for OCCURS item: " + name);
        }
        return item;
    }

    private static void validateField(String name, Map<String, Ast.DataItem> symbols) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (symbols.containsKey("?" + upper)) {
            throw new CompilerException(
                    "Ambiguous COBOL field requires qualification: " + name);
        }
        validateFieldItem(symbols.get(upper), name);
    }

    private static void validateField(Ast.Field field, Map<String, Ast.DataItem> symbols) {
        validateFieldItem(resolveField(field, symbols), field.name());
    }

    private static void validateField(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        if (operand instanceof Ast.Field field) {
            validateField(field, symbols);
            return;
        }
        if (operand instanceof Ast.IndexedField indexed) {
            validateOperand(indexed, symbols);
            Ast.DataItem item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
            validateElementaryItem(item, indexed.name());
            return;
        }
        if (operand instanceof Ast.ReferenceModification reference) {
            validateOperand(reference, symbols);
            return;
        }
        throw new CompilerException("Expected a data item: " + operand);
    }

    private static void validateAcceptTarget(
            Ast.Operand operand, Map<String, Ast.DataItem> symbols) {
        Ast.DataItem item = null;
        String name;
        if (operand instanceof Ast.Field field) {
            name = field.name();
            item = resolveField(field, symbols);
        } else if (operand instanceof Ast.IndexedField indexed) {
            name = indexed.name();
            item = resolveName(indexed.name(), indexed.qualifiers(), symbols);
        } else {
            throw new CompilerException("ACCEPT target must be a data item: " + operand);
        }
        if (item == null) {
            throw new CompilerException("Unknown COBOL field: " + name);
        }
        if (item.level() == 88) {
            throw new CompilerException("Condition name cannot be used as a data item: " + name);
        }
    }

    private static void validateElementaryItem(Ast.DataItem item, String name) {
        if (item == null) {
            throw new CompilerException("Unknown COBOL field: " + name);
        }
        if (item.level() == 88) {
            throw new CompilerException("Condition name cannot be used as a data item: " + name);
        }
        if (!item.elementary()) {
            throw new CompilerException("Group item cannot be used in a statement: " + name);
        }
    }

    private static void validateFieldItem(Ast.DataItem item, String name) {
        if (item == null) {
            throw new CompilerException("Unknown COBOL field: " + name);
        }
        if (item.level() == 88) {
            throw new CompilerException("Condition name cannot be used as a data item: " + name);
        }
        if (!item.elementary()) {
            throw new CompilerException("Group item cannot be used in a statement: " + name);
        }
        if (item.effectiveOccurs() > 1) {
            throw new CompilerException("Subscript required for OCCURS item: " + name);
        }
    }

    private static Ast.DataItem resolveField(
            Ast.Field field, Map<String, Ast.DataItem> symbols) {
        return resolveName(field.name(), field.qualifiers(), symbols);
    }

    private static Ast.DataItem resolveName(
            String name,
            List<String> qualifiers,
            Map<String, Ast.DataItem> symbols) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (symbols instanceof SymbolTable table) {
            List<Ast.DataItem> candidates = table.candidates.get(upper);
            if (candidates == null) {
                return null;
            }
            if (qualifiers.isEmpty()) {
                if (candidates.size() > 1) {
                    throw new CompilerException(
                            "Ambiguous COBOL field requires qualification: " + name);
                }
                return candidates.get(0);
            }
            Ast.DataItem match = null;
            for (Ast.DataItem candidate : candidates) {
                if (!qualifiersMatchSubsequence(candidate, qualifiers)) {
                    continue;
                }
                if (match != null) {
                    throw new CompilerException(
                            "Ambiguous COBOL field requires qualification: " + name);
                }
                match = candidate;
            }
            return match;
        }
        if (qualifiers.isEmpty()) {
            if (symbols.containsKey("?" + upper)) {
                throw new CompilerException(
                        "Ambiguous COBOL field requires qualification: " + name);
            }
            return symbols.get(upper);
        }
        StringBuilder key = new StringBuilder(upper);
        for (String qualifier : qualifiers) {
            key.append('.').append(qualifier.toUpperCase(Locale.ROOT));
        }
        return symbols.get(key.toString());
    }

    private static boolean qualifiersMatchSubsequence(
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
}
