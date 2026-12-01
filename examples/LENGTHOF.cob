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
PROGRAM-ID. LENGTHOF.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-A PIC X(5).
01 WS-G.
   05 G1 PIC X(2).
   05 G2 PIC 9(3).
01 WS-L PIC 9(2).
01 WS-LG PIC 9(2).
01 WS-N PIC N(4).
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-L = LENGTH OF WS-A.
    COMPUTE WS-LG = LENGTH OF WS-G.
    DISPLAY "L=" WS-L " LG=" WS-LG.
    DISPLAY "D=" LENGTH OF WS-G.
    COMPUTE WS-LG = FUNCTION BYTE-LENGTH(WS-N).
    DISPLAY "B=" WS-LG.
    STOP RUN.
