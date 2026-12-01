# Copyright 2026 Naofumi Fukue
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

# Per-program settings for difftest.ps1.
#   Skip     : not a stand-alone main program
#   Subs     : subprograms compiled together with the main program
#   Args     : command-line arguments
#   Input    : standard input
#   Legacy   : run jcobol with --legacy (CP932)
#   Volatile : output depends on time or randomness
#   Known    : documented, accepted difference (reported as KNOWN)
#   Note     : free-form remark shown in the report
@{
    Cases = @{
        CALLSUB   = @{ Skip = $true }
        PRCRETSUB = @{ Skip = $true }
        CALL      = @{ Subs = @("CALLSUB"); Known = "jcobol extension: alphanumeric CALL RETURNING item" }
        PRCRET    = @{ Subs = @("PRCRETSUB"); Known = "GnuCOBOL 3.1.2 crashes (SIGSEGV) on CALL RETURNING" }
        NESTED    = @{ Known = "GnuCOBOL 3.1.2 crashes (SIGSEGV) on CALL RETURNING" }
        CMDLINE   = @{ Args = @("ONE", "TWO") }
        ACCEPT    = @{ Input = "HELLO`n42`n" }
        JAPANESE  = @{ Legacy = $true; Known = "PIC N width differs (GnuCOBOL: 2 bytes per character)" }
        HELLO     = @{ Known = "PIC N width differs (GnuCOBOL: 2 bytes per character)" }
        NATJUST   = @{ Known = "GnuCOBOL compares PIC N literals differently" }
        CORROCC   = @{ Known = "jcobol extension: CORRESPONDING includes OCCURS items" }
        MOVECORROCC = @{ Known = "jcobol extension: CORRESPONDING includes OCCURS items" }
        ISAMTX    = @{ Known = "GnuCOBOL has no COMMIT / ROLLBACK journal" }
        NUMVALC   = @{ Known = "jcobol extension: NUMVAL commas, NUMVAL-C parentheses" }
        SIGNLEAD  = @{ Known = "overpunch convention: jcobol EBCDIC-style, GnuCOBOL ASCII p-y" }
        SEARCHVARY = @{ Known = "index DISPLAY width: GnuCOBOL shows +000000001" }
        EDSIZE    = @{ Known = "jcobol extension: ADD/SUBTRACT TO a numeric-edited item" }
        EXITPERF  = @{ Known = "jcobol extension: EXIT PERFORM in an out-of-line PERFORM" }
        ENTRY     = @{ Known = "jcobol extension: ENTRY in a nested program" }
        COMPALIAS = @{ Known = "GnuCOBOL 3.1.2 lacks USAGE DISPLAY-1" }
        TEXTINTR  = @{ Known = "GnuCOBOL 3.1.2 lacks HEX-OF / HEX-TO-CHAR" }
        TEXTINTR2 = @{ Known = "GnuCOBOL 3.1.2 lacks DISPLAY-OF / NATIONAL-OF" }
        COND88    = @{ Known = "jcobol extension: SET condition TO FALSE without WHEN SET TO FALSE" }
        SETCONDMULTI = @{ Known = "jcobol extension: SET condition TO FALSE without WHEN SET TO FALSE" }
        ACCEPTDATE  = @{ Volatile = $true }
        ACCEPTDATE4 = @{ Volatile = $true }
        DATEINTR    = @{ Volatile = $true }
        RANDFACT    = @{ Volatile = $true }
    }
}
