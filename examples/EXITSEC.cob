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
PROGRAM-ID. EXITSEC.
PROCEDURE DIVISION.
MAIN SECTION.
M1.
    DISPLAY "A".
    PERFORM SUB-SECTION.
    DISPLAY "B".
    GO TO G-SECTION.
M2.
    DISPLAY "NOPE1".
SUB-SECTION SECTION.
S1.
    DISPLAY "S1".
    EXIT SECTION.
    DISPLAY "NOPE2".
S2.
    DISPLAY "S2".
G-SECTION SECTION.
G1.
    DISPLAY "G1".
    EXIT SECTION.
    DISPLAY "NOPE3".
G2.
    DISPLAY "G2".
AFTER-SECTION SECTION.
A1.
    DISPLAY "AFTER".
    STOP RUN.
