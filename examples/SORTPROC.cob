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
PROGRAM-ID. SORTPROC.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT SORT-FILE ASSIGN TO "build/sortproc-work.tmp".
    SELECT OUT-FILE ASSIGN TO "build/sort-proc-out.dat"
        ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
SD SORT-FILE.
01 SORT-REC.
   05 SORT-KEY PIC X(2).
   05 SORT-DATA PIC X(3).
FD OUT-FILE.
01 OUT-REC PIC X(5).
WORKING-STORAGE SECTION.
01 WS-EOF PIC X VALUE "N".
01 WS-LINE PIC X(5).
01 WS-LINES OCCURS 2 TIMES PIC X(5).
PROCEDURE DIVISION.
MAIN.
    SORT SORT-FILE
        ON ASCENDING KEY SORT-KEY
        INPUT PROCEDURE IS BUILD-INPUT
        OUTPUT PROCEDURE IS WRITE-OUTPUT.
    OPEN INPUT OUT-FILE.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R1=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R2=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R3=" OUT-REC.
    CLOSE OUT-FILE.
    STOP RUN.
BUILD-INPUT.
    MOVE "03CCC" TO WS-LINE.
    RELEASE SORT-REC FROM WS-LINE.
    MOVE "01AAA" TO SORT-REC.
    RELEASE SORT-REC.
    MOVE "02BBB" TO SORT-REC.
    RELEASE SORT-REC.
WRITE-OUTPUT.
    OPEN OUTPUT OUT-FILE.
    MOVE "N" TO WS-EOF.
    PERFORM UNTIL WS-EOF = "Y"
        RETURN SORT-FILE INTO WS-LINES(1)
            AT END MOVE "Y" TO WS-EOF
        END-RETURN
        IF WS-EOF = "N"
            MOVE WS-LINES(1) TO OUT-REC
            WRITE OUT-REC
        END-IF
    END-PERFORM.
    CLOSE OUT-FILE.
