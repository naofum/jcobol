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
PROGRAM-ID. EDITED.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 ED-1 PIC Z(5).
01 ED-2 PIC Z,ZZ9.99.
01 ED-3 PIC $9(4).99.
01 ED-4 PIC 9(4)-.
01 ED-5 PIC +9(4).
01 ED-6 PIC **9(3).
01 ED-7 PIC 9(3).99.
01 ED-8 PIC 9(3)CR.
01 ED-9 PIC Z(4)9.
01 ED-10 PIC $$$9.
01 ED-Z PIC Z,ZZ9.99.
01 WS-NUM PIC 9(3)V99.
PROCEDURE DIVISION.
MAIN.
    MOVE 123 TO ED-1.
    MOVE 1234.56 TO ED-2.
    MOVE 1234.56 TO ED-3.
    MOVE -1234 TO ED-4.
    MOVE -1234 TO ED-5.
    MOVE 12 TO ED-6.
    MOVE 123.45 TO ED-7.
    MOVE -123 TO ED-8.
    MOVE 12 TO ED-9.
    MOVE 12 TO ED-10.
    MOVE 0 TO ED-Z.
    DISPLAY "E1=[" ED-1 "]".
    DISPLAY "E2=[" ED-2 "]".
    DISPLAY "E3=[" ED-3 "]".
    DISPLAY "E4=[" ED-4 "]".
    DISPLAY "E5=[" ED-5 "]".
    DISPLAY "E6=[" ED-6 "]".
    DISPLAY "E7=[" ED-7 "]".
    DISPLAY "E8=[" ED-8 "]".
    DISPLAY "E9=[" ED-9 "]".
    DISPLAY "E10=[" ED-10 "]".
    DISPLAY "EZ=[" ED-Z "]".
    MOVE ED-7 TO WS-NUM.
    COMPUTE WS-NUM = WS-NUM + 0.01.
    DISPLAY "N=" WS-NUM.
    MOVE "987.65" TO ED-7.
    DISPLAY "S=" ED-7.
    INITIALIZE ED-1.
    DISPLAY "EI=[" ED-1 "]".
    STOP RUN.
