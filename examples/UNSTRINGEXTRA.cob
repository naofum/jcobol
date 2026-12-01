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
PROGRAM-ID. UNSTRINGEXTRA.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-LINE PIC X(5) VALUE "A,B,C".
01 P1 PIC X(1).
01 P2 PIC X(1).
01 P3 PIC X(1).
01 D1 PIC X(1).
01 C1 PIC 9(1).
01 PTR PIC 9(1) VALUE 1.
PROCEDURE DIVISION.
MAIN.
    UNSTRING WS-LINE DELIMITED BY ","
        INTO P1 DELIMITER IN D1 COUNT IN C1
             P2
             P3
        WITH POINTER PTR
    END-UNSTRING.
    DISPLAY "P1=" P1 "D1=" D1 "C1=" C1 "P2=" P2 "P3=" P3 "PTR=" PTR.
    STOP RUN.
