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
PROGRAM-ID. DIVZERO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 A PIC 9(3) VALUE 10.
01 B PIC 9(3) VALUE 0.
01 C PIC 9(3).
PROCEDURE DIVISION.
MAIN.
    COMPUTE C = A / B
        ON SIZE ERROR DISPLAY "COMPUTE-ERR"
        NOT ON SIZE ERROR DISPLAY "COMPUTE-OK"
    END-COMPUTE.
    DIVIDE B INTO A GIVING C
        ON SIZE ERROR DISPLAY "DIVIDE-ERR"
        NOT ON SIZE ERROR DISPLAY "DIVIDE-OK"
    END-DIVIDE.
    STOP RUN.
