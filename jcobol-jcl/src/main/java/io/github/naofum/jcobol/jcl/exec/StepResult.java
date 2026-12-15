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

/**
 * The outcome of one job step.
 *
 * @param stepName the job step name, or {@code null}
 * @param procStepName the procedure step name, or {@code null}
 * @param status what happened to the step
 * @param returnCode the return code when the step was executed, otherwise 0
 * @param abendCode the completion code of an abnormal end, otherwise {@code null}
 */
public record StepResult(
        String stepName, String procStepName, Status status, int returnCode, String abendCode) {

    /** What happened to a step. */
    public enum Status {
        /** The program ran and ended normally. */
        EXECUTED,
        /** The program ended abnormally, or was not found. */
        ABENDED,
        /** Bypassed because a {@code COND} test was true. */
        BYPASSED,
        /** Not run: an earlier abnormal end, {@code ONLY}, or a {@code JOB COND} test. */
        NOT_EXECUTED,
        /** Not run because of a JCL error in this or an earlier step. */
        JCL_ERROR
    }

    /**
     * {@code step.procstep} for a procedure step, otherwise the step name.
     *
     * @return the name shown in messages, empty for an unnamed step
     */
    public String displayName() {
        String step = stepName == null ? "" : stepName;
        return procStepName == null ? step : step + "." + procStepName;
    }
}
