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
 * A program run by a job step.
 */
@FunctionalInterface
public interface StepProgram {

    /**
     * Runs the step and returns its return code (0-4095). Throws {@link StepAbendException} for an
     * abnormal end; any other exception is an abnormal end with {@code U4038}.
     *
     * @param context the PARM text, DD statements, and output of the step
     * @return the return code
     * @throws Exception if the step ends abnormally
     */
    int run(StepContext context) throws Exception;
}
