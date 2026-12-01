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
PROGRAM-ID. CALLDEMO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-REC.
   05 WS-NAME PIC X(5).
   05 WS-NUM PIC 9(2) VALUE 5.
01 WS-NUM2 PIC 9(2) VALUE 7.
01 WS-RET PIC X(2).
01 WS-PGM PIC X(7) VALUE "CALLSUB".
PROCEDURE DIVISION.
MAIN.
    CALL "CALLSUB" USING WS-REC BY CONTENT WS-NUM2 RETURNING WS-RET.
    DISPLAY "NAME=" WS-NAME.
    DISPLAY "NUM=" WS-NUM.
    DISPLAY "NUM2=" WS-NUM2.
    DISPLAY "RET=" WS-RET.
    CALL WS-PGM USING WS-REC WS-NUM2.
    DISPLAY "NUM3=" WS-NUM2.
    DISPLAY "NUM4=" WS-NUM.
    CALL "NO-SUCH-PROG"
        ON EXCEPTION DISPLAY "ON-EXCEPTION"
        NOT ON EXCEPTION DISPLAY "NOT-ON-EXCEPTION"
    END-CALL.
    STOP RUN.
