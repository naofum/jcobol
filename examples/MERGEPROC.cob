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
PROGRAM-ID. MERGEPROC.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT MERGE-FILE ASSIGN TO "build/mergeproc-work.tmp".
    SELECT IN-1 ASSIGN TO "build/mergep-1.dat"
        ORGANIZATION SEQUENTIAL.
    SELECT IN-2 ASSIGN TO "build/mergep-2.dat"
        ORGANIZATION SEQUENTIAL.
    SELECT OUT-FILE ASSIGN TO "build/mergep-out.dat"
        ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
SD MERGE-FILE.
01 MERGE-REC.
   05 MERGE-KEY PIC X(2).
   05 MERGE-DATA PIC X(3).
FD IN-1.
01 IN-1-REC PIC X(5).
FD IN-2.
01 IN-2-REC PIC X(5).
FD OUT-FILE.
01 OUT-REC PIC X(5).
WORKING-STORAGE SECTION.
01 WS-EOF PIC X VALUE "N".
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT IN-1.
    MOVE "01AAA" TO IN-1-REC.
    WRITE IN-1-REC.
    MOVE "03CCC" TO IN-1-REC.
    WRITE IN-1-REC.
    CLOSE IN-1.
    OPEN OUTPUT IN-2.
    MOVE "02BBB" TO IN-2-REC.
    WRITE IN-2-REC.
    MOVE "04DDD" TO IN-2-REC.
    WRITE IN-2-REC.
    CLOSE IN-2.
    MERGE MERGE-FILE ON ASCENDING KEY MERGE-KEY
        USING IN-1 IN-2
        OUTPUT PROCEDURE IS WRITE-MERGED.
    OPEN INPUT OUT-FILE.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R1=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R2=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R3=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R4=" OUT-REC.
    CLOSE OUT-FILE.
    STOP RUN.
WRITE-MERGED.
    OPEN OUTPUT OUT-FILE.
    MOVE "N" TO WS-EOF.
    PERFORM UNTIL WS-EOF = "Y"
        RETURN MERGE-FILE
            AT END MOVE "Y" TO WS-EOF
        END-RETURN
        IF WS-EOF = "N"
            MOVE MERGE-REC TO OUT-REC
            WRITE OUT-REC
        END-IF
    END-PERFORM.
    CLOSE OUT-FILE.
