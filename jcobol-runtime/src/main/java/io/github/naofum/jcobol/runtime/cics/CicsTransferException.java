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
/** Base class for CICS RETURN and XCTL control transfers. */
/**
 * Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public abstract class CicsTransferException extends RuntimeException {

    private final String transactionId;
    private final byte[] commarea;

    protected CicsTransferException(String transactionId, byte[] commarea) {
        super("CICS control transfer", null, false, false);
        this.transactionId = transactionId;
        this.commarea = commarea == null ? null : commarea.clone();
    }

    public String transactionId() {
        return transactionId;
    }

    public byte[] commarea() {
        return commarea == null ? null : commarea.clone();
    }
}
