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
PROGRAM-ID. QUALSUB.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 GA.
   05 TBL OCCURS 2 TIMES PIC X(3).
01 GB.
   05 TBL OCCURS 2 TIMES PIC X(3).
PROCEDURE DIVISION.
MAIN.
    MOVE "AAA" TO TBL OF GA(1).
    MOVE "BBB" TO TBL OF GB(1).
    DISPLAY "A=" TBL OF GA(1) "B=" TBL OF GB(1).
    DISPLAY "S=" TBL OF GA(1)(1:2).
    STOP RUN.
