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

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class JdbcCicsSessionStoreTest {

    @Test
    void savesAndLoadsSessionState() {
        JdbcDataSource dataSource = dataSource("session_store_");
        JdbcCicsSessionStore store = new JdbcCicsSessionStore(dataSource);

        CicsSession session = new CicsSession();
        session.setNextTransactionId("NEXT");
        session.setCommarea(new byte[] {1, 2, 3});
        session.queue("Q1").add("first".getBytes(StandardCharsets.UTF_8));
        session.queue("Q1").add(new byte[] {0, 1, 2});
        store.save("session-1", session);

        CicsSession loaded = store.get("session-1");
        assertThat(loaded.nextTransactionId()).isEqualTo("NEXT");
        assertThat(loaded.commarea()).containsExactly(1, 2, 3);
        assertThat(loaded.existingQueue("Q1")).hasSize(2);
        assertThat(loaded.existingQueue("Q1").get(0))
                .isEqualTo("first".getBytes(StandardCharsets.UTF_8));
        assertThat(loaded.existingQueue("Q1").get(1))
                .containsExactly(0, 1, 2);
        assertThat(loaded.isEmpty()).isFalse();

        loaded.setNextTransactionId("NEXT2");
        store.save("session-1", loaded);
        assertThat(store.get("session-1").nextTransactionId())
                .isEqualTo("NEXT2");
        assertThat(store.get("missing").isEmpty()).isTrue();
    }

    @Test
    void usesCustomTable() {
        JdbcDataSource dataSource = dataSource("session_table_");
        JdbcCicsSessionStore store = new JdbcCicsSessionStore(
                dataSource, "MY_SESSION");

        CicsSession session = new CicsSession();
        session.setCommarea(new byte[] {9});
        store.save("session-2", session);

        assertThat(store.get("session-2").commarea())
                .containsExactly(9);
    }

    private static JdbcDataSource dataSource(String prefix) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + prefix + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        return dataSource;
    }
}
