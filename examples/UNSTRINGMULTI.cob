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
PROGRAM-ID. UNSTRINGMULTI.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC PIC X(9) VALUE "A,B;C,D".
01 ALLSRC PIC X(4) VALUE "A,,B".
01 P1 PIC X(1).
01 P2 PIC X(1).
01 P3 PIC X(1).
01 P4 PIC X(1).
01 P5 PIC X(1).
PROCEDURE DIVISION.
MAIN.
    UNSTRING SRC DELIMITED BY "," OR ";"
        INTO P1 P2 P3 P4
        ON OVERFLOW DISPLAY "OVF-1"
        NOT ON OVERFLOW DISPLAY "OK-1"
    END-UNSTRING.
    DISPLAY "R1=" P1 P2 P3 P4.
    UNSTRING SRC DELIMITED BY "," OR ";"
        INTO P1 P2 P3 P4 P5
        ON OVERFLOW DISPLAY "OVF-2"
    END-UNSTRING.
    DISPLAY "R2=" P5.
    UNSTRING ALLSRC DELIMITED BY ALL ","
        INTO P1 P2
        ON OVERFLOW DISPLAY "OVF-3"
        NOT ON OVERFLOW DISPLAY "OK-3"
    END-UNSTRING.
    DISPLAY "R3=" P1 P2.
    STOP RUN.
