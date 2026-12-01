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
PROGRAM-ID. EVALUATETRUEALSO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-AMOUNT PIC 9(4) VALUE 1500.
01 WS-RANK PIC X VALUE "A".
PROCEDURE DIVISION.
MAIN.
    EVALUATE TRUE ALSO WS-RANK
        WHEN WS-AMOUNT >= 1000 ALSO "A" DISPLAY "GOLD"
        WHEN WS-AMOUNT >= 1000 ALSO ANY DISPLAY "SILVER"
        WHEN OTHER DISPLAY "BRONZE"
    END-EVALUATE.
    MOVE "C" TO WS-RANK.
    EVALUATE TRUE ALSO WS-RANK
        WHEN WS-AMOUNT >= 1000 ALSO "A" DISPLAY "GOLD"
        WHEN WS-AMOUNT >= 1000 ALSO ANY DISPLAY "SILVER"
        WHEN OTHER DISPLAY "BRONZE"
    END-EVALUATE.
    MOVE 500 TO WS-AMOUNT.
    EVALUATE TRUE ALSO WS-RANK
        WHEN WS-AMOUNT >= 1000 ALSO "A" DISPLAY "GOLD"
        WHEN WS-AMOUNT >= 1000 ALSO ANY DISPLAY "SILVER"
        WHEN OTHER DISPLAY "BRONZE"
    END-EVALUATE.
    STOP RUN.
