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
PROGRAM-ID. LINESEQ.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT OUT-FILE ASSIGN TO "build/lineseq.txt"
        ORGANIZATION LINE SEQUENTIAL.
    SELECT IN-FILE ASSIGN TO "build/lineseq.txt"
        ORGANIZATION LINE SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
FD OUT-FILE.
01 OUT-REC PIC X(5).
FD IN-FILE.
01 IN-REC PIC X(5).
WORKING-STORAGE SECTION.
77 EOF-FLAG PIC X VALUE "N".
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT OUT-FILE.
    MOVE "AB" TO OUT-REC.
    WRITE OUT-REC.
    MOVE "CDE" TO OUT-REC.
    WRITE OUT-REC.
    CLOSE OUT-FILE.
    OPEN INPUT IN-FILE.
    READ IN-FILE AT END MOVE "Y" TO EOF-FLAG END-READ.
    DISPLAY "R1=" IN-REC.
    READ IN-FILE AT END MOVE "Y" TO EOF-FLAG END-READ.
    DISPLAY "R2=" IN-REC.
    DISPLAY "EOF=" EOF-FLAG.
    CLOSE IN-FILE.
    STOP RUN.
