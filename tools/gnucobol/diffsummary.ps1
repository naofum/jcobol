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

# Prints the first differing lines of each DIFF in the last difftest run.
param([int]$Lines = 4)

$root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$j = Join-Path $root "build\difftest\jcobol"
$g = Join-Path $root "build\difftest\gnucobol"
foreach ($f in Get-ChildItem $j -Filter *.out | Sort-Object Name) {
    $n = $f.BaseName
    $gf = Join-Path $g "$n.out"
    $rc = Join-Path $g "$n.rc"
    if (-not (Test-Path $gf) -or (Get-Content $rc) -eq "COMPILE") { continue }
    $jo = [IO.File]::ReadAllText($f.FullName).Replace("`r`n", "`n").Split("`n")
    $go = [IO.File]::ReadAllText($gf).Split("`n")
    $d = Compare-Object $jo $go -SyncWindow 0
    if ($d) {
        "=== $n"
        $d | Select-Object -First $Lines | ForEach-Object {
            $side = if ($_.SideIndicator -eq "<=") { "jcobol  " } else { "gnucobol" }
            "  $side | $($_.InputObject)"
        }
    }
}
