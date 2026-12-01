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
PROGRAM-ID. COND88GROUP.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-GROUP.
   88 WS-AB VALUE "AB".
   05 WS-A PIC X.
   05 WS-B PIC X.
PROCEDURE DIVISION.
MAIN.
    MOVE "A" TO WS-A.
    MOVE "B" TO WS-B.
    IF WS-AB DISPLAY "AB-YES" END-IF.
    SET WS-AB TO TRUE.
    DISPLAY "V=" WS-A WS-B.
    MOVE "X" TO WS-A.
    IF WS-AB
        DISPLAY "STILL"
    ELSE
        DISPLAY "NO"
    END-IF.
    STOP RUN.
