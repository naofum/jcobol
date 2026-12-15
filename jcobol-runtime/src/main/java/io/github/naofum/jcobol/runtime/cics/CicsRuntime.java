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

import io.github.naofum.jcobol.encoding.CharacterConversionException;
import io.github.naofum.jcobol.runtime.CobolField;
import io.github.naofum.jcobol.runtime.CobolProgram;
import io.github.naofum.jcobol.runtime.CobolStopRunException;
import io.github.naofum.jcobol.runtime.Internal;
import io.github.naofum.jcobol.runtime.SqlRuntime;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.Supplier;

/** Runtime entry points called by generated EXEC CICS statements. */
/**
 * Internal: used by generated programs and other JCOBOL modules, not part of the API (see
 * {@link io.github.naofum.jcobol.runtime.Internal}).
 */
@Internal
public final class CicsRuntime {

    private static final ThreadLocal<CicsTransaction> CURRENT =
            new ThreadLocal<>();

    private CicsRuntime() {
    }

    static void enter(CicsTransaction transaction) {
        CURRENT.set(transaction);
    }

    static void leave() {
        CURRENT.remove();
    }

    public static final class Handler {
        private final String paragraphKey;
        private final boolean section;

        public Handler(String paragraphKey, boolean section) {
            this.paragraphKey = paragraphKey;
            this.section = section;
        }

        public String paragraphKey() {
            return paragraphKey;
        }

        public boolean section() {
            return section;
        }
    }

    public static CicsTransaction current() {
        CicsTransaction transaction = CURRENT.get();
        if (transaction == null) {
            throw new IllegalStateException(
                    "EXEC CICS executed outside a CICS transaction");
        }
        return transaction;
    }

    public static CicsResult webReceive(CobolField target) {
        CicsTransaction transaction = current();
        byte[] body = transaction.request().body();
        target.setBytes(body);
        return body.length > target.length()
                ? CicsResult.of(CicsCondition.LENGTHERR)
                : CicsResult.ok();
    }

    public static CicsResult webSend(CobolField source) {
        return webSend(source, null, null);
    }

    public static CicsResult webSend(
            CobolField source, Integer statusCode, String statusText) {
        CicsTransaction transaction = current();
        CicsResponse response = transaction.response();
        if (statusCode != null) {
            response.setStatus(statusCode);
        }
        if (statusText != null && !statusText.isBlank()) {
            response.setHeader("X-CICS-Status-Text", statusText);
        }
        response.write(source.getBytes());
        transaction.markRawBodySent();
        return CicsResult.ok();
    }

    public static CicsResult webReadHeader(String name, CobolField target) {
        CicsTransaction transaction = current();
        String value = transaction.request().header(name);
        if (value == null) {
            return CicsResult.of(CicsCondition.NOTFND);
        }
        try {
            target.setString(value);
        } catch (CharacterConversionException e) {
            return CicsResult.of(CicsCondition.CODEPAGEERR);
        }
        return CicsResult.ok();
    }

    public static CicsResult webWriteHeader(String name, CobolField source) {
        CicsTransaction transaction = current();
        transaction.response().setHeader(
                name, source.getString().stripTrailing());
        return CicsResult.ok();
    }

    public static CicsResult getContainer(String name, CobolField target) {
        return current().getContainer(name, target);
    }

    public static CicsResult putContainer(String name, CobolField source) {
        return current().putContainer(name, source);
    }

    public static CicsResult deleteContainer(String name) {
        return current().deleteContainer(name);
    }

    public static CicsResult writeQueue(
            String name,
            CobolField source,
            Integer item,
            boolean rewrite,
            CobolField numItems) {
        return current().writeQueue(name, source, item, rewrite, numItems);
    }

    public static CicsResult readQueue(
            String name,
            CobolField target,
            Integer item,
            boolean next,
            CobolField numItems) {
        return current().readQueue(name, target, item, next, numItems);
    }

    public static CicsResult deleteQueue(String name) {
        return current().deleteQueue(name);
    }

    public static CicsResult assign(String field, CobolField target) {
        CicsTransaction transaction = current();
        return switch (field.toUpperCase(java.util.Locale.ROOT)) {
            case "USERID" -> {
                target.setString(transaction.userId());
                yield CicsResult.ok();
            }
            case "TRANSID" -> {
                target.setString(transaction.transactionId());
                yield CicsResult.ok();
            }
            case "TASKID" -> {
                target.setDecimal(new BigDecimal(transaction.taskId()));
                yield CicsResult.ok();
            }
            case "APPLID" -> {
                target.setString("JCOBOL");
                yield CicsResult.ok();
            }
            case "SYSID" -> {
                target.setString("JCOBOL");
                yield CicsResult.ok();
            }
            case "ABCODE" -> {
                target.setString(transaction.abendCode() == null
                        ? "" : transaction.abendCode());
                yield CicsResult.ok();
            }
            default -> CicsResult.of(CicsCondition.INVREQ);
        };
    }

