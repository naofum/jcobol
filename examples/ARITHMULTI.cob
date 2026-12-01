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
PROGRAM-ID. ARITHMULTI.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-A PIC 9(2) VALUE 5.
01 WS-B PIC 9(2) VALUE 10.
01 WS-C PIC 9(3) VALUE 20.
01 WS-X PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    ADD WS-A TO WS-B WS-C.
    DISPLAY "B=" WS-B " C=" WS-C.
    SUBTRACT WS-A FROM WS-B WS-C.
    DISPLAY "B=" WS-B " C=" WS-C.
    ADD WS-A TO WS-B GIVING WS-X.
    DISPLAY "X=" WS-X.
    MULTIPLY WS-A BY WS-B WS-C.
    DISPLAY "MB=" WS-B " MC=" WS-C.
    DIVIDE WS-A INTO WS-B WS-C.
    DISPLAY "DB=" WS-B " DC=" WS-C.
    STOP RUN.
