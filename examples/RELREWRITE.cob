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
PROGRAM-ID. RELREWRITE.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/relative-rewrite.dat"
        ORGANIZATION RELATIVE
        ACCESS MODE DYNAMIC
        RELATIVE KEY IS WS-KEY.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 IN-REC PIC X(5).
WORKING-STORAGE SECTION.
77 WS-KEY PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    MOVE 1 TO WS-KEY.
    MOVE "AAA" TO IN-REC.
    WRITE IN-REC.
    CLOSE FILE-A.
    OPEN I-O FILE-A.
    MOVE 1 TO WS-KEY.
    MOVE "BBB" TO IN-REC.
    REWRITE IN-REC
        INVALID KEY DISPLAY "NF1"
    END-REWRITE.
    MOVE 2 TO WS-KEY.
    MOVE "CCC" TO IN-REC.
    REWRITE IN-REC
        INVALID KEY DISPLAY "NF2"
    END-REWRITE.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    MOVE 1 TO WS-KEY.
    READ FILE-A
        INVALID KEY DISPLAY "MISSING"
    END-READ.
    DISPLAY "R1=" IN-REC.
    CLOSE FILE-A.
    STOP RUN.
