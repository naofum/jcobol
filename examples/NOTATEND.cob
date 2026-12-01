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
PROGRAM-ID. NOTATEND.
ENVIRONMENT DIVISION.
INPUT-OUTPUT SECTION.
FILE-CONTROL.
    SELECT FILE-A ASSIGN TO "build/not-at-end.dat" ORGANIZATION SEQUENTIAL.
DATA DIVISION.
FILE SECTION.
FD FILE-A.
01 A-REC PIC X(1).
PROCEDURE DIVISION.
MAIN.
    OPEN OUTPUT FILE-A.
    MOVE "A" TO A-REC.
    WRITE A-REC.
    MOVE "B" TO A-REC.
    WRITE A-REC.
    CLOSE FILE-A.
    OPEN INPUT FILE-A.
    READ FILE-A
        AT END DISPLAY "EOF1"
        NOT AT END DISPLAY "GOT=" A-REC
    END-READ.
    READ FILE-A
        AT END DISPLAY "EOF2"
        NOT AT END DISPLAY "GOT=" A-REC
    END-READ.
    READ FILE-A
        AT END DISPLAY "EOF3"
        NOT AT END DISPLAY "GOT=" A-REC
    END-READ.
    CLOSE FILE-A.
    STOP RUN.
