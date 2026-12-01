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
PROGRAM-ID. ISAMTX.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/isam-tx.dat"
        ORGANIZATION INDEXED
        ACCESS MODE DYNAMIC
        RECORD KEY IS A-KEY.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 A-REC.
   05 A-KEY PIC X(2).
   05 A-DATA PIC X(3).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    MOVE "01" TO A-KEY.
    MOVE "AAA" TO A-DATA.
    WRITE A-REC.
    COMMIT.
    CLOSE FILE-A.
    OPEN I-O FILE-A.
    MOVE "02" TO A-KEY.
    MOVE "BBB" TO A-DATA.
    WRITE A-REC.
    MOVE "01" TO A-KEY.
    MOVE "XXX" TO A-DATA.
    REWRITE A-REC.
    DELETE FILE-A.
    ROLLBACK.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    MOVE "01" TO A-KEY.
    READ FILE-A
        INVALID KEY DISPLAY "MISSING1"
    END-READ.
    DISPLAY "R1=" A-DATA.
    MOVE "02" TO A-KEY.
    READ FILE-A
        INVALID KEY DISPLAY "ABSENT2"
    END-READ.
    CLOSE FILE-A.
    STOP RUN.
