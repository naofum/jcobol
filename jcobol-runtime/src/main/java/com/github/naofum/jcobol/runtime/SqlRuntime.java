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

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * JDBC bridge for embedded SQL (SQL-A through SQL-F).
 *
 * <p>The connection is configured with {@link #configure} or the environment variables
 * {@code COB_SQL_URL}, {@code COB_SQL_USER}, {@code COB_SQL_PASSWORD}, and
 * {@code COB_SQL_DRIVER}. System properties with the same names in lower case
 * ({@code cobol.sql.url} etc.) also work. {@link #configureDialect} selects
 * DB2 / Oracle SQLCODE mapping; when omitted it is inferred from the JDBC URL.</p>
 *
 * <p>CICS requests use a request-scoped connection started by
 * {@link #beginRequest()} and finished by {@link #endRequest(boolean)}. Finished
 * request connections are returned to an idle pool configured by
 * {@link #configurePool(int)}. Outside a request scope the shared connection is
 * used, preserving CLI / batch behavior.</p>
 */
public final class SqlRuntime {

    private static volatile String url;
    private static volatile String user;
    private static volatile String password;
    private static volatile String driver;
    private static volatile Boolean autoCommit;
    private static volatile Dialect dialect;
    private static volatile Connection connection;
    private static final ThreadLocal<RequestState> REQUEST =
            new ThreadLocal<>();
    private static final ConcurrentLinkedQueue<Connection> POOL =
            new ConcurrentLinkedQueue<>();
    private static volatile int poolSize = 5;

    private SqlRuntime() {
    }

    private static final class RequestState {
        private Connection connection;
    }

    /** SQLCODE mapping used for JDBC errors. */
    public enum Dialect {
        GENERIC,
        DB2,
        ORACLE,
        H2;

        public static Dialect fromName(String name) {
            if (name == null || name.isBlank()
                    || name.equalsIgnoreCase("auto")) {
                return null;
            }
            return switch (name.trim().toLowerCase(Locale.ROOT)) {
                case "db2" -> DB2;
                case "oracle" -> ORACLE;
                case "h2" -> H2;
                case "generic" -> GENERIC;
                default -> throw new IllegalArgumentException(
                        "Unknown SQL dialect: " + name);
            };
        }
    }

    public record Result(
            int sqlCode,
            String sqlState,
            String message,
            int updateCount,
            List<Object[]> rows,
            List<boolean[]> nulls,
            long generatedKey) {

        public Result(
                int sqlCode,
                String sqlState,
                String message,
                int updateCount,
                List<Object[]> rows,
                List<boolean[]> nulls) {
            this(sqlCode, sqlState, message, updateCount, rows, nulls, 0);
        }

        public Result {
            sqlState = sqlState == null ? "HY000" : sqlState;
            message = message == null ? "" : message;
            rows = List.copyOf(rows);
            nulls = List.copyOf(nulls);
        }

        public boolean hasRow() {
            return !rows.isEmpty();
        }

        public Object[] firstRow() {
            return rows.isEmpty() ? new Object[0] : rows.get(0);
        }

        public boolean[] firstNulls() {
            return nulls.isEmpty() ? new boolean[0] : nulls.get(0);
        }
    }

    /** Cursor state owned by one generated COBOL program. */
    public static final class Cursor {

        private PreparedStatement statement;
        private ResultSet resultSet;

        public Result open(String sql, Object[] parameters) {
            closeResources();
            try {
                statement = prepare(sql, parameters, true);
                resultSet = statement.executeQuery();
                return ok(0);
            } catch (SQLException e) {
                closeResources();
                return error(e);
            }
        }

        public Result fetch() {
            if (resultSet == null) {
                return new Result(-1, "HY000",
                        "Cursor is not open", 0, List.of(), List.of());
            }
            try {
                if (!resultSet.next()) {
                    return new Result(100, "02000", "", 0, List.of(), List.of());
                }
                return readCurrentRow(resultSet);
            } catch (SQLException e) {
                return error(e);
            }
        }

        /** Opens the cursor from a prepared dynamic statement. */
        public Result openDynamic(Dynamic dynamic, Object[] parameters) {
            if (dynamic == null || !dynamic.isPrepared()) {
                closeResources();
                return new Result(-1, "HY000",
                        "Statement is not prepared", 0, List.of(), List.of());
            }
            return open(dynamic.sql(), parameters);
        }

        public Result close() {
            closeResources();
            return ok(0);
        }

        private void closeResources() {
            if (resultSet != null) {
                try {
                    resultSet.close();
                } catch (SQLException ignored) {
                    // best effort
                }
                resultSet = null;
            }
            if (statement != null) {
                try {
                    statement.close();
                } catch (SQLException ignored) {
                    // best effort
                }
                statement = null;
            }
        }
    }

    /** Prepared dynamic SQL statement owned by one generated COBOL program. */
    public static final class Dynamic {

        private String sql;

        public Result prepare(String sqlText) {
            sql = sqlText;
            return ok(0);
        }

        public boolean isPrepared() {
            return sql != null;
        }

        public String sql() {
            return sql;
        }

        /** True when the prepared statement is UPDATE / DELETE without WHERE. */
        public boolean updatesWithoutWhere() {
            return sql != null && SqlRuntime.updatesWithoutWhere(sql);
        }

        public Result execute(Object[] parameters) {
            if (sql == null) {
                return new Result(-1, "HY000",
                        "Statement is not prepared", 0, List.of(), List.of());
            }
            try {
                boolean generatedKeys = SqlRuntime.startsWithKeyword(sql, "INSERT");
                try (PreparedStatement statement = SqlRuntime.prepare(
                        sql, parameters, false, generatedKeys)) {
                    if (statement.execute()) {
                        try (ResultSet resultSet = statement.getResultSet()) {
                            if (!resultSet.next()) {
                                return new Result(
                                        100, "02000", "", 0,
                                        List.of(), List.of());
                            }
                            return readCurrentRow(resultSet);
                        }
                    }
                    return ok(statement.getUpdateCount(),
                            generatedKeys ? generatedKey(statement) : 0);
                }
            } catch (SQLException e) {
                return error(e);
            }
        }
    }

    public static synchronized void configure(
            String jdbcUrl, String userName, String passWord) {
        configure(jdbcUrl, userName, passWord, null, null);
    }

    public static synchronized void configure(
            String jdbcUrl,
            String userName,
            String passWord,
            String driverClass,
            Boolean autoCommitEnabled) {
        closeConnection();
        closeRequestConnection();
        closePool();
        url = jdbcUrl;
        user = userName;
        password = passWord;
        driver = driverClass;
        autoCommit = autoCommitEnabled;
    }

    /** Sets the maximum number of idle request connections kept in the pool. */
    public static synchronized void configurePool(int maxIdle) {
        poolSize = Math.max(0, maxIdle);
        trimPool();
    }

    /** Starts a request-scoped SQL connection (created lazily on first SQL use). */
    public static void beginRequest() {
        if (REQUEST.get() != null) {
            throw new IllegalStateException(
                    "A SQL request scope is already active");
        }
        REQUEST.set(new RequestState());
    }

    /**
     * Ends the current request scope, committing or rolling back the connection
     * according to the configured auto-commit mode, and closes it.
     */
    public static void endRequest(boolean commit) {
        RequestState state = REQUEST.get();
        if (state == null) {
            return;
        }
        REQUEST.remove();
        Connection requestConnection = state.connection;
        if (requestConnection == null) {
            return;
        }
        boolean reusable = true;
        try {
            if (!requestConnection.getAutoCommit()) {
                if (commit) {
                    requestConnection.commit();
                } else {
                    requestConnection.rollback();
                }
            }
        } catch (SQLException e) {
            reusable = false;
        }
        if (reusable) {
            release(requestConnection);
        } else {
            close(requestConnection);
        }
    }

    /** Selects SQLCODE mapping; {@code null} or {@code auto} infers from the URL. */
    public static synchronized void configureDialect(String name) {
        dialect = Dialect.fromName(name);
    }

    public static synchronized void reset() {
        closeConnection();
        closeRequestConnection();
        closePool();
        REQUEST.remove();
        url = null;
        user = null;
        password = null;
        driver = null;
        autoCommit = null;
        dialect = null;
        poolSize = 5;
    }

    public static Result update(String sql, Object[] parameters) {
        try {
            boolean generatedKeys = startsWithKeyword(sql, "INSERT");
            try (PreparedStatement statement =
                         prepare(sql, parameters, false, generatedKeys)) {
                int count = statement.executeUpdate();
                return ok(count, generatedKeys
                        ? generatedKey(statement) : 0);
            }
        } catch (SQLException e) {
            return error(e);
        }
    }

    public static Result query(String sql, Object[] parameters) {
        try {
            try (PreparedStatement statement = prepare(sql, parameters, true);
                    ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return new Result(100, "02000", "", 0, List.of(), List.of());
                }
                int columns = resultSet.getMetaData().getColumnCount();
                Object[] row = new Object[columns];
                boolean[] nulls = new boolean[columns];
                for (int index = 0; index < columns; index++) {
                    row[index] = resultSet.getObject(index + 1);
                    nulls[index] = resultSet.wasNull();
                }
                return new Result(
                        0, "00000", "", 0,
                        List.<Object[]>of(row), List.<boolean[]>of(nulls));
            }
        } catch (SQLException e) {
            return error(e);
        }
    }

    public static Result commit() {
        try {
            connection().commit();
            return new Result(0, "00000", "", 0, List.of(), List.of());
        } catch (SQLException e) {
            return error(e);
        }
    }

    public static Result executeImmediate(String sql) {
        Dynamic dynamic = new Dynamic();
        Result prepared = dynamic.prepare(sql);
        return prepared.sqlCode() == 0
                ? dynamic.execute(new Object[0]) : prepared;
    }

    private static Result readCurrentRow(ResultSet resultSet) throws SQLException {
        int columns = resultSet.getMetaData().getColumnCount();
        Object[] row = new Object[columns];
        boolean[] nulls = new boolean[columns];
        for (int index = 0; index < columns; index++) {
            row[index] = resultSet.getObject(index + 1);
            nulls[index] = resultSet.wasNull();
        }
        return new Result(0, "00000", "", 0,
                List.<Object[]>of(row), List.<boolean[]>of(nulls));
    }

    private static Result ok(int updateCount) {
        return new Result(0, "00000", "", updateCount, List.of(), List.of());
    }

    private static Result ok(int updateCount, long generatedKey) {
        return new Result(
                0, "00000", "", updateCount, List.of(), List.of(),
                generatedKey);
    }

    private static long generatedKey(PreparedStatement statement)
            throws SQLException {
        try (ResultSet keys = statement.getGeneratedKeys()) {
            if (keys == null || !keys.next()) {
                return 0;
            }
            Object key = keys.getObject(1);
            if (key instanceof Number number) {
                return number.longValue();
            }
            if (key == null) {
                return 0;
            }
            try {
                return Long.parseLong(key.toString());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }

    private static boolean startsWithKeyword(String sql, String keyword) {
        int index = 0;
        while (true) {
            while (index < sql.length()
                    && Character.isWhitespace(sql.charAt(index))) {
                index++;
            }
            if (sql.startsWith("--", index)) {
                int newline = sql.indexOf('\n', index);
                index = newline < 0 ? sql.length() : newline + 1;
            } else if (sql.startsWith("/*", index)) {
                int end = sql.indexOf("*/", index + 2);
                index = end < 0 ? sql.length() : end + 2;
            } else {
                break;
            }
        }
        if (!sql.regionMatches(true, index, keyword, 0, keyword.length())) {
            return false;
        }
        int end = index + keyword.length();
        return end >= sql.length()
                || !isSqlWordCharacter(sql.charAt(end));
    }

    public static Result rollback() {
        try {
            connection().rollback();
            return new Result(0, "00000", "", 0, List.of(), List.of());
        } catch (SQLException e) {
            return error(e);
        }
    }

    /** Returns null when the SQL indicator is negative. */
    public static Object parameter(long indicator, Object value) {
        return indicator < 0 ? null : value;
    }

    private static PreparedStatement prepare(
            String sql, Object[] parameters, boolean query) throws SQLException {
        return prepare(sql, parameters, query, false);
    }

    private static PreparedStatement prepare(
            String sql,
            Object[] parameters,
            boolean query,
            boolean generatedKeys) throws SQLException {
        PreparedStatement statement = generatedKeys
                ? connection().prepareStatement(
                        sql, java.sql.Statement.RETURN_GENERATED_KEYS)
                : connection().prepareStatement(sql);
        if (parameters != null) {
            for (int index = 0; index < parameters.length; index++) {
                Object value = parameters[index];
                if (value == null) {
                    statement.setNull(index + 1, Types.NULL);
                } else if (value instanceof BigDecimal decimal) {
                    statement.setBigDecimal(index + 1, decimal);
                } else if (value instanceof Byte byteValue) {
                    statement.setByte(index + 1, byteValue);
                } else if (value instanceof Short shortValue) {
                    statement.setShort(index + 1, shortValue);
                } else if (value instanceof Integer integer) {
                    statement.setInt(index + 1, integer);
                } else if (value instanceof Long longValue) {
                    statement.setLong(index + 1, longValue);
                } else if (value instanceof byte[] bytes) {
                    statement.setBytes(index + 1, bytes);
                } else {
                    statement.setString(index + 1, value.toString());
                }
            }
        }
        return statement;
    }

    private static Connection connection() throws SQLException {
        RequestState state = REQUEST.get();
        if (state != null) {
            if (state.connection == null || state.connection.isClosed()) {
                state.connection = borrow();
            }
            return state.connection;
        }
        if (connection != null && !connection.isClosed()) {
            return connection;
        }
        connection = openConnection();
        return connection;
    }

    private static Connection borrow() throws SQLException {
        while (true) {
            Connection pooled = POOL.poll();
            if (pooled == null) {
                return openConnection();
            }
            try {
                if (!pooled.isClosed() && pooled.isValid(1)) {
                    return pooled;
                }
            } catch (SQLException ignored) {
                // Discard broken connections.
            }
            close(pooled);
        }
    }

    private static void release(Connection value) {
        if (value == null) {
            return;
        }
        try {
            if (value.isClosed() || !value.isValid(1)) {
                close(value);
                return;
            }
        } catch (SQLException e) {
            close(value);
            return;
        }
        if (poolSize <= 0 || POOL.size() >= poolSize) {
            close(value);
        } else {
            POOL.offer(value);
        }
    }

    private static Connection openConnection() throws SQLException {
        String jdbcUrl = first(url, "cobol.sql.url", "COB_SQL_URL");
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new SQLException(
                    "SQL connection is not configured (set COB_SQL_URL)");
        }
        String driverClass = first(driver, "cobol.sql.driver", "COB_SQL_DRIVER");
        if (driverClass != null && !driverClass.isBlank()) {
            try {
                Class.forName(driverClass);
            } catch (ClassNotFoundException e) {
                throw new SQLException(
                        "JDBC driver not found: " + driverClass, e);
            }
        }
        Connection created = DriverManager.getConnection(
                jdbcUrl,
                first(user, "cobol.sql.user", "COB_SQL_USER"),
                first(password, "cobol.sql.password", "COB_SQL_PASSWORD"));
        boolean auto = autoCommit == null || autoCommit;
        created.setAutoCommit(auto);
        return created;
    }

    private static String first(String configured, String property, String env) {
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        String value = System.getProperty(property);
        if (value != null && !value.isBlank()) {
            return value;
        }
        return System.getenv(env);
    }

    /**
     * SQLCODE result for a fetched value that cannot be stored in its host variable
     * (SQLSTATE 22021, character not in repertoire).
     */
    public static Result conversionError(RuntimeException exception) {
        int sqlCode = effectiveDialect() == Dialect.ORACLE ? -12704 : -330;
        return new Result(
                sqlCode,
                "22021",
                exception.getMessage(),
                0,
                List.of(),
                List.of());
    }

    private static Result error(SQLException exception) {
        String state = exception.getSQLState();
        int code = mappedCode(state, effectiveDialect());
        if (code == 0) {
            code = exception.getErrorCode();
        }
        int sqlCode = code == 0 ? -1 : -Math.abs(code);
        return new Result(
                sqlCode,
                state,
                exception.getMessage(),
                0,
                List.of(),
                List.of());
    }

    private static boolean updatesWithoutWhere(String sql) {
        int index = 0;
        while (index < sql.length() && Character.isWhitespace(sql.charAt(index))) {
            index++;
        }
        int start = index;
        while (index < sql.length() && Character.isLetter(sql.charAt(index))) {
            index++;
        }
        String first = sql.substring(start, index);
        if (!first.equalsIgnoreCase("UPDATE")
                && !first.equalsIgnoreCase("DELETE")) {
            return false;
        }
        return !containsKeyword(sql, "WHERE");
    }

    private static boolean containsKeyword(String text, String keyword) {
        char quote = 0;
        boolean lineComment = false;
        boolean blockComment = false;
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            char next = index + 1 < text.length()
                    ? text.charAt(index + 1) : 0;
            if (lineComment) {
                if (character == '\n') {
                    lineComment = false;
                }
                continue;
            }
            if (blockComment) {
                if (character == '*' && next == '/') {
                    index++;
                    blockComment = false;
                }
                continue;
            }
            if (quote != 0) {
                if (character == quote) {
                    if (next == quote) {
                        index++;
                    } else {
                        quote = 0;
                    }
                }
                continue;
            }
            if (character == '\'' || character == '"') {
                quote = character;
                continue;
            }
            if (character == '-' && next == '-') {
                index++;
                lineComment = true;
                continue;
            }
            if (character == '/' && next == '*') {
                index++;
                blockComment = true;
                continue;
            }
            if (Character.isLetter(character) || character == '_') {
                int start = index;
                while (index < text.length()
                        && isSqlWordCharacter(text.charAt(index))) {
                    index++;
                }
                if (text.substring(start, index).equalsIgnoreCase(keyword)) {
                    return true;
                }
                index--;
            }
        }
        return false;
    }

    private static boolean isSqlWordCharacter(char character) {
        return Character.isLetterOrDigit(character)
                || character == '_' || character == '$'
                || character == '#' || character == '@';
    }

    private static Dialect effectiveDialect() {
        if (dialect != null) {
            return dialect;
        }
        String jdbcUrl = first(url, "cobol.sql.url", "COB_SQL_URL");
        if (jdbcUrl == null) {
            return Dialect.GENERIC;
        }
        String lower = jdbcUrl.toLowerCase(Locale.ROOT);
        if (lower.contains(":db2:")) {
            return Dialect.DB2;
        }
        if (lower.contains(":oracle:")) {
            return Dialect.ORACLE;
        }
        if (lower.contains(":h2:")) {
            return Dialect.H2;
        }
        return Dialect.GENERIC;
    }

    private static int mappedCode(String state, Dialect dialect) {
        if (state == null) {
            return 0;
        }
        if (dialect == Dialect.DB2) {
            return switch (state) {
                case "23505" -> -803;
                case "23503" -> -530;
                case "23502" -> -407;
                case "42S02" -> -204;
                case "42703" -> -206;
                case "22001" -> -302;
                case "40001" -> -911;
                default -> 0;
            };
        }
        if (dialect == Dialect.ORACLE) {
            return switch (state) {
                case "23505" -> -1;
                case "23503" -> -2291;
                case "23502" -> -1400;
                case "42S02" -> -942;
                case "42703" -> -904;
                case "22001" -> -12899;
                case "40001" -> -60;
                default -> 0;
            };
        }
        return 0;
    }

    private static void closeConnection() {
        if (connection != null) {
            close(connection);
            connection = null;
        }
    }

    private static void closeRequestConnection() {
        RequestState state = REQUEST.get();
        if (state != null && state.connection != null) {
            close(state.connection);
            state.connection = null;
        }
    }

    private static void closePool() {
        Connection pooled;
        while ((pooled = POOL.poll()) != null) {
            close(pooled);
        }
    }

    private static void trimPool() {
        while (POOL.size() > poolSize) {
            Connection pooled = POOL.poll();
            if (pooled == null) {
                return;
            }
            close(pooled);
        }
    }

    static int idlePoolSize() {
        return POOL.size();
    }

    private static void close(Connection value) {
        try {
            value.close();
        } catch (SQLException ignored) {
            // best effort
        }
    }
}
