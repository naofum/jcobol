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
PROGRAM-ID. NUMVALC.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-A PIC S9(5)V99.
01 WS-B PIC S9(5)V99.
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-A = FUNCTION NUMVAL-C("$1,234.50").
    DISPLAY "A=" WS-A.
    COMPUTE WS-B = FUNCTION NUMVAL-C("($1,234.50)").
    DISPLAY "B=" WS-B.
    COMPUTE WS-A = FUNCTION NUMVAL("1,234.50").
    DISPLAY "C=" WS-A.
    STOP RUN.
