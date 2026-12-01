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
package com.github.naofum.jcobol.compiler.cics;

import com.github.naofum.jcobol.compiler.CompilerException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CicsStatementTest {

    @Test
    void parsesWebCommands() {
        CicsStatement receive = CicsStatement.parse(
                "WEB RECEIVE INTO(WS-BODY)");
        assertThat(receive.kind()).isEqualTo(CicsStatement.Kind.WEB_RECEIVE);
        assertThat(receive.target().name()).isEqualTo("WS-BODY");

        CicsStatement send = CicsStatement.parse(
                "WEB SEND FROM(WS-BODY) STATUSCODE(201)");
        assertThat(send.kind()).isEqualTo(CicsStatement.Kind.WEB_SEND);
        assertThat(send.source().name()).isEqualTo("WS-BODY");
        assertThat(send.statusCode().literal()).isTrue();
        assertThat(send.statusCode().text()).isEqualTo("201");

        CicsStatement header = CicsStatement.parse(
                "WEB READ HTTPHEADER('X-Trace') INTO(WS-TRACE)");
        assertThat(header.kind())
                .isEqualTo(CicsStatement.Kind.WEB_READ_HEADER);
        assertThat(header.name().text()).isEqualTo("X-Trace");
        assertThat(header.target().name()).isEqualTo("WS-TRACE");
    }

    @Test
    void parsesContainerCommands() {
        CicsStatement get = CicsStatement.parse(
                "GET CONTAINER('customerId') INTO(WS-ID)");
        assertThat(get.kind()).isEqualTo(CicsStatement.Kind.GET_CONTAINER);
        assertThat(get.name().text()).isEqualTo("customerId");
        assertThat(get.target().name()).isEqualTo("WS-ID");

        CicsStatement put = CicsStatement.parse(
                "PUT CONTAINER('message') FROM(WS-MESSAGE)");
        assertThat(put.kind()).isEqualTo(CicsStatement.Kind.PUT_CONTAINER);
        assertThat(put.source().name()).isEqualTo("WS-MESSAGE");

        CicsStatement delete = CicsStatement.parse(
                "DELETE CONTAINER('message')");
        assertThat(delete.kind())
                .isEqualTo(CicsStatement.Kind.DELETE_CONTAINER);
    }

    @Test
    void parsesReturnAndAssign() {
        CicsStatement ret = CicsStatement.parse(
                "RETURN TRANSID('NEXT') COMMAREA(WS-COMM)");
        assertThat(ret.kind()).isEqualTo(CicsStatement.Kind.RETURN);
        assertThat(ret.name().text()).isEqualTo("NEXT");
        assertThat(ret.commarea().name()).isEqualTo("WS-COMM");

        CicsStatement assign = CicsStatement.parse(
                "ASSIGN USERID(WS-USER)");
        assertThat(assign.kind()).isEqualTo(CicsStatement.Kind.ASSIGN);
        assertThat(assign.name().text()).isEqualTo("USERID");
        assertThat(assign.target().name()).isEqualTo("WS-USER");

        CicsStatement abcode = CicsStatement.parse(
                "ASSIGN ABCODE(WS-CODE)");
        assertThat(abcode.kind()).isEqualTo(CicsStatement.Kind.ASSIGN);
        assertThat(abcode.name().text()).isEqualTo("ABCODE");
        assertThat(abcode.target().name()).isEqualTo("WS-CODE");
    }

    @Test
    void parsesHandleCondition() {
        CicsStatement handle = CicsStatement.parse(
                "HANDLE CONDITION NOTFND(NOT-FOUND) LENGERR(LENGTH-ERROR)");
        assertThat(handle.kind())
                .isEqualTo(CicsStatement.Kind.HANDLE_CONDITION);
        assertThat(handle.conditions())
                .containsEntry("NOTFND", "NOT-FOUND")
                .containsEntry("LENGERR", "LENGTH-ERROR");
    }

    @Test
    void parsesLinkAndXctl() {
        CicsStatement link = CicsStatement.parse(
                "LINK PROGRAM('SUBPROG') COMMAREA(WS-COMM) RESP(WS-RESP)");
        assertThat(link.kind()).isEqualTo(CicsStatement.Kind.LINK);
        assertThat(link.name().literal()).isTrue();
        assertThat(link.name().text()).isEqualTo("SUBPROG");
        assertThat(link.commarea().name()).isEqualTo("WS-COMM");
        assertThat(link.resp().name()).isEqualTo("WS-RESP");

        CicsStatement xctl = CicsStatement.parse(
                "XCTL PROGRAM(WS-PROGRAM) COMMAREA(WS-COMM)");
        assertThat(xctl.kind()).isEqualTo(CicsStatement.Kind.XCTL);
        assertThat(xctl.name().literal()).isFalse();
        assertThat(xctl.name().text()).isEqualTo("WS-PROGRAM");
        assertThat(xctl.commarea().name()).isEqualTo("WS-COMM");
    }

    @Test
    void parsesTemporaryStorageQueues() {
        CicsStatement write = CicsStatement.parse(
                "WRITEQ TS QUEUE('Q1') FROM(WS-ITEM) ITEM(2) NUMITEMS(WS-COUNT)");
        assertThat(write.kind()).isEqualTo(CicsStatement.Kind.WRITEQ_TS);
        assertThat(write.name().text()).isEqualTo("Q1");
        assertThat(write.source().name()).isEqualTo("WS-ITEM");
        assertThat(write.queueOptions().item().text()).isEqualTo("2");
        assertThat(write.queueOptions().item().literal()).isTrue();
        assertThat(write.queueOptions().numItems().name()).isEqualTo("WS-COUNT");
        assertThat(write.queueOptions().rewrite()).isFalse();

        CicsStatement rewrite = CicsStatement.parse(
                "WRITEQ TS QUEUE('Q1') FROM(WS-ITEM) ITEM(1) REWRITE");
        assertThat(rewrite.queueOptions().rewrite()).isTrue();

        CicsStatement read = CicsStatement.parse(
                "READQ TS QUEUE('Q1') INTO(WS-ITEM) NEXT NUMITEMS(WS-COUNT)");
        assertThat(read.kind()).isEqualTo(CicsStatement.Kind.READQ_TS);
        assertThat(read.target().name()).isEqualTo("WS-ITEM");
        assertThat(read.queueOptions().next()).isTrue();
        assertThat(read.queueOptions().numItems().name()).isEqualTo("WS-COUNT");

        CicsStatement delete = CicsStatement.parse(
                "DELETEQ TS QUEUE('Q1')");
        assertThat(delete.kind()).isEqualTo(CicsStatement.Kind.DELETEQ_TS);
        assertThat(delete.name().text()).isEqualTo("Q1");
    }

    @Test
    void parsesHandleAbend() {
        CicsStatement program = CicsStatement.parse(
                "HANDLE ABEND PROGRAM('ABHAND')");
        assertThat(program.kind())
                .isEqualTo(CicsStatement.Kind.HANDLE_ABEND);
        assertThat(program.name().literal()).isTrue();
        assertThat(program.name().text()).isEqualTo("ABHAND");

        CicsStatement cancel = CicsStatement.parse("HANDLE ABEND CANCEL");
        assertThat(cancel.kind())
                .isEqualTo(CicsStatement.Kind.HANDLE_ABEND);
        assertThat(cancel.name()).isNull();
    }

    @Test
    void rejectsUnsupportedCommands() {
        assertThatThrownBy(() -> CicsStatement.parse("SEND MAP('MAP1')"))
                .isInstanceOf(CompilerException.class)
                .hasMessageContaining("Unsupported EXEC CICS command");

        assertThatThrownBy(() -> CicsStatement.parse(
                "GET CONTAINER('x') INTO(WS-X) LENGTH(WS-LEN)"))
                .isInstanceOf(CompilerException.class)
                .hasMessageContaining("Unsupported EXEC CICS option");
    }
}
