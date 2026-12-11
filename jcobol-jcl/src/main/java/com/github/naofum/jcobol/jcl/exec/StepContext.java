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
package com.github.naofum.jcobol.jcl.exec;

import java.io.OutputStream;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a step program sees: its PARM text, its DD statements, and a default output stream.
 */
public final class StepContext {

    private final String jobName;
    private final String stepName;
    private final String parm;
    private final Map<String, AllocatedDd> dds;
    private final List<Path> libraries;
    private final Charset dataCharset;
    private final OutputStream display;
    private final DatasetStore datasets;
    private final LocalDateTime time;

    public StepContext(
            String jobName,
            String stepName,
            String parm,
            Map<String, AllocatedDd> dds,
            List<Path> libraries,
            Charset dataCharset,
            OutputStream display) {
        this(jobName, stepName, parm, dds, libraries, dataCharset, display, null, LocalDateTime.now());
    }

    public StepContext(
            String jobName,
            String stepName,
            String parm,
            Map<String, AllocatedDd> dds,
            List<Path> libraries,
            Charset dataCharset,
            OutputStream display,
            DatasetStore datasets,
            LocalDateTime time) {
        this.jobName = Objects.requireNonNull(jobName, "jobName");
        this.stepName = stepName == null ? "" : stepName;
        this.parm = parm == null ? "" : parm;
        this.dds = new LinkedHashMap<>(dds);
        this.libraries = List.copyOf(libraries);
        this.dataCharset = Objects.requireNonNull(dataCharset, "dataCharset");
        this.display = Objects.requireNonNull(display, "display");
        this.datasets = datasets;
        this.time = Objects.requireNonNull(time, "time");
    }

    /** The dataset store, for utilities that use dataset names; {@code null} when not available. */
    public DatasetStore datasets() {
        return datasets;
    }

    /**
     * Reports the release of a dataset that the program allocated dynamically by name, as MVS
     * writes {@code IEF285I dsname KEPT} to the job log.
     */
    public void dynamicallyAllocated(String datasetName) {
        if (systemLog != null) {
            systemLog.accept(String.format("IEF285I   %-44s %s", datasetName, "KEPT"));
        }
    }

    /** Sets the receiver of job log messages written while the step runs. */
    public void setSystemLog(java.util.function.Consumer<String> log) {
        this.systemLog = log;
    }

    private java.util.function.Consumer<String> systemLog;

    /** The time the step started, for utility page headers. */
    public LocalDateTime time() {
        return time;
    }

    public String jobName() {
        return jobName;
    }

    /** The step name as shown in messages, {@code step.procstep} for a procedure step. */
    public String stepName() {
        return stepName;
    }

    /** The {@code PARM} text without enclosing apostrophes, at most 100 characters. */
    public String parm() {
        return parm;
    }

    public Optional<AllocatedDd> dd(String name) {
        return Optional.ofNullable(dds.get(name));
    }

    /** DD statements in the order of the step. */
    public Map<String, AllocatedDd> dds() {
        return Collections.unmodifiableMap(dds);
    }

    /** The program libraries searched for the step: STEPLIB or JOBLIB, then program directories. */
    public List<Path> libraries() {
        return libraries;
    }

    /** Charset of record data in datasets and in-stream data. */
    public Charset dataCharset() {
        return dataCharset;
    }

    /** Output for COBOL {@code DISPLAY} when the step has no {@code SYSOUT} DD. */
    public OutputStream display() {
        return display;
    }

    /**
     * Records the record format a program used for an output DD, as MVS completes the dataset
     * label at OPEN. The runner keeps it for a new dataset that has no format yet.
     */
    public void setRecordAttributes(String ddName, String recordFormat, int recordLength) {
        recordAttributes.put(ddName, new String[] {recordFormat, Integer.toString(recordLength)});
    }

    /** Record attributes set by the program: ddname to {@code {RECFM, LRECL}}. */
    Map<String, String[]> recordAttributes() {
        return recordAttributes;
    }

    private final Map<String, String[]> recordAttributes = new LinkedHashMap<>();
}
