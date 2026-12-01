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
PROGRAM-ID. INSPECTMULTI.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-TEXT PIC X(5) VALUE "ABACA".
01 COUNT-A PIC 9(3) VALUE 0.
01 COUNT-B PIC 9(3) VALUE 0.
01 COUNT-ALL PIC 9(3) VALUE 0.
PROCEDURE DIVISION.
MAIN.
    INSPECT WS-TEXT
        TALLYING COUNT-A FOR ALL "A"
                 COUNT-B FOR ALL "B"
                 COUNT-ALL FOR CHARACTERS.
    DISPLAY "A=" COUNT-A " B=" COUNT-B " ALL=" COUNT-ALL.
    STOP RUN.
