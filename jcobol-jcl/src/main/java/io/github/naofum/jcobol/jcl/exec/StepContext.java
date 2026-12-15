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
package io.github.naofum.jcobol.jcl.exec;

import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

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

    /**
     * Creates a context without a dataset store, with the current time as the step start.
     *
     * @param jobName the job name
     * @param stepName the step name as shown in messages, or {@code null}
     * @param parm the {@code PARM} text, or {@code null}
     * @param dds the DD statements by ddname, in the order of the step
     * @param libraries the program libraries searched for the step
     * @param dataCharset charset of record data
     * @param display output for COBOL {@code DISPLAY} when the step has no {@code SYSOUT} DD
     */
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

    /**
     * Creates a context.
     *
     * @param jobName the job name
     * @param stepName the step name as shown in messages, or {@code null}
     * @param parm the {@code PARM} text, or {@code null}
     * @param dds the DD statements by ddname, in the order of the step
     * @param libraries the program libraries searched for the step
     * @param dataCharset charset of record data
     * @param display output for COBOL {@code DISPLAY} when the step has no {@code SYSOUT} DD
     * @param datasets the dataset store, or {@code null}
     * @param time the time the step started
     */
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

    /**
     * The dataset store, for utilities that use dataset names; {@code null} when not available.
     *
     * @return the dataset store, or {@code null}
     */
    public DatasetStore datasets() {
        return datasets;
    }

    /**
     * Reports the release of a dataset that the program allocated dynamically by name, as MVS
     * writes {@code IEF285I dsname KEPT} to the job log.
     *
     * @param datasetName the dataset name
     */
    public void dynamicallyAllocated(String datasetName) {
        systemMessage(String.format("IEF285I   %-44s %s", datasetName, "KEPT"));
    }

    /**
     * Writes a message to the job log ({@code JESYSMSG}).
     *
     * @param message the message line
     */
    public void systemMessage(String message) {
        if (systemLog != null) {
            systemLog.accept(message);
        }
    }

    /**
     * Sets the receiver of job log messages written while the step runs.
     *
     * @param log the receiver, or {@code null} to discard messages
     */
    public void setSystemLog(Consumer<String> log) {
        this.systemLog = log;
    }

    /**
     * The job identifier, such as {@code JOB00001}, or an empty string.
     *
     * @return the job identifier
     */
    public String jobId() {
        return jobId;
    }

    void setJobId(String jobId) {
        this.jobId = jobId == null ? "" : jobId;
    }

    /**
     * A directory for files that live until the end of the job, such as converted in-stream data;
     * {@code null} when the runner does not provide one.
     *
     * @return the work directory, or {@code null}
     */
    public Path workDirectory() {
        return workDirectory;
    }

    void setWorkDirectory(Path workDirectory) {
        this.workDirectory = workDirectory;
    }

    /**
     * The step time limit from {@code EXEC TIME=}, or empty for no limit.
     *
     * @return the time limit, or empty
     */
    public Optional<Duration> timeLimit() {
        return Optional.ofNullable(timeLimit);
    }

    void setTimeLimit(Duration timeLimit) {
        this.timeLimit = timeLimit;
    }

    /**
     * A new SYSOUT spool file of the step for an output without a DD statement, such as
     * {@code STDOUT}; {@code null} when the runner does not provide spool files.
     *
     * @param name the name of the output, such as {@code STDOUT}
     * @return the spool file, or {@code null}
     */
    public Path spool(String name) {
        return spool == null ? null : spool.apply(name);
    }

    void setSpool(Function<String, Path> spool) {
        this.spool = spool;
    }

    private Consumer<String> systemLog;
    private String jobId = "";
    private Path workDirectory;
    private Duration timeLimit;
    private Function<String, Path> spool;

    /**
     * The time the step started, for utility page headers.
     *
     * @return the start time
     */
    public LocalDateTime time() {
        return time;
    }

    /**
     * The job name.
     *
     * @return the job name
     */
    public String jobName() {
        return jobName;
    }

    /**
     * The step name as shown in messages, {@code step.procstep} for a procedure step.
     *
     * @return the step name, empty for an unnamed step
     */
    public String stepName() {
        return stepName;
    }

    /**
     * The {@code PARM} text without enclosing apostrophes, at most 100 characters.
     *
     * @return the PARM text, empty when there is none
     */
    public String parm() {
        return parm;
    }

    /**
     * The DD statement with a ddname.
     *
     * @param name the ddname
     * @return the DD statement, or empty when the step has none with that name
     */
    public Optional<AllocatedDd> dd(String name) {
        return Optional.ofNullable(dds.get(name));
    }

    /**
     * DD statements in the order of the step.
     *
     * @return an unmodifiable map from ddname to DD statement
     */
    public Map<String, AllocatedDd> dds() {
        return Collections.unmodifiableMap(dds);
    }

    /**
     * The program libraries searched for the step: STEPLIB or JOBLIB, then program directories.
     *
     * @return the libraries, in search order
     */
    public List<Path> libraries() {
        return libraries;
    }

    /**
     * Charset of record data in datasets and in-stream data.
     *
     * @return the charset
     */
    public Charset dataCharset() {
        return dataCharset;
    }

    /**
     * Output for COBOL {@code DISPLAY} when the step has no {@code SYSOUT} DD.
     *
     * @return the output stream
     */
    public OutputStream display() {
        return display;
    }

    /**
     * Records the record format a program used for an output DD, as MVS completes the dataset
     * label at OPEN. The runner keeps it for a new dataset that has no format yet.
     *
     * @param ddName the ddname of the output
     * @param recordFormat the record format, such as {@code FB}
     * @param recordLength the record length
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
