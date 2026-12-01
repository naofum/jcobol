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
package com.github.naofum.jcobol.runtime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SqlRuntimeTest {

    @Test
    void reusesRequestConnectionsFromPool() {
        String database = "pool_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", true);
            SqlRuntime.configurePool(1);

            SqlRuntime.beginRequest();
            SqlRuntime.Result first = SqlRuntime.query(
                    "SELECT 1", new Object[0]);
            SqlRuntime.endRequest(true);
            assertThat(first.sqlCode()).isZero();
            assertThat(SqlRuntime.idlePoolSize()).isEqualTo(1);

            SqlRuntime.beginRequest();
            SqlRuntime.Result second = SqlRuntime.query(
                    "SELECT 1", new Object[0]);
            SqlRuntime.endRequest(true);
            assertThat(second.sqlCode()).isZero();
            assertThat(SqlRuntime.idlePoolSize()).isEqualTo(1);

            SqlRuntime.configurePool(0);
            assertThat(SqlRuntime.idlePoolSize()).isZero();
        } finally {
            SqlRuntime.reset();
        }
    }

    @Test
    void disablesPoolWhenSizeIsZero() {
        String database = "pool0_" + System.nanoTime();
        String url = "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1";
        try {
            SqlRuntime.configure(url, "sa", "", "org.h2.Driver", true);
            SqlRuntime.configurePool(0);

            SqlRuntime.beginRequest();
            SqlRuntime.Result result = SqlRuntime.query(
                    "SELECT 1", new Object[0]);
            SqlRuntime.endRequest(true);

            assertThat(result.sqlCode()).isZero();
            assertThat(SqlRuntime.idlePoolSize()).isZero();
        } finally {
            SqlRuntime.reset();
        }
    }
}
