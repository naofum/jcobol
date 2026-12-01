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
PROGRAM-ID. ALTERMULTI.
PROCEDURE DIVISION.
MAIN.
    ALTER SKIP-A TO PROCEED TO TARGET-B,
          SKIP-B TO PROCEED TO TARGET-C.
    GO TO SKIP-A.
SKIP-A.
    GO TO TARGET-A.
TARGET-A.
    DISPLAY "A".
    STOP RUN.
TARGET-B.
    DISPLAY "B".
    GO TO SKIP-B.
SKIP-B.
    GO TO TARGET-D.
TARGET-C.
    DISPLAY "C".
    STOP RUN.
TARGET-D.
    DISPLAY "D".
    STOP RUN.
