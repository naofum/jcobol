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
package com.github.naofum.jcobol.compiler.ast;

import com.github.naofum.jcobol.runtime.CobolString;
import com.github.naofum.jcobol.runtime.Picture;
import com.github.naofum.jcobol.runtime.Usage;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Abstract syntax tree for the PoC COBOL subset.
 */
public final class Ast {

    private Ast() {
    }

    public record SourceLocation(String file, int line, int column) {
    }

    public static final class Program {

        private final String programId;
        private final List<DataItem> dataItems;
        private final List<FileDefinition> files;
        private final List<SortFileDefinition> sortFiles;
        private final List<DataItem> linkageItems;
        private final List<Paragraph> paragraphs;
        private java.util.Map<Statement, SourceLocation> statementLocations =
                java.util.Map.of();
        private List<String> procedureUsing = List.of();
        private String procedureReturning;
        private List<Declarative> declaratives = List.of();
        private List<Section> sections = List.of();
        private List<EntryPoint> entryPoints = List.of();
        private boolean initial;
        private int recordSize;
        private java.util.Map<String, Integer> switchOnConditions = java.util.Map.of();
        private java.util.Map<String, Integer> switchOffConditions = java.util.Map.of();
        private java.util.Map<String, Integer> switchNames = java.util.Map.of();
        private List<UserClass> userClasses = List.of();
        private List<String> collatingSequence = List.of();
        private List<List<String>> sameRecordAreas = List.of();
        private String parentProgramId;
        private boolean debuggingMode;
        private List<ReportDefinition> reports = List.of();
        private List<ExecSql> sqlDeclarations = List.of();

        public Program(String programId, List<DataItem> dataItems, List<Paragraph> paragraphs) {
            this(programId, dataItems, List.of(), List.of(), List.of(), paragraphs);
        }

        public Program(
                String programId,
                List<DataItem> dataItems,
                List<FileDefinition> files,
                List<Paragraph> paragraphs) {
            this(programId, dataItems, files, List.of(), List.of(), paragraphs);
        }

        public Program(
                String programId,
                List<DataItem> dataItems,
                List<FileDefinition> files,
                List<SortFileDefinition> sortFiles,
                List<Paragraph> paragraphs) {
            this(programId, dataItems, files, sortFiles, List.of(), paragraphs);
        }

        public Program(
                String programId,
                List<DataItem> dataItems,
                List<FileDefinition> files,
                List<SortFileDefinition> sortFiles,
                List<DataItem> linkageItems,
                List<Paragraph> paragraphs) {
            this.programId = Objects.requireNonNull(programId, "programId");
            this.dataItems = List.copyOf(dataItems);
            this.files = List.copyOf(files);
            this.sortFiles = List.copyOf(sortFiles);
            this.linkageItems = List.copyOf(linkageItems);
            this.paragraphs = List.copyOf(paragraphs);
        }

        public String programId() {
            return programId;
        }

        public java.util.Map<Statement, SourceLocation> statementLocations() {
            return statementLocations;
        }

        public SourceLocation statementLocation(Statement statement) {
            return statementLocations.get(statement);
        }

        public void setStatementLocations(
                java.util.Map<Statement, SourceLocation> statementLocations) {
            this.statementLocations = java.util.Collections.unmodifiableMap(
                    new java.util.IdentityHashMap<>(statementLocations));
        }

        /** PROGRAM-ID of the containing program, or null for a top-level program. */
        public String parentProgramId() {
            return parentProgramId;
        }

        public void setParentProgramId(String parentProgramId) {
            this.parentProgramId = parentProgramId;
        }

        public boolean debuggingMode() {
            return debuggingMode;
        }

        public void setDebuggingMode(boolean debuggingMode) {
            this.debuggingMode = debuggingMode;
        }

        public List<ReportDefinition> reports() {
            return reports;
        }

        public void setReports(List<ReportDefinition> reports) {
            this.reports = List.copyOf(reports);
        }

        public List<ExecSql> sqlDeclarations() {
            return sqlDeclarations;
        }

        public void setSqlDeclarations(List<ExecSql> sqlDeclarations) {
            this.sqlDeclarations = List.copyOf(sqlDeclarations);
        }

        public List<DataItem> dataItems() {
            return dataItems;
        }

        public List<FileDefinition> files() {
            return files;
        }

        public List<SortFileDefinition> sortFiles() {
            return sortFiles;
        }

        public List<DataItem> linkageItems() {
            return linkageItems;
        }

        public List<String> procedureUsing() {
            return procedureUsing;
        }

        public void setProcedureUsing(List<String> procedureUsing) {
            this.procedureUsing = List.copyOf(procedureUsing);
        }

        public String procedureReturning() {
            return procedureReturning;
        }

        public void setProcedureReturning(String procedureReturning) {
            this.procedureReturning = procedureReturning;
        }

        public List<Declarative> declaratives() {
            return declaratives;
        }

        public void setDeclaratives(List<Declarative> declaratives) {
            this.declaratives = List.copyOf(declaratives);
        }

        public List<Section> sections() {
            return sections;
        }

        public void setSections(List<Section> sections) {
            this.sections = List.copyOf(sections);
        }

        public List<EntryPoint> entryPoints() {
            return entryPoints;
        }

        public void setEntryPoints(List<EntryPoint> entryPoints) {
            this.entryPoints = List.copyOf(entryPoints);
        }

        public boolean initial() {
            return initial;
        }

        public void setInitial(boolean initial) {
            this.initial = initial;
        }

        public List<Paragraph> paragraphs() {
            return paragraphs;
        }

        public int recordSize() {
            return recordSize;
        }

        public void setRecordSize(int recordSize) {
            this.recordSize = recordSize;
        }

        public java.util.Map<String, Integer> switchOnConditions() {
            return switchOnConditions;
        }

        public java.util.Map<String, Integer> switchOffConditions() {
            return switchOffConditions;
        }

        public java.util.Map<String, Integer> switchNames() {
            return switchNames;
        }

        public List<UserClass> userClasses() {
            return userClasses;
        }

        public void setUserClasses(List<UserClass> userClasses) {
            this.userClasses = List.copyOf(userClasses);
        }

        public List<String> collatingSequence() {
            return collatingSequence;
        }

        public void setCollatingSequence(List<String> collatingSequence) {
            this.collatingSequence = List.copyOf(collatingSequence);
        }

        public List<List<String>> sameRecordAreas() {
            return sameRecordAreas;
        }

        public void setSameRecordAreas(List<List<String>> sameRecordAreas) {
            this.sameRecordAreas = sameRecordAreas.stream()
                    .map(List::copyOf).toList();
        }

        public void setSwitches(
                java.util.Map<String, Integer> on,
                java.util.Map<String, Integer> off,
                java.util.Map<String, Integer> names) {
            this.switchOnConditions = java.util.Map.copyOf(on);
            this.switchOffConditions = java.util.Map.copyOf(off);
            this.switchNames = java.util.Map.copyOf(names);
        }
    }

    public static final class Declarative {

        private final String sectionName;
        private final List<String> files;
        private final List<FileMode> modes;
        private final List<Paragraph> paragraphs;
        private final boolean global;
        private final boolean debugging;
        private final List<String> procedures;
        private final List<String> references;
        private final boolean allProcedures;

        public Declarative(
                String sectionName,
                List<String> files,
                List<FileMode> modes,
                List<Paragraph> paragraphs) {
            this(sectionName, files, modes, paragraphs, false);
        }

        public Declarative(
                String sectionName,
                List<String> files,
                List<FileMode> modes,
                List<Paragraph> paragraphs,
                boolean global) {
            this(sectionName, files, modes, paragraphs, global,
                    false, List.of(), List.of(), false);
        }

        public Declarative(
                String sectionName,
                List<String> files,
                List<FileMode> modes,
                List<Paragraph> paragraphs,
                boolean global,
                boolean debugging,
                List<String> procedures,
                boolean allProcedures) {
            this(sectionName, files, modes, paragraphs, global,
                    debugging, procedures, List.of(), allProcedures);
        }

