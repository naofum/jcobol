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
PROGRAM-ID. TABLEIO.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/table-io.dat" ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 A-REC PIC X(3).
WORKING-STORAGE SECTION.
01 WS-TABLE.
   05 WS-LINE OCCURS 2 TIMES PIC X(3).
01 WS-I PIC 9 VALUE 1.
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    MOVE "AAA" TO WS-LINE(1).
    WRITE A-REC FROM WS-LINE(1).
    MOVE "BBB" TO WS-LINE(2).
    WRITE A-REC FROM WS-LINE(2).
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    READ FILE-A INTO WS-LINE(WS-I)
        AT END DISPLAY "EOF1"
    END-READ.
    ADD 1 TO WS-I.
    READ FILE-A INTO WS-LINE(WS-I)
        AT END DISPLAY "EOF2"
    END-READ.
    CLOSE FILE-A.
    DISPLAY "L1=" WS-LINE(1) "L2=" WS-LINE(2).
    STOP RUN.
