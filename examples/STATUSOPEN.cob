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
PROGRAM-ID. STATUSOPEN.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT OUT-FILE ASSIGN TO "build/status-open.dat"
        ORGANIZATION SEQUENTIAL
        FILE STATUS IS WS-STATUS.
DATA DIVISION.
FILE SECTION.
FD OUT-FILE.
01 OUT-REC PIC X(5).
WORKING-STORAGE SECTION.
77 WS-STATUS PIC XX.
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT OUT-FILE.
    DISPLAY "O1=" WS-STATUS.
    OPEN OUTPUT OUT-FILE.
    DISPLAY "O2=" WS-STATUS.
    CLOSE OUT-FILE.
    DISPLAY "C1=" WS-STATUS.
    CLOSE OUT-FILE.
    DISPLAY "C2=" WS-STATUS.
    STOP RUN.
