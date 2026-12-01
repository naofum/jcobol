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
PROGRAM-ID. INSPECTINITIAL.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TEXT PIC X(8) VALUE "A1A2A3A4".
01 COUNT-BEFORE PIC 9(1).
01 COUNT-AFTER PIC 9(1).
PROCEDURE DIVISION.
MAIN.
    INSPECT WS-TEXT
        TALLYING COUNT-BEFORE FOR ALL "A" BEFORE INITIAL "3"
                 COUNT-AFTER FOR ALL "A" AFTER INITIAL "3".
    DISPLAY "CB=" COUNT-BEFORE " CA=" COUNT-AFTER.
    INSPECT WS-TEXT REPLACING ALL "A" BY "X" AFTER INITIAL "3".
    DISPLAY "R1=" WS-TEXT.
    MOVE "A1A2A3A4" TO WS-TEXT.
    INSPECT WS-TEXT CONVERTING "1234" TO "ABCD" BEFORE INITIAL "3".
    DISPLAY "R2=" WS-TEXT.
    STOP RUN.
