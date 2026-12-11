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
package com.github.naofum.jcobol.jcl.mvs;

import java.nio.file.Files;
import java.nio.file.Path;

/** Location of the differential test cases, {@code tools/mvs/cases} in the repository. */
final class MvsCases {

    private MvsCases() {
    }

    static Path directory() {
        String property = System.getProperty("jcobol.mvs.cases");
        if (property != null) {
            return Path.of(property);
        }
        for (Path candidate : new Path[] {Path.of("tools", "mvs", "cases"), Path.of("..", "tools", "mvs", "cases")}) {
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Cannot find tools/mvs/cases");
    }
}
