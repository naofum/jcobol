*> Copyright 2026 Naofumi Fukue
*> Licensed under the Apache License, Version 2.0 (the "License");
*> you may not use this file except in compliance with the License.
*> You may obtain a copy of the License at
*>
*>     http://www.apache.org/licenses/LICENSE-2.0
*>
*> Unless required by applicable law or agreed to in writing, software
*> distributed under the License is distributed on an "AS IS" BASIS,
*> WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
*> See the License for the specific language governing permissions and
*> limitations under the License.
IDENTIFICATION DIVISION.
PROGRAM-ID. EXITPERF.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-I PIC 9(2).
01 WS-SUM PIC 9(3) VALUE 0.
01 WS-P PIC 9(2) VALUE 0.
01 WS-Q PIC 9(2) VALUE 0.
PROCEDURE DIVISION.
MAIN.
    PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 5
        IF WS-I = 3
            EXIT PERFORM CYCLE
        END-IF
        IF WS-I = 5
            EXIT PERFORM
        END-IF
        ADD WS-I TO WS-SUM
    END-PERFORM.
    DISPLAY "SUM=" WS-SUM.
    PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 3
        PERFORM OUT-PARA
    END-PERFORM.
    DISPLAY "Q=" WS-Q.
    PERFORM VARYING WS-I FROM 1 BY 1 UNTIL WS-I > 5
        ADD 1 TO WS-P
        IF WS-P = 3
            EXIT PERFORM
        END-IF
    END-PERFORM.
    DISPLAY "P=" WS-P.
    STOP RUN.
OUT-PARA.
    ADD 1 TO WS-Q.
    IF WS-I = 2
        EXIT PERFORM CYCLE
    END-IF.
    ADD 10 TO WS-Q.
