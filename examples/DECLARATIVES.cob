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
PROGRAM-ID. DECLARATIVES.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT IN-FILE ASSIGN TO "build/decl-missing-never-created.dat"
        ORGANIZATION SEQUENTIAL
        FILE STATUS IS WS-STATUS.
    SELECT FILE-A ASSIGN TO "build/decl-key.dat"
        ORGANIZATION INDEXED
        ACCESS MODE DYNAMIC
        RECORD KEY IS A-KEY
        FILE STATUS IS WS-STATUS.
DATA DIVISION.
FILE SECTION.
FD IN-FILE.
01 IN-REC PIC X(5).
FD FILE-A.
01 A-REC.
   05 A-KEY PIC X(2).
   05 A-DATA PIC X(3).
WORKING-STORAGE SECTION.
77 WS-STATUS PIC XX.
PROCEDURE DIVISION.
DECLARATIVES.
ERR-FILE-SECTION SECTION.
USE AFTER STANDARD EXCEPTION PROCEDURE ON IN-FILE.
ERR-FILE-PAR.
    DISPLAY "OPEN-ERR=" WS-STATUS.
ERR-INPUT-SECTION SECTION.
USE AFTER STANDARD EXCEPTION PROCEDURE ON INPUT.
ERR-INPUT-PAR.
    DISPLAY "INPUT-ERR=" WS-STATUS.
END DECLARATIVES.
MAIN.
    OPEN INPUT IN-FILE.
    DISPLAY "AFTER-OPEN=" WS-STATUS.
    CLOSE IN-FILE.
    OPEN OUTPUT FILE-A.
    MOVE "01" TO A-KEY.
    MOVE "AAA" TO A-DATA.
    WRITE A-REC.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    MOVE "99" TO A-KEY.
    READ FILE-A.
    DISPLAY "AFTER-READ=" WS-STATUS.
    CLOSE FILE-A.
    STOP RUN.
