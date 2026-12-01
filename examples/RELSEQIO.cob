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
PROGRAM-ID. RELSEQIO.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/relative-seq-io.dat"
        ORGANIZATION RELATIVE
        ACCESS MODE SEQUENTIAL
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
    MOVE "ONE" TO IN-REC.
    WRITE IN-REC.
    MOVE 2 TO WS-KEY.
    MOVE "TWO" TO IN-REC.
    WRITE IN-REC.
    MOVE 3 TO WS-KEY.
    MOVE "THR" TO IN-REC.
    WRITE IN-REC.
    CLOSE FILE-A.
    OPEN I-O FILE-A.
    READ FILE-A AT END DISPLAY "EOF0" END-READ.
    READ FILE-A AT END DISPLAY "EOF0" END-READ.
    DELETE FILE-A.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    READ FILE-A AT END DISPLAY "EOF1" END-READ.
    DISPLAY "R1=" IN-REC.
    READ FILE-A AT END DISPLAY "EOF2" END-READ.
    DISPLAY "R2=" IN-REC.
    READ FILE-A AT END DISPLAY "EOF3" END-READ.
    CLOSE FILE-A.
    STOP RUN.
