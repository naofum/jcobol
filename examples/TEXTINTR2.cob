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
PROGRAM-ID. TEXTINTR2.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-T PIC X(6) VALUE "AB  ".
01 WS-N PIC N(3) VALUE "あいう".
01 WS-L PIC 9.
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-L = FUNCTION STORED-CHAR-LENGTH(WS-T).
    DISPLAY "L=" WS-L.
    DISPLAY "R=" FUNCTION REVERSE("ABC").
    DISPLAY "D=" FUNCTION DISPLAY-OF("AB").
    DISPLAY "N=" FUNCTION NATIONAL-OF(WS-N).
    DISPLAY "C=" FUNCTION CONCATENATE("AB", "CD", "EF").
    STOP RUN.
