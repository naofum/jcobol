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
PROGRAM-ID. EVALUATEDEMO.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 GRADE PIC X(1) VALUE "B".
PROCEDURE DIVISION.
MAIN.
    EVALUATE GRADE
        WHEN "A"
            DISPLAY "EXCELLENT"
        WHEN "B"
            DISPLAY "GOOD"
        WHEN OTHER
            DISPLAY "UNKNOWN"
    END-EVALUATE.
    STOP RUN.
