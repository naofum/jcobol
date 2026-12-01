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

# Runs the NIST CCVS85 (COBOL85) test suite programs with jcobol.
#
# The suite itself is not part of this repository. Fetch it once with:
#   git clone --depth 1 https://github.com/z390development/nistcobol85 build/nist-suite
#
#   .\tools\nist\run.ps1                    # NC module
#   .\tools\nist\run.ps1 -Module SQ -Max 20
#   .\tools\nist\run.ps1 -Module NC -Filter "NC1*"

param(
    [string]$Module = "NC",
    [string]$Filter = "*",
    [int]$Max = 0,
    [int]$TimeoutSec = 30,
    [switch]$SkipBuild,
    [switch]$KeepSource,
    [switch]$CompileOnly,
    [string]$CompileDir = ""
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$OutputEncoding = [System.Text.Encoding]::UTF8

$root = [IO.Path]::GetFullPath([IO.Path]::Combine($PSScriptRoot, "..", ".."))
$suite = [IO.Path]::Combine($root, "build", "nist-suite", "src")
if (-not (Test-Path $suite)) {
    throw "NIST suite not found: $suite. See the comment at the top of this script."
}
$work = [IO.Path]::Combine($root, "build", "nist", $Module)
$classpathDir = [IO.Path]::Combine(
    $root, "jcobol-cli", "build", "install", "jcobol", "lib")
$classpath = (Get-ChildItem $classpathDir -Filter *.jar |
        ForEach-Object { $_.FullName }) -join [IO.Path]::PathSeparator

if (-not $SkipBuild) {
    Push-Location $root
    try {
        $isWindows = [IO.Path]::DirectorySeparatorChar -eq '\'
        $gradlewName = if ($isWindows) { "gradlew.bat" } else { "gradlew" }
        $gradlew = Join-Path $root $gradlewName
        & $gradlew :jcobol-cli:installDist --console=plain -q
        if ($LASTEXITCODE -ne 0) { throw "installDist failed" }
    } finally {
        Pop-Location
    }
}

New-Item -ItemType Directory -Force $work | Out-Null
$shared = Join-Path $work "_shared"
Remove-Item $shared -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $shared | Out-Null

$programs = Get-ChildItem $suite -Filter "$Module*.CBL" | Sort-Object Name
# X-card names can also appear in copybooks; collect them once for the whole module run.
$moduleCards = [System.Collections.Generic.HashSet[string]]::new()
foreach ($file in @(Get-ChildItem $suite -Filter "$Module*.CBL") +
         @(Get-ChildItem $suite -Filter "*.CPY")) {
    $content = Get-Content $file.FullName -Raw -Encoding UTF8
    foreach ($match in [regex]::Matches($content, 'X{4,5}[A-Z0-9]+')) {
        [void]$moduleCards.Add($match.Value)
    }
}
foreach ($card in $moduleCards) {
    if ($card -eq "XXXXX055") { continue }
    # Produced/consumed data sets share one physical file; other X-cards name distinct files.
    # RL passes a relative file from one program to the next under P/D/X variants of the same card.
    $sharedName = if ($Module -in @("RL", "IX") -and $card -match '^XXXX[XPD](\d+)$') {
        "XXXX$($Matches[1]).DAT"
    } elseif ($card -match '^XXXX[PD](\d+)$') {
        "XXXX$($Matches[1]).DAT"
    } else {
        "$card.DAT"
    }
    [Environment]::SetEnvironmentVariable($card, (Join-Path $shared $sharedName))
}
# SM207A qualifies COPY with two library names. NIST assigns different text to these
# libraries under the same copybook name (+ALTLB and +ALTL1,,,ALTLB).
$libraryMounts = [ordered]@{
    XXXXX047 = "ALTLB.CPY"
    XXXXX048 = "ALTL1.CPY"
}
foreach ($card in $libraryMounts.Keys) {
    if (-not $moduleCards.Contains($card)) { continue }
    $library = Join-Path $work ("_library-" + $card)
    Remove-Item $library -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $library | Out-Null
    $book = Join-Path $suite $libraryMounts[$card]
    if (Test-Path $book) {
        Copy-Item $book (Join-Path $library "ALTLB.CPY") -Force
    }
    [Environment]::SetEnvironmentVariable($card, $library)
}
# These verify compiler listings, margins and visual layout, not runtime semantics.
$skipPrograms = @{
    NC113M = "margin / visual inspection"
    NC114M = "compiler listing"
    NC121M = "visual inspection of DISPLAY output"
    NC220M = "visual inspection of DISPLAY output"
    NC135A = "visual inspection of table output"
    NC302M = "compiler warning check"
    NC401M = "compile-only check"
    IF401M = "high subset diagnostic check"
    IF402M = "non-conforming syntax diagnostic check"
    IF403M = "high subset diagnostic check"
    SM301M = "intermediate subset COPY diagnostic check"
    SM401M = "source manipulation subset diagnostic check"
    DB205A = "communication module (CM) debugging"
    OBNC1M = "obsolete comment-entry / identification-division syntax"
    OBIC1A = "obsolete inter-program communication"
    RW301M = "report writer diagnostic flagging"
    RW302M = "report writer diagnostic flagging"
    EXEC85 = "EXEC control card input, not COBOL source"
    SQ302M = "obsolete feature diagnostic check"
    SQ303M = "obsolete feature diagnostic check"
    SQ401M = "non-conforming syntax diagnostic check"
    RL301M = "intermediate subset diagnostic check"
    RL302M = "obsolete feature diagnostic check"
    RL401M = "high subset diagnostic check"
    IX301M = "intermediate subset diagnostic check"
    IX302M = "obsolete feature diagnostic check"
    IX401M = "high subset diagnostic check"
    SG302M = "obsolete feature diagnostic check"
    SG303M = "obsolete feature diagnostic check"
    SG401M = "high subset diagnostic check"
    IC401M = "high subset diagnostic check"
}
$skipped = @()
$programs = $programs | Where-Object {
    if ($skipPrograms.ContainsKey($_.BaseName)) {
        $script:skipped += $_.BaseName
        return $false
    }
    return $true
}
if ($Filter -ne "*") {
    $programs = $programs | Where-Object { $_.Name -like "$Filter.CBL" -or $_.BaseName -like $Filter }
}
if ($Max -gt 0) {
    $programs = $programs | Select-Object -First $Max
}

# Replaces an implementation-defined X-card in a fixed-format code area with a literal
# that fits between columns 8 and 72 (the sequence area is preserved).
function Set-FixedLiteral([string]$text, [string]$card, [string]$literal) {
    $lines = $text -split "`n", -1
    $pattern = '(?<!X)' + [regex]::Escape($card) + '(?!\d)'
    for ($index = 0; $index -lt $lines.Count; $index++) {
        $line = $lines[$index]
        if ($line.Length -lt 8) { continue }
        if ($line[6] -eq '*' -or $line[6] -eq '/') { continue }
        $code = $line.Substring(7, [Math]::Min(65, [Math]::Max(0, $line.Length - 7)))
        if ($code -notmatch $pattern) { continue }
        $suffix = if ($line.Length -gt 72) { $line.Substring(72) } else { '' }
        $replaced = [regex]::Replace($code, $pattern, { param($match) $literal + '.' })
        $lines[$index] = $line.Substring(0, 7) + $replaced.PadRight(65) + $suffix
    }
    return ($lines -join "`n")
}

# Replaces a standalone X-card token (not part of a longer X/number run).
function Replace-Card([string]$text, [string]$card, [string]$literal) {
    $pattern = '(?<!X)' + [regex]::Escape($card) + '(?!\d)'
    return [regex]::Replace($text, $pattern, { param($match) $literal })
}

function Get-ReportStats([string]$path) {    $stats = [ordered]@{ total = 0; pass = 0; fail = 0; deleted = 0; inspect = 0; found = $false }
    if (-not (Test-Path $path)) { return $stats }
    foreach ($line in Get-Content $path -Encoding UTF8) {
        if ($line -match '^\s*(\d+)\s+OF\s+(\d+)\s+TESTS WERE') {
            $stats.pass += [int]$Matches[1]
            $stats.total += [int]$Matches[2]
            $stats.found = $true
        } elseif ($line -match '^\s*(\d+|NO)\s+TEST\(S\)\s+(FAILED|DELETED|REQUIRE)') {
            $number = if ($Matches[1] -eq "NO") { 0 } else { [int]$Matches[1] }
            switch ($Matches[2]) {
                "FAILED" { $stats.fail += $number }
                "DELETED" { $stats.deleted += $number }
                "REQUIRE" { $stats.inspect += $number }
            }
        } elseif ($line -match '^\s*(\d+)\s+TESTS REQUIRE VISUAL INSPECTION') {
            $stats.total += [int]$Matches[1]
            $stats.inspect += [int]$Matches[1]
        }
    }
    return $stats
}

$results = @()
$icCallees = [System.Collections.Generic.HashSet[string]]::new()
if ($Module -in @("IC", "OB")) {
    foreach ($file in Get-ChildItem $suite -Filter "$Module*.CBL") {
        $content = Get-Content $file.FullName -Raw -Encoding UTF8
        foreach ($match in [regex]::Matches($content, 'CALL\s+"([A-Z0-9-]+)"',
                [System.Text.RegularExpressions.RegexOptions]::IgnoreCase)) {
            [void]$icCallees.Add($match.Groups[1].Value.ToUpperInvariant())
        }
        if ($content -match 'PROCEDURE\s+DIVISION\s+USING' -and $content -notmatch 'STOP\s+RUN') {
            [void]$icCallees.Add($file.BaseName.ToUpperInvariant())
        }
    }
}
# IC programs CALL each other by program name. Compile the whole module into one
# class directory first so that every callee is resolvable at run time.
$runClasses = "classes"
if ($Module -in @("IC", "OB") -and -not $CompileOnly) {
    $sharedClasses = Join-Path $work "classes"
    Remove-Item $sharedClasses -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $sharedClasses | Out-Null
    & $PSCommandPath -Module $Module -Filter $Filter -Max $Max -SkipBuild `
        -CompileOnly -CompileDir $sharedClasses
    $runClasses = $sharedClasses
}
foreach ($program in $programs) {
    $name = $program.BaseName
    $dir = Join-Path $work $name
    Remove-Item $dir -Recurse -Force -ErrorAction SilentlyContinue
    New-Item -ItemType Directory -Force $dir | Out-Null
    if ($Module -eq "SQ") {
        # NIST SQ treats each XXXXXnnn card as a program-local file. Keep P/D data sets
        # shared, but give each program a fresh copy of the other X-card files.
        foreach ($card in $moduleCards) {
            if ($card -eq "XXXXX055") { continue }
            if ($card -match '^XXXX[PD](\d+)$') { continue }
            if ($libraryMounts.Contains($card)) { continue }
            [Environment]::SetEnvironmentVariable(
                $card, (Join-Path $dir "$card.DAT"))
        }
    }
    # These optional-file tests assume the indexed data sets do not exist yet.
    if ($Module -eq "IX" -and $name -in @("IX216A", "IX217A", "IX218A")) {
        foreach ($dataset in @("XXXX024.DAT", "XXXX025.DAT",
                               "XXXX044.DAT", "XXXX045.DAT")) {
            $base = Join-Path $shared $dataset
            Remove-Item $base -Force -ErrorAction SilentlyContinue
            Remove-Item "$base.idx" -Force -ErrorAction SilentlyContinue
            Remove-Item "$base.journal" -Force -ErrorAction SilentlyContinue
            Get-ChildItem $shared -Filter "$dataset.alt*.idx" -ErrorAction SilentlyContinue |
                Remove-Item -Force -ErrorAction SilentlyContinue
        }
    }

    $source = Join-Path $dir "$name.cob"
    $text = ">>SOURCE FORMAT FIXED`n" + (Get-Content $program.FullName -Raw -Encoding UTF8)
    # Implementor-defined X-cards: non-COBOL characters become a literal, computer names stay words.
    $text = Replace-Card $text "XXXXX081" '"X081XX"'
    # Class character-set endpoints used by NC174A/NC254A (width-preserving).
    $text = Replace-Card $text "XXXXX090" ('"A"' + '     ')
    $text = Replace-Card $text "XXXXX091" ('"D"' + '     ')
    # X-86 / X-87 / X-88 are data descriptions associated with VALUE OF clauses.
    $text = Set-FixedLiteral $text "XXXXX086" 'PIC X(6) VALUE "FILE 1"'
    $text = Set-FixedLiteral $text "XXXXX087" 'PIC X(6) VALUE "87013"'
    $text = Set-FixedLiteral $text "XXXXX088" 'PIC X(6) VALUE "870228"'
    # X-65 is an implementation-defined record count (ST115A / ST117A).
    $text = Replace-Card $text "XXXXX065" ('50' + '      ')
    # X-63 / X-64 are the native collating sequences (ascending / descending).
    $text = Set-FixedLiteral $text "XXXXX063" `
        '" $$()*+,-./0123456789;<=>ABCDEFGHIJKLMNOPQRSTUVWXYZ"'
    $text = Set-FixedLiteral $text "XXXXX064" `
        '"ZYXWVUTSRQPONMLKJIHGFEDCBA>=<;9876543210/.-,+*)($$ "'
    # A fixed-format line with an unbalanced quote cannot be valid COBOL; treat it as
    # commentary (the NIST identification-division prose sometimes contains an apostrophe-like quote).
    $lines = $text -split "`n", -1
    for ($index = 0; $index -lt $lines.Count; $index++) {
        $line = $lines[$index]
        if ($line.Length -lt 8) { continue }
        if ($line[6] -eq '*' -or $line[6] -eq '/' -or $line[6] -eq '-') { continue }
        $code = $line.Substring(7)
        $quotes = ([regex]::Matches($code, '"')).Count
        if ($quotes % 2 -eq 1) {
            $nextIsContinuation = $false
            if ($index + 1 -lt $lines.Count) {
                $next = $lines[$index + 1]
                if ($next.Length -ge 7 -and $next[6] -eq '-') {
                    $nextIsContinuation = $true
                }
            }
            if (-not $nextIsContinuation) {
                $lines[$index] = $line.Substring(0, 6) + '*' + $line.Substring(7)
            }
        }
    }
    $text = $lines -join "`n"
    [IO.File]::WriteAllText($source, $text, (New-Object Text.UTF8Encoding($false)))

    # Data files shipped with the suite keep their names; the missing ones are created empty.
    foreach ($data in Get-ChildItem $suite -Filter "$name*.DAT" -ErrorAction SilentlyContinue) {
        Copy-Item $data.FullName (Join-Path $dir $data.Name)
        Copy-Item $data.FullName (Join-Path $shared $data.Name) -Force
    }
    # Copybooks are resolved relative to the program; make the suite copybooks available.
    foreach ($copybook in Get-ChildItem $suite -Filter "*.CPY" -ErrorAction SilentlyContinue) {
        Copy-Item $copybook.FullName (Join-Path $dir $copybook.Name) -Force
    }

    if ($CompileOnly) {
        $previousPreference = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            & java -cp $classpath com.github.naofum.jcobol.cli.Main compile `
                -d $CompileDir $source 2>&1 | Out-Null
        } finally {
            $ErrorActionPreference = $previousPreference
        }
        continue
    }

    if ($Module -in @("IC", "OB") -and $icCallees.Contains($name.ToUpperInvariant())) {
        # Called subprograms have no standalone report; they are exercised by their callers.
        $results += [pscustomobject]@{
            Name = $name; Status = "NO-OUTPUT"; Total = 0; Passed = 0; Failed = 0
            Deleted = 0; Inspect = 0; Exit = 0; Seconds = 0; Error = ""
        }
        continue
    }

    # X-cards name implementation-defined files. File names were assigned to the module-wide
    # shared directory above; only the report file is per program.
    $env:XXXXX055 = Join-Path $dir "REPORT.LOG"
    # DB102A checks that debugging procedures are deactivated by the object-time switch.
    $env:COB_DEBUG = if ($name -eq "DB102A") { "OFF" } else { "ON" }

    $out = Join-Path $dir "stdout.txt"
    $err = Join-Path $dir "stderr.txt"
    $start = Get-Date
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = (Get-Command java).Source
    $argsLine = '-cp "' + $classpath
    $argsLine = $argsLine + '" com.github.naofum.jcobol.cli.Main run -d "' + $runClasses + '" "' + $source + '"'
    $psi.Arguments = $argsLine
    $psi.WorkingDirectory = $dir
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $true
    $psi.RedirectStandardInput = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $env:COB_SWITCH_1 = "ON"
    $env:COB_SWITCH_2 = "OFF"
    $process = [System.Diagnostics.Process]::Start($psi)
    $stdinFile = Join-Path $dir "$name.DAT"
    if (Test-Path $stdinFile) {
        $stdinBytes = [IO.File]::ReadAllBytes($stdinFile)
        $process.StandardInput.BaseStream.Write($stdinBytes, 0, $stdinBytes.Length)
        $process.StandardInput.BaseStream.Flush()
    }
    $process.StandardInput.Close()
    $outTask = $process.StandardOutput.ReadToEndAsync()
    $errTask = $process.StandardError.ReadToEndAsync()
    $timedOut = -not $process.WaitForExit($TimeoutSec * 1000)
    if ($timedOut) {
        try {
            $process.Kill()
            if (Get-Command taskkill -ErrorAction SilentlyContinue) {
                & taskkill /PID $process.Id /T /F 2>$null | Out-Null
            }
            $process.WaitForExit(5000) | Out-Null
        } catch {
        }
        $exit = -1
    } else {
        $exit = $process.ExitCode
    }
    [IO.File]::WriteAllText($out, $outTask.GetAwaiter().GetResult(), (New-Object Text.UTF8Encoding($false)))
    [IO.File]::WriteAllText($err, $errTask.GetAwaiter().GetResult(), (New-Object Text.UTF8Encoding($false)))
    $seconds = [math]::Round(((Get-Date) - $start).TotalSeconds, 1)
    Remove-Item Env:COB_SWITCH_1 -ErrorAction SilentlyContinue
    Remove-Item Env:COB_SWITCH_2 -ErrorAction SilentlyContinue
    Remove-Item Env:XXXXX055 -ErrorAction SilentlyContinue
    Remove-Item Env:COB_DEBUG -ErrorAction SilentlyContinue

    $report = Join-Path $dir "REPORT.LOG"
    $stats = Get-ReportStats $report
    $classRoot = if ([IO.Path]::IsPathRooted($runClasses)) {
        $runClasses
    } else {
        Join-Path $dir $runClasses
    }
    $errorText = if ((Test-Path $err) -and ((Get-Item $err).Length -gt 0)) {
        ([IO.File]::ReadAllText($err, [System.Text.Encoding]::UTF8)).Trim()
    } else { "" }
    $status =
        if ($timedOut) { "TIMEOUT" }
        elseif ($exit -ne 0 -and -not (Get-ChildItem $classRoot -Recurse -Filter "$name.class" -ErrorAction SilentlyContinue | Select-Object -First 1)) {
            "COMPILE"
        }
        elseif ($exit -ne 0) { "RUN" }
        elseif ($exit -eq 0 -and -not $stats.found) { "NO-OUTPUT" }
        elseif ($stats.fail -gt 0) { "FAIL" }
        else { "PASS" }

    $results += [pscustomobject]@{
        Name    = $name
        Status  = $status
        Total   = $stats.total
        Passed  = $stats.pass
        Failed  = $stats.fail
        Deleted = $stats.deleted
        Inspect = $stats.inspect
        Exit    = $exit
        Seconds = $seconds
        Error   = if ($errorText) { $errorText.Split("`n")[0] } else { "" }
    }
    $shortError = ""
    if ($errorText) {
        $shortError = $errorText.Split("`n")[0]
        if ($shortError.Length -gt 80) {
            $shortError = $shortError.Substring(0, 80)
        }
    }
    "{0,-11} {1,-9} {2,3}/{3,-3} {4,5}s {5}" -f `
        $name, $status, $stats.pass, $stats.total, $seconds, $shortError
}

$reportPath = Join-Path $work "report.md"
$sb = New-Object System.Text.StringBuilder
[void]$sb.Append("# NIST COBOL85 - $Module`n`n")
$byStatus = $results | Group-Object Status | Sort-Object Name
foreach ($group in $byStatus) { [void]$sb.Append("- $($group.Name): $($group.Count)`n") }
$sumTotal = ($results | Measure-Object Total -Sum).Sum
$sumPass = ($results | Measure-Object Passed -Sum).Sum
$sumFail = ($results | Measure-Object Failed -Sum).Sum
[void]$sb.Append("- tests: $sumPass / $sumTotal passed, $sumFail failed`n")
if ($skipped.Count -gt 0) {
    [void]$sb.Append("- skipped: $($skipped -join ', ')`n")
}
[void]$sb.Append("`n")
[void]$sb.Append("| Program | Status | total | pass | fail | sec | Error |`n|---|---|---|---|---|---|---|`n")
foreach ($r in $results) {
    $errorCell = $r.Error -replace '\|', '\|'
    [void]$sb.Append("| $($r.Name) | $($r.Status) | $($r.Total) | $($r.Passed) | $($r.Failed) | $($r.Seconds) | $errorCell |`n")
}
[IO.File]::WriteAllText($reportPath, $sb.ToString(), (New-Object Text.UTF8Encoding($false)))

$byStatus | ForEach-Object { "{0,-10} {1}" -f $_.Name, $_.Count }
"tests: $sumPass / $sumTotal passed, $sumFail failed"
"report: $reportPath"
