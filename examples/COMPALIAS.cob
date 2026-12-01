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
PROGRAM-ID. COMPALIAS.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-A PIC S9(4) COMPUTATIONAL.
01 WS-B PIC S9(5)V99 COMPUTATIONAL-3.
01 WS-C PIC S9(3) PACKED-DECIMAL VALUE 5.
01 WS-D PIC 9(4) COMPUTATIONAL-5.
01 WS-E PIC 9(5)V99.
01 WS-N PIC N(2) USAGE DISPLAY-1 VALUE "AB".
PROCEDURE DIVISION.
MAIN.
    MOVE 1234 TO WS-A.
    MOVE 123.45 TO WS-B.
    MOVE 34 TO WS-D.
    COMPUTE WS-E = WS-A + WS-B + WS-C + WS-D.
    DISPLAY "E=" WS-E.
    DISPLAY "N=" WS-N.
    STOP RUN.
