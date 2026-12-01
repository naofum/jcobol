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
PROGRAM-ID. AGGREGATE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-SUM PIC 9(3)V99.
01 WS-MEAN PIC 9V99.
01 WS-MED PIC 9V99.
01 WS-MAX PIC 9.
01 WS-MIN PIC 9.
01 WS-RANGE PIC 9.
01 WS-MID PIC 9V9.
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-SUM = FUNCTION SUM(1, 2, 3.5).
    COMPUTE WS-MEAN = FUNCTION MEAN(2, 4, 6).
    COMPUTE WS-MED = FUNCTION MEDIAN(1, 2, 3, 4).
    COMPUTE WS-MAX = FUNCTION MAX(3, 5, 2).
    COMPUTE WS-MIN = FUNCTION MIN(3, 5, 2).
    COMPUTE WS-RANGE = FUNCTION RANGE(3, 5, 2).
    COMPUTE WS-MID = FUNCTION MIDRANGE(3, 5, 2).
    DISPLAY "SUM=" WS-SUM.
    DISPLAY "MEAN=" WS-MEAN.
    DISPLAY "MED=" WS-MED.
    DISPLAY "MAX=" WS-MAX " MIN=" WS-MIN.
    DISPLAY "RANGE=" WS-RANGE " MID=" WS-MID.
    STOP RUN.
