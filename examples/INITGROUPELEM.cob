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
PROGRAM-ID. INITGROUPELEM.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-T.
   05 WS-E OCCURS 2 TIMES.
      10 WS-N PIC 9(2).
      10 WS-X PIC X.
PROCEDURE DIVISION.
MAIN.
    MOVE 1 TO WS-N(1) WS-N(2).
    MOVE "A" TO WS-X(1) WS-X(2).
    INITIALIZE WS-E(1).
    IF WS-N(1) = 0 AND WS-X(1) = SPACE
        DISPLAY "ONE"
    END-IF.
    IF WS-N(2) = 1 AND WS-X(2) = "A"
        DISPLAY "TWO"
    END-IF.
    STOP RUN.
