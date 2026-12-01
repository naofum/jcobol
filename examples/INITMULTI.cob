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
PROGRAM-ID. INITMULTI.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-MATRIX.
   05 WS-ROW OCCURS 2 TIMES.
      10 WS-COL OCCURS 2 TIMES.
         15 WS-VAL PIC 9(2) VALUE 1.
PROCEDURE DIVISION.
MAIN.
    INITIALIZE WS-MATRIX REPLACING NUMERIC BY 9.
    IF WS-VAL(1, 1) = 9 AND WS-VAL(2, 2) = 9
        DISPLAY "INIT9"
    END-IF.
    STOP RUN.
