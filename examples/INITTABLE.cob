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
PROGRAM-ID. INITTABLE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TABLE.
   05 WS-ENTRY OCCURS 2 TIMES.
      10 WS-NUM PIC 9(2) VALUE 1.
      10 WS-TXT PIC X VALUE "A".
PROCEDURE DIVISION.
MAIN.
    INITIALIZE WS-TABLE.
    IF WS-NUM(1) = 0 AND WS-TXT(1) = SPACE
        DISPLAY "OK1"
    END-IF.
    IF WS-NUM(2) = 0 AND WS-TXT(2) = SPACE
        DISPLAY "OK2"
    END-IF.
    STOP RUN.
