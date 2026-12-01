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
PROGRAM-ID. CORROCC.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC-GROUP.
   05 SRC-ITEM OCCURS 2 TIMES.
      10 AMOUNT PIC 9(3).
01 DST-GROUP.
   05 DST-ITEM OCCURS 2 TIMES.
      10 AMOUNT PIC 9(3).
PROCEDURE DIVISION.
MAIN.
    MOVE "010020" TO SRC-GROUP.
    MOVE "001002" TO DST-GROUP.
    ADD CORRESPONDING SRC-GROUP TO DST-GROUP.
    DISPLAY DST-GROUP.
    SUBTRACT CORRESPONDING SRC-GROUP FROM DST-GROUP.
    DISPLAY DST-GROUP.
    MOVE "999999" TO DST-GROUP.
    ADD CORRESPONDING SRC-GROUP TO DST-GROUP
        ON SIZE ERROR DISPLAY "ERR"
        NOT ON SIZE ERROR DISPLAY "OK"
    END-ADD.
    STOP RUN.
