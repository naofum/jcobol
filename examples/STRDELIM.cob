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
PROGRAM-ID. STRDELIM.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 DELIM PIC X(1) VALUE ",".
01 WS-LINE PIC X(5) VALUE "A,B,C".
01 SRC PIC X(5) VALUE "P,Q,R".
01 C1 PIC X.
01 C2 PIC X.
01 C3 PIC X.
01 OUT PIC X(2).
PROCEDURE DIVISION.
MAIN.
    UNSTRING WS-LINE DELIMITED BY DELIM
        INTO C1 C2 C3
    END-UNSTRING.
    DISPLAY "U=" C1 C2 C3.
    STRING SRC DELIMITED BY DELIM
           "Z" DELIMITED BY SIZE
        INTO OUT
    END-STRING.
    DISPLAY "S=" OUT.
    STOP RUN.
