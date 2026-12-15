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

import java.nio.file.Path;
import java.util.List;

/**
 * The outcome of a job.
 *
 * @param jobName the job name
 * @param jobId the job identifier, such as {@code JOB00001}
 * @param directory the job output directory with {@code JESJCL}, {@code JESMSGLG},
 *     {@code JESYSMSG}, and SYSOUT datasets
 * @param steps step results in job order; steps skipped by {@code RESTART} are not included
 * @param jclError true when the job failed with a JCL error during execution
 * @param sysout SYSOUT spool files in the order they were allocated
 */
public record JobResult(
        String jobName,
        String jobId,
        Path directory,
        List<StepResult> steps,
        boolean jclError,
        List<Path> sysout) {

    /** Process exit code for a JCL error or an abnormal end. */
    public static final int FAILURE_EXIT_CODE = 255;

    /** Copies the lists. */
    public JobResult {
        steps = List.copyOf(steps);
        sysout = List.copyOf(sysout);
    }

    /**
     * The highest return code of the steps that were executed.
     *
     * @return the highest return code, or 0 when no step was executed
     */
    public int maxReturnCode() {
        int result = 0;
        for (StepResult step : steps) {
            if (step.status() == StepResult.Status.EXECUTED) {
                result = Math.max(result, step.returnCode());
            }
        }
        return result;
    }

    /**
     * The completion code of the first abnormal end, or {@code null}.
     *
     * @return the completion code, such as {@code S806}, or {@code null}
     */
    public String abendCode() {
        for (StepResult step : steps) {
            if (step.abendCode() != null) {
                return step.abendCode();
            }
        }
        return null;
    }

    /**
     * The highest return code capped at 254, or 255 for a JCL error or an abnormal end.
     *
     * @return the process exit code
     */
    public int exitCode() {
        if (jclError || abendCode() != null) {
            return FAILURE_EXIT_CODE;
        }
        return Math.min(maxReturnCode(), FAILURE_EXIT_CODE - 1);
    }
}
