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
PROGRAM-ID. STRINGOVF.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC PIC X(4) VALUE "ABCD".
01 T PIC X(3).
01 P PIC 9(1) VALUE 1.
PROCEDURE DIVISION.
MAIN.
    STRING SRC DELIMITED BY SIZE INTO T WITH POINTER P
        ON OVERFLOW DISPLAY "OVF"
        NOT ON OVERFLOW DISPLAY "OK"
    END-STRING.
    DISPLAY "T=" T " P=" P.
    MOVE SPACES TO T.
    MOVE 1 TO P.
    STRING "XY" DELIMITED BY SIZE INTO T WITH POINTER P
        ON OVERFLOW DISPLAY "OVF2"
        NOT ON OVERFLOW DISPLAY "OK2"
    END-STRING.
    DISPLAY "T=" T " P=" P.
    STOP RUN.