    public static void returnTransaction(
            String nextTransactionId, CobolField commarea) {
        CicsTransaction transaction = current();
        byte[] bytes = commarea == null ? null : commarea.getBytes();
        CicsTransaction.TransferMode mode = transaction.transferMode();
        if (bytes != null) {
            transaction.setCommarea(bytes);
        } else if (mode != CicsTransaction.TransferMode.LINK) {
            transaction.setCommarea(null);
        }
        if (mode == CicsTransaction.TransferMode.LINK) {
            throw new CicsReturnException(null, bytes);
        }
        if (mode == CicsTransaction.TransferMode.XCTL) {
            throw new CicsXctlException(nextTransactionId, bytes);
        }
        transaction.returnTransaction(nextTransactionId);
        throw new CicsReturnException(nextTransactionId, bytes);
    }

    /** Runs a LINK target and returns to the caller with the updated COMMAREA. */
    public static CicsResult link(String programName, CobolField commarea) {
        CicsTransaction transaction = current();
        Supplier<CobolProgram> factory = transaction.program(programName);
        if (factory == null) {
            return CicsResult.of(CicsCondition.PGMIDERR);
        }
        byte[] previous = transaction.commarea();
        Map<Integer, Handler> previousHandlers =
                transaction.snapshotHandlers();
        String previousAbendHandler = transaction.abendHandler();
        byte[] passed = commarea == null ? null : commarea.getBytes();
        transaction.setCommarea(passed);
        transaction.clearHandlers();
        transaction.clearAbendHandler();
        transaction.enterTransfer(CicsTransaction.TransferMode.LINK);
        try (CobolProgram program = factory.get()) {
            transaction.bindEib(program);
            try {
                program.run();
            } catch (CicsReturnException e) {
                if (e.commarea() != null) {
                    transaction.setCommarea(e.commarea());
                }
            } catch (CobolStopRunException e) {
                // A LINK target ended normally.
            }
            byte[] result = transaction.commarea();
            if (commarea != null && result != null) {
                commarea.setBytes(result);
            }
            return CicsResult.ok();
        } finally {
            transaction.setCommarea(previous);
            transaction.restoreHandlers(previousHandlers);
            transaction.restoreAbendHandler(previousAbendHandler);
            transaction.leaveTransfer();
        }
    }

    /** Transfers control to an XCTL target without returning to the caller. */
    public static CicsResult xctl(String programName, CobolField commarea) {
        CicsTransaction transaction = current();
        Supplier<CobolProgram> factory = transaction.program(programName);
        if (factory == null) {
            return CicsResult.of(CicsCondition.PGMIDERR);
        }
        byte[] passed = commarea == null ? null : commarea.getBytes();
        transaction.setCommarea(passed);
        transaction.clearHandlers();
        transaction.clearAbendHandler();
        transaction.enterTransfer(CicsTransaction.TransferMode.XCTL);
        try (CobolProgram program = factory.get()) {
            transaction.bindEib(program);
            program.run();
            throw new CicsXctlException(null, transaction.commarea());
        } finally {
            transaction.leaveTransfer();
        }
    }

    public static void abend(String code) {
        SqlRuntime.rollback();
        CicsTransaction transaction = current();
        String handler = transaction.takeAbendHandler();
        if (handler != null) {
            Supplier<CobolProgram> factory = transaction.program(handler);
            if (factory != null) {
                transaction.setAbendCode(code);
                try (CobolProgram program = factory.get()) {
                    transaction.bindEib(program);
                    try {
                        program.run();
                    } catch (CicsReturnException
                            | CobolStopRunException e) {
                        // The ABEND handler completed.
                    }
                }
                throw new CicsAbendHandlerException(code);
            }
        }
        throw new CicsAbendException(code, 1, 0, "CICS ABEND " + code);
    }

    public static void handleAbend(String programName) {
        current().setAbendHandler(programName);
    }

    public static CicsResult syncpoint(boolean rollback) {
        SqlRuntime.Result result = rollback
                ? SqlRuntime.rollback() : SqlRuntime.commit();
        return result.sqlCode() == 0
                ? CicsResult.ok()
                : new CicsResult(CicsCondition.ERROR.resp(), 0);
    }

    public static void handleCondition(Map<Integer, Handler> handlers) {
        CicsTransaction transaction = current();
        transaction.clearHandlers();
        handlers.forEach(transaction::addHandler);
    }

    public static Handler handle(int resp) {
        return current().handler(resp);
    }

    public static String conditionName(int resp) {
        CicsCondition condition = CicsCondition.fromResp(resp);
        return condition == null ? "ERROR" : condition.name();
    }

    /** Converts a UTF-8 byte array to a string; used by generated adapters. */
    public static String text(byte[] value) {
        return value == null ? ""
                : new String(value, StandardCharsets.UTF_8);
    }
}
