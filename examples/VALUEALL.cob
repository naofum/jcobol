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
PROGRAM-ID. VALUEALL.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-D PIC X(7) VALUE ALL "AB".
01 WS-Z PIC X(3) VALUE ALL "0".
01 WS-S PIC X(4) VALUE ALL SPACE.
PROCEDURE DIVISION.
MAIN.
    DISPLAY WS-D.
    DISPLAY WS-Z.
    IF WS-S = SPACES
        DISPLAY "SPACE-OK"
    END-IF.
    STOP RUN.
