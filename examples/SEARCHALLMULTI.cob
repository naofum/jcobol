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
PROGRAM-ID. SEARCHALLMULTI.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TABLE.
   05 WS-ENTRY OCCURS 4 TIMES
      ASCENDING KEY IS WS-K1 WS-K2
      INDEXED BY WS-IX.
      10 WS-K1 PIC X.
      10 WS-K2 PIC 9.
      10 WS-DATA PIC X(2).
PROCEDURE DIVISION.
MAIN.
    MOVE "A" TO WS-K1(1).
    MOVE 2 TO WS-K2(1).
    MOVE "R1" TO WS-DATA(1).
    MOVE "A" TO WS-K1(2).
    MOVE 5 TO WS-K2(2).
    MOVE "R2" TO WS-DATA(2).
    MOVE "B" TO WS-K1(3).
    MOVE 1 TO WS-K2(3).
    MOVE "R3" TO WS-DATA(3).
    MOVE "B" TO WS-K1(4).
    MOVE 4 TO WS-K2(4).
    MOVE "R4" TO WS-DATA(4).
    SEARCH ALL WS-ENTRY
        AT END DISPLAY "NF1"
        WHEN WS-K1(WS-IX) = "B" AND WS-K2(WS-IX) = 1
            DISPLAY "F1" WS-DATA(WS-IX) "AT" WS-IX
    END-SEARCH.
    SEARCH ALL WS-ENTRY
        AT END DISPLAY "NF2"
        WHEN 5 = WS-K2(WS-IX) AND "A" = WS-K1(WS-IX)
            DISPLAY "F2" WS-DATA(WS-IX) "AT" WS-IX
    END-SEARCH.
    SEARCH ALL WS-ENTRY
        AT END DISPLAY "NF3"
        WHEN WS-K1(WS-IX) = "A" AND WS-K2(WS-IX) = 4
            DISPLAY "F3" WS-DATA(WS-IX) "AT" WS-IX
    END-SEARCH.
    STOP RUN.
