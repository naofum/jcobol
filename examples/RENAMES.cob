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
PROGRAM-ID. RENAMES.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-REC.
   05 WS-A PIC X(3) VALUE "ABC".
   05 WS-B PIC X(2) VALUE "DE".
   05 WS-C PIC X(3) VALUE "FGH".
66 WS-AB RENAMES WS-A THRU WS-B.
66 WS-BC RENAMES WS-B THRU WS-C.
01 WS-OUT PIC X(5).
PROCEDURE DIVISION.
MAIN.
    MOVE WS-AB TO WS-OUT.
    DISPLAY "AB=" WS-OUT.
    IF WS-AB = "ABCDE"
        DISPLAY "EQ"
    END-IF.
    MOVE WS-BC TO WS-OUT.
    DISPLAY "BC=" WS-OUT.
    MOVE "XY" TO WS-B.
    DISPLAY "AB2=" WS-AB.
    INITIALIZE WS-AB.
    DISPLAY "I=[" WS-AB "]".
    DISPLAY "C=" WS-C.
    STOP RUN.
