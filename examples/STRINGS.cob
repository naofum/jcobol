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
PROGRAM-ID. STRINGS.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 A PIC X(2) VALUE "AB".
01 B PIC X(2) VALUE "CD".
01 C PIC X(4) VALUE SPACES.
01 WS-LINE PIC X(5) VALUE "X,Y,Z".
01 P1 PIC X(1).
01 P2 PIC X(1).
01 P3 PIC X(1).
01 WS-TEXT PIC X(5) VALUE "ABACA".
01 COUNT-A PIC 9(3) VALUE 0.
PROCEDURE DIVISION.
MAIN.
    STRING A DELIMITED BY SIZE B DELIMITED BY SIZE INTO C.
    DISPLAY "C=" C.
    UNSTRING WS-LINE DELIMITED BY "," INTO P1 P2 P3 END-UNSTRING.
    DISPLAY "P=" P1 P2 P3.
    INSPECT WS-TEXT TALLYING COUNT-A FOR ALL "A".
    DISPLAY "COUNT=" COUNT-A.
    INSPECT WS-TEXT REPLACING ALL "A" BY "X".
    DISPLAY "TEXT=" WS-TEXT.
    STOP RUN.
