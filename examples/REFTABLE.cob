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
PROGRAM-ID. REFTABLE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-T.
   05 WS-V OCCURS 2 TIMES PIC X(5).
PROCEDURE DIVISION.
MAIN.
    MOVE "ABCDE" TO WS-V(1).
    MOVE "XYZ" TO WS-V(2).
    DISPLAY "S=" WS-V(1)(2:3).
    MOVE WS-V(2)(1:2) TO WS-V(1)(4:2).
    DISPLAY "V=" WS-V(1).
    STOP RUN.
