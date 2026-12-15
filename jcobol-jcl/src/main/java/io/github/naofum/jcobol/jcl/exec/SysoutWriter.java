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

import java.io.IOException;
import java.nio.file.Path;

/**
 * Writes SYSOUT datasets of an output class after a job ends, as a JES output writer prints
 * them: for example as PDF on a line printer form.
 *
 * <p>Writers are found with {@link java.util.ServiceLoader} (register the implementation in
 * {@code META-INF/services/io.github.naofum.jcobol.jcl.exec.SysoutWriter}) and selected by
 * {@link #name()} in the SYSOUT routing file; see {@link SysoutOutput}. Implementations need a
 * public no-argument constructor and may be called for several datasets, one at a time.
 */
public interface SysoutWriter {

    /**
     * The name that the routing file uses for this writer, such as {@code pdf}.
     *
     * @return the name, compared without regard to case
     */
    String name();

    /**
     * Writes one SYSOUT dataset. The spool file is left in place.
     *
     * @param sysout the SYSOUT dataset, with its spool file and DD parameters
     * @param settings the settings of its output class in the routing file
     * @return the file that was written, for the job log, or {@code null} when nothing was
     *     written
     * @throws IOException when the dataset cannot be read or the output cannot be written; the
     *     job log reports it, and the job result does not change
     */
    Path write(SysoutDataset sysout, SysoutSettings settings) throws IOException;
}
