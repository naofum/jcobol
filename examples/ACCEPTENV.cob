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
PROGRAM-ID. ACCEPTENV.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-ENV PIC X(10).
01 WS-NAME PIC X(10) VALUE "PATH".
PROCEDURE DIVISION.
MAIN.
    ACCEPT WS-ENV FROM ENVIRONMENT "PATH".
    IF WS-ENV = SPACES
        DISPLAY "PATH-EMPTY"
    ELSE
        DISPLAY "PATH-FOUND"
    END-IF.
    ACCEPT WS-ENV FROM ENVIRONMENT WS-NAME.
    IF WS-ENV = SPACES
        DISPLAY "NAME-EMPTY"
    ELSE
        DISPLAY "NAME-FOUND"
    END-IF.
    ACCEPT WS-ENV
        FROM ENVIRONMENT "JCOBOL_MISSING_ENV_VAR_123".
    IF WS-ENV = SPACES
        DISPLAY "MISSING-EMPTY"
    ELSE
        DISPLAY "MISSING-FOUND"
    END-IF.
    STOP RUN.
