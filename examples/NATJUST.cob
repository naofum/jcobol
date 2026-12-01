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
PROGRAM-ID. NATJUST.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-N PIC N(4) JUSTIFIED RIGHT VALUE "AB".
PROCEDURE DIVISION.
MAIN.
    IF WS-N = "  AB"
        DISPLAY "VALUE-RIGHT"
    END-IF.
    MOVE "XY" TO WS-N.
    IF WS-N = "  XY"
        DISPLAY "MOVE-RIGHT"
    END-IF.
    STOP RUN.
