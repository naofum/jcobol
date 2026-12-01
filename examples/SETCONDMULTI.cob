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
PROGRAM-ID. SETCONDMULTI.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 FLAG-A PIC X VALUE "N".
   88 A-ON VALUE "Y".
01 FLAG-B PIC X VALUE "N".
   88 B-ON VALUE "Y".
PROCEDURE DIVISION.
MAIN.
    SET A-ON B-ON TO TRUE.
    DISPLAY "T=" FLAG-A FLAG-B.
    SET A-ON B-ON TO FALSE.
    DISPLAY "F=" FLAG-A FLAG-B.
    STOP RUN.
