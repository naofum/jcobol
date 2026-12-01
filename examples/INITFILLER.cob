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
PROGRAM-ID. INITFILLER.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-G.
   05 WS-A PIC X(2).
   05 FILLER PIC X(3).
   05 WS-B PIC X(2).
01 WS-OUT PIC X(7).
PROCEDURE DIVISION.
MAIN.
    MOVE "1234567" TO WS-G.
    INITIALIZE WS-G.
    DISPLAY WS-G.
    MOVE WS-G TO WS-OUT.
    IF WS-OUT = SPACES
        DISPLAY "BAD"
    ELSE
        DISPLAY "KEPT"
    END-IF.
    INITIALIZE WS-G WITH FILLER.
    MOVE WS-G TO WS-OUT.
    IF WS-OUT = SPACES
        DISPLAY "ALL-BLANK"
    END-IF.
    STOP RUN.
