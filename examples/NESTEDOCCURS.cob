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
PROGRAM-ID. NESTEDOCCURS.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TABLE.
   05 WS-ROW OCCURS 2 TIMES.
      10 WS-COL OCCURS 2 TIMES.
         15 WS-VAL PIC X(2).
PROCEDURE DIVISION.
MAIN.
    MOVE "A1" TO WS-VAL(1, 1).
    MOVE "A2" TO WS-VAL(1, 2).
    MOVE "B1" TO WS-VAL(2, 1).
    MOVE "B2" TO WS-VAL(2, 2).
    DISPLAY "11=" WS-VAL(1, 1) "12=" WS-VAL(1, 2).
    DISPLAY "21=" WS-VAL(2, 1) "22=" WS-VAL(2, 2).
    STOP RUN.
