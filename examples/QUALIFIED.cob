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
PROGRAM-ID. QUALIFIED.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC-GROUP.
   05 SHARED-NAME PIC X(5) VALUE "ALICE".
   05 SHARED-AGE PIC 9(2) VALUE 30.
01 DST-GROUP.
   05 SHARED-NAME PIC X(5).
   05 SHARED-AGE PIC 9(3).
PROCEDURE DIVISION.
MAIN.
    MOVE CORRESPONDING SRC-GROUP TO DST-GROUP.
    DISPLAY "N=" SHARED-NAME OF DST-GROUP
        " A=" SHARED-AGE OF DST-GROUP.
    MOVE "BOB" TO SHARED-NAME OF DST-GROUP.
    MOVE 45 TO SHARED-AGE IN DST-GROUP.
    DISPLAY "N2=" SHARED-NAME IN DST-GROUP
        " A2=" SHARED-AGE IN DST-GROUP.
    STOP RUN.
