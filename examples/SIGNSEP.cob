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
PROGRAM-ID. SIGNSEP.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-LEAD PIC S9(3) SIGN IS LEADING SEPARATE.
01 WS-LEAD-VIEW REDEFINES WS-LEAD PIC X(4).
01 WS-TRAIL PIC S9(3) SIGN IS TRAILING SEPARATE.
01 WS-TRAIL-VIEW REDEFINES WS-TRAIL PIC X(4).
PROCEDURE DIVISION.
MAIN.
    MOVE -42 TO WS-LEAD.
    DISPLAY "L=" WS-LEAD-VIEW.
    MOVE 8 TO WS-TRAIL.
    DISPLAY "T=" WS-TRAIL-VIEW.
    MOVE "-123" TO WS-LEAD.
    DISPLAY "V=" WS-LEAD.
    STOP RUN.
