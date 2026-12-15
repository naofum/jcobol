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

import io.github.naofum.jcobol.runtime.CobolProgram;
import io.github.naofum.jcobol.runtime.CobolRuntime;
import io.github.naofum.jcobol.runtime.CobolStopRunException;
import io.github.naofum.jcobol.runtime.SqlRuntime;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** Dispatches HTTP requests to generated COBOL programs. */
public final class CicsApplication {

    private final Map<String, Supplier<CobolProgram>> programs;
    private final String defaultTransaction;
    private final CicsSessionStore sessions;
    private final boolean commitOnSuccess;
    private final CicsMetrics metrics = new CicsMetrics();
    private final AtomicLong taskCounter = new AtomicLong();

    private CicsApplication(
            Map<String, Supplier<CobolProgram>> programs,
            String defaultTransaction,
            CicsSessionStore sessions,
            boolean commitOnSuccess) {
        this.programs = Map.copyOf(programs);
        this.defaultTransaction = defaultTransaction == null
                ? null : defaultTransaction.toUpperCase(Locale.ROOT);
        this.sessions = sessions;
        this.commitOnSuccess = commitOnSuccess;
    }

    /**
     * Returns a point-in-time metrics snapshot.
     *
     * @return the current request metrics
     */
    public CicsMetrics.Snapshot metrics() {
        return metrics.snapshot();
    }

    /**
     * Handles a request by running the selected transaction program.
     *
     * <p>The transaction is taken from the {@code X-CICS-Transid} header, then the session's next
     * transaction, then the default transaction. Errors such as an unknown transaction are returned
     * as JSON error responses rather than thrown.
     *
     * @param request the request to handle
     * @return the response produced by the transaction
     * @throws IllegalArgumentException if {@code request} is {@code null}
     */
    public CicsResponse handle(CicsRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        long start = System.nanoTime();
        CicsMetrics.Outcome outcome = CicsMetrics.Outcome.FAILURE;
        metrics.begin();
        try {
            CicsSession session = sessions.get(request.sessionId());
            Handled handled;
            synchronized (session) {
                handled = handle(request, session);
            }
            outcome = handled.outcome();
            CicsResponse response = handled.response();
            response.setHeader("X-CICS-Duration-Ms",
                    Long.toString(elapsedMillis(start)));
            return response;
        } finally {
            metrics.end(outcome, elapsedMillis(start));
        }
    }

    private static long elapsedMillis(long start) {
        return Math.max(0, (System.nanoTime() - start) / 1_000_000);
    }

    private Handled handle(CicsRequest request, CicsSession session) {
        String transactionId = request.header("X-CICS-Transid");
        if (transactionId == null || transactionId.isBlank()) {
            transactionId = session.nextTransactionId();
        }
        if (transactionId == null || transactionId.isBlank()) {
            transactionId = defaultTransaction;
        }
        if (transactionId == null || transactionId.isBlank()) {
            return new Handled(error(500, "ERROR",
                    "No CICS transaction configured"),
                    CicsMetrics.Outcome.FAILURE);
        }
        transactionId = transactionId.toUpperCase(Locale.ROOT);
        Supplier<CobolProgram> factory = programs.get(transactionId);
        if (factory == null) {
            return new Handled(error(404, "NOTFND",
                    "Unknown CICS transaction: " + transactionId),
                    CicsMetrics.Outcome.FAILURE);
        }

        Map<String, Object> containers;
        try {
            containers = requestContainers(request);
        } catch (RuntimeException e) {
            return new Handled(error(400, "INVREQ",
                    "Invalid JSON request: " + e.getMessage()),
                    CicsMetrics.Outcome.FAILURE);
        }

        String taskId = Long.toString(taskCounter.incrementAndGet());
        CicsTransaction transaction = new CicsTransaction(
                request, session, transactionId, taskId,
                request.principal(), containers, programs);
        transaction.response().setHeader("X-CICS-Taskid", taskId);

        boolean success = false;
        CicsMetrics.Outcome outcome = CicsMetrics.Outcome.FAILURE;
        SqlRuntime.beginRequest();
        CobolRuntime.beginRequest();
        try {
            try (CobolProgram program = factory.get()) {
                transaction.bindEib(program);
                CicsRuntime.enter(transaction);
                try {
                    program.run();
                    success = true;
                    outcome = CicsMetrics.Outcome.SUCCESS;
                } catch (CicsTransferException e) {
                    success = true;
                    outcome = CicsMetrics.Outcome.SUCCESS;
                    if (e.commarea() != null) {
                        transaction.setCommarea(e.commarea());
                    }
                    transaction.returnTransaction(e.transactionId());
                } catch (CobolStopRunException e) {
                    success = true;
                    outcome = CicsMetrics.Outcome.SUCCESS;
                    // Normal program termination.
                } catch (CicsAbendHandlerException e) {
                    success = true;
                    outcome = CicsMetrics.Outcome.ABEND;
                    // The ABEND handler completed and owns the response.
                } catch (CicsAbendException e) {
                    outcome = CicsMetrics.Outcome.ABEND;
                    SqlRuntime.rollback();
                    transaction.abend(e);
                } catch (RuntimeException e) {
                    outcome = CicsMetrics.Outcome.FAILURE;
                    SqlRuntime.rollback();
                    transaction.abend(new CicsAbendException(
                            "ERROR", CicsCondition.ERROR.resp(), 0,
                            e.getMessage()));
                } finally {
                    CicsRuntime.leave();
                }
            }
            transaction.finish();
            sessions.save(request.sessionId(), session);
            return new Handled(transaction.response(), outcome);
        } finally {
            CobolRuntime.endRequest();
            SqlRuntime.endRequest(success && commitOnSuccess);
        }
    }

