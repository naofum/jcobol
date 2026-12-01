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
PROGRAM-ID. COND88.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-FLAG PIC X VALUE "N".
   88 WS-YES VALUE "Y".
   88 WS-NO VALUE "N".
01 WS-CODE PIC 9(2) VALUE 1.
   88 WS-ONE VALUE 1.
   88 WS-SMALL VALUE 1 THRU 5.
PROCEDURE DIVISION.
MAIN.
    IF WS-YES
        DISPLAY "YES"
    ELSE
        DISPLAY "NO"
    END-IF.
    SET WS-YES TO TRUE.
    DISPLAY "FLAG=" WS-FLAG.
    SET WS-ONE TO TRUE.
    DISPLAY "CODE=" WS-CODE.
    IF WS-SMALL DISPLAY "SMALL" END-IF.
    MOVE 9 TO WS-CODE.
    IF NOT WS-SMALL DISPLAY "NOT-SMALL" END-IF.
    SET WS-YES TO FALSE.
    DISPLAY "FLAG=" WS-FLAG.
    SET WS-ONE TO FALSE.
    DISPLAY "CODE=" WS-CODE.
    STOP RUN.
