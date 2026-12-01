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
PROGRAM-ID. RANDFACT.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-R PIC 9V9999.
01 WS-F PIC 9(4).
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-R = FUNCTION RANDOM.
    IF WS-R >= 0 AND WS-R < 1
        DISPLAY "RANGE-OK"
    END-IF.
    COMPUTE WS-R = FUNCTION RANDOM(42).
    IF WS-R >= 0 AND WS-R < 1
        DISPLAY "SEED-OK"
    END-IF.
    COMPUTE WS-F = FUNCTION FACTORIAL(5).
    DISPLAY "F=" WS-F.
    STOP RUN.
