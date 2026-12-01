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
PROGRAM-ID. DATEINT.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-I PIC 9(9).
01 WS-I2 PIC 9(9).
01 WS-D PIC X(8).
01 WS-YD PIC X(7).
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-I = FUNCTION INTEGER-OF-DATE(20260226).
    MOVE FUNCTION DATE-OF-INTEGER(WS-I) TO WS-D.
    MOVE FUNCTION DAY-OF-INTEGER(WS-I) TO WS-YD.
    COMPUTE WS-I2 = FUNCTION INTEGER-OF-DAY(2026057).
    DISPLAY "DATE=" WS-D.
    DISPLAY "YEARDAY=" WS-YD.
    IF WS-I = WS-I2
        DISPLAY "ROUNDTRIP"
    END-IF.
    STOP RUN.
