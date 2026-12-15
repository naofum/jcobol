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
import java.util.Locale;

/** Minimal CICS condition set used by the request/response profile. */
/**
 * Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public enum CicsCondition {
    NORMAL(0),
    ERROR(1),
    NOTFND(13),
    DUPREC(14),
    INVREQ(16),
    LENGTHERR(22),
    ITEMERR(26),
    PGMIDERR(27),
    QIDERR(44),
    CODEPAGEERR(125);

    private final int resp;

    CicsCondition(int resp) {
        this.resp = resp;
    }

    public int resp() {
        return resp;
    }

    public static CicsCondition fromName(String name) {
        if (name == null) {
            return null;
        }
        return switch (name.trim().toUpperCase(Locale.ROOT)) {
            case "NORMAL" -> NORMAL;
            case "ERROR" -> ERROR;
            case "NOTFND" -> NOTFND;
            case "DUPREC" -> DUPREC;
            case "INVREQ" -> INVREQ;
            case "LENGERR" -> LENGTHERR;
            case "ITEMERR" -> ITEMERR;
            case "PGMIDERR" -> PGMIDERR;
            case "QIDERR" -> QIDERR;
            case "CODEPAGEERR" -> CODEPAGEERR;
            default -> null;
        };
    }

    public static CicsCondition fromResp(int resp) {
        for (CicsCondition condition : values()) {
            if (condition.resp == resp) {
                return condition;
            }
        }
        return null;
    }
}
