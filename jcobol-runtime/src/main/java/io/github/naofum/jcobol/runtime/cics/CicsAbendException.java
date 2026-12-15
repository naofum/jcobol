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
/** Thrown by EXEC CICS ABEND or an unhandled CICS condition. */
/**
 * Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CicsAbendException extends RuntimeException {

    private final String code;
    private final int resp;
    private final int resp2;

    public CicsAbendException(String code, int resp, int resp2, String message) {
        super(message == null ? "CICS ABEND " + code : message);
        this.code = code == null ? "ERROR" : code;
        this.resp = resp;
        this.resp2 = resp2;
    }

    public CicsAbendException(String code, CicsResult result, String message) {
        this(code, result.resp(), result.resp2(), message);
    }

    public String code() {
        return code;
    }

    public int resp() {
        return resp;
    }

    public int resp2() {
        return resp2;
    }
}
