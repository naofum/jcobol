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
PROGRAM-ID. MATHINTR.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-R PIC 9V9999.
01 WS-HALF PIC 9V9999.
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-R = FUNCTION PI.
    IF WS-R > 3.14 AND WS-R < 3.15
        DISPLAY "PI-OK"
    END-IF.
    COMPUTE WS-HALF = FUNCTION PI / 2.
    COMPUTE WS-R = FUNCTION SIN(WS-HALF).
    IF WS-R > 0.99 AND WS-R < 1.01
        DISPLAY "SIN-OK"
    END-IF.
    COMPUTE WS-R = FUNCTION LOG(FUNCTION E).
    IF WS-R > 0.99 AND WS-R < 1.01
        DISPLAY "LOG-OK"
    END-IF.
    STOP RUN.
