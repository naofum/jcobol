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
PROGRAM-ID. COND88VALUES.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-N PIC 9 VALUE 9.
   88 WS-RANGE VALUES ARE 1 THRU 5, 9.
PROCEDURE DIVISION.
MAIN.
    IF WS-RANGE DISPLAY "RANGE-OK" END-IF.
    MOVE 6 TO WS-N.
    IF WS-RANGE
        DISPLAY "STILL"
    ELSE
        DISPLAY "NO"
    END-IF.
    STOP RUN.
