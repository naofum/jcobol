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
PROGRAM-ID. GROUPSUB.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TABLE.
   05 WS-ENTRY OCCURS 3 TIMES.
      10 WS-KEY PIC X(2).
      10 WS-DATA PIC X(3).
01 WS-COPY PIC X(5).
PROCEDURE DIVISION.
MAIN.
    MOVE "01" TO WS-KEY(1).
    MOVE "AAA" TO WS-DATA(1).
    MOVE "02" TO WS-KEY(2).
    MOVE "BBB" TO WS-DATA(2).
    MOVE WS-ENTRY(2) TO WS-COPY.
    DISPLAY "C=" WS-COPY.
    MOVE "XYZ12" TO WS-COPY.
    MOVE WS-COPY TO WS-ENTRY(1).
    DISPLAY "E1=" WS-ENTRY(1).
    DISPLAY "K1=" WS-KEY(1) " D1=" WS-DATA(1).
    STOP RUN.
