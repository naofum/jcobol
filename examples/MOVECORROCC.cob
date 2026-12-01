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
PROGRAM-ID. MOVECORROCC.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 SRC-GROUP.
   05 SRC-ITEM OCCURS 2 TIMES.
      10 WS-KEY PIC X(2).
      10 NUM PIC 9(2).
01 DST-GROUP.
   05 DST-ITEM OCCURS 2 TIMES.
      10 WS-KEY PIC X(2).
      10 NUM PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    MOVE "AB12CD34" TO SRC-GROUP.
    MOVE "EE99FF88" TO DST-GROUP.
    MOVE CORRESPONDING SRC-GROUP TO DST-GROUP.
    DISPLAY DST-GROUP.
    STOP RUN.
