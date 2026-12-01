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
PROGRAM-ID. SORTDEMO.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT SORT-FILE ASSIGN TO "build/sort-work.tmp".
    SELECT IN-FILE ASSIGN TO "build/sort-in.dat"
        ORGANIZATION SEQUENTIAL.
    SELECT OUT-FILE ASSIGN TO "build/sort-out.dat"
        ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
SD SORT-FILE.
01 SORT-REC.
   05 SORT-KEY PIC X(2).
   05 SORT-DATA PIC X(3).
FD IN-FILE.
01 IN-REC PIC X(5).
FD OUT-FILE.
01 OUT-REC PIC X(5).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT IN-FILE.
    MOVE "03CCC" TO IN-REC.
    WRITE IN-REC.
    MOVE "01AAA" TO IN-REC.
    WRITE IN-REC.
    MOVE "02BBB" TO IN-REC.
    WRITE IN-REC.
    CLOSE IN-FILE.
    SORT SORT-FILE ON ASCENDING KEY SORT-KEY
        USING IN-FILE
        GIVING OUT-FILE.
    OPEN INPUT OUT-FILE.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R1=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R2=" OUT-REC.
    READ OUT-FILE AT END DISPLAY "EOF" END-READ.
    DISPLAY "R3=" OUT-REC.
    CLOSE OUT-FILE.
    STOP RUN.
