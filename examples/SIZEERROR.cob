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
PROGRAM-ID. SIZEERROR.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 X PIC 9(2) VALUE 1.
01 Z PIC 9(3).
PROCEDURE DIVISION.
MAIN.
    ADD 99 TO X
        ON SIZE ERROR DISPLAY "ADD-SIZE"
        NOT ON SIZE ERROR DISPLAY "ADD-OK"
    END-ADD.
    DISPLAY "X=" X.
    ADD 1 TO X
        ON SIZE ERROR DISPLAY "ADD-SIZE2"
        NOT ON SIZE ERROR DISPLAY "ADD-OK2"
    END-ADD.
    DISPLAY "X2=" X.
    COMPUTE Z = 1234
        ON SIZE ERROR DISPLAY "COMP-SIZE"
        NOT ON SIZE ERROR DISPLAY "COMP-OK"
    END-COMPUTE.
    DISPLAY "Z=" Z.
    MULTIPLY 100 BY X
        ON SIZE ERROR DISPLAY "MUL-SIZE"
    END-MULTIPLY.
    DISPLAY "X3=" X.
    STOP RUN.
