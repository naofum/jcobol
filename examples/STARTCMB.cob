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
PROGRAM-ID. STARTCMB.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/start-cmp.dat"
        ORGANIZATION INDEXED
        RECORD KEY IS A-KEY.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 A-REC.
   05 A-KEY PIC X(2).
   05 A-DATA PIC X(3).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    MOVE "10" TO A-KEY.
    MOVE "AAA" TO A-DATA.
    WRITE A-REC.
    MOVE "20" TO A-KEY.
    MOVE "BBB" TO A-DATA.
    WRITE A-REC.
    MOVE "30" TO A-KEY.
    MOVE "CCC" TO A-DATA.
    WRITE A-REC.
    MOVE "40" TO A-KEY.
    MOVE "DDD" TO A-DATA.
    WRITE A-REC.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    MOVE "25" TO A-KEY.
    START FILE-A KEY IS GREATER THAN A-KEY
        INVALID KEY DISPLAY "NF-GT"
    END-START.
    READ FILE-A NEXT
        AT END DISPLAY "EOF-GT"
    END-READ.
    DISPLAY "GT=" A-KEY.
    MOVE "25" TO A-KEY.
    START FILE-A KEY IS LESS THAN A-KEY
        INVALID KEY DISPLAY "NF-LT"
    END-START.
    READ FILE-A NEXT
        AT END DISPLAY "EOF-LT"
    END-READ.
    DISPLAY "LT=" A-KEY.
    MOVE "20" TO A-KEY.
    START FILE-A KEY IS GREATER THAN OR EQUAL TO A-KEY
        INVALID KEY DISPLAY "NF-GE"
    END-START.
    READ FILE-A NEXT
        AT END DISPLAY "EOF-GE"
    END-READ.
    DISPLAY "GE=" A-KEY.
    MOVE "20" TO A-KEY.
    START FILE-A KEY IS LESS THAN OR EQUAL TO A-KEY
        INVALID KEY DISPLAY "NF-LE"
    END-START.
    READ FILE-A NEXT
        AT END DISPLAY "EOF-LE"
    END-READ.
    DISPLAY "LE=" A-KEY.
    CLOSE FILE-A.
    STOP RUN.
