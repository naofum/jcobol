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
PROGRAM-ID. MOVECORR.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC-GROUP.
   05 SHARED-NAME PIC X(5) VALUE "ALICE".
   05 SHARED-AGE PIC 9(2) VALUE 30.
   05 SRC-ONLY PIC X(2) VALUE "XX".
01 DST-GROUP.
   05 SHARED-NAME PIC X(5).
   05 DST-NAME-VIEW REDEFINES SHARED-NAME PIC X(5).
   05 SHARED-AGE PIC 9(3).
   05 DST-AGE-VIEW REDEFINES SHARED-AGE PIC 9(3).
   05 DST-ONLY PIC X(2) VALUE "YY".
01 SRC2.
   05 SHARED-CODE PIC X(2) VALUE "AB".
01 DST2.
   05 SHARED-CODE PIC X(2).
   05 DST2-VIEW REDEFINES SHARED-CODE PIC X(2).
PROCEDURE DIVISION.
MAIN.
    MOVE CORRESPONDING SRC-GROUP TO DST-GROUP.
    DISPLAY "N=" DST-NAME-VIEW " A=" DST-AGE-VIEW
        " O=" DST-ONLY.
    MOVE CORR SRC2 TO DST2.
    DISPLAY "C=" DST2-VIEW.
    STOP RUN.
