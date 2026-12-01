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
PROGRAM-ID. REDEFINESOCCURS.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-BYTES PIC X(8).
01 WS-CHARS REDEFINES WS-BYTES.
   05 WS-CHAR PIC X OCCURS 8 TIMES.
01 WS-RAW PIC X(8).
01 WS-TABLE REDEFINES WS-RAW.
   05 WS-ENTRY OCCURS 4 TIMES.
      10 WS-CODE PIC X(2).
PROCEDURE DIVISION.
MAIN.
    MOVE "A1B2C3D4" TO WS-BYTES.
    DISPLAY "C2=" WS-CHAR(2) " C8=" WS-CHAR(8).
    MOVE "0102030405060708" TO WS-RAW.
    DISPLAY "T3=" WS-CODE(3).
    STOP RUN.