        public Declarative(
                String sectionName,
                List<String> files,
                List<FileMode> modes,
                List<Paragraph> paragraphs,
                boolean global,
                boolean debugging,
                List<String> procedures,
                List<String> references,
                boolean allProcedures) {
            this.sectionName = Objects.requireNonNull(sectionName, "sectionName");
            this.files = List.copyOf(files);
            this.modes = List.copyOf(modes);
            this.paragraphs = List.copyOf(paragraphs);
            this.global = global;
            this.debugging = debugging;
            this.procedures = List.copyOf(procedures);
            this.references = List.copyOf(references);
            this.allProcedures = allProcedures;
        }

        public String sectionName() {
            return sectionName;
        }

        public List<String> files() {
            return files;
        }

        public List<FileMode> modes() {
            return modes;
        }

        public List<Paragraph> paragraphs() {
            return paragraphs;
        }

        public boolean global() {
            return global;
        }

        public boolean debugging() {
            return debugging;
        }

        public List<String> procedures() {
            return procedures;
        }

        public List<String> references() {
            return references;
        }

        public boolean allProcedures() {
            return allProcedures;
        }
    }

    public record Section(String name, String startParagraph, String endParagraph, int segment) {
        public Section {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(startParagraph, "startParagraph");
            Objects.requireNonNull(endParagraph, "endParagraph");
        }
    }

    public static final class ReportField {

        private final String picture;
        private final int column;
        private final String source;
        private final String value;

        public ReportField(String picture, int column, String source, String value) {
            this.picture = picture;
            this.column = column;
            this.source = source;
            this.value = value;
        }

        public String picture() {
            return picture;
        }

        public int column() {
            return column;
        }

        public String source() {
            return source;
        }

        public String value() {
            return value;
        }
    }

    public static final class ReportGroup {

        private final String name;
        private String type;
        private int line;
        private boolean plus;
        private final List<ReportField> fields = new ArrayList<>();

        public ReportGroup(String name) {
            this.name = Objects.requireNonNull(name, "name");
        }

        public String name() {
            return name;
        }

        public String type() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public int line() {
            return line;
        }

        public boolean plus() {
            return plus;
        }

        public void setLine(int line, boolean plus) {
            this.line = line;
            this.plus = plus;
        }

        public List<ReportField> fields() {
            return fields;
        }
    }

    public static final class ReportDefinition {

        private final String name;
        private int pageLimit = 60;
        private int heading;
        private int firstDetail;
        private int lastDetail;
        private int footing;
        private final List<ReportGroup> groups = new ArrayList<>();

        public ReportDefinition(String name) {
            this.name = Objects.requireNonNull(name, "name");
        }

        public String name() {
            return name;
        }

        public int pageLimit() {
            return pageLimit;
        }

        public void setPageLimit(int pageLimit) {
            this.pageLimit = pageLimit;
        }

        public int heading() {
            return heading;
        }

        public void setHeading(int heading) {
            this.heading = heading;
        }

        public int firstDetail() {
            return firstDetail;
        }

        public void setFirstDetail(int firstDetail) {
            this.firstDetail = firstDetail;
        }

        public int lastDetail() {
            return lastDetail;
        }

        public void setLastDetail(int lastDetail) {
            this.lastDetail = lastDetail;
        }

        public int footing() {
            return footing;
        }

        public void setFooting(int footing) {
            this.footing = footing;
        }

        public List<ReportGroup> groups() {
            return groups;
        }
    }

    public record ReportInitiate(String report) implements Statement {
    }

    public record ReportGenerate(String group) implements Statement {
    }

    public record ReportTerminate(String report) implements Statement {
    }

    public record ExecSql(
            com.github.naofum.jcobol.compiler.sql.SqlStatement statement,
            int line,
            com.github.naofum.jcobol.compiler.sql.SqlWhenever whenever)
            implements Statement {

        public ExecSql(
                com.github.naofum.jcobol.compiler.sql.SqlStatement statement,
                int line) {
            this(statement, line,
                    com.github.naofum.jcobol.compiler.sql.SqlWhenever.NONE);
        }
    }

    public record ExecCics(
            com.github.naofum.jcobol.compiler.cics.CicsStatement statement,
            int line) implements Statement {
    }

    public record ConditionValue(String from, String to, boolean repeated) {

        public ConditionValue {
            Objects.requireNonNull(from, "from");
        }

        public ConditionValue(String from, String to) {
            this(from, to, false);
        }
    }

    public static final class DataItem {

        private final int level;
        private final String name;
        private Picture picture;
        private Usage usage;
        private final String value;
        private int line;
        private String sourceFile;
        private int offset;
        private int length;
        private int occurs = 1;
        private int occursMin = 1;
        private String dependingOn;
        private final List<String> occursIndexes = new ArrayList<>();
        private final List<String> occursKeys = new ArrayList<>();
        private final List<Boolean> occursKeyAscendingFlags = new ArrayList<>();
        private DataItem parent;
        private int inheritedOccurs = 1;
        private int occursStride;
        private String redefines;
        private String renamesFrom;
        private String renamesThru;
        private boolean valueAll;
        private boolean filler;
        private boolean external;
        private boolean global;
        private String sharedKey;
        private int sharedSize;
        private int sharedOffset;
        private boolean synchronizedStorage;
        private Picture.SignPosition signPosition = Picture.SignPosition.EMBEDDED;
        private boolean signClause;
        private boolean usageClause;
        private DataItem tableParent;
        private boolean justifiedRight;
        private boolean alphabetic;
        private boolean blankWhenZero;
        private final List<TableDimension> tableDimensions = new ArrayList<>();
        private final List<ConditionValue> conditionValues = new ArrayList<>();

        public DataItem(int level, String name, Picture picture, Usage usage, String value) {
            this.level = level;
            this.name = Objects.requireNonNull(name, "name");
            this.picture = picture;
            this.usage = Objects.requireNonNull(usage, "usage");
            this.value = value;
        }

        public int level() {
            return level;
        }

        public int line() {
            return line;
        }

        public void setLine(int line) {
            this.line = line;
        }

        public String sourceFile() {
            return sourceFile;
        }

        public void setSourceFile(String sourceFile) {
            this.sourceFile = sourceFile;
        }

        public String name() {
            return name;
        }

        public Picture picture() {
            return picture;
        }

        public void setPicture(Picture picture) {
            this.picture = picture;
        }

        public Picture.SignPosition signPosition() {
            return signPosition;
        }

        public void setSignPosition(Picture.SignPosition signPosition) {
            this.signPosition = signPosition;
        }

        public boolean signClause() {
            return signClause;
        }

        public void setSignClause(boolean signClause) {
            this.signClause = signClause;
        }

        public void setUsage(Usage usage) {
            this.usage = usage;
        }

        public boolean usageClause() {
            return usageClause;
        }

        public void setUsageClause(boolean usageClause) {
            this.usageClause = usageClause;
        }

        public Usage usage() {
            return usage;
        }

        public String value() {
            return value;
        }

        public boolean valueAll() {
            return valueAll;
        }

        public void setValueAll(boolean valueAll) {
            this.valueAll = valueAll;
        }

        public boolean filler() {
            return filler;
        }

        public void setFiller(boolean filler) {
            this.filler = filler;
        }

        public boolean synchronizedStorage() {
            return synchronizedStorage;
        }

        public boolean external() {
            return external;
        }

        public void setExternal(boolean external) {
            this.external = external;
        }

        public boolean global() {
            return global;
        }

        public void setGlobal(boolean global) {
            this.global = global;
        }

        /**
         * Storage key for EXTERNAL / GLOBAL data. Items with the same key share one record
         * across programs in the run unit.
         */
        public String sharedKey() {
            return sharedKey;
        }

        public void setSharedKey(String sharedKey) {
            this.sharedKey = sharedKey;
        }

        /** Size of the shared record that holds this item (0 when the item is local). */
        public int sharedSize() {
            return sharedSize;
        }

        public void setSharedSize(int sharedSize) {
            this.sharedSize = sharedSize;
        }

        /** Offset removed from item offsets when the shared record has its own origin. */
        public int sharedOffset() {
            return sharedOffset;
        }

        public void setSharedOffset(int sharedOffset) {
            this.sharedOffset = sharedOffset;
        }

        public void setSynchronized(boolean synchronizedStorage) {
            this.synchronizedStorage = synchronizedStorage;
        }

        public int offset() {
            return offset;
        }

        public void setOffset(int offset) {
            this.offset = offset;
        }

