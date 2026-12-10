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

    public StepContext(
            String jobName,
            String stepName,
            String parm,
            Map<String, AllocatedDd> dds,
            List<Path> libraries,
            Charset dataCharset,
            OutputStream display) {
        this.jobName = Objects.requireNonNull(jobName, "jobName");
        this.stepName = stepName == null ? "" : stepName;
        this.parm = parm == null ? "" : parm;
        this.dds = new LinkedHashMap<>(dds);
        this.libraries = List.copyOf(libraries);
        this.dataCharset = Objects.requireNonNull(dataCharset, "dataCharset");
        this.display = Objects.requireNonNull(display, "display");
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
