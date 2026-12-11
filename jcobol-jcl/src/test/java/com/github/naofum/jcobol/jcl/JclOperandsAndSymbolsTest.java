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
package com.github.naofum.jcobol.jcl;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class JclOperandsAndSymbolsTest {

    @Test
    void parsesPositionalAndKeywordParameters() {
        JclOperands operands = JclOperands.parse(
                "(ACCT,1),'A=B, C',DSN=A.B(+1),DCB=(RECFM=FB,LRECL=80),PARM='X,Y'");

        assertThat(operands.positional()).containsExactly("(ACCT,1)", "'A=B, C'");
        assertThat(operands.value("DSN")).hasValue("A.B(+1)");
        assertThat(operands.value("DCB")).hasValue("(RECFM=FB,LRECL=80)");
        assertThat(operands.value("PARM")).hasValue("'X,Y'");
        assertThat(JclOperands.subparameters("(RECFM=FB,(1,2),'A,B')"))
                .containsExactly("RECFM=FB", "(1,2)", "'A,B'");
        assertThat(JclOperands.subparameters("SHR")).containsExactly("SHR");
        assertThat(JclOperands.unquote("'IT''S'")).isEqualTo("IT'S");
    }

    @Test
    void editsParameters() {
        JclOperands operands = JclOperands.parse("DSN=A,DISP=SHR,UNIT=SYSDA");

        assertThat(operands.with("DISP", "OLD").without("UNIT").toText())
                .isEqualTo("DSN=A,DISP=OLD");
        assertThat(operands.withPositional(java.util.List.of("DUMMY")).toText())
                .isEqualTo("DUMMY,DSN=A,DISP=SHR,UNIT=SYSDA");
    }

    @Test
    void substitutesSymbolicParameters() {
        JclSymbols.Result result = JclSymbols.substitute(
                "DSN=&HLQ..DATA,UNIT=&UNIT,PARM='&HLQ',SPACE=&&TEMP,X=&NONE",
                Map.of("HLQ", "MY", "UNIT", "SYSDA"));

        assertThat(result.text())
                .isEqualTo("DSN=MY.DATA,UNIT=SYSDA,PARM='MY',SPACE=&&TEMP,X=&NONE");
        assertThat(result.used()).containsExactlyInAnyOrder("HLQ", "UNIT");
        assertThat(JclSymbols.references("A&B,&&C,'&D',&E.F")).containsExactly("B", "D", "E");
    }

    @Test
    void substitutesNullValues() {
        JclSymbols.Result result = JclSymbols.substitute(
                "SPACE=(TRK,(1,&SEC)),DCB=&DCB", Map.of("SEC", "", "DCB", ""));

        assertThat(result.text()).isEqualTo("SPACE=(TRK,(1,)),DCB=");
    }
}