        public int length() {
            return length;
        }

        public void setLength(int length) {
            this.length = length;
        }

        public boolean elementary() {
            return picture != null;
        }

        public int occurs() {
            return occurs;
        }

        public void setOccurs(int occurs) {
            this.occurs = occurs;
        }

        public int occursMin() {
            return occursMin;
        }

        public void setOccursMin(int occursMin) {
            this.occursMin = occursMin;
        }

        public String dependingOn() {
            return dependingOn;
        }

        public void setDependingOn(String dependingOn) {
            this.dependingOn = dependingOn;
        }

        public String occursIndex() {
            return occursIndexes.isEmpty() ? null : occursIndexes.get(0);
        }

        public void setOccursIndex(String occursIndex) {
            occursIndexes.clear();
            addOccursIndex(occursIndex);
        }

        public List<String> occursIndexes() {
            return List.copyOf(occursIndexes);
        }

        public void addOccursIndex(String occursIndex) {
            occursIndexes.add(Objects.requireNonNull(occursIndex, "occursIndex"));
        }

        public String occursKey() {
            return occursKeys.isEmpty() ? null : occursKeys.get(0);
        }

        public void setOccursKey(String occursKey) {
            occursKeys.clear();
            occursKeyAscendingFlags.clear();
            addOccursKey(occursKey, true);
        }

        public boolean occursKeyAscending() {
            return occursKeyAscendingFlags.isEmpty() || occursKeyAscendingFlags.get(0);
        }

        public void setOccursKeyAscending(boolean occursKeyAscending) {
            if (!occursKeyAscendingFlags.isEmpty()) {
                occursKeyAscendingFlags.set(0, occursKeyAscending);
            }
        }

        public List<String> occursKeys() {
            return List.copyOf(occursKeys);
        }

        public List<Boolean> occursKeyAscendingFlags() {
            return List.copyOf(occursKeyAscendingFlags);
        }

        public void addOccursKey(String key, boolean ascending) {
            occursKeys.add(Objects.requireNonNull(key, "key"));
            occursKeyAscendingFlags.add(ascending);
        }

        public DataItem parent() {
            return parent;
        }

        public void setParent(DataItem parent) {
            this.parent = parent;
        }

        public int inheritedOccurs() {
            return inheritedOccurs;
        }

        public void setInheritedOccurs(int inheritedOccurs) {
            this.inheritedOccurs = inheritedOccurs;
        }

        public int effectiveOccurs() {
            return occurs * inheritedOccurs;
        }

        public int occursStride() {
            return occursStride;
        }

        public void setOccursStride(int occursStride) {
            this.occursStride = occursStride;
        }

        public String redefines() {
            return redefines;
        }

        public void setRedefines(String redefines) {
            this.redefines = redefines;
        }

        public String renamesFrom() {
            return renamesFrom;
        }

        public String renamesThru() {
            return renamesThru;
        }

        public void setRenames(String renamesFrom, String renamesThru) {
            this.renamesFrom = renamesFrom;
            this.renamesThru = renamesThru;
        }

        public DataItem tableParent() {
            return tableParent;
        }

        public void setTableParent(DataItem tableParent) {
            this.tableParent = tableParent;
        }

        public boolean justifiedRight() {
            return justifiedRight;
        }

        public void setJustifiedRight(boolean justifiedRight) {
            this.justifiedRight = justifiedRight;
        }

        public boolean alphabetic() {
            return alphabetic;
        }

        public void setAlphabetic(boolean alphabetic) {
            this.alphabetic = alphabetic;
        }

        public boolean blankWhenZero() {
            return blankWhenZero;
        }

        public void setBlankWhenZero(boolean blankWhenZero) {
            this.blankWhenZero = blankWhenZero;
        }

        public List<TableDimension> tableDimensions() {
            return List.copyOf(tableDimensions);
        }

        public void addTableDimension(TableDimension dimension) {
            tableDimensions.add(Objects.requireNonNull(dimension, "dimension"));
        }

        public List<ConditionValue> conditionValues() {
            return conditionValues;
        }
    }

    public enum Organization {
        SEQUENTIAL,
        LINE_SEQUENTIAL,
        RELATIVE,
        INDEXED
    }

    public enum FileMode {
        INPUT,
        OUTPUT,
        EXTEND,
        I_O
    }

    public static final class AlternateKeyDefinition {

        private final String field;
        private final boolean duplicates;
        private int offset;
        private int length;

        public AlternateKeyDefinition(String field, boolean duplicates) {
            this.field = Objects.requireNonNull(field, "field");
            this.duplicates = duplicates;
        }

        public String field() {
            return field;
        }

        public boolean duplicates() {
            return duplicates;
        }

        public int offset() {
            return offset;
        }

        public void setOffset(int offset) {
            this.offset = offset;
        }

        public int length() {
            return length;
        }

        public void setLength(int length) {
            this.length = length;
        }
    }

    public static final class FileDefinition {

        private final String name;
        private final String assignPath;
        private final Organization organization;
        private int line;
        private String sourceFile;
        private String recordName;
        private final List<String> recordNames = new ArrayList<>();
        private String relativeKey;
        private String recordKey;
        private String reportName;
        private String fileStatus;
        private boolean optional;
        private boolean external;
        private boolean global;
        private boolean assignFromEnvironment;
        private boolean randomAccess;
        private boolean sequentialAccess;
        private boolean varying;
        private int varyingMin;
        private int varyingMax;
        private String dependingOn;
        private boolean linage;
        private int linagePageSize;
        private String linagePageName;
        private int linageFooting;
        private String linageFootingName;
        private int linageTop;
        private int linageBottom;
        private int recordOffset;
        private int recordLength;
        private int keyOffset;
        private int keyLength;
        private final List<AlternateKeyDefinition> alternateKeys = new ArrayList<>();

        public FileDefinition(
                String name, String assignPath, Organization organization) {
            this.name = Objects.requireNonNull(name, "name");
            this.assignPath = Objects.requireNonNull(assignPath, "assignPath");
            this.organization = Objects.requireNonNull(organization, "organization");
        }

        public String name() {
            return name;
        }

        public int line() {
            return line;
        }

        public void setLine(int line) {
            this.line = line;
        }

        public String sourceFile() {
            return sourceFile;
        }

        public void setSourceFile(String sourceFile) {
            this.sourceFile = sourceFile;
        }

        public String assignPath() {
            return assignPath;
        }

        public Organization organization() {
            return organization;
        }

        public String recordName() {
            return recordName;
        }

        public void setRecordName(String recordName) {
            this.recordName = recordName;
        }

        /** All 01 record descriptions that belong to this FD, in source order. */
        public List<String> recordNames() {
            return List.copyOf(recordNames);
        }

        public void addRecordName(String name) {
            recordNames.add(Objects.requireNonNull(name, "name"));
            if (recordName == null) {
                recordName = name;
            }
        }

        public String relativeKey() {
            return relativeKey;
        }

        public void setRelativeKey(String relativeKey) {
            this.relativeKey = relativeKey;
        }

        public boolean randomAccess() {
            return randomAccess;
        }

        public boolean optional() {
            return optional;
        }

        public void setOptional(boolean optional) {
            this.optional = optional;
        }

        public boolean external() {
            return external;
        }

        public void setExternal(boolean external) {
            this.external = external;
        }

        public boolean global() {
            return global;
        }

        public void setGlobal(boolean global) {
            this.global = global;
        }

        /**
         * True when ASSIGN names an implementation-defined file (a bare word) rather than a
         * quoted literal. Such a name is resolved through the environment at run time.
         */
        public boolean assignFromEnvironment() {
            return assignFromEnvironment;
        }

        public void setAssignFromEnvironment(boolean assignFromEnvironment) {
            this.assignFromEnvironment = assignFromEnvironment;
        }

        public void setRandomAccess(boolean randomAccess) {
            this.randomAccess = randomAccess;
        }

        public boolean sequentialAccess() {
            return sequentialAccess;
        }

        public void setSequentialAccess(boolean sequentialAccess) {
            this.sequentialAccess = sequentialAccess;
        }

        public boolean varying() {
            return varying;
        }

