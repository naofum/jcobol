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
PROGRAM-ID. ROUNDED.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 A PIC 9V99 VALUE 1.25.
01 B PIC 9V9.
01 C PIC 9V9.
PROCEDURE DIVISION.
MAIN.
    COMPUTE B = A.
    COMPUTE C ROUNDED = A.
    IF B = 1.2 DISPLAY "TRUNC" END-IF.
    IF C = 1.3 DISPLAY "ROUND" END-IF.
    ADD 0.01 TO A GIVING B ROUNDED.
    IF B = 1.3 DISPLAY "ADD-ROUND" END-IF.
    DIVIDE 2 INTO A GIVING C ROUNDED.
    IF C = 0.6 DISPLAY "DIV-ROUND" END-IF.
    STOP RUN.
