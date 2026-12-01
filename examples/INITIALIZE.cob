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
PROGRAM-ID. INITIALIZE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-REC.
   05 WS-NAME PIC X(3) VALUE "ABC".
   05 WS-NUM PIC 9(2) VALUE 12.
01 WS-FLAG PIC X VALUE "Y".
   88 WS-YES VALUE "Y".
PROCEDURE DIVISION.
MAIN.
    INITIALIZE WS-REC.
    IF WS-NAME = "   " AND WS-NUM = 0
        DISPLAY "GROUP-INIT"
    END-IF.
    INITIALIZE WS-REC
        REPLACING NUMERIC BY 9 ALPHANUMERIC BY "ZZZ".
    DISPLAY "REPLACED=" WS-NAME ":" WS-NUM.
    SET WS-YES TO TRUE.
    DISPLAY "FLAG=" WS-FLAG.
    STOP RUN.
