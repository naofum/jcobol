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
PROGRAM-ID. ORDAGG.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-MAX-POS PIC 9.
01 WS-MIN-POS PIC 9.
01 WS-TIE-POS PIC 9.
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-MAX-POS = FUNCTION ORD-MAX(3, 5, 2).
    COMPUTE WS-MIN-POS = FUNCTION ORD-MIN(3, 5, 2).
    COMPUTE WS-TIE-POS = FUNCTION ORD-MAX(5, 3, 5).
    DISPLAY "MAXP=" WS-MAX-POS
        " MINP=" WS-MIN-POS
        " TIE=" WS-TIE-POS.
    STOP RUN.
