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

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.Objects;

/**
 * JDBC-backed CICS session store.
 *
 * <p>The default schema uses a {@code BLOB} column and
 * {@code CREATE TABLE IF NOT EXISTS}, intended for H2 and MySQL. For
 * PostgreSQL use {@code BYTEA}; for Oracle / DB2 create the table externally
 * and pass {@code createTable=false}.</p>
 */
public final class JdbcCicsSessionStore implements CicsSessionStore {

    /** Table name used when none is specified. */
    public static final String DEFAULT_TABLE = "JCOBOL_SESSION";

    private final DataSource dataSource;
    private final String table;

    /**
     * Creates a store using {@link #DEFAULT_TABLE}, creating the table if it does not exist.
     *
     * @param dataSource data source providing session database connections
     */
    public JdbcCicsSessionStore(DataSource dataSource) {
        this(dataSource, DEFAULT_TABLE, true);
    }

    /**
     * Creates a store using the given table, creating the table if it does not exist.
     *
     * @param dataSource data source providing session database connections
     * @param table table name; {@code null} or blank selects {@link #DEFAULT_TABLE}
     */
    public JdbcCicsSessionStore(DataSource dataSource, String table) {
        this(dataSource, table, true);
    }

    /**
     * Creates a store using the given table.
     *
     * @param dataSource data source providing session database connections
     * @param table table name; {@code null} or blank selects {@link #DEFAULT_TABLE}.
     *     Only letters, digits and underscores are allowed
     * @param createTable whether to execute {@code CREATE TABLE IF NOT EXISTS} for the table
     * @throws IllegalArgumentException if the table name is invalid
     * @throws IllegalStateException if the table cannot be created
     */
    public JdbcCicsSessionStore(
            DataSource dataSource, String table, boolean createTable) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.table = validateTable(table);
        if (createTable) {
            createTable();
        }
    }

    @Override
    public CicsSession get(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return new CicsSession();
        }
        String sql = "SELECT STATE FROM " + table
                + " WHERE SESSION_ID = ?";
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, sessionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return new CicsSession();
                }
                byte[] state = resultSet.getBytes(1);
                return state == null || state.length == 0
                        ? new CicsSession() : CicsSession.decode(state);
            }
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "Cannot load CICS session: " + sessionId, e);
        }
    }

    @Override
    public void save(String sessionId, CicsSession session) {
        if (sessionId == null || sessionId.isBlank() || session == null) {
            return;
        }
        byte[] state = session.encode();
        try (Connection connection = dataSource.getConnection()) {
            if (update(connection, sessionId, state) == 0) {
                try {
                    insert(connection, sessionId, state);
                } catch (SQLIntegrityConstraintViolationException e) {
                    if (update(connection, sessionId, state) == 0) {
                        throw e;
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "Cannot save CICS session: " + sessionId, e);
        }
    }

    private void createTable() {
        String sql = "CREATE TABLE IF NOT EXISTS " + table
                + " (SESSION_ID VARCHAR(128) PRIMARY KEY,"
                + " STATE BLOB NOT NULL,"
                + " UPDATED_AT TIMESTAMP NOT NULL)";
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(
                    "Cannot create CICS session table: " + table, e);
        }
    }

    private int update(
            Connection connection, String sessionId, byte[] state)
            throws SQLException {
        String sql = "UPDATE " + table
                + " SET STATE = ?, UPDATED_AT = CURRENT_TIMESTAMP"
                + " WHERE SESSION_ID = ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setBytes(1, state);
            statement.setString(2, sessionId);
            return statement.executeUpdate();
        }
    }

    private void insert(
            Connection connection, String sessionId, byte[] state)
            throws SQLException {
        String sql = "INSERT INTO " + table
                + " (SESSION_ID, STATE, UPDATED_AT)"
                + " VALUES (?, ?, CURRENT_TIMESTAMP)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, sessionId);
            statement.setBytes(2, state);
            statement.executeUpdate();
        }
    }

    private static String validateTable(String table) {
        String value = table == null || table.isBlank()
                ? DEFAULT_TABLE : table.trim();
        if (!value.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException(
                    "Invalid CICS session table name: " + table);
        }
        return value;
    }
}
