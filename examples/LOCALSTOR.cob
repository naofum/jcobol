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
PROGRAM-ID. LOCALSTOR.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-A PIC 9(2) VALUE 1.
LOCAL-STORAGE SECTION.
01 LS-NUM PIC 9(2) VALUE 5.
PROCEDURE DIVISION.
MAIN.
    ADD 1 TO LS-NUM.
    ADD 2 TO WS-A.
    DISPLAY "LS=" LS-NUM "WS=" WS-A.
    STOP RUN.
