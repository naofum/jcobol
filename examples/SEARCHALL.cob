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
PROGRAM-ID. SEARCHALL.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 WS-KEYS.
   05 WS-KEY PIC X(2) OCCURS 5 TIMES
      ASCENDING KEY IS WS-KEY
      INDEXED BY WS-IX.
01 WS-NAMES.
   05 WS-NAME PIC X(3) OCCURS 5 TIMES.
01 WS-TARGET PIC X(2) VALUE "30".
PROCEDURE DIVISION.
MAIN.
    MOVE "10" TO WS-KEY(1).
    MOVE "20" TO WS-KEY(2).
    MOVE "30" TO WS-KEY(3).
    MOVE "40" TO WS-KEY(4).
    MOVE "50" TO WS-KEY(5).
    MOVE "AAA" TO WS-NAME(1).
    MOVE "BBB" TO WS-NAME(2).
    MOVE "CCC" TO WS-NAME(3).
    MOVE "DDD" TO WS-NAME(4).
    MOVE "EEE" TO WS-NAME(5).
    SEARCH ALL WS-KEY
        AT END DISPLAY "NOT FOUND"
        WHEN WS-KEY(WS-IX) = WS-TARGET
            DISPLAY "FOUND" WS-NAME(WS-IX) "AT" WS-IX
    END-SEARCH.
    MOVE "35" TO WS-TARGET.
    SEARCH ALL WS-KEY
        AT END DISPLAY "NOT FOUND"
        WHEN WS-KEY(WS-IX) = WS-TARGET
            DISPLAY "FOUND" WS-NAME(WS-IX)
    END-SEARCH.
    STOP RUN.
