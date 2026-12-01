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
PROGRAM-ID. REDEFINES.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-AREA.
   05 WS-A PIC X(6) VALUE "ABC123".
   05 WS-B REDEFINES WS-A.
      10 WS-B1 PIC X(3).
      10 WS-B2 PIC X(3).
01 WS-NUM-AREA.
   05 WS-NUM PIC 9(3) VALUE 123.
   05 WS-NUM-X REDEFINES WS-NUM PIC X(3).
PROCEDURE DIVISION.
MAIN.
    DISPLAY "A=" WS-A.
    DISPLAY "B1=" WS-B1 "B2=" WS-B2.
    MOVE "XYZ" TO WS-B1.
    DISPLAY "A2=" WS-A.
    DISPLAY "NUM=" WS-NUM-X.
    MOVE "456" TO WS-NUM-X.
    DISPLAY "NUM2=" WS-NUM.
    STOP RUN.
