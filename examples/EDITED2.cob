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
PROGRAM-ID. EDITED2.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 ED-V PIC Z(3)V99.
01 ED-B PIC $9(4).99 BLANK WHEN ZERO.
01 WS-NUM PIC 9(3)V99.
PROCEDURE DIVISION.
MAIN.
    MOVE 12.34 TO ED-V.
    DISPLAY "V=" ED-V.
    MOVE ED-V TO WS-NUM.
    DISPLAY "N=" WS-NUM.
    MOVE 0 TO ED-B.
    IF ED-B = SPACES
        DISPLAY "B= BLANK"
    ELSE
        DISPLAY "B= NOT-BLANK"
    END-IF.
    MOVE 123.45 TO ED-B.
    DISPLAY "B2=" ED-B.
    STOP RUN.
