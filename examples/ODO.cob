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
PROGRAM-ID. ODO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-COUNT PIC 9(2) VALUE 2.
01 WS-TABLE.
   05 WS-ENTRY OCCURS 1 TO 3 TIMES
      DEPENDING ON WS-COUNT
      ASCENDING KEY IS WS-ENTRY-KEY
      INDEXED BY WS-IX.
      10 WS-ENTRY-KEY PIC X(2).
      10 WS-ENTRY-DATA PIC X(3).
01 WS-TARGET PIC X(2) VALUE "30".
PROCEDURE DIVISION.
MAIN.
    MOVE 3 TO WS-COUNT.
    MOVE "10" TO WS-ENTRY-KEY(1).
    MOVE "20" TO WS-ENTRY-KEY(2).
    MOVE "30" TO WS-ENTRY-KEY(3).
    MOVE "AAA" TO WS-ENTRY-DATA(1).
    MOVE "BBB" TO WS-ENTRY-DATA(2).
    MOVE "CCC" TO WS-ENTRY-DATA(3).
    MOVE 2 TO WS-COUNT.
    SEARCH ALL WS-ENTRY
        AT END DISPLAY "NOT FOUND"
        WHEN WS-ENTRY-KEY(WS-IX) = WS-TARGET
            DISPLAY "FOUND" WS-ENTRY-DATA(WS-IX)
    END-SEARCH.
    MOVE 3 TO WS-COUNT.
    SEARCH ALL WS-ENTRY
        AT END DISPLAY "NOT FOUND"
        WHEN WS-ENTRY-KEY(WS-IX) = WS-TARGET
            DISPLAY "FOUND" WS-ENTRY-DATA(WS-IX) "AT" WS-IX
    END-SEARCH.
    STOP RUN.
