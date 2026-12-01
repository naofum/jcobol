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
PROGRAM-ID. ADVANCING.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT OUT-FILE ASSIGN TO "build/advancing.txt"
        ORGANIZATION LINE SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
FD OUT-FILE.
01 OUT-REC PIC X(5).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT OUT-FILE.
    MOVE "A" TO OUT-REC.
    WRITE OUT-REC AFTER ADVANCING 2 LINES.
    MOVE "B" TO OUT-REC.
    WRITE OUT-REC BEFORE ADVANCING 2 LINES.
    MOVE "C" TO OUT-REC.
    WRITE OUT-REC AFTER ADVANCING 1 LINE.
    CLOSE OUT-FILE.
    DISPLAY "WROTE".
    STOP RUN.
