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
PROGRAM-ID. EDSIZE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-ED PIC Z(3).
01 ED2 PIC $9(3).99.
PROCEDURE DIVISION.
MAIN.
    ADD 5 TO WS-ED
        ON SIZE ERROR DISPLAY "E1"
        NOT ON SIZE ERROR DISPLAY "OK1"
    END-ADD.
    MOVE 999 TO WS-ED.
    ADD 5 TO WS-ED
        ON SIZE ERROR DISPLAY "E2"
        NOT ON SIZE ERROR DISPLAY "OK2"
    END-ADD.
    MOVE 1.25 TO ED2.
    ADD 2.50 TO ED2
        ON SIZE ERROR DISPLAY "E3"
        NOT ON SIZE ERROR DISPLAY "OK3"
    END-ADD.
    MOVE 999.99 TO ED2.
    ADD 0.01 TO ED2
        ON SIZE ERROR DISPLAY "E4"
        NOT ON SIZE ERROR DISPLAY "OK4"
    END-ADD.
    STOP RUN.