    private record Handled(
            CicsResponse response, CicsMetrics.Outcome outcome) {
    }

    private Map<String, Object> requestContainers(CicsRequest request) {
        if (request.body().length == 0) {
            return Map.of();
        }
        String contentType = request.header("Content-Type");
        String body = request.bodyText().trim();
        if ((contentType != null
                && contentType.toLowerCase(Locale.ROOT).contains("json"))
                || body.startsWith("{")) {
            return CicsJson.parseObject(body);
        }
        return Map.of();
    }

    private static CicsResponse error(
            int status, String code, String message) {
        CicsResponse response = new CicsResponse();
        response.setStatus(status);
        response.setHeader("Content-Type", "application/json; charset=UTF-8");
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("error", code);
        error.put("message", message);
        response.setBody(CicsJson.writeObject(error));
        return response;
    }

    /**
     * Returns a new application builder.
     *
     * @return a builder with an in-memory session store
     */
    public static Builder builder() {
        return new Builder();
    }

    /** Builder for {@link CicsApplication}. */
    public static final class Builder {
        private final Map<String, Supplier<CobolProgram>> programs =
                new LinkedHashMap<>();
        private String defaultTransaction;
        private CicsSessionStore sessions = new InMemoryCicsSessionStore();
        private boolean commitOnSuccess = true;

        /** Creates a builder with no programs and an in-memory session store. */
        public Builder() {
        }

        /**
         * Registers a transaction and a LINK / XCTL target program.
         *
         * @param transactionId transaction or program identifier, matched case-insensitively
         * @param factory creates a new program instance for each invocation
         * @return this builder
         */
        public Builder program(
                String transactionId, Supplier<CobolProgram> factory) {
            programs.put(
                    transactionId.toUpperCase(Locale.ROOT), factory);
            return this;
        }

        /**
         * Sets the transaction used when neither the request nor the session specifies one.
         *
         * @param transactionId default transaction identifier
         * @return this builder
         */
        public Builder defaultTransaction(String transactionId) {
            this.defaultTransaction = transactionId;
            return this;
        }

        /**
         * Sets the session store.
         *
         * @param sessions session store; {@code null} selects an in-memory store
         * @return this builder
         */
        public Builder sessionStore(CicsSessionStore sessions) {
            this.sessions = sessions;
            return this;
        }

        /**
         * Commits uncommitted SQL changes when a request completes normally.
         * Defaults to true. When false, only explicit SYNCPOINT calls commit.
         *
         * @param commitOnSuccess whether to commit on normal completion
         * @return this builder
         */
        public Builder commitOnSuccess(boolean commitOnSuccess) {
            this.commitOnSuccess = commitOnSuccess;
            return this;
        }

        /**
         * Builds the application.
         *
         * @return a new application with the configured programs and settings
         */
        public CicsApplication build() {
            return new CicsApplication(
                    programs, defaultTransaction,
                    sessions == null
                            ? new InMemoryCicsSessionStore() : sessions,
                    commitOnSuccess);
        }
    }
}
