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
       PROGRAM-ID. SQLD.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 WS-ROWS.
          05 WS-ROW OCCURS 3 TIMES.
             10 WS-ID PIC 9(3).
             10 WS-NAME PIC X(10).
       01 WS-SQL PIC X(100) VALUE SPACES.
       EXEC SQL
           DECLARE C1 CURSOR FOR S1
       END-EXEC.
       PROCEDURE DIVISION.
       MAIN.
           EXEC SQL
               DROP TABLE IF EXISTS SQLD_DEMO
           END-EXEC.
           EXEC SQL
               CREATE TABLE SQLD_DEMO (
                   ID INT PRIMARY KEY,
                   NAME VARCHAR(10)
               )
           END-EXEC.
           MOVE 1 TO WS-ID(1).
           MOVE "ONE" TO WS-NAME(1).
           MOVE 2 TO WS-ID(2).
           MOVE "TWO" TO WS-NAME(2).
           MOVE 3 TO WS-ID(3).
           MOVE "THREE" TO WS-NAME(3).
           EXEC SQL
               INSERT INTO SQLD_DEMO (ID, NAME)
               VALUES (:WS-ID(1), :WS-NAME(1))
           END-EXEC.
           EXEC SQL
               INSERT INTO SQLD_DEMO (ID, NAME)
               VALUES (:WS-ID(2), :WS-NAME(2))
           END-EXEC.
           EXEC SQL
               INSERT INTO SQLD_DEMO (ID, NAME)
               VALUES (:WS-ID(3), :WS-NAME(3))
           END-EXEC.
           MOVE "SELECT ID, NAME FROM SQLD_DEMO ORDER BY ID" TO WS-SQL.
           EXEC SQL PREPARE S1 FROM :WS-SQL END-EXEC.
           EXEC SQL OPEN C1 END-EXEC.
           PERFORM UNTIL SQLCODE = 100
               EXEC SQL
                   FETCH C1 INTO :WS-ID(1), :WS-NAME(1)
               END-EXEC
               IF SQLCODE = 0
                   DISPLAY "ROW=" WS-ID(1) ":" WS-NAME(1)
               END-IF
           END-PERFORM.
           EXEC SQL CLOSE C1 END-EXEC.
           MOVE "SELECT NAME FROM SQLD_DEMO WHERE ID = 2" TO WS-SQL.
           EXEC SQL PREPARE S2 FROM :WS-SQL END-EXEC.
           EXEC SQL EXECUTE S2 INTO :WS-NAME(2) END-EXEC.
           DISPLAY "DYNAMIC=" WS-NAME(2).
           EXEC SQL COMMIT END-EXEC.
           STOP RUN.
