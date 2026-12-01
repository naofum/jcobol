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
PROGRAM-ID. ENTRYDEMO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-A PIC X(3) VALUE "XXX".
PROCEDURE DIVISION.
MAIN.
    CALL "ENTRYSUB".
    DISPLAY "A1=" WS-A.
    CALL "ALTSUB" USING WS-A.
    DISPLAY "A2=" WS-A.
    STOP RUN.
IDENTIFICATION DIVISION.
PROGRAM-ID. ENTRYSUB.
DATA DIVISION.
LINKAGE SECTION.
01 L-A PIC X(3).
PROCEDURE DIVISION.
MAIN.
    DISPLAY "MAIN".
    GOBACK.
ALT-ENTRY.
    ENTRY "ALTSUB" USING L-A.
    MOVE "ALT" TO L-A.
    DISPLAY "ALT".
    GOBACK.
END PROGRAM ENTRYSUB.
END PROGRAM ENTRYDEMO.