        public void setVarying(
                boolean varying, int varyingMin, int varyingMax, String dependingOn) {
            this.varying = varying;
            this.varyingMin = varyingMin;
            this.varyingMax = varyingMax;
            this.dependingOn = dependingOn;
        }

        public int varyingMin() {
            return varyingMin;
        }

        public int varyingMax() {
            return varyingMax;
        }

        public String dependingOn() {
            return dependingOn;
        }

        public boolean linage() {
            return linage;
        }

        public void setLinage(
                int pageSize, String pageName, int footing, String footingName,
                int top, int bottom) {
            this.linage = true;
            this.linagePageSize = pageSize;
            this.linagePageName = pageName;
            this.linageFooting = footing;
            this.linageFootingName = footingName;
            this.linageTop = top;
            this.linageBottom = bottom;
        }

        public int linagePageSize() {
            return linagePageSize;
        }

        public String linagePageName() {
            return linagePageName;
        }

        public int linageFooting() {
            return linageFooting;
        }

        public String linageFootingName() {
            return linageFootingName;
        }

        public int linageTop() {
            return linageTop;
        }

        public int linageBottom() {
            return linageBottom;
        }

        public String recordKey() {
            return recordKey;
        }

        public String reportName() {
            return reportName;
        }

        public void setReportName(String reportName) {
            this.reportName = reportName;
        }

        public void setRecordKey(String recordKey) {
            this.recordKey = recordKey;
        }

        public String fileStatus() {
            return fileStatus;
        }

        public void setFileStatus(String fileStatus) {
            this.fileStatus = fileStatus;
        }

        public int keyOffset() {
            return keyOffset;
        }

        public void setKeyOffset(int keyOffset) {
            this.keyOffset = keyOffset;
        }

        public int keyLength() {
            return keyLength;
        }

        public void setKeyLength(int keyLength) {
            this.keyLength = keyLength;
        }

        public List<AlternateKeyDefinition> alternateKeys() {
            return List.copyOf(alternateKeys);
        }

        public void addAlternateKey(AlternateKeyDefinition key) {
            alternateKeys.add(Objects.requireNonNull(key, "key"));
        }

        public int recordOffset() {
            return recordOffset;
        }

        public void setRecordOffset(int recordOffset) {
            this.recordOffset = recordOffset;
        }

        public int recordLength() {
            return recordLength;
        }

        public void setRecordLength(int recordLength) {
            this.recordLength = recordLength;
        }
    }

    public static final class SortFileDefinition {

        private final String name;
        private final List<String> recordNames = new java.util.ArrayList<>();
        private String recordName;
        private int recordOffset;
        private int recordLength;

        public SortFileDefinition(String name) {
            this.name = Objects.requireNonNull(name, "name");
        }

        public String name() {
            return name;
        }

        public String recordName() {
            return recordName;
        }

        public List<String> recordNames() {
            return List.copyOf(recordNames);
        }

        public void addRecordName(String recordName) {
            if (!recordNames.contains(recordName)) {
                recordNames.add(recordName);
            }
            this.recordName = recordName;
        }

        public void setRecordName(String recordName) {
            addRecordName(recordName);
        }

        public int recordOffset() {
            return recordOffset;
        }

        public void setRecordOffset(int recordOffset) {
            this.recordOffset = recordOffset;
        }

        public int recordLength() {
            return recordLength;
        }

        public void setRecordLength(int recordLength) {
            this.recordLength = recordLength;
        }
    }

    public record Paragraph(
            String name, String section, List<Statement> statements) {

        public Paragraph {
            Objects.requireNonNull(name, "name");
            statements = List.copyOf(statements);
        }

        public Paragraph(String name, List<Statement> statements) {
            this(name, null, statements);
        }
    }

    public sealed interface Statement permits Display, Move, Transform, Add, Subtract, Compute, If, Evaluate,
            EvaluateTrue, Perform, PerformVarying, GoTo, GoToDepending, Alter, StopRun, Continue,
            Open, Close, Read, Write, Start, Rewrite, Delete, StringOp, Unstring, InspectTally,
            InspectReplace, InspectConvert, InspectTallyReplace, SentenceEnd, NextSentence, Sort,
            Merge, Search, Call, ExitParagraph, ExitPerform, ReleaseRecord, ReturnRecord,
            SetCondition, Initialize, SetIndex, GoBack, Multiply, Divide, Cancel, Accept,
            PerformTimes, PerformUntil, EvaluateAlso, StopLiteral, Commit, Rollback, Entry,
            ExitSection, SetSequence, ReportInitiate, ReportGenerate, ReportTerminate,
            ExecSql, ExecCics {
    }

    public enum DisplayDevice {
        CONSOLE,
        SYSERR
    }

    public record Display(
            List<Operand> operands, boolean noAdvancing, DisplayDevice device)
            implements Statement {

        public Display {
            operands = List.copyOf(operands);
            Objects.requireNonNull(device, "device");
        }

        public Display(List<Operand> operands, boolean noAdvancing) {
            this(operands, noAdvancing, DisplayDevice.CONSOLE);
        }

        public Display(List<Operand> operands) {
            this(operands, false, DisplayDevice.CONSOLE);
        }
    }

