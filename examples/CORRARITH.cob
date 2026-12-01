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
PROGRAM-ID. CORRARITH.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC-GROUP.
   05 AMOUNT PIC 9(3) VALUE 100.
   05 COUNT-X PIC 9(2) VALUE 5.
   05 SRC-NOTE PIC X(3) VALUE "ABC".
01 DST-GROUP.
   05 AMOUNT PIC 9(3) VALUE 20.
   05 AMOUNT-VIEW REDEFINES AMOUNT PIC 9(3).
   05 COUNT-X PIC 9(3) VALUE 1.
   05 COUNT-VIEW REDEFINES COUNT-X PIC 9(3).
   05 DST-NOTE PIC X(3) VALUE "XYZ".
PROCEDURE DIVISION.
MAIN.
    ADD CORRESPONDING SRC-GROUP TO DST-GROUP.
    DISPLAY "A=" AMOUNT-VIEW " C=" COUNT-VIEW
        " N=" DST-NOTE.
    SUBTRACT CORR SRC-GROUP FROM DST-GROUP.
    DISPLAY "A=" AMOUNT-VIEW " C=" COUNT-VIEW.
    STOP RUN.
