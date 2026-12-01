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
PROGRAM-ID. SETINDEX.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-KEYS.
   05 WS-KEY PIC X(2) OCCURS 3 TIMES INDEXED BY WS-IX.
01 WS-COUNTER PIC 9(2) VALUE 1.
PROCEDURE DIVISION.
MAIN.
    MOVE "10" TO WS-KEY(1).
    MOVE "20" TO WS-KEY(2).
    MOVE "30" TO WS-KEY(3).
    SET WS-IX TO 2.
    DISPLAY "IX=" WS-IX.
    DISPLAY "VAL=" WS-KEY(WS-IX).
    SET WS-IX TO WS-COUNTER.
    DISPLAY "VAL1=" WS-KEY(WS-IX).
    SET WS-IX UP BY 1.
    DISPLAY "IX2=" WS-IX.
    PERFORM VARYING WS-IX FROM 1 BY 1 UNTIL WS-IX > 3
        DISPLAY "V=" WS-KEY(WS-IX)
    END-PERFORM.
    STOP RUN.