    public record Transform(Operand target, Operand from, Operand to)
            implements Statement {

        public Transform {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    public record Move(
            Operand source, List<Operand> targets, boolean all, boolean corresponding)
            implements Statement {

        public Move {
            Objects.requireNonNull(source, "source");
            targets = List.copyOf(targets);
        }

        public Move(Operand source, List<Operand> targets, boolean all) {
            this(source, targets, all, false);
        }

        public Move(Operand source, List<Operand> targets) {
            this(source, targets, false, false);
        }
    }

    public record ArithmeticGiving(Operand target, boolean rounded) {

        public ArithmeticGiving {
            Objects.requireNonNull(target, "target");
        }
    }

    public record Add(
            List<Operand> sources,
            List<Operand> targets,
            Operand giving,
            boolean rounded,
            boolean hasOnSizeError,
            List<Statement> onSizeError,
            List<Statement> notOnSizeError,
            boolean corresponding,
            List<ArithmeticGiving> givingTargets,
            List<ArithmeticGiving> targetGivings)
            implements Statement {

        public Add {
            sources = List.copyOf(sources);
            targets = List.copyOf(targets);
            givingTargets = List.copyOf(givingTargets);
            targetGivings = List.copyOf(targetGivings);
            if (sources.isEmpty()) {
                throw new IllegalArgumentException("ADD requires a source");
            }
            if (targets.isEmpty() && giving == null) {
                throw new IllegalArgumentException("ADD requires a target");
            }
            onSizeError = List.copyOf(onSizeError);
            notOnSizeError = List.copyOf(notOnSizeError);
        }

        public Add(
                List<Operand> sources,
                List<Operand> targets,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError,
                boolean corresponding) {
            this(sources, targets, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, corresponding, List.of(), List.of());
        }

        public Add(
                List<Operand> sources,
                List<Operand> targets,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError,
                boolean corresponding,
                List<ArithmeticGiving> givingTargets) {
            this(sources, targets, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, corresponding, givingTargets, List.of());
        }

        public Add(
                List<Operand> sources,
                List<Operand> targets,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError) {
            this(sources, targets, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, false);
        }

        public Add(List<Operand> sources, List<Operand> targets, Operand giving, boolean rounded) {
            this(sources, targets, giving, rounded, false, List.of(), List.of(), false);
        }

        public Add(List<Operand> sources, List<Operand> targets, Operand giving) {
            this(sources, targets, giving, false);
        }
    }

    public record Subtract(
            List<Operand> sources,
            List<Operand> targets,
            Operand giving,
            boolean rounded,
            boolean hasOnSizeError,
            List<Statement> onSizeError,
            List<Statement> notOnSizeError,
            boolean corresponding,
            List<ArithmeticGiving> givingTargets,
            List<ArithmeticGiving> targetGivings)
            implements Statement {

        public Subtract {
            sources = List.copyOf(sources);
            targets = List.copyOf(targets);
            givingTargets = List.copyOf(givingTargets);
            targetGivings = List.copyOf(targetGivings);
            if (sources.isEmpty()) {
                throw new IllegalArgumentException("SUBTRACT requires a source");
            }
            if (targets.isEmpty() && giving == null) {
                throw new IllegalArgumentException("SUBTRACT requires a target");
            }
            onSizeError = List.copyOf(onSizeError);
            notOnSizeError = List.copyOf(notOnSizeError);
        }

        public Subtract(
                List<Operand> sources,
                List<Operand> targets,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError,
                boolean corresponding) {
            this(sources, targets, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, corresponding, List.of(), List.of());
        }

        public Subtract(
                List<Operand> sources,
                List<Operand> targets,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError,
                boolean corresponding,
                List<ArithmeticGiving> givingTargets) {
            this(sources, targets, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, corresponding, givingTargets, List.of());
        }

        public Subtract(
                List<Operand> sources,
                List<Operand> targets,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError) {
            this(sources, targets, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, false);
        }

        public Subtract(List<Operand> sources, List<Operand> targets, Operand giving, boolean rounded) {
            this(sources, targets, giving, rounded, false, List.of(), List.of(), false);
        }

        public Subtract(List<Operand> sources, List<Operand> targets, Operand giving) {
            this(sources, targets, giving, false);
        }
    }

    public record Multiply(
            Operand left,
            List<Operand> receivers,
            Operand giving,
            boolean rounded,
            boolean hasOnSizeError,
            List<Statement> onSizeError,
            List<Statement> notOnSizeError,
            List<ArithmeticGiving> givingTargets,
            List<ArithmeticGiving> receiverGivings)
            implements Statement {

        public Multiply {
            Objects.requireNonNull(left, "left");
            receivers = List.copyOf(receivers);
            givingTargets = List.copyOf(givingTargets);
            receiverGivings = List.copyOf(receiverGivings);
            if (receivers.isEmpty()) {
                throw new IllegalArgumentException("MULTIPLY requires a receiver");
            }
            onSizeError = List.copyOf(onSizeError);
            notOnSizeError = List.copyOf(notOnSizeError);
        }

        public Multiply(
                Operand left,
                List<Operand> receivers,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError,
                List<ArithmeticGiving> givingTargets) {
            this(left, receivers, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, givingTargets,
                    receivers.stream()
                            .map(receiver -> new ArithmeticGiving(receiver, rounded))
                            .toList());
        }

        public Multiply(
                Operand left,
                List<Operand> receivers,
                Operand giving,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError) {
            this(left, receivers, giving, rounded, hasOnSizeError,
                    onSizeError, notOnSizeError, List.of());
        }

        public Multiply(Operand left, List<Operand> receivers, Operand giving, boolean rounded) {
            this(left, receivers, giving, rounded, false, List.of(), List.of());
        }

        public Multiply(Operand left, List<Operand> receivers, Operand giving) {
            this(left, receivers, giving, false);
        }
    }

    public record Divide(
            Operand dividend,
            List<Operand> divisors,
            Operand giving,
            Operand remainder,
            boolean into,
            boolean rounded,
            boolean hasOnSizeError,
            List<Statement> onSizeError,
            List<Statement> notOnSizeError,
            List<ArithmeticGiving> givingTargets,
            List<ArithmeticGiving> divisorGivings)
            implements Statement {

        public Divide {
            Objects.requireNonNull(dividend, "dividend");
            divisors = List.copyOf(divisors);
            givingTargets = List.copyOf(givingTargets);
            divisorGivings = List.copyOf(divisorGivings);
            if (divisors.isEmpty()) {
                throw new IllegalArgumentException("DIVIDE requires a divisor");
            }
            onSizeError = List.copyOf(onSizeError);
            notOnSizeError = List.copyOf(notOnSizeError);
        }

        public Divide(
                Operand dividend,
                List<Operand> divisors,
                Operand giving,
                Operand remainder,
                boolean into,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError) {
            this(dividend, divisors, giving, remainder, into, rounded,
                    hasOnSizeError, onSizeError, notOnSizeError, List.of(), List.of());
        }

        public Divide(
                Operand dividend,
                List<Operand> divisors,
                Operand giving,
                Operand remainder,
                boolean into,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError,
                List<ArithmeticGiving> givingTargets) {
            this(dividend, divisors, giving, remainder, into, rounded,
                    hasOnSizeError, onSizeError, notOnSizeError, givingTargets, List.of());
        }

        public Divide(
                Operand dividend,
                Operand divisor,
                Operand giving,
                boolean into,
                boolean rounded,
                boolean hasOnSizeError,
                List<Statement> onSizeError,
                List<Statement> notOnSizeError) {
            this(dividend, List.of(divisor), giving, null, into, rounded,
                    hasOnSizeError, onSizeError, notOnSizeError);
        }

        public Divide(
                Operand dividend, Operand divisor, Operand giving, boolean into, boolean rounded) {
            this(dividend, List.of(divisor), giving, null, into, rounded, false, List.of(), List.of());
        }

        public Divide(Operand dividend, Operand divisor, Operand giving, boolean into) {
            this(dividend, List.of(divisor), giving, null, into, false, false, List.of(), List.of());
        }
    }

    public record Compute(
            Operand target,
            Expression expression,
            boolean rounded,
            boolean hasOnSizeError,
            List<Statement> onSizeError,
            List<Statement> notOnSizeError)
            implements Statement {

        public Compute {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(expression, "expression");
            onSizeError = List.copyOf(onSizeError);
            notOnSizeError = List.copyOf(notOnSizeError);
        }

        public Compute(Operand target, Expression expression, boolean rounded) {
            this(target, expression, rounded, false, List.of(), List.of());
        }

        public Compute(Operand target, Expression expression) {
            this(target, expression, false);
        }
    }

    public record If(Condition condition, List<Statement> thenStatements, List<Statement> elseStatements)
            implements Statement {

        public If {
            Objects.requireNonNull(condition, "condition");
            thenStatements = List.copyOf(thenStatements);
            elseStatements = List.copyOf(elseStatements);
        }
    }

    public record WhenClause(
            Operand value, Operand thru, boolean other, boolean negated,
            List<Statement> body) {

        public WhenClause {
            body = List.copyOf(body);
        }

        public WhenClause(
                Operand value, Operand thru, boolean other, List<Statement> body) {
            this(value, thru, other, false, body);
        }
    }

    public record Evaluate(Operand subject, List<WhenClause> whens) implements Statement {

        public Evaluate {
            Objects.requireNonNull(subject, "subject");
            whens = List.copyOf(whens);
        }
    }

    public record TrueWhenClause(Condition condition, boolean other, List<Statement> body) {

        public TrueWhenClause {
            body = List.copyOf(body);
        }
    }

    public record EvaluateTrue(List<TrueWhenClause> whens) implements Statement {

        public EvaluateTrue {
            whens = List.copyOf(whens);
        }
    }

    public record AlsoSubject(
            Operand operand, boolean truth, boolean truthValue, Condition condition) {

        public AlsoSubject {
            if (!truth) {
                Objects.requireNonNull(operand, "operand");
            }
            if (condition != null && !truth) {
                throw new IllegalArgumentException("condition requires a truth subject");
            }
        }

        public static AlsoSubject of(Operand operand) {
            return new AlsoSubject(operand, false, true, null);
        }

        public static AlsoSubject truthSubject() {
            return new AlsoSubject(null, true, true, null);
        }

        public static AlsoSubject truthSubject(boolean value) {
            return new AlsoSubject(null, true, value, null);
        }

        public static AlsoSubject ofCondition(Condition condition) {
            return new AlsoSubject(null, true, true, Objects.requireNonNull(condition));
        }
    }

    public record AlsoWhenItem(
            Operand value, Operand thru, boolean any, Condition condition,
            boolean negated) {

        public AlsoWhenItem {
            if (condition == null && !any) {
                Objects.requireNonNull(value, "value");
            }
        }

        public AlsoWhenItem(
                Operand value, Operand thru, boolean any, Condition condition) {
            this(value, thru, any, condition, false);
        }

        public static AlsoWhenItem ofCondition(Condition condition) {
            return new AlsoWhenItem(null, null, false, Objects.requireNonNull(condition));
        }
    }

    public record AlsoWhenClause(
            List<AlsoWhenItem> items, boolean other, List<Statement> body) {

        public AlsoWhenClause {
            items = List.copyOf(items);
            body = List.copyOf(body);
        }
    }

    public record EvaluateAlso(List<AlsoSubject> subjects, List<AlsoWhenClause> whens)
            implements Statement {

        public EvaluateAlso {
            subjects = List.copyOf(subjects);
            whens = List.copyOf(whens);
        }
    }

    public record Perform(String from, String thru) implements Statement {

        public Perform {
            Objects.requireNonNull(from, "from");
        }
    }

    public record VaryingClause(
            Operand target, Operand from, Operand by, Condition until) {

        public VaryingClause {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(by, "by");
            Objects.requireNonNull(until, "until");
        }

        public String field() {
            return target instanceof Field field ? field.name()
                    : ((IndexedField) target).name();
        }
    }

    public record PerformVarying(
            List<VaryingClause> clauses, boolean testAfter, List<Statement> body)
            implements Statement {

        public PerformVarying {
            clauses = List.copyOf(clauses);
            body = List.copyOf(body);
        }
    }

    public record PerformUntil(
            List<Statement> body, Condition until, boolean testAfter)
            implements Statement {

        public PerformUntil {
            body = List.copyOf(body);
            Objects.requireNonNull(until, "until");
        }
    }

    public record PerformTimes(Operand count, List<Statement> body) implements Statement {

        public PerformTimes {
            Objects.requireNonNull(count, "count");
            body = List.copyOf(body);
        }
    }

    public record GoTo(String target) implements Statement {

        public GoTo {
            Objects.requireNonNull(target, "target");
        }
    }

    public record GoToDepending(List<String> targets, Operand selector) implements Statement {

        public GoToDepending {
            targets = List.copyOf(targets);
            Objects.requireNonNull(selector, "selector");
        }
    }

    public record AlterClause(String paragraph, String target) {

        public AlterClause {
            Objects.requireNonNull(paragraph, "paragraph");
            Objects.requireNonNull(target, "target");
        }
    }

    public record Alter(List<AlterClause> clauses) implements Statement {

        public Alter {
            clauses = List.copyOf(clauses);
            if (clauses.isEmpty()) {
                throw new IllegalArgumentException("ALTER requires a clause");
            }
        }

        public Alter(String paragraph, String target) {
            this(List.of(new AlterClause(paragraph, target)));
        }
    }

    public record StopRun(Operand returnValue) implements Statement {

        public StopRun() {
            this(null);
        }
    }

    public record Commit() implements Statement {
    }

    public record Rollback() implements Statement {
    }

    public record StopLiteral(Operand value) implements Statement {

        public StopLiteral {
            Objects.requireNonNull(value, "value");
        }
    }

    public record Continue() implements Statement {
    }

    public record ExitParagraph() implements Statement {
    }

    public record ExitPerform(boolean cycle) implements Statement {
    }

    public record SentenceEnd() implements Statement {
    }

    public record NextSentence() implements Statement {
    }

    public record SortKey(String field, boolean ascending) {

        public SortKey {
            Objects.requireNonNull(field, "field");
        }
    }

    public record Sort(
            String sortFile,
            List<String> usingFiles,
            List<String> givingFiles,
            List<SortKey> keys,
            String inputProcedure,
            String inputThru,
            String outputProcedure,
            String outputThru)
            implements Statement {

        public Sort {
            Objects.requireNonNull(sortFile, "sortFile");
            usingFiles = List.copyOf(usingFiles);
            givingFiles = List.copyOf(givingFiles);
            keys = List.copyOf(keys);
        }

        public Sort(
                String sortFile,
                List<String> usingFiles,
                List<String> givingFiles,
                List<SortKey> keys) {
            this(sortFile, usingFiles, givingFiles, keys, null, null, null, null);
        }
    }

    public record ReleaseRecord(String record, Operand from) implements Statement {

        public ReleaseRecord {
            Objects.requireNonNull(record, "record");
        }
    }

    public record ReturnRecord(
            String sortFile,
            Operand into,
            boolean hasAtEnd,
            List<Statement> atEnd,
            List<Statement> notAtEnd)
            implements Statement {

        public ReturnRecord {
            Objects.requireNonNull(sortFile, "sortFile");
            atEnd = List.copyOf(atEnd);
            notAtEnd = List.copyOf(notAtEnd);
        }
    }

    public record Merge(
            String sortFile,
            List<String> usingFiles,
            List<String> givingFiles,
            List<SortKey> keys,
            String outputProcedure,
            String outputThru)
            implements Statement {

        public Merge {
            Objects.requireNonNull(sortFile, "sortFile");
            usingFiles = List.copyOf(usingFiles);
            givingFiles = List.copyOf(givingFiles);
            keys = List.copyOf(keys);
        }

        public Merge(
                String sortFile,
                List<String> usingFiles,
                List<String> givingFiles,
                List<SortKey> keys) {
            this(sortFile, usingFiles, givingFiles, keys, null, null);
        }
    }

    public record Search(
            String table,
            boolean all,
            List<Statement> atEnd,
            Condition when,
            List<Statement> body,
            String varying)
            implements Statement {

        public Search {
            Objects.requireNonNull(table, "table");
            atEnd = List.copyOf(atEnd);
            Objects.requireNonNull(when, "when");
            body = List.copyOf(body);
        }
    }

    public record CallArgument(Operand operand, boolean byContent, boolean byValue) {

        public CallArgument {
            Objects.requireNonNull(operand, "operand");
        }

        public CallArgument(Operand operand, boolean byContent) {
            this(operand, byContent, false);
        }
    }

    public record Call(
            Operand program,
            List<CallArgument> using,
            Operand returning,
            boolean hasOnException,
            List<Statement> onException,
            List<Statement> notOnException)
            implements Statement {

        public Call {
            Objects.requireNonNull(program, "program");
            using = List.copyOf(using);
            onException = List.copyOf(onException);
            notOnException = List.copyOf(notOnException);
        }
    }

    public record GoBack(Operand returnValue) implements Statement {
    }

    public record Accept(Operand target, AcceptSource source, Operand environment)
            implements Statement {

        public Accept {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(source, "source");
        }

        public Accept(Operand target, AcceptSource source) {
            this(target, source, null);
        }
    }

    public enum AcceptSource {
        LINE,
        DATE,
        TIME,
        DAY,
        DAY_OF_WEEK,
        DATE_YYYYMMDD,
        DAY_YYYYDDD,
        ENVIRONMENT,
        COMMAND_LINE
    }

    public record ExitSection() implements Statement {
    }

    public record Entry(String name, List<String> using) implements Statement {

        public Entry {
            Objects.requireNonNull(name, "name");
            using = List.copyOf(using);
        }
    }

    public record EntryPoint(String name, List<String> using, String paragraph) {

        public EntryPoint {
            Objects.requireNonNull(name, "name");
            using = List.copyOf(using);
            Objects.requireNonNull(paragraph, "paragraph");
        }
    }

    public record Cancel(List<Operand> programs) implements Statement {

        public Cancel {
            programs = List.copyOf(programs);
        }

        public Cancel(Operand program) {
            this(List.of(program));
        }
    }

    public record OpenFile(String file, FileMode mode) {

        public OpenFile {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(mode, "mode");
        }
    }

    public record Open(List<OpenFile> files) implements Statement {

        public Open {
            files = List.copyOf(files);
            if (files.isEmpty()) {
                throw new IllegalArgumentException("files must not be empty");
            }
        }

        public Open(List<String> files, FileMode mode) {
            this(files.stream().map(file -> new OpenFile(file, mode)).toList());
        }

        public Open(String file, FileMode mode) {
            this(List.of(new OpenFile(file, mode)));
        }
    }

    public record Close(List<String> files, boolean reel, boolean lock)
            implements Statement {

        public Close {
            files = List.copyOf(files);
            if (files.isEmpty()) {
                throw new IllegalArgumentException("files must not be empty");
            }
        }

        public Close(List<String> files) {
            this(files, false, false);
        }

        public Close(String file) {
            this(List.of(file), false, false);
        }
    }

    public record Read(
            String file,
            String keyField,
            Operand into,
            List<Statement> atEnd,
            List<Statement> invalidKey,
            List<Statement> notAtEnd,
            List<Statement> notInvalidKey,
            boolean next,
            boolean previous)
            implements Statement {

        public Read {
            Objects.requireNonNull(file, "file");
            atEnd = List.copyOf(atEnd);
            invalidKey = List.copyOf(invalidKey);
            notAtEnd = List.copyOf(notAtEnd);
            notInvalidKey = List.copyOf(notInvalidKey);
        }

        public Read(String file, List<Statement> atEnd, List<Statement> invalidKey) {
            this(file, null, null, atEnd, invalidKey, List.of(), List.of(), false, false);
        }

        public Read(
                String file, List<Statement> atEnd, List<Statement> invalidKey, boolean next) {
            this(file, null, null, atEnd, invalidKey, List.of(), List.of(), next, false);
        }
    }

    public record Write(
            String record,
            Operand from,
            List<Statement> invalidKey,
            List<Statement> notInvalidKey,
            List<Statement> endOfPage,
            List<Statement> notEndOfPage,
            int advancingLines,
            String advancingVariable,
            boolean advancingPage,
            boolean advancingBefore)
            implements Statement {

        public Write {
            Objects.requireNonNull(record, "record");
            invalidKey = List.copyOf(invalidKey);
            notInvalidKey = List.copyOf(notInvalidKey);
            endOfPage = List.copyOf(endOfPage);
            notEndOfPage = List.copyOf(notEndOfPage);
            if (advancingLines < 0) {
                throw new IllegalArgumentException("advancingLines must be >= 0");
            }
        }

        public Write(
                String record, Operand from, List<Statement> invalidKey,
                int advancingLines, boolean advancingPage, boolean advancingBefore) {
            this(record, from, invalidKey, List.of(), List.of(), List.of(),
                    advancingLines, null, advancingPage, advancingBefore);
        }

        public Write(String record, Operand from, List<Statement> invalidKey) {
            this(record, from, invalidKey, 0, false, false);
        }

        public Write(String record, List<Statement> invalidKey) {
            this(record, null, invalidKey);
        }

        public boolean advancing() {
            return advancingPage || advancingLines > 0 || advancingVariable != null;
        }
    }

    public enum StartComparison {
        EQUAL,
        GREATER,
        GREATER_OR_EQUAL,
        LESS,
        LESS_OR_EQUAL
    }

    public record Start(
            String file,
            String keyField,
            StartComparison comparison,
            List<Statement> invalidKey,
            List<Statement> notInvalidKey)
            implements Statement {

        public Start {
            Objects.requireNonNull(file, "file");
            Objects.requireNonNull(comparison, "comparison");
            invalidKey = List.copyOf(invalidKey);
            notInvalidKey = List.copyOf(notInvalidKey);
        }

        public Start(
                String file, String keyField, StartComparison comparison,
                List<Statement> invalidKey) {
            this(file, keyField, comparison, invalidKey, List.of());
        }
    }

    public record Rewrite(
            String record, Operand from,
            List<Statement> invalidKey, List<Statement> notInvalidKey)
            implements Statement {

        public Rewrite {
            Objects.requireNonNull(record, "record");
            invalidKey = List.copyOf(invalidKey);
            notInvalidKey = List.copyOf(notInvalidKey);
        }

        public Rewrite(String record, Operand from, List<Statement> invalidKey) {
            this(record, from, invalidKey, List.of());
        }

        public Rewrite(String record, List<Statement> invalidKey) {
            this(record, null, invalidKey);
        }
    }

    public record Delete(
            String file, List<Statement> invalidKey, List<Statement> notInvalidKey)
            implements Statement {

        public Delete {
            Objects.requireNonNull(file, "file");
            invalidKey = List.copyOf(invalidKey);
            notInvalidKey = List.copyOf(notInvalidKey);
        }

        public Delete(String file, List<Statement> invalidKey) {
            this(file, invalidKey, List.of());
        }
    }

    public record StringPart(Operand source, Operand delimiter) {

        public StringPart {
            Objects.requireNonNull(source, "source");
        }
    }

    public record StringOp(
            List<StringPart> parts,
            Operand target,
            Operand pointer,
            boolean hasOnOverflow,
            List<Statement> onOverflow,
            List<Statement> notOnOverflow)
            implements Statement {

        public StringOp {
            parts = List.copyOf(parts);
            Objects.requireNonNull(target, "target");
            onOverflow = List.copyOf(onOverflow);
            notOnOverflow = List.copyOf(notOnOverflow);
        }
    }

    public record UnstringTarget(
            Operand field, Operand delimiterField, Operand countField) {

        public UnstringTarget {
            Objects.requireNonNull(field, "field");
        }
    }

    public record Unstring(
            Operand source,
            List<Operand> delimiters,
            boolean all,
            List<UnstringTarget> targets,
            Operand pointer,
            Operand tallying,
            boolean hasOnOverflow,
            List<Statement> onOverflow,
            List<Statement> notOnOverflow)
            implements Statement {

        public Unstring {
            Objects.requireNonNull(source, "source");
            delimiters = List.copyOf(delimiters);
            targets = List.copyOf(targets);
            onOverflow = List.copyOf(onOverflow);
            notOnOverflow = List.copyOf(notOnOverflow);
        }
    }

    public record TallyCounter(
            Operand target,
            Operand pattern,
            CobolString.Mode mode,
            Operand afterBoundary,
            boolean afterInitial,
            Operand beforeBoundary,
            boolean beforeInitial) {

        public TallyCounter {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(mode, "mode");
        }

        public TallyCounter(
                Operand target,
                Operand pattern,
                CobolString.Mode mode,
                Operand boundary,
                boolean afterInitial) {
            this(target, pattern, mode,
                    afterInitial ? boundary : null, afterInitial,
                    afterInitial ? null : boundary, false);
        }
    }

    public record InspectTally(Operand source, List<TallyCounter> counters)
            implements Statement {

        public InspectTally {
            Objects.requireNonNull(source, "source");
            counters = List.copyOf(counters);
        }
    }

    public record InspectTallyReplace(InspectTally tally, InspectReplace replace)
            implements Statement {

        public InspectTallyReplace {
            Objects.requireNonNull(tally, "tally");
            Objects.requireNonNull(replace, "replace");
        }
    }

    public record InspectReplacement(
            Operand from,
            Operand to,
            ReplaceMode mode,
            Operand afterBoundary,
            boolean afterInitial,
            Operand beforeBoundary,
            boolean beforeInitial) {

        public InspectReplacement {
            if (from == null && mode != ReplaceMode.CHARACTERS) {
                Objects.requireNonNull(from, "from");
            }
            Objects.requireNonNull(to, "to");
            Objects.requireNonNull(mode, "mode");
        }

        public InspectReplacement(
                Operand from,
                Operand to,
                ReplaceMode mode,
                Operand boundary,
                boolean afterInitial) {
            this(from, to, mode,
                    afterInitial ? boundary : null, afterInitial,
                    afterInitial ? null : boundary, false);
        }
    }

    public record InspectReplace(Operand source, List<InspectReplacement> replacements)
            implements Statement {

        public InspectReplace {
            Objects.requireNonNull(source, "source");
            replacements = List.copyOf(replacements);
        }
    }

    public enum ReplaceMode {
        ALL,
        LEADING,
        TRAILING,
        FIRST,
        CHARACTERS
    }

    public record InspectConvert(
            Operand source,
            Operand from,
            Operand to,
            Operand afterBoundary,
            boolean afterInitial,
            Operand beforeBoundary,
            boolean beforeInitial) implements Statement {

        public InspectConvert {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }

        public InspectConvert(
                Operand source,
                Operand from,
                Operand to,
                Operand boundary,
                boolean afterInitial) {
            this(source, from, to,
                    afterInitial ? boundary : null, afterInitial,
                    afterInitial ? null : boundary, false);
        }
    }

    public sealed interface Operand
            permits StringLiteral, NumericLiteral, SpecialLiteral, AllLiteral, Field,
                    IndexedField, IndexedSlice, ReferenceModification, FunctionCall,
                    ArithmeticOperand, AllSubscript {
    }

    public record AllSubscript(String name, List<String> qualifiers) implements Operand {

        public AllSubscript {
            Objects.requireNonNull(name, "name");
            qualifiers = List.copyOf(qualifiers);
        }
    }

    public record AllLiteral(String value) implements Operand {

        public AllLiteral {
            Objects.requireNonNull(value, "value");
        }
    }

    public record ArithmeticOperand(Expression expression) implements Operand {

        public ArithmeticOperand {
            Objects.requireNonNull(expression, "expression");
        }
    }

    public record StringLiteral(String value) implements Operand {

        public StringLiteral {
            Objects.requireNonNull(value, "value");
        }
    }

    public enum SpecialKind {
        LOW_VALUE,
        HIGH_VALUE,
        QUOTE
    }

    public record SpecialLiteral(SpecialKind kind) implements Operand {

        public SpecialLiteral {
            Objects.requireNonNull(kind, "kind");
        }
    }

    public record NumericLiteral(BigDecimal value, String text, boolean zeroFigurative)
            implements Operand {

        public NumericLiteral {
            Objects.requireNonNull(value, "value");
            text = text == null ? value.toPlainString() : text;
        }

        public NumericLiteral(BigDecimal value) {
            this(value, value.toPlainString(), false);
        }

        public NumericLiteral(BigDecimal value, String text) {
            this(value, text, false);
        }

        public static NumericLiteral zero() {
            return new NumericLiteral(BigDecimal.ZERO, "0", true);
        }
    }

    public record Field(String name, List<String> qualifiers) implements Operand {

        public Field {
            Objects.requireNonNull(name, "name");
            qualifiers = List.copyOf(qualifiers);
        }

        public Field(String name) {
            this(name, List.of());
        }
    }

    public record TableDimension(
            int occurs, int stride, String indexName, String dependingOn) {

        public TableDimension {
            if (occurs < 1) {
                throw new IllegalArgumentException("occurs must be >= 1");
            }
            if (stride < 1) {
                throw new IllegalArgumentException("stride must be >= 1");
            }
        }

        public TableDimension(int occurs, int stride, String indexName) {
            this(occurs, stride, indexName, null);
        }
    }

    public record IndexedField(
            String name, List<Expression> indices, List<String> qualifiers)
            implements Operand {

        public IndexedField {
            Objects.requireNonNull(name, "name");
            indices = List.copyOf(indices);
            if (indices.isEmpty()) {
                throw new IllegalArgumentException("indices must not be empty");
            }
            qualifiers = List.copyOf(qualifiers);
        }

        public IndexedField(String name, List<Expression> indices) {
            this(name, indices, List.of());
        }

        public IndexedField(String name, Expression index) {
            this(name, List.of(index));
        }

        public Expression index() {
            return indices.get(0);
        }
    }

    public record IndexedSlice(
            String name,
            List<Expression> indices,
            List<String> qualifiers,
            Expression start,
            Expression length)
            implements Operand {

        public IndexedSlice {
            Objects.requireNonNull(name, "name");
            indices = List.copyOf(indices);
            if (indices.isEmpty()) {
                throw new IllegalArgumentException("indices must not be empty");
            }
            qualifiers = List.copyOf(qualifiers);
            Objects.requireNonNull(start, "start");
        }

        public IndexedSlice(
                String name, List<Expression> indices, Expression start, Expression length) {
            this(name, indices, List.of(), start, length);
        }

        public IndexedSlice(
                String name, Expression index, Expression start, Expression length) {
            this(name, List.of(index), List.of(), start, length);
        }
    }

    public record ReferenceModification(
            String name, List<String> qualifiers, Expression start, Expression length)
            implements Operand {

        public ReferenceModification {
            Objects.requireNonNull(name, "name");
            qualifiers = List.copyOf(qualifiers);
            Objects.requireNonNull(start, "start");
        }

        public ReferenceModification(String name, Expression start, Expression length) {
            this(name, List.of(), start, length);
        }
    }

    public record FunctionCall(String name, List<Operand> arguments) implements Operand {

        public FunctionCall {
            Objects.requireNonNull(name, "name");
            arguments = List.copyOf(arguments);
        }
    }

    public sealed interface Expression permits Value, Binary {
    }

    public record Value(Operand operand) implements Expression {

        public Value {
            Objects.requireNonNull(operand, "operand");
        }
    }

    public record Binary(char operator, Expression left, Expression right) implements Expression {

        public Binary {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    public sealed interface Condition permits Comparison, And, Or, Not, ConditionName,
            IndexedConditionName, ClassCondition, UserClassCondition, SignCondition {
    }

    public record Comparison(Operand left, String operator, Operand right)
            implements Condition {

        public Comparison {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(right, "right");
        }
    }

    public record And(Condition left, Condition right) implements Condition {

        public And {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    public record Or(Condition left, Condition right) implements Condition {

        public Or {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }

    public record Not(Condition condition) implements Condition {

        public Not {
            Objects.requireNonNull(condition, "condition");
        }
    }

    public record ConditionName(String name, List<String> qualifiers)
            implements Condition {

        public ConditionName {
            Objects.requireNonNull(name, "name");
            qualifiers = List.copyOf(qualifiers);
        }

        public ConditionName(String name) {
            this(name, List.of());
        }
    }

    public record IndexedConditionName(
            String name, List<Expression> indices, List<String> qualifiers)
            implements Condition {

        public IndexedConditionName {
            Objects.requireNonNull(name, "name");
            indices = List.copyOf(indices);
            qualifiers = List.copyOf(qualifiers);
        }
    }

    public enum ClassKind {
        NUMERIC,
        ALPHABETIC,
        ALPHABETIC_LOWER,
        ALPHABETIC_UPPER
    }

    public record SignCondition(Operand operand, String sign) implements Condition {

        public SignCondition {
            Objects.requireNonNull(operand, "operand");
            Objects.requireNonNull(sign, "sign");
        }
    }

    public record ClassRange(String from, String to) {

        public ClassRange {
            Objects.requireNonNull(from, "from");
            Objects.requireNonNull(to, "to");
        }
    }

    public record UserClass(String name, List<ClassRange> ranges) {

        public UserClass {
            Objects.requireNonNull(name, "name");
            ranges = List.copyOf(ranges);
        }
    }

    public record UserClassCondition(Operand operand, String className) implements Condition {

        public UserClassCondition {
            Objects.requireNonNull(operand, "operand");
            Objects.requireNonNull(className, "className");
        }
    }

    public record ClassCondition(Operand operand, ClassKind kind) implements Condition {

        public ClassCondition {
            Objects.requireNonNull(operand, "operand");
            Objects.requireNonNull(kind, "kind");
        }
    }

    public record SetCondition(List<String> conditions, boolean truth) implements Statement {

        public SetCondition {
            conditions = List.copyOf(conditions);
            if (conditions.isEmpty()) {
                throw new IllegalArgumentException("conditions must not be empty");
            }
        }

        public SetCondition(String condition, boolean truth) {
            this(List.of(condition), truth);
        }
    }

    public record SetSequence(List<Statement> clauses) implements Statement {

        public SetSequence {
            clauses = List.copyOf(clauses);
            if (clauses.isEmpty()) {
                throw new IllegalArgumentException("clauses must not be empty");
            }
        }
    }

    public record Initialize(
            Operand target,
            List<InitializeReplacement> replacements,
            boolean withFiller,
            List<Operand> targets)
            implements Statement {

        public Initialize {
            Objects.requireNonNull(target, "target");
            replacements = List.copyOf(replacements);
            targets = List.copyOf(targets);
        }

        public Initialize(
                Operand target, List<InitializeReplacement> replacements,
                boolean withFiller) {
            this(target, replacements, withFiller, List.of());
        }

        public Initialize(
                Operand target, List<InitializeReplacement> replacements) {
            this(target, replacements, false, List.of());
        }
    }

    public record InitializeReplacement(
            String category, String value, boolean identifier) {

        public InitializeReplacement {
            Objects.requireNonNull(category, "category");
            Objects.requireNonNull(value, "value");
        }

        public InitializeReplacement(String category, String value) {
            this(category, value, false);
        }
    }

    public record SetIndex(List<Operand> targets, Operand value, SetIndexMode mode)
            implements Statement {

        public SetIndex {
            targets = List.copyOf(targets);
            if (targets.isEmpty()) {
                throw new IllegalArgumentException("targets must not be empty");
            }
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(mode, "mode");
        }

        public SetIndex(String index, Operand value, SetIndexMode mode) {
            this(List.of(new Field(index, List.of())), value, mode);
        }
    }

    public enum SetIndexMode {
        TO,
        UP,
        DOWN
    }
}
