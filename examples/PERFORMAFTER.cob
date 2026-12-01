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
PROGRAM-ID. PERFORMAFTER.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 I PIC 9(1).
01 J PIC 9(1).
PROCEDURE DIVISION.
MAIN.
    PERFORM VARYING I FROM 1 BY 1 UNTIL I > 2
        AFTER J FROM 1 BY 1 UNTIL J > 2
        DISPLAY I J
    END-PERFORM.
    STOP RUN.
