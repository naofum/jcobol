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
package com.github.naofum.jcobol.compiler.sql;

import com.github.naofum.jcobol.compiler.CompilerException;

import java.util.Locale;

/** Compile-time WHENEVER policy applied to subsequent embedded SQL statements. */
public record SqlWhenever(
        WheneverAction error,
        WheneverAction notFound,
        WheneverAction warning) {

    public static final SqlWhenever NONE = new SqlWhenever(
            WheneverAction.continueAction(),
            WheneverAction.continueAction(),
            WheneverAction.continueAction());

    public record WheneverAction(Kind kind, String target) {

        public enum Kind {
            CONTINUE,
            GOTO,
            STOP,
            PERFORM
        }

        public static WheneverAction continueAction() {
            return new WheneverAction(Kind.CONTINUE, null);
        }
    }

    public static SqlWhenever parse(String text, SqlWhenever current) {
        String upper = text.trim().toUpperCase(Locale.ROOT);
        if (!upper.startsWith("WHENEVER ")) {
            throw new CompilerException("Invalid WHENEVER statement");
        }
        String rest = text.trim().substring("WHENEVER".length()).trim();
        String actionText;
        boolean error = false;
        boolean notFound = false;
        boolean warning = false;
        String restUpper = rest.toUpperCase(Locale.ROOT);
        if (restUpper.startsWith("SQLERROR")) {
            error = true;
            actionText = rest.substring("SQLERROR".length()).trim();
        } else if (restUpper.startsWith("NOT FOUND")) {
            notFound = true;
            actionText = rest.substring("NOT FOUND".length()).trim();
        } else if (restUpper.startsWith("SQLWARNING")) {
            warning = true;
            actionText = rest.substring("SQLWARNING".length()).trim();
        } else {
            throw new CompilerException("Unsupported WHENEVER condition: " + rest);
        }
        WheneverAction action = parseAction(actionText);
        return new SqlWhenever(
                error ? action : current.error(),
                notFound ? action : current.notFound(),
                warning ? action : current.warning());
    }

    private static WheneverAction parseAction(String text) {
        String upper = text.trim().toUpperCase(Locale.ROOT);
        if (upper.equals("CONTINUE")) {
            return WheneverAction.continueAction();
        }
        if (upper.equals("STOP")) {
            return new WheneverAction(WheneverAction.Kind.STOP, null);
        }
        String target = null;
        if (upper.startsWith("GO TO ")) {
            target = text.trim().substring("GO TO".length()).trim();
        } else if (upper.startsWith("GOTO ")) {
            target = text.trim().substring("GOTO".length()).trim();
        } else if (upper.startsWith("PERFORM ")) {
            target = text.trim().substring("PERFORM".length()).trim();
            return new WheneverAction(WheneverAction.Kind.PERFORM, target);
        }
        if (target == null || target.isBlank()) {
            throw new CompilerException("Invalid WHENEVER action: " + text);
        }
        return new WheneverAction(WheneverAction.Kind.GOTO, target);
    }
}
