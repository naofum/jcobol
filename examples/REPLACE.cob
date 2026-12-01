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
PROGRAM-ID. REPLACEDEMO.
REPLACE ==ws-orig== BY ==WS-RENAMED==.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-ORIG PIC X(5) VALUE "HELLO".
01 WS-RENAMED-2 PIC X(3) VALUE "ABC".
PROCEDURE DIVISION.
MAIN.
    DISPLAY WS-RENAMED.
    DISPLAY WS-RENAMED-2.
    REPLACE OFF.
    DISPLAY "DONE".
    STOP RUN.
