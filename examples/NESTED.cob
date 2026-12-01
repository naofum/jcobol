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
PROGRAM-ID. OUTER.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-IN PIC 9(2) VALUE 6.
01 WS-OUT PIC 9(4).
PROCEDURE DIVISION.
MAIN.
    CALL "INNER" USING WS-IN RETURNING WS-OUT.
    DISPLAY "OUT=" WS-OUT.
    STOP RUN.
IDENTIFICATION DIVISION.
PROGRAM-ID. INNER.
DATA DIVISION.
LINKAGE SECTION.
01 L-IN PIC 9(2).
01 L-OUT PIC 9(4).
PROCEDURE DIVISION USING L-IN RETURNING L-OUT.
MAIN.
    COMPUTE L-OUT = L-IN * 3.
    EXIT PROGRAM.
END PROGRAM INNER.
END PROGRAM OUTER.
