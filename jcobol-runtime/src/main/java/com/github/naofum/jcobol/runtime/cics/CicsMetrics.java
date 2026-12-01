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
package com.github.naofum.jcobol.runtime.cics;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Thread-safe request metrics for a CICS application. */
public final class CicsMetrics {

    public enum Outcome {
        SUCCESS,
        ABEND,
        FAILURE
    }

    private final LongAdder requests = new LongAdder();
    private final LongAdder succeeded = new LongAdder();
    private final LongAdder abended = new LongAdder();
    private final LongAdder failed = new LongAdder();
    private final LongAdder totalMillis = new LongAdder();
    private final AtomicLong active = new AtomicLong();
    private final AtomicLong maxMillis = new AtomicLong();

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

    /** Point-in-time metrics snapshot. */
    public record Snapshot(
            long requests,
            long succeeded,
            long abended,
            long failed,
            long active,
            long totalMillis,
            long maxMillis) {

        public long averageMillis() {
            return requests == 0 ? 0 : totalMillis / requests;
        }
    }
}
