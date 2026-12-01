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
PROGRAM-ID. INDEXALT.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/index-alt.dat"
        ORGANIZATION INDEXED
        ACCESS MODE DYNAMIC
        RECORD KEY IS A-KEY
        ALTERNATE RECORD KEY IS A-ALT WITH DUPLICATES
        ALTERNATE RECORD KEY IS A-CODE.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 A-REC.
   05 A-KEY PIC X(2).
   05 A-ALT PIC X(2).
   05 A-CODE PIC X(2).
   05 A-DATA PIC X(3).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    MOVE "01" TO A-KEY.
    MOVE "AA" TO A-ALT.
    MOVE "X" TO A-CODE.
    MOVE "001" TO A-DATA.
    WRITE A-REC.
    MOVE "02" TO A-KEY.
    MOVE "BB" TO A-ALT.
    MOVE "Y" TO A-CODE.
    MOVE "002" TO A-DATA.
    WRITE A-REC.
    MOVE "03" TO A-KEY.
    MOVE "AA" TO A-ALT.
    MOVE "Z" TO A-CODE.
    MOVE "003" TO A-DATA.
    WRITE A-REC.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    MOVE "AA" TO A-ALT.
    READ FILE-A KEY IS A-ALT
        INVALID KEY DISPLAY "INVALID-ALT"
    END-READ.
    DISPLAY "ALT=" A-KEY ":" A-DATA.
    READ FILE-A NEXT
        AT END DISPLAY "EOF"
    END-READ.
    DISPLAY "NEXT=" A-KEY.
    MOVE "Y" TO A-CODE.
    READ FILE-A KEY IS A-CODE
        INVALID KEY DISPLAY "INVALID-CODE"
    END-READ.
    DISPLAY "CODE=" A-KEY.
    CLOSE FILE-A.
    STOP RUN.
