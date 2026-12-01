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
PROGRAM-ID. CLOSEMULTI.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/close-a.dat" ORGANIZATION SEQUENTIAL.
    SELECT FILE-B ASSIGN TO "build/close-b.dat" ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 A-REC PIC X(1).
FD FILE-B.
01 B-REC PIC X(1).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    OPEN OUTPUT FILE-B.
    MOVE "A" TO A-REC.
    WRITE A-REC.
    MOVE "B" TO B-REC.
    WRITE B-REC.
    CLOSE FILE-A FILE-B.
    OPEN INPUT FILE-A.
    READ FILE-A AT END DISPLAY "EOF-A" END-READ.
    DISPLAY "A=" A-REC.
    CLOSE FILE-A.
    OPEN INPUT FILE-B.
    READ FILE-B AT END DISPLAY "EOF-B" END-READ.
    DISPLAY "B=" B-REC.
    CLOSE FILE-B.
    STOP RUN.
