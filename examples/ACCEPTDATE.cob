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
PROGRAM-ID. ACCEPTDATE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-DATE PIC X(6).
01 WS-TIME PIC X(6).
01 WS-DAY PIC X(5).
01 WS-DOW PIC 9.
PROCEDURE DIVISION.
MAIN.
    ACCEPT WS-DATE FROM DATE.
    ACCEPT WS-TIME FROM TIME.
    ACCEPT WS-DAY FROM DAY.
    ACCEPT WS-DOW FROM DAY-OF-WEEK.
    DISPLAY "DATE=" WS-DATE.
    DISPLAY "TIME=" WS-TIME.
    DISPLAY "DAY=" WS-DAY.
    DISPLAY "DOW=" WS-DOW.
    STOP RUN.
