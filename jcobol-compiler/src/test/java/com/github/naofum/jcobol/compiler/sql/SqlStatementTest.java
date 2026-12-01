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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SqlStatementTest {

    @Test
    void extractsSelectTargetsAndParameters() {
        SqlStatement statement = SqlStatement.parse("""
                SELECT NAME, AMT
                INTO :WS-NAME, :WS-AMT:WS-IND
                FROM TEST
                WHERE ID = :WS-ID AND NOTE = 'A:B'
                """);

        assertThat(statement.kind()).isEqualTo(SqlStatement.Kind.SELECT);
        assertThat(statement.sql()).doesNotContainIgnoringCase("INTO");
        assertThat(statement.sql()).contains("ID = ?");
        assertThat(statement.sql()).contains("NOTE = 'A:B'");
        assertThat(statement.parameters())
                .extracting(SqlStatement.HostVariable::name)
                .containsExactly("WS-ID");
        assertThat(statement.targets())
                .extracting(SqlStatement.HostVariable::name)
                .containsExactly("WS-NAME", "WS-AMT");
        assertThat(statement.targets().get(1).indicator()).isEqualTo("WS-IND");
    }

    @Test
    void replacesHostVariablesInDml() {
        SqlStatement statement = SqlStatement.parse("""
                INSERT INTO TEST (ID, NAME)
                VALUES (:WS-ID, :WS-NAME:WS-IND)
                """);

        assertThat(statement.kind()).isEqualTo(SqlStatement.Kind.INSERT);
        assertThat(statement.sql()).contains("VALUES (?, ?)");
        assertThat(statement.parameters()).hasSize(2);
        assertThat(statement.parameters().get(1).indicator()).isEqualTo("WS-IND");
    }

    @Test
    void recognizesTransactionStatements() {
        assertThat(SqlStatement.parse("COMMIT").kind())
                .isEqualTo(SqlStatement.Kind.COMMIT);
        assertThat(SqlStatement.parse("ROLLBACK WORK").kind())
                .isEqualTo(SqlStatement.Kind.ROLLBACK);
    }

    @Test
    void parsesCursorAndDynamicSqlCommands() {
        SqlStatement declare = SqlStatement.parse(
                "DECLARE C1 CURSOR FOR SELECT ID FROM T WHERE X = :WS-X");
        assertThat(declare.kind()).isEqualTo(SqlStatement.Kind.CURSOR_DECLARE);
        assertThat(declare.name()).isEqualTo("C1");
        assertThat(declare.sql()).contains("X = ?");
        assertThat(declare.parameters()).hasSize(1);

        SqlStatement open = SqlStatement.parse("OPEN C1 USING :WS-X");
        assertThat(open.kind()).isEqualTo(SqlStatement.Kind.CURSOR_OPEN);
        assertThat(open.name()).isEqualTo("C1");
        assertThat(open.parameters()).hasSize(1);

        SqlStatement fetch = SqlStatement.parse("FETCH C1 INTO :WS-ID");
        assertThat(fetch.kind()).isEqualTo(SqlStatement.Kind.FETCH);
        assertThat(fetch.targets()).hasSize(1);

        assertThat(SqlStatement.parse("CLOSE C1").kind())
                .isEqualTo(SqlStatement.Kind.CURSOR_CLOSE);
        assertThat(SqlStatement.parse("PREPARE S1 FROM :WS-SQL").kind())
                .isEqualTo(SqlStatement.Kind.PREPARE);
        assertThat(SqlStatement.parse("EXECUTE S1 USING :WS-ID").kind())
                .isEqualTo(SqlStatement.Kind.EXECUTE);
        assertThat(SqlStatement.parse("EXECUTE IMMEDIATE :WS-SQL").kind())
                .isEqualTo(SqlStatement.Kind.EXECUTE_IMMEDIATE);
    }

    @Test
    void parsesQualifiedHostVariables() {
        SqlStatement statement = SqlStatement.parse("""
                SELECT NAME INTO :WS-Q-NAME OF WS-GROUP
                FROM T WHERE ID = :WS-Q-ID IN WS-GROUP
                """);
        assertThat(statement.targets().get(0).unqualifiedName())
                .isEqualTo("WS-Q-NAME");
        assertThat(statement.targets().get(0).qualifiers())
                .containsExactly("WS-GROUP");
        assertThat(statement.parameters().get(0).unqualifiedName())
                .isEqualTo("WS-Q-ID");
        assertThat(statement.parameters().get(0).qualifiers())
                .containsExactly("WS-GROUP");
    }

    @Test
    void parsesSetAssignments() {
        SqlStatement statement = SqlStatement.parse(
                "SET :WS-TODAY = CURRENT DATE");
        assertThat(statement.kind()).isEqualTo(SqlStatement.Kind.SET);
        assertThat(statement.sql()).isEqualTo("CURRENT_DATE");
        assertThat(statement.targets()).hasSize(1);
        assertThat(statement.targets().get(0).name()).isEqualTo("WS-TODAY");
        assertThat(statement.parameters()).isEmpty();

        SqlStatement parameter = SqlStatement.parse(
                "SET :WS-A = :WS-B + 1");
        assertThat(parameter.sql()).isEqualTo("? + 1");
        assertThat(parameter.parameters()).hasSize(1);
        assertThat(parameter.parameters().get(0).name()).isEqualTo("WS-B");

        SqlStatement literal = SqlStatement.parse(
                "SET :WS-TEXT = 'CURRENT DATE'");
        assertThat(literal.sql()).isEqualTo("'CURRENT DATE'");

        assertThat(SqlStatement.parse("SET :WS-USER = USER").sql())
                .isEqualTo("CURRENT_USER");
    }

    @Test
    void detectsUpdatesWithoutWhere() {
        assertThat(SqlStatement.parse("UPDATE T SET X = 1")
                .updatesWithoutWhere()).isTrue();
        assertThat(SqlStatement.parse("DELETE FROM T")
                .updatesWithoutWhere()).isTrue();
        assertThat(SqlStatement.parse("DELETE FROM T WHERE ID = 1")
                .updatesWithoutWhere()).isFalse();
        assertThat(SqlStatement.parse("UPDATE T SET X = 'WHERE'")
                .updatesWithoutWhere()).isTrue();
        assertThat(SqlStatement.parse("DELETE FROM T -- WHERE\n")
                .updatesWithoutWhere()).isTrue();
    }

    @Test
    void parsesDeclareSectionAndFromlessSelect() {
        assertThat(SqlStatement.parse("BEGIN DECLARE SECTION").kind())
                .isEqualTo(SqlStatement.Kind.DECLARE_SECTION);
        assertThat(SqlStatement.parse("END DECLARE SECTION").kind())
                .isEqualTo(SqlStatement.Kind.DECLARE_SECTION);

        SqlStatement statement = SqlStatement.parse(
                "SELECT 42 INTO :WS-VALUE");
        assertThat(statement.kind()).isEqualTo(SqlStatement.Kind.SELECT);
        assertThat(statement.sql()).isEqualTo("SELECT 42");
        assertThat(statement.targets()).hasSize(1);
    }

    @Test
    void parsesLiteralDynamicSqlSources() {
        SqlStatement prepare = SqlStatement.parse(
                "PREPARE S1 FROM 'SELECT 42'");
        assertThat(prepare.kind()).isEqualTo(SqlStatement.Kind.PREPARE);
        assertThat(prepare.sql()).isEqualTo("SELECT 42");
        assertThat(prepare.parameters()).isEmpty();

        SqlStatement immediate = SqlStatement.parse(
                "EXECUTE IMMEDIATE 'CREATE TABLE T (ID INT)'");
        assertThat(immediate.kind())
                .isEqualTo(SqlStatement.Kind.EXECUTE_IMMEDIATE);
        assertThat(immediate.sql()).isEqualTo("CREATE TABLE T (ID INT)");
        assertThat(immediate.parameters()).isEmpty();
    }

    @Test
    void parsesDynamicCursorAndExecuteInto() {
        SqlStatement declaration = SqlStatement.parse("DECLARE C3 CURSOR FOR S3");
        assertThat(declaration.kind())
                .isEqualTo(SqlStatement.Kind.CURSOR_DECLARE);
        assertThat(declaration.name()).isEqualTo("C3");
        assertThat(declaration.dynamicCursor()).isTrue();
        assertThat(declaration.referencedStatement()).isEqualTo("S3");

        SqlStatement execute = SqlStatement.parse(
                "EXECUTE S1 INTO :WS-NAME USING :WS-ID");
        assertThat(execute.targets()).hasSize(1);
        assertThat(execute.targets().get(0).name()).isEqualTo("WS-NAME");
        assertThat(execute.parameters()).hasSize(1);
        assertThat(execute.parameters().get(0).name()).isEqualTo("WS-ID");

        SqlStatement reversed = SqlStatement.parse(
                "EXECUTE S1 USING :WS-ID INTO :WS-NAME");
        assertThat(reversed.targets()).hasSize(1);
        assertThat(reversed.parameters()).hasSize(1);
    }

    @Test
    void parsesHostVariableSubscripts() {
        SqlStatement statement = SqlStatement.parse("""
                SELECT NAME INTO :WS-NAME(WS-I + 1)
                FROM T WHERE ID = :WS-ID(2)
                """);
        assertThat(statement.targets().get(0).subscript()).isEqualTo("WS-I + 1");
        assertThat(statement.targets().get(0).hasSubscript()).isTrue();
        assertThat(statement.parameters().get(0).subscript()).isEqualTo("2");
        assertThat(statement.parameters().get(0).hasSubscript()).isTrue();
    }

    @Test
    void parsesSqlHostExpressions() {
        List<SqlHostExpression.Expression> expressions =
                SqlHostExpression.parse("WS-I + 1, 2 * WS-J - 3");
        assertThat(expressions).hasSize(2);
        assertThat(expressions.get(0))
                .isEqualTo(new SqlHostExpression.Binary(
                        '+',
                        new SqlHostExpression.Field("WS-I", List.of()),
                        new SqlHostExpression.Literal(1)));
        assertThat(expressions.get(1))
                .isEqualTo(new SqlHostExpression.Binary(
                        '-',
                        new SqlHostExpression.Binary(
                                '*',
                                new SqlHostExpression.Literal(2),
                                new SqlHostExpression.Field("WS-J", List.of())),
                        new SqlHostExpression.Literal(3)));
    }

    @Test
    void parsesWheneverPolicies() {
        SqlWhenever policy = SqlWhenever.parse(
                "WHENEVER SQLERROR GOTO SQL-ERROR", SqlWhenever.NONE);
        assertThat(policy.error().kind())
                .isEqualTo(SqlWhenever.WheneverAction.Kind.GOTO);
        assertThat(policy.error().target()).isEqualTo("SQL-ERROR");

        policy = SqlWhenever.parse(
                "WHENEVER NOT FOUND CONTINUE", policy);
        assertThat(policy.notFound().kind())
                .isEqualTo(SqlWhenever.WheneverAction.Kind.CONTINUE);

        policy = SqlWhenever.parse(
                "WHENEVER SQLWARNING STOP", policy);
        assertThat(policy.warning().kind())
                .isEqualTo(SqlWhenever.WheneverAction.Kind.STOP);
    }
}
