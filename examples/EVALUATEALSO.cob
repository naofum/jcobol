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
PROGRAM-ID. EVALUATEALSO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 A PIC 9(2) VALUE 2.
01 B PIC X VALUE "B".
PROCEDURE DIVISION.
MAIN.
    EVALUATE A ALSO B
        WHEN 1 ALSO "A" DISPLAY "1A"
        WHEN 2 ALSO "B" DISPLAY "2B"
        WHEN ANY ALSO "C" DISPLAY "XC"
        WHEN OTHER DISPLAY "OTHER"
    END-EVALUATE.
    MOVE 1 TO A.
    MOVE "C" TO B.
    EVALUATE A ALSO B
        WHEN 1 ALSO "A" DISPLAY "1A"
        WHEN 2 ALSO "B" DISPLAY "2B"
        WHEN ANY ALSO "C" DISPLAY "XC"
        WHEN OTHER DISPLAY "OTHER"
    END-EVALUATE.
    MOVE 9 TO A.
    MOVE "Z" TO B.
    EVALUATE A ALSO B
        WHEN 1 ALSO "A" DISPLAY "1A"
        WHEN 2 ALSO "B" DISPLAY "2B"
        WHEN ANY ALSO "C" DISPLAY "XC"
        WHEN OTHER DISPLAY "OTHER"
    END-EVALUATE.
    STOP RUN.
