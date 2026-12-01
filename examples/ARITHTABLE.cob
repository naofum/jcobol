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
PROGRAM-ID. ARITHTABLE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-T.
   05 WS-N OCCURS 3 TIMES PIC 9(3).
01 WS-I PIC 9 VALUE 1.
01 WS-G PIC 9(3).
01 WS-R PIC 9.
PROCEDURE DIVISION.
MAIN.
    MOVE 10 TO WS-N(1).
    ADD 5 TO WS-N(1).
    COMPUTE WS-N(2) = WS-N(1) * 2.
    SUBTRACT 1 FROM WS-N(2).
    ADD 2 TO WS-N(2) GIVING WS-N(3).
    DISPLAY "N1=" WS-N(1) "N2=" WS-N(2) "N3=" WS-N(3).
    MOVE 2 TO WS-I.
    ADD 100 TO WS-N(WS-I).
    DIVIDE 10 INTO WS-N(2) GIVING WS-G REMAINDER WS-R.
    DISPLAY "N2=" WS-N(2) "N3=" WS-N(3) "G=" WS-G "R=" WS-R.
    STOP RUN.
