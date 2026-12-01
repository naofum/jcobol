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
PROGRAM-ID. MIXPIC.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-ALPHA PIC A(5) VALUE "HELLO".
01 WS-MIX PIC X(3)9(2) VALUE "ABC12".
01 WS-GROUP.
   05 WS-PREFIX PIC X(2) VALUE "XY".
   05 WS-NUMBER PIC 9(3) VALUE 123.
01 WS-SAME PIC X(2)9(3).
01 WS-OUT PIC X(5).
PROCEDURE DIVISION.
MAIN.
    DISPLAY "A=" WS-ALPHA.
    DISPLAY "M=" WS-MIX.
    MOVE WS-GROUP TO WS-SAME.
    DISPLAY "G=" WS-SAME.
    MOVE WS-MIX TO WS-OUT.
    DISPLAY "O=" WS-OUT.
    STOP RUN.
