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
PROGRAM-ID. GROUPMOVE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 G1.
   05 G1-A PIC X(3) VALUE "ABC".
   05 G1-B PIC 9(2) VALUE 12.
01 G2.
   05 G2-A PIC X(3).
   05 G2-B PIC X(1).
01 SRC-TEXT PIC X(4) VALUE "WXYZ".
01 DST-GRP.
   05 DST-TEXT PIC X(6).
01 DST-TEXT2 PIC X(3).
01 DST-SP.
   05 DST-SP-TEXT PIC X(2).
PROCEDURE DIVISION.
MAIN.
    MOVE G1 TO G2.
    DISPLAY "A=" G2-A "B=" G2-B.
    MOVE SRC-TEXT TO DST-GRP.
    DISPLAY "T=[" DST-TEXT "]".
    MOVE G1 TO DST-TEXT2.
    DISPLAY "U=" DST-TEXT2.
    MOVE SPACES TO DST-SP.
    DISPLAY "S=[" DST-SP-TEXT "]".
    MOVE "PQR" TO DST-GRP.
    DISPLAY "V=[" DST-TEXT "]".
    STOP RUN.
