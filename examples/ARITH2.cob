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
PROGRAM-ID. ARITH2.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 A PIC 9(3) VALUE 6.
01 B PIC 9(3) VALUE 7.
01 C PIC 9(3).
01 D PIC 9(3) VALUE 20.
PROCEDURE DIVISION.
MAIN.
    MULTIPLY A BY B.
    DISPLAY "M1=" B.
    MOVE 7 TO B.
    MULTIPLY A BY B GIVING C.
    DISPLAY "M2=" B ":" C.
    ADD A TO B GIVING C.
    DISPLAY "A1=" C.
    ADD A B TO D.
    DISPLAY "A2=" D.
    MOVE 20 TO D.
    SUBTRACT A B FROM D.
    DISPLAY "S2=" D.
    MOVE 10 TO D.
    ADD A B TO D GIVING C.
    DISPLAY "A3=" C.
    SUBTRACT A FROM B GIVING C.
    DISPLAY "S1=" C.
    MOVE 12 TO B.
    DIVIDE 3 INTO B GIVING C.
    DISPLAY "D1=" C.
    MOVE 12 TO B.
    DIVIDE 3 INTO B.
    DISPLAY "D2=" B.
    DIVIDE 12 BY 3 GIVING C.
    DISPLAY "D3=" C.
    STOP RUN.
