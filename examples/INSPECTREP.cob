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
PROGRAM-ID. INSPECTREP.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TEXT PIC X(6).
PROCEDURE DIVISION.
MAIN.
    MOVE "ABABXX" TO WS-TEXT.
    INSPECT WS-TEXT REPLACING LEADING "AB" BY "XY".
    DISPLAY "L=" WS-TEXT.
    MOVE "XXABAB" TO WS-TEXT.
    INSPECT WS-TEXT REPLACING TRAILING "AB" BY "XY".
    DISPLAY "T=" WS-TEXT.
    MOVE "ABABAB" TO WS-TEXT.
    INSPECT WS-TEXT REPLACING ALL "AB" BY "XY".
    DISPLAY "A=" WS-TEXT.
    MOVE "ABABAB" TO WS-TEXT.
    INSPECT WS-TEXT REPLACING FIRST "AB" BY "XY".
    DISPLAY "F=" WS-TEXT.
    STOP RUN.
