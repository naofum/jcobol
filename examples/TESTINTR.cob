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
PROGRAM-ID. TESTINTR.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-R PIC 9.
PROCEDURE DIVISION.
MAIN.
    COMPUTE WS-R = FUNCTION TEST-NUMVAL("123.45").
    DISPLAY "N1=" WS-R.
    COMPUTE WS-R = FUNCTION TEST-NUMVAL("12A").
    DISPLAY "N2=" WS-R.
    COMPUTE WS-R = FUNCTION TEST-NUMVAL-C("$1,234.50").
    DISPLAY "C1=" WS-R.
    COMPUTE WS-R = FUNCTION TEST-DATE-YYYYMMDD(20260228).
    DISPLAY "D1=" WS-R.
    COMPUTE WS-R = FUNCTION TEST-DATE-YYYYMMDD(20260229).
    DISPLAY "D2=" WS-R.
    COMPUTE WS-R = FUNCTION TEST-DAY-YYYYDDD(2026365).
    DISPLAY "Y1=" WS-R.
    COMPUTE WS-R = FUNCTION TEST-DAY-YYYYDDD(2026367).
    DISPLAY "Y2=" WS-R.
    STOP RUN.
