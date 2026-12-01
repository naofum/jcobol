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
PROGRAM-ID. RELATIVE.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT OUT-FILE ASSIGN TO "build/relative.dat"
        ORGANIZATION RELATIVE
        ACCESS MODE RANDOM
        RELATIVE KEY IS WS-KEY.
    SELECT IN-FILE ASSIGN TO "build/relative.dat"
        ORGANIZATION RELATIVE
        ACCESS MODE RANDOM
        RELATIVE KEY IS WS-KEY.
DATA DIVISION.
FILE SECTION.
FD OUT-FILE.
01 OUT-REC PIC X(5).
FD IN-FILE.
01 IN-REC PIC X(5).
WORKING-STORAGE SECTION.
77 WS-KEY PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT OUT-FILE.
    MOVE 1 TO WS-KEY.
    MOVE "ONE" TO OUT-REC.
    WRITE OUT-REC.
    MOVE 2 TO WS-KEY.
    MOVE "TWO" TO OUT-REC.
    WRITE OUT-REC.
    CLOSE OUT-FILE.
    OPEN INPUT IN-FILE.
    MOVE 2 TO WS-KEY.
    READ IN-FILE
        INVALID KEY DISPLAY "INVALID"
    END-READ.
    DISPLAY "REC=" IN-REC.
    MOVE 9 TO WS-KEY.
    READ IN-FILE
        INVALID KEY DISPLAY "INVALID"
    END-READ.
    CLOSE IN-FILE.
    STOP RUN.
