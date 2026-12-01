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
PROGRAM-ID. DISPLAYCLAUSE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-S PIC X(5) JUSTIFIED RIGHT.
01 WS-N PIC 9(3) BLANK WHEN ZERO VALUE 0.
01 WS-M PIC 9(3) VALUE 5.
PROCEDURE DIVISION.
MAIN.
    MOVE "AB" TO WS-S.
    DISPLAY "[" WS-S "]".
    DISPLAY "[" WS-N "]".
    MOVE 7 TO WS-N.
    DISPLAY "[" WS-N "]".
    DISPLAY "[" WS-M "]".
    STOP RUN.
