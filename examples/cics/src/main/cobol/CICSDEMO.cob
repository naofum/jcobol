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
       PROGRAM-ID. CICSDEMO.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 WS-NAME PIC X(20) VALUE SPACES.
       01 WS-MESSAGE PIC X(40) VALUE SPACES.
       01 WS-COUNT PIC 9(5) VALUE 0.
       01 WS-RESP PIC S9(4) COMP VALUE 0.
       PROCEDURE DIVISION.
       MAIN.
           EXEC CICS
               GET CONTAINER('name') INTO(WS-NAME)
               RESP(WS-RESP)
           END-EXEC.
           IF WS-RESP = DFHRESP(NOTFND)
               MOVE "guest" TO WS-NAME
           END-IF.
           EXEC CICS
               READQ TS QUEUE('DEMOCOUNT') INTO(WS-COUNT)
               ITEM(1) RESP(WS-RESP)
           END-EXEC.
           IF WS-RESP = DFHRESP(QIDERR)
               MOVE 0 TO WS-COUNT
           END-IF.
           ADD 1 TO WS-COUNT.
           IF WS-RESP = DFHRESP(QIDERR)
               EXEC CICS
                   WRITEQ TS QUEUE('DEMOCOUNT') FROM(WS-COUNT)
               END-EXEC
           ELSE
               EXEC CICS
                   WRITEQ TS QUEUE('DEMOCOUNT') FROM(WS-COUNT)
                   ITEM(1) REWRITE
               END-EXEC
           END-IF.
           STRING "Hello, " DELIMITED BY SIZE
                  WS-NAME DELIMITED BY SPACE
               INTO WS-MESSAGE
           END-STRING.
           EXEC CICS
               PUT CONTAINER('message') FROM(WS-MESSAGE)
           END-EXEC.
           EXEC CICS
               PUT CONTAINER('count') FROM(WS-COUNT)
           END-EXEC.
           EXEC CICS RETURN END-EXEC.
