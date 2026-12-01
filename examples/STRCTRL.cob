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
PROGRAM-ID. STRCTRL.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-LINE PIC X(10) VALUE "A,B,C".
01 WS-CH OCCURS 3 TIMES PIC X.
01 PTR-O OCCURS 2 TIMES PIC 9(2).
01 TALLY-O OCCURS 2 TIMES PIC 9(2).
01 DL OCCURS 3 TIMES PIC X.
01 CNT OCCURS 3 TIMES PIC 9(2).
01 OUTP OCCURS 2 TIMES PIC X(4).
PROCEDURE DIVISION.
MAIN.
    MOVE 1 TO PTR-O(1).
    STRING "AB" "CD" DELIMITED BY SIZE
        INTO OUTP(1)
        WITH POINTER PTR-O(1)
    END-STRING.
    DISPLAY "S=" OUTP(1) "P=" PTR-O(1).
    UNSTRING WS-LINE DELIMITED BY ","
        INTO WS-CH(1) DELIMITER IN DL(1) COUNT IN CNT(1)
             WS-CH(2)
             WS-CH(3)
        TALLYING IN TALLY-O(1)
    END-UNSTRING.
    DISPLAY "U=" WS-CH(1) WS-CH(2) WS-CH(3)
        "D=" DL(1) "C=" CNT(1) "T=" TALLY-O(1).
    STOP RUN.
