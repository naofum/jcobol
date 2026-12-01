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
PROGRAM-ID. DATEINTR.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-DATE PIC X(21).
01 WS-COMPILED PIC X(16).
PROCEDURE DIVISION.
MAIN.
    MOVE FUNCTION CURRENT-DATE TO WS-DATE.
    MOVE FUNCTION WHEN-COMPILED TO WS-COMPILED.
    DISPLAY "D=" WS-DATE.
    DISPLAY "C=" WS-COMPILED.
    STOP RUN.
