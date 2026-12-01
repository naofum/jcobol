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
PROGRAM-ID. INITREDEF.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-REC.
   05 WS-NUM PIC 9(3) VALUE 123.
   05 WS-TEXT REDEFINES WS-NUM PIC X(3).
   05 WS-TAIL PIC X(2) VALUE "AB".
PROCEDURE DIVISION.
MAIN.
    INITIALIZE WS-REC.
    DISPLAY "N=[" WS-NUM "]".
    DISPLAY "T=[" WS-TEXT "]".
    DISPLAY "M=[" WS-TAIL "]".
    STOP RUN.
