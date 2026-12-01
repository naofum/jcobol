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
       PROGRAM-ID. CICSHELLO.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 WS-NAME PIC X(20) VALUE SPACES.
       01 WS-MESSAGE PIC X(40) VALUE SPACES.
       01 WS-CODE PIC 9(3) VALUE 0.
       01 WS-RESP PIC S9(4) COMP VALUE 0.
       01 WS-USER PIC X(8) VALUE SPACES.
       PROCEDURE DIVISION.
       MAIN.
           EXEC CICS
               GET CONTAINER('name') INTO(WS-NAME)
               RESP(WS-RESP)
           END-EXEC.
           IF WS-RESP = DFHRESP(NOTFND)
               MOVE "Hello, guest" TO WS-MESSAGE
           ELSE
               STRING "Hello, " DELIMITED BY SIZE
                      WS-NAME DELIMITED BY SPACE
                   INTO WS-MESSAGE
               END-STRING
           END-IF.
           EXEC CICS
               ASSIGN USERID(WS-USER)
           END-EXEC.
           EXEC CICS
               PUT CONTAINER('message') FROM(WS-MESSAGE)
           END-EXEC.
           EXEC CICS
               PUT CONTAINER('user') FROM(WS-USER)
           END-EXEC.
           EXEC CICS
               PUT CONTAINER('code') FROM(WS-CODE)
           END-EXEC.
           EXEC CICS RETURN END-EXEC.
