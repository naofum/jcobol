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
PROGRAM-ID. CMDLINE.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-CMD PIC X(20).
PROCEDURE DIVISION.
MAIN.
    ACCEPT WS-CMD FROM COMMAND-LINE.
    DISPLAY "C=[" WS-CMD "]".
    STOP RUN.
