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
PROGRAM-ID. INTRINSIC2.
DATA DIVISION.
WORKING-STORAGE SECTION.
01 R-MOD PIC S9(2).
01 R-REM PIC S9(2).
01 R-SQRT PIC 9(3).
01 R-INT PIC S9(2).
01 R-SIGN PIC S9(1).
PROCEDURE DIVISION.
MAIN.
    COMPUTE R-MOD = FUNCTION MOD(-17, 5).
    COMPUTE R-REM = FUNCTION REM(-17, 5).
    COMPUTE R-SQRT = FUNCTION SQRT(16).
    COMPUTE R-INT = FUNCTION INTEGER(-3.7).
    COMPUTE R-SIGN = FUNCTION SIGN(-5).
    DISPLAY "MOD=" R-MOD " REM=" R-REM " SQRT=" R-SQRT
        " INT=" R-INT " SIGN=" R-SIGN.
    STOP RUN.
