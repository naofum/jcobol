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
PROGRAM-ID. NUMTABLE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-PK-TABLE.
   05 WS-PK PIC S9(5)V99 COMP-3 OCCURS 3 TIMES.
01 WS-BIN-TABLE.
   05 WS-BN PIC S9(4) COMP OCCURS 2 TIMES.
PROCEDURE DIVISION.
MAIN.
    MOVE -123.45 TO WS-PK(1).
    MOVE 12.34 TO WS-PK(2).
    MOVE 100 TO WS-BN(1).
    MOVE -5 TO WS-BN(2).
    DISPLAY "P1=" WS-PK(1) " P2=" WS-PK(2).
    DISPLAY "B1=" WS-BN(1) " B2=" WS-BN(2).
    STOP RUN.
