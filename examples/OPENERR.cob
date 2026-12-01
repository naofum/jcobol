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
PROGRAM-ID. OPENERR.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT IN-FILE ASSIGN TO "build/open-missing-never-created.dat"
        ORGANIZATION SEQUENTIAL
        FILE STATUS IS WS-STATUS.
    SELECT OUT-FILE ASSIGN TO "build/open-err.dat"
        ORGANIZATION SEQUENTIAL
        FILE STATUS IS WS-STATUS.
DATA DIVISION.
FILE SECTION.
FD IN-FILE.
01 IN-REC PIC X(5).
FD OUT-FILE.
01 OUT-REC PIC X(5).
WORKING-STORAGE SECTION.
77 WS-STATUS PIC XX.
PROCEDURE DIVISION.
MAIN.
    OPEN INPUT IN-FILE.
    DISPLAY "MISSING-OPEN=" WS-STATUS.
    IF WS-STATUS = "35"
        DISPLAY "MISSING FILE IS NOT FOUND"
    END-IF.
    CLOSE IN-FILE.
    OPEN OUTPUT OUT-FILE.
    DISPLAY "OUT-OPEN=" WS-STATUS.
    MOVE "HELLO" TO OUT-REC.
    WRITE OUT-REC.
    DISPLAY "WRITE=" WS-STATUS.
    CLOSE OUT-FILE.
    STOP RUN.
