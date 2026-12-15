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
package io.github.naofum.jcobol.runtime.cics;

import io.github.naofum.jcobol.runtime.Internal;
/** Thrown after an ABEND handler program has completed successfully. */
/**
 * Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CicsAbendHandlerException extends RuntimeException {

    private final String code;

    public CicsAbendHandlerException(String code) {
        super("CICS ABEND handled: " + code, null, false, false);
        this.code = code == null ? "ERROR" : code;
    }

    public String code() {
        return code;
    }
}
