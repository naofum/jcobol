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
 */
public record JobResult(
        String jobName, String jobId, Path directory, List<StepResult> steps, boolean jclError) {

    /** Process exit code for a JCL error or an abnormal end. */
    public static final int FAILURE_EXIT_CODE = 255;

    public JobResult {
        steps = List.copyOf(steps);
    }

    /** The highest return code of the steps that were executed. */
    public int maxReturnCode() {
        int result = 0;
        for (StepResult step : steps) {
            if (step.status() == StepResult.Status.EXECUTED) {
                result = Math.max(result, step.returnCode());
            }
        }
        return result;
    }

    /** The completion code of the first abnormal end, or {@code null}. */
    public String abendCode() {
        for (StepResult step : steps) {
            if (step.abendCode() != null) {
                return step.abendCode();
            }
        }
        return null;
    }

    /** The highest return code capped at 254, or 255 for a JCL error or an abnormal end. */
    public int exitCode() {
        if (jclError || abendCode() != null) {
            return FAILURE_EXIT_CODE;
        }
        return Math.min(maxReturnCode(), FAILURE_EXIT_CODE - 1);
    }
}
