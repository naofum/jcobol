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
PROGRAM-ID. FLOAT.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 F1 COMP-1.
01 F2 USAGE COMP-2.
01 N PIC 9(3)V99.
PROCEDURE DIVISION.
MAIN.
    MOVE 12.5 TO F1.
    MOVE -3.25 TO F2.
    MOVE F1 TO N.
    DISPLAY "N1=" N.
    COMPUTE N = F1 + F2.
    DISPLAY "N2=" N.
    DISPLAY "D1=" F1.
    DISPLAY "D2=" F2.
    ADD 0.5 TO F1.
    DISPLAY "A1=" F1.
    STOP RUN.
