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
PROGRAM-ID. SYNC.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-R.
   05 WS-A PIC X.
   05 WS-B PIC S9(4) COMP SYNC.
   05 WS-C PIC X.
   05 WS-D PIC S9(5) COMP SYNC.
   05 WS-E PIC X.
01 WS-L PIC 9(2).
01 WS-PAD PIC X.
01 WS-T.
   05 WS-TA PIC X.
   05 WS-TB PIC S9(4) COMP SYNC OCCURS 2 TIMES.
   05 WS-TC PIC X.
01 WS-L2 PIC 9(2).
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-L = LENGTH OF WS-R.
    DISPLAY "LEN=" WS-L.
    MOVE 1234 TO WS-B.
    MOVE 12345 TO WS-D.
    DISPLAY WS-B WS-D.
    COMPUTE WS-L2 = LENGTH OF WS-T.
    DISPLAY "TL=" WS-L2.
    MOVE 111 TO WS-TB(1).
    MOVE 222 TO WS-TB(2).
    DISPLAY WS-TB(1) WS-TB(2).
    STOP RUN.
