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
PROGRAM-ID. UNSTRTALLY.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-LINE PIC X(30) VALUE "AA,BB,CC".
01 T1 PIC X(2).
01 T2 PIC X(2).
01 T3 PIC X(2).
01 TALLY-X PIC 9(2) VALUE 10.
01 D PIC X(1).
01 CNT PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    UNSTRING WS-LINE DELIMITED BY ","
        INTO T1 DELIMITER IN D COUNT IN CNT
             T2
             T3
        TALLYING IN TALLY-X
        END-UNSTRING.
    DISPLAY "T=" TALLY-X " D=" D " C=" CNT.
    DISPLAY "1=" T1 " 2=" T2 " 3=" T3.
    STOP RUN.
