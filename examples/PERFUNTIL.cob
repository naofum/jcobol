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
PROGRAM-ID. PERFUNTIL.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-I PIC 9(2) VALUE 0.
01 WS-TOTAL PIC 9(3) VALUE 0.
PROCEDURE DIVISION.
MAIN.
    PERFORM ADD-ONE UNTIL WS-I >= 3.
    DISPLAY "B=" WS-I "T=" WS-TOTAL.
    MOVE 0 TO WS-I.
    MOVE 0 TO WS-TOTAL.
    PERFORM ADD-ONE WITH TEST AFTER UNTIL WS-I >= 0.
    DISPLAY "A=" WS-I "T=" WS-TOTAL.
    STOP RUN.
ADD-ONE.
    ADD 1 TO WS-I.
    ADD WS-I TO WS-TOTAL.
