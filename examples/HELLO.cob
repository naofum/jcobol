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
PROGRAM-ID. HELLO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-NAME PIC X(5) VALUE "WORLD".
01 WS-NUM PIC 9(3) VALUE 41.
01 WS-JPN PIC N(3) VALUE "日本語".
PROCEDURE DIVISION.
MAIN.
    DISPLAY "HELLO" WS-NAME.
    ADD 1 TO WS-NUM.
    IF WS-NUM = 42 THEN
        DISPLAY "ANSWER" WS-NUM
    END-IF.
    DISPLAY "JAPANESE" WS-JPN.
    PERFORM SAY-BY.
    STOP RUN.
SAY-BY.
    DISPLAY "BYE".
