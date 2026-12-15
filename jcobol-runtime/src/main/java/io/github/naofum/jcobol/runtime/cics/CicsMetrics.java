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

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Thread-safe request metrics for a CICS application. */
public final class CicsMetrics {

    /** Outcome of a completed request. */
    public enum Outcome {
        /** The transaction completed normally. */
        SUCCESS,
        /** The transaction ended with an abend. */
        ABEND,
        /** The request failed without a CICS abend, for example due to an unknown transaction. */
        FAILURE
    }

    private final LongAdder requests = new LongAdder();
    private final LongAdder succeeded = new LongAdder();
    private final LongAdder abended = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder totalMillis = new LongAdder();
    private final AtomicLong active = new AtomicLong();
    private final AtomicLong maxMillis = new AtomicLong();

    /** Creates metrics with all counters at zero. */
    public CicsMetrics() {
    }

    void begin() {
        active.incrementAndGet();
    }

    void end(Outcome outcome, long millis) {
        requests.increment();
        active.decrementAndGet();
        totalMillis.add(Math.max(0, millis));
        maxMillis.accumulateAndGet(Math.max(0, millis), Math::max);
        switch (outcome) {
            case SUCCESS -> succeeded.increment();
            case ABEND -> abended.increment();
            case FAILURE -> failed.increment();
        }
    }

    /**
     * Returns a snapshot of the current counters.
     *
     * @return the current metrics
     */
    public Snapshot snapshot() {
        long requestCount = requests.sum();
        return new Snapshot(
                requestCount,
                succeeded.sum(),
                abended.sum(),
                failed.sum(),
                active.get(),
                totalMillis.sum(),
                maxMillis.get());
    }

    /**
     * Point-in-time metrics snapshot.
     *
     * @param requests number of completed requests
     * @param succeeded number of requests that completed successfully
     * @param abended number of requests that ended with an abend
     * @param failed number of requests that failed without a CICS abend
     * @param active number of requests currently in progress
     * @param totalMillis total elapsed time of completed requests, in milliseconds
     * @param maxMillis longest elapsed time of a completed request, in milliseconds
     */
    public record Snapshot(
            long requests,
            long succeeded,
            long abended,
            long failed,
            long active,
            long totalMillis,
            long maxMillis) {

        /**
         * Returns the average elapsed time of completed requests.
         *
         * @return the average in milliseconds, or 0 when no request has completed
         */
        public long averageMillis() {
            return requests == 0 ? 0 : totalMillis / requests;
        }
    }
}
