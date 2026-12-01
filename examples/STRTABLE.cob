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
PROGRAM-ID. STRTABLE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-LINE PIC X(30) VALUE "A,B,C".
01 WS-CH OCCURS 3 TIMES PIC X.
01 OUT2 OCCURS 2 TIMES PIC X(4).
PROCEDURE DIVISION.
MAIN.
    UNSTRING WS-LINE DELIMITED BY ","
        INTO WS-CH(1) WS-CH(2) WS-CH(3)
    END-UNSTRING.
    DISPLAY "U=" WS-CH(1) WS-CH(2) WS-CH(3).
    STRING "AB" "CD" DELIMITED BY SIZE
        INTO OUT2(2)
    END-STRING.
    DISPLAY "S=" OUT2(2).
    STOP RUN.
