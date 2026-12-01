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
       PROGRAM-ID. SQLA.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 WS-ID PIC 9(3) VALUE 10.
       01 WS-NAME PIC X(20) VALUE "SQL-A".
       01 WS-AMOUNT PIC 9(5) VALUE 123.
       01 WS-IND PIC S9(4) COMP VALUE 0.
       PROCEDURE DIVISION.
       MAIN.
           EXEC SQL
               DROP TABLE IF EXISTS SQLA_DEMO
           END-EXEC.
           EXEC SQL
               CREATE TABLE SQLA_DEMO (
                   ID INT PRIMARY KEY,
                   NAME VARCHAR(20),
                   AMT DECIMAL(5,0)
               )
           END-EXEC.
           EXEC SQL
               INSERT INTO SQLA_DEMO (ID, NAME, AMT)
               VALUES (:WS-ID, :WS-NAME, :WS-AMOUNT)
           END-EXEC.
           MOVE 10 TO WS-ID.
           EXEC SQL
               SELECT NAME, AMT
               INTO :WS-NAME, :WS-AMOUNT:WS-IND
               FROM SQLA_DEMO
               WHERE ID = :WS-ID
           END-EXEC.
           DISPLAY "SQLCODE=" SQLCODE " NAME=" WS-NAME " AMT=" WS-AMOUNT.
           EXEC SQL COMMIT END-EXEC.
           STOP RUN.
