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
PROGRAM-ID. SORTMULTI.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT SORT-FILE ASSIGN TO "build/sortmulti-work.tmp".
    SELECT IN-FILE-1 ASSIGN TO "build/sort-multi-1.dat"
        ORGANIZATION SEQUENTIAL.
    SELECT IN-FILE-2 ASSIGN TO "build/sort-multi-2.dat"
        ORGANIZATION SEQUENTIAL.
    SELECT OUT-FILE ASSIGN TO "build/sort-multi-out.dat"
        ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
SD SORT-FILE.
01 SORT-REC.
   05 SORT-KEY PIC X(2).
   05 SORT-DATA PIC X(3).
FD IN-FILE-1.
01 IN-REC-1 PIC X(5).
FD IN-FILE-2.
01 IN-REC-2 PIC X(5).
FD OUT-FILE.
01 OUT-REC PIC X(5).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT IN-FILE-1.
    MOVE "03CCC" TO IN-REC-1.
    WRITE IN-REC-1.
    MOVE "01AAA" TO IN-REC-1.
    WRITE IN-REC-1.
    CLOSE IN-FILE-1.
    OPEN OUTPUT IN-FILE-2.
    MOVE "05EEE" TO IN-REC-2.
    WRITE IN-REC-2.
    MOVE "02BBB" TO IN-REC-2.
    WRITE IN-REC-2.
    MOVE "04DDD" TO IN-REC-2.
    WRITE IN-REC-2.
    CLOSE IN-FILE-2.
    SORT SORT-FILE ON ASCENDING KEY SORT-KEY
        USING IN-FILE-1 IN-FILE-2
        GIVING OUT-FILE.
    OPEN INPUT OUT-FILE.
    PERFORM 5 TIMES
        READ OUT-FILE AT END DISPLAY "EOF" END-READ
        DISPLAY OUT-REC
    END-PERFORM.
    CLOSE OUT-FILE.
    STOP RUN.
