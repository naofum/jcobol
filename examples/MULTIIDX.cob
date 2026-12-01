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
PROGRAM-ID. MULTIIDX.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TABLE.
   05 WS-ENTRY OCCURS 3 TIMES
      INDEXED BY IDX1 IDX2.
      10 WS-VAL PIC X(2).
PROCEDURE DIVISION.
MAIN.
    MOVE "A" TO WS-VAL(1).
    MOVE "B" TO WS-VAL(2).
    MOVE "C" TO WS-VAL(3).
    SET IDX1 IDX2 TO 2.
    DISPLAY "V=" WS-VAL(IDX2).
    SET IDX1 IDX2 UP BY 1.
    DISPLAY "W=" WS-VAL(IDX2).
    STOP RUN.
