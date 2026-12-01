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
PROGRAM-ID. INITELEM.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-N OCCURS 3 TIMES PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    MOVE 1 TO WS-N(1) WS-N(2) WS-N(3).
    INITIALIZE WS-N(2).
    IF WS-N(1) = 1 AND WS-N(2) = 0 AND WS-N(3) = 1
        DISPLAY "ONE"
    END-IF.
    INITIALIZE WS-N(3) REPLACING NUMERIC BY 9.
    IF WS-N(3) = 9
        DISPLAY "NINE"
    END-IF.
    STOP RUN.
