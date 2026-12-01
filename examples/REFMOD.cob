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
PROGRAM-ID. REFMOD.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TEXT PIC X(10) VALUE "ABCDEFGHIJ".
01 WS-OUT PIC X(3).
PROCEDURE DIVISION.
MAIN.
    DISPLAY "S1=" WS-TEXT(3:4).
    MOVE WS-TEXT(2:3) TO WS-OUT.
    DISPLAY "S2=" WS-OUT.
    MOVE "XY" TO WS-TEXT(5:2).
    DISPLAY "S3=" WS-TEXT.
    DISPLAY "S4=" WS-TEXT(1:5) ":" WS-TEXT(7:4).
    STOP RUN.
