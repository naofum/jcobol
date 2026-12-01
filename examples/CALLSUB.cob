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
PROGRAM-ID. CALLSUB.
DATA DIVISION.
LINKAGE SECTION.
01 L-REC.
   05 L-NAME PIC X(5).
   05 L-NUM PIC 9(2).
01 L-EXTRA PIC 9(2).
PROCEDURE DIVISION USING L-REC L-EXTRA.
MAIN.
    DISPLAY "NP=" NUMBER-OF-CALL-PARAMETERS.
    MOVE "SUBOK" TO L-NAME.
    ADD 10 TO L-NUM.
    ADD 10 TO L-EXTRA.
    GOBACK RETURNING L-EXTRA.
