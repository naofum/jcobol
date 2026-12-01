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
PROGRAM-ID. COMP5.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-N PIC S9(4) COMP-5.
01 WS-OUT PIC 9(5).
01 WS-NEG PIC S9(5).
PROCEDURE DIVISION.
MAIN.
    MOVE 30000 TO WS-N.
    IF WS-N > 9999
        DISPLAY "RANGE-OK"
    END-IF.
    COMPUTE WS-OUT = WS-N + 1.
    DISPLAY "OUT=" WS-OUT.
    MOVE -30000 TO WS-N.
    ADD 10000 TO WS-N.
    MOVE WS-N TO WS-NEG.
    DISPLAY "NEG=" WS-NEG.
    STOP RUN.
