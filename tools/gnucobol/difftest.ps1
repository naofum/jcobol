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

# Differential test: runs examples/*.cob with jcobol and GnuCOBOL (in a
# Podman container) and compares standard output and exit codes.
#
#   .\tools\gnucobol\difftest.ps1                 # all examples
#   .\tools\gnucobol\difftest.ps1 -Filter "SYNC*" # subset
#   .\tools\gnucobol\difftest.ps1 -SkipBuild      # reuse installDist

param(
    [string]$Filter = "*",
    [string]$Image = "jcobol-gnucobol",
    [switch]$SkipBuild,
    [switch]$SkipGnuCobol
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

$root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$casesFile = Join-Path $PSScriptRoot "cases.psd1"
$cases = Import-PowerShellDataFile $casesFile
$work = Join-Path $root "build\difftest"
$jOut = Join-Path $work "jcobol"
$gOut = Join-Path $work "gnucobol"

if (-not $SkipBuild) {
    Push-Location $root
    try {
        & .\gradlew.bat :jcobol-cli:installDist --console=plain -q
        if ($LASTEXITCODE -ne 0) { throw "installDist failed" }
    } finally {
        Pop-Location
    }
}
$jcobol = Join-Path $root "jcobol-cli\build\install\jcobol\bin\jcobol.bat"

Remove-Item $jOut -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $jOut | Out-Null
if (-not $SkipGnuCobol) {
    Remove-Item $gOut -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $gOut | Out-Null
}

$sources = Get-ChildItem (Join-Path $root "examples") -Filter "$Filter.cob" | Sort-Object Name
$selected = @()
foreach ($file in $sources) {
    $name = $file.BaseName
    $case = $cases.Cases[$name]
    if ($null -eq $case) { $case = @{} }
    if ($case.Skip) { continue }
    $selected += [pscustomobject]@{
        Name   = $name
        Subs   = @($case.Subs | Where-Object { $_ })
        Args   = @($case.Args | Where-Object { $_ })
        Input  = [string]$case.Input
        Legacy = [bool]$case.Legacy
        Volatile = [bool]$case.Volatile
        Known  = [string]$case.Known
        Note   = if ($case.Known) { [string]$case.Known } else { [string]$case.Note }
    }
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
foreach ($c in $selected) {
    [IO.File]::WriteAllText((Join-Path $jOut "$($c.Name).in"), $c.Input, $utf8)
}

# --- jcobol ---
Write-Host "jcobol: $($selected.Count) programs"
$env:JCOBOL_DIFFTEST = "difftest-value"
foreach ($c in $selected) {
    $cmd = @("run", "-d", "build/difftest/classes/$($c.Name)")
    if ($c.Legacy) { $cmd += "--legacy" }
    foreach ($s in $c.Subs) { $cmd += @("--sub", "examples/$s.cob") }
    $cmd += "examples/$($c.Name).cob"
    $cmd += $c.Args
    $line = ($cmd | ForEach-Object { '"' + $_ + '"' }) -join " "
    $o = "build\difftest\jcobol\$($c.Name)"
    Push-Location $root
    try {
        cmd /c "`"$jcobol`" $line < $o.in > $o.out 2> $o.err"
        [IO.File]::WriteAllText("$root\$o.rc", [string]$LASTEXITCODE, $utf8)
    } finally {
        Pop-Location
    }
}

# --- GnuCOBOL ---
if (-not $SkipGnuCobol) {
    $sh = New-Object System.Text.StringBuilder
    [void]$sh.Append("set +e`nexport JCOBOL_DIFFTEST=difftest-value`n")
    foreach ($c in $selected) {
        $srcs = @("/src/examples/$($c.Name).cob") + ($c.Subs | ForEach-Object { "/src/examples/$_.cob" })
        $argLine = ($c.Args | ForEach-Object { "'" + $_ + "'" }) -join " "
        $n = $c.Name
        [void]$sh.Append(@"
rm -rf /tmp/w && mkdir -p /tmp/w/build && cd /tmp/w
cp /jcobol/$n.in /tmp/w/stdin 2>/dev/null || : > /tmp/w/stdin
if cobc -x -free -std=default -I /src/examples -I /src/examples/copybooks -o /tmp/w/prog $($srcs -join ' ') > /out/$n.cerr 2>&1; then
  ./prog $argLine < /tmp/w/stdin > /out/$n.out 2> /out/$n.err; echo `$? > /out/$n.rc
else
  echo COMPILE > /out/$n.rc; : > /out/$n.out
fi

"@)
    }
    $script = Join-Path $gOut "run.sh"
    [IO.File]::WriteAllText($script, $sh.ToString().Replace("`r`n", "`n"), $utf8)
    Write-Host "gnucobol: $($selected.Count) programs"
    & podman run --rm -v "${root}:/src:ro" -v "${gOut}:/out" -v "${jOut}:/jcobol:ro" $Image bash /out/run.sh
    if ($LASTEXITCODE -ne 0) { throw "podman run failed" }
}

# --- compare ---
function Read-Text([string]$path) {
    if (-not (Test-Path $path)) { return $null }
    return [IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8).Replace("`r`n", "`n")
}

function Normalize-Numeric([string]$text) {
    if ($null -eq $text) { return $null }
    return ($text -replace '(?<=\d)\.(?=\d)', '' -replace '(\d+)-', '-$1' -replace '(?<!\d)\+(?=\d)', '' `
        -replace '(?<=\d)\+', '' -replace '(?<!\d)(-?)0+(?=\d)', '$1')
}

$results = @()
foreach ($c in $selected) {
    $jo = Read-Text (Join-Path $jOut "$($c.Name).out")
    $jr = (Read-Text (Join-Path $jOut "$($c.Name).rc")).Trim()
    $go = Read-Text (Join-Path $gOut "$($c.Name).out")
    $grText = Read-Text (Join-Path $gOut "$($c.Name).rc")
    $gr = if ($grText) { $grText.Trim() } else { "" }
    $status =
        if ($gr -eq "COMPILE") { if ($c.Known) { "KNOWN" } else { "COBC-ERROR" } }
        elseif ($null -eq $go) { "NO-GNUCOBOL" }
        elseif ($jo -eq $go -and $jr -eq $gr) { "MATCH" }
        elseif ($c.Volatile) { "VOLATILE" }
        elseif ($jo -eq $go) { "RC-DIFF" }
        elseif ((Normalize-Numeric $jo) -eq (Normalize-Numeric $go) -and $jr -eq $gr) { "NUMFMT" }
        elseif ($c.Known) { "KNOWN" }
        else { "DIFF" }
    $results += [pscustomobject]@{ Name = $c.Name; Status = $status; JRc = $jr; GRc = $gr; Note = $c.Note }
}

$report = New-Object System.Text.StringBuilder
[void]$report.Append("# GnuCOBOL differential test`n`n")
$summary = $results | Group-Object Status | Sort-Object Name
foreach ($g in $summary) { [void]$report.Append("- $($g.Name): $($g.Count)`n") }
[void]$report.Append("`n| Program | Status | jcobol rc | cobc rc | Note |`n|---|---|---|---|---|`n")
foreach ($r in $results) {
    [void]$report.Append("| $($r.Name) | $($r.Status) | $($r.JRc) | $($r.GRc) | $($r.Note) |`n")
}
[void]$report.Append("`n## Differences`n")
$fence = '```'
foreach ($r in $results | Where-Object { $_.Status -ne "MATCH" }) {
    $jo = Read-Text (Join-Path $jOut "$($r.Name).out")
    $go = Read-Text (Join-Path $gOut "$($r.Name).out")
    $je = Read-Text (Join-Path $jOut "$($r.Name).err")
    $ge = Read-Text (Join-Path $gOut "$($r.Name).err")
    $ce = if ($r.Status -eq "COBC-ERROR") { Read-Text (Join-Path $gOut "$($r.Name).cerr") } else { "" }
    [void]$report.Append("`n### $($r.Name) ($($r.Status))`n`njcobol:`n$fence" + "text`n$jo$je$fence`n`ngnucobol:`n$fence" + "text`n$go$ge$ce$fence`n")
}
$reportPath = Join-Path $work "report.md"
[IO.File]::WriteAllText($reportPath, $report.ToString(), $utf8)

$summary | ForEach-Object { "{0,-12} {1}" -f $_.Name, $_.Count }
"report: $reportPath"
