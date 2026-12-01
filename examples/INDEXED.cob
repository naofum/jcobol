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
PROGRAM-ID. INDEXED.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT OUT-FILE ASSIGN TO "build/indexed.dat"
        ORGANIZATION INDEXED
        ACCESS MODE DYNAMIC
        RECORD KEY IS OUT-KEY.
    SELECT IN-FILE ASSIGN TO "build/indexed.dat"
        ORGANIZATION INDEXED
        ACCESS MODE DYNAMIC
        RECORD KEY IS IN-KEY.
DATA DIVISION.
FILE SECTION.
FD OUT-FILE.
01 OUT-REC.
   05 OUT-KEY PIC X(2).
   05 OUT-DATA PIC X(3).
FD IN-FILE.
01 IN-REC.
   05 IN-KEY PIC X(2).
   05 IN-DATA PIC X(3).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT OUT-FILE.
    MOVE "01" TO OUT-KEY.
    MOVE "AAA" TO OUT-DATA.
    WRITE OUT-REC.
    MOVE "02" TO OUT-KEY.
    MOVE "BBB" TO OUT-DATA.
    WRITE OUT-REC.
    CLOSE OUT-FILE.
    OPEN INPUT IN-FILE.
    MOVE "02" TO IN-KEY.
    READ IN-FILE
        INVALID KEY DISPLAY "INVALID"
    END-READ.
    DISPLAY "DATA=" IN-DATA.
    CLOSE IN-FILE.
    STOP RUN.
