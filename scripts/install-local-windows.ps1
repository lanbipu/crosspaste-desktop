<#
.SYNOPSIS
Build CrossPaste from source (PRODUCTION env) and install it for the current user.

.DESCRIPTION
Local-only helper for running a personal build on this PC; the Windows counterpart of
scripts/install-local-macos.sh. Official releases are packaged by Conveyor; this script
reproduces the parts of that result a plain `app:createDistributable` misses:

  * Gradle runs on the pinned JBR from app/jbr.yaml (downloaded and checksum-verified
    here), so no system JDK is needed.
  * The jlink-trimmed runtime lacks java.sql / java.management / jdk.unsupported, so the
    bundle's runtime is replaced with the full JBR (as shipped officially).
  * Compose packaging puts the launcher at the image root and sets
    compose.application.resources.dir=$APPDIR\resources, whereas WindowsAppPathProvider
    expects Conveyor's layout: <root>\app as the resources dir and <root>\bin holding
    CrossPaste.exe and libcrypto-3-x64.dll (without it pairing v3 is disabled). The whole
    jpackage image therefore goes into <root>\bin, the resources dir is rewritten to
    <root>\app, and app/script/win_start.bat is bundled as <root>\app\bin\start.bat for
    in-app restart.
  * That layout looks like the portable zip, whose updater would replace this build with
    the upstream release; -Dcrosspaste.localBuild=true keeps it off that channel.
  * Java ignores HTTPS_PROXY, so a detected proxy is passed to Gradle, and dependency
    downloads are retried on flaky networks.

The install shares %USERPROFILE%\.crosspaste (history, pairings, single-instance lock)
with any other CrossPaste on this PC, so every running CrossPaste is closed first.

.PARAMETER NoLaunch
Install but do not start the app.

.PARAMETER SkipBuild
Reuse the last app:createDistributable output.

.NOTES
Environment:
  INSTALL_DIR       the app's own folder, replaced on every install (default
                    %LOCALAPPDATA%\Programs\CrossPaste); an existing folder must be empty or
                    hold a CrossPaste install
  CROSSPASTE_PROXY  host:port for Gradle/curl, or "none" (default: HTTPS_PROXY, then the
                    Windows system proxy)
  GRADLE_RETRIES    Gradle attempts on network errors (default 5)

Written for Windows PowerShell 5.1.
#>
[CmdletBinding()]
param(
    [switch]$NoLaunch,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'

$Root = Split-Path -Parent $PSScriptRoot
Set-Location $Root

$InstallDir = if ($env:INSTALL_DIR) { $env:INSTALL_DIR } else { Join-Path $env:LOCALAPPDATA 'Programs\CrossPaste' }
$GradleRetries = if ($env:GRADLE_RETRIES) { [int]$env:GRADLE_RETRIES } else { 5 }
$JbrKey = 'windows-x64'
$OpenSslTarget = 'windows-x64'
$BuildLog = Join-Path $Root 'app\build\local-install-gradle.log'

function Write-Step([string]$Message) { Write-Host "`n==> $Message" }

function Stop-Install([string]$Message) {
    Write-Host "ERROR: $Message" -ForegroundColor Red
    exit 1
}

# The install deletes $InstallDir first. A folder the caller named may hold anything (on macOS
# INSTALL_DIR is the parent folder), so only ever replace an empty one or an earlier install.
function Assert-ReplaceableInstallDir {
    if (-not $env:INSTALL_DIR -or -not (Test-Path -LiteralPath $InstallDir)) { return }
    if (Test-Path -LiteralPath (Join-Path $InstallDir 'bin\crosspaste.exe') -PathType Leaf) { return }
    if ((Test-Path -LiteralPath $InstallDir -PathType Container) -and
        @(Get-ChildItem -LiteralPath $InstallDir -Force).Count -eq 0) { return }
    Stop-Install "INSTALL_DIR '$InstallDir' is not empty and holds no CrossPaste install; it would be deleted. Use a folder of its own, e.g. '$(Join-Path $InstallDir 'CrossPaste')'"
}
Assert-ReplaceableInstallDir

if ($env:PROCESSOR_ARCHITECTURE -ne 'AMD64') { Stop-Install "unsupported architecture $env:PROCESSOR_ARCHITECTURE" }

# region Proxy
function Get-ProxyHostPort {
    if ($env:CROSSPASTE_PROXY) {
        if ($env:CROSSPASTE_PROXY -eq 'none') { return $null }
        return $env:CROSSPASTE_PROXY
    }
    if ($env:HTTPS_PROXY) {
        return ($env:HTTPS_PROXY -replace '^[a-z]+://', '' -replace '/.*$', '' -replace '^.*@', '')
    }
    $settings = Get-ItemProperty 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Internet Settings'
    if ($settings.ProxyEnable -eq 1 -and $settings.ProxyServer) {
        # Either "host:port" or a per-protocol list such as "http=host:port;https=host:port"
        $entries = $settings.ProxyServer -split ';'
        $https = $entries | Where-Object { $_ -like 'https=*' } | Select-Object -First 1
        if ($https) { return $https.Substring(6) }
        if ($entries[0] -notlike '*=*') { return $entries[0] }
    }
    return $null
}

$Proxy = Get-ProxyHostPort
$GradleArgs = @(
    '-Dorg.gradle.internal.repository.max.retries=10',
    '-Dorg.gradle.internal.repository.initial.backoff=2000'
)
$CurlArgs = @('-fL', '--retry', '5', '--retry-all-errors')
if ($Proxy) {
    $proxyHost = $Proxy.Substring(0, $Proxy.LastIndexOf(':'))
    $proxyPort = $Proxy.Substring($Proxy.LastIndexOf(':') + 1)
    $GradleArgs += @(
        "-Dhttp.proxyHost=$proxyHost", "-Dhttp.proxyPort=$proxyPort",
        "-Dhttps.proxyHost=$proxyHost", "-Dhttps.proxyPort=$proxyPort"
    )
    $CurlArgs += @('--proxy', "http://$Proxy")
    Write-Host "Using proxy $Proxy"
}
# endregion

# region JBR
# Reads <field> under the two-space-indented <key>: block of a yaml file.
function Get-YamlField([string]$Path, [string]$Key, [string]$Field) {
    $found = $false
    foreach ($line in Get-Content $Path) {
        if ($line -eq "  ${Key}:") { $found = $true; continue }
        if ($found -and $line -match '^  \S') { break }
        if ($found -and $line -match "^\s+${Field}:\s*(\S+)") { return $Matches[1] }
    }
    return $null
}

$JbrUrl = Get-YamlField 'app\jbr.yaml' $JbrKey 'url'
$JbrSha512 = Get-YamlField 'app\jbr.yaml' $JbrKey 'sha512'
if (-not $JbrUrl -or -not $JbrSha512) { Stop-Install "no $JbrKey entry in app/jbr.yaml" }
$JbrFile = $JbrUrl.Substring($JbrUrl.LastIndexOf('/') + 1)
$JbrTar = Join-Path $Root "app\jbr\$JbrFile"
$JbrExtractRoot = Join-Path $Root 'app\jbr\extracted'
$JbrDir = Join-Path $JbrExtractRoot ($JbrFile -replace '\.tar\.gz$', '')

New-Item -ItemType Directory -Force $JbrExtractRoot | Out-Null
if (-not (Test-Path $JbrTar)) {
    Write-Step "Downloading $JbrFile"
    & curl.exe @CurlArgs -o "$JbrTar.part" $JbrUrl
    if ($LASTEXITCODE -ne 0) { Stop-Install 'JBR download failed' }
    Move-Item -Force "$JbrTar.part" $JbrTar
}
if ((Get-FileHash -Algorithm SHA512 $JbrTar).Hash -ne $JbrSha512) {
    Remove-Item -Force $JbrTar
    Stop-Install "JBR checksum mismatch; deleted $JbrTar, rerun to download again"
}
if (-not (Test-Path (Join-Path $JbrDir 'bin\java.exe'))) {
    Write-Step 'Extracting JBR'
    if (Test-Path $JbrDir) { Remove-Item -Recurse -Force $JbrDir }
    & tar.exe -xzf $JbrTar -C $JbrExtractRoot
    if ($LASTEXITCODE -ne 0) { Stop-Install 'JBR extraction failed' }
}
if (-not (Test-Path (Join-Path $JbrDir 'bin\java.exe'))) { Stop-Install "JBR not found at $JbrDir after extraction" }
$env:JAVA_HOME = $JbrDir
# endregion

# region Gradle
if (-not $SkipBuild) {
    Write-Step "Building app (PRODUCTION), log: $BuildLog"
    New-Item -ItemType Directory -Force (Split-Path -Parent $BuildLog) | Out-Null
    $buildArgs = $GradleArgs + @(
        'app:createDistributable', 'app:prepareOpenSslLibs',
        '-PappEnv=PRODUCTION', "-PopenSslTargets=$OpenSslTarget", '--console=plain'
    )
    $built = $false
    for ($attempt = 1; $attempt -le $GradleRetries; $attempt++) {
        # Start-Process keeps Gradle's stderr out of PowerShell's error stream, which
        # Windows PowerShell 5.1 would turn into terminating errors. Not -Wait: on 5.1 that also
        # waits for child processes, so for the Gradle daemon, which idles for hours
        $gradle = Start-Process -FilePath (Join-Path $Root 'gradlew.bat') -ArgumentList $buildArgs `
            -WorkingDirectory $Root -NoNewWindow -PassThru `
            -RedirectStandardOutput $BuildLog -RedirectStandardError "$BuildLog.err"
        $null = $gradle.Handle # without it ExitCode is empty after the process ends
        $gradle.WaitForExit()
        if ($gradle.ExitCode -eq 0) { $built = $true; break }
        $output = @(Get-Content $BuildLog) + @(Get-Content "$BuildLog.err")
        if (-not ($output -match 'Could not (GET|HEAD|resolve|download)|handshake|Connection reset|timed out')) {
            $output | Where-Object { $_ -notmatch '^w: ' } | Select-Object -Last 40 | Write-Host
            Stop-Install 'Gradle build failed'
        }
        Write-Warning "network error on attempt $attempt/$GradleRetries, retrying"
    }
    if (-not $built) { Stop-Install "Gradle build kept failing on network errors; see $BuildLog" }
    Start-Process -FilePath (Join-Path $Root 'gradlew.bat') -ArgumentList '--stop' -WorkingDirectory $Root `
        -NoNewWindow -Wait -RedirectStandardOutput "$BuildLog.stop" -RedirectStandardError "$BuildLog.stop.err"
}
# endregion

# region Stage bundle
$BuiltApp = Join-Path $Root 'app\build\compose\binaries\main\app\crosspaste'
$LibCrypto = Join-Path $Root "app\openssl\$OpenSslTarget\libcrypto-3-x64.dll"
if (-not (Test-Path (Join-Path $BuiltApp 'crosspaste.exe'))) { Stop-Install "$BuiltApp not found; run without -SkipBuild" }
if (-not (Test-Path $LibCrypto)) { Stop-Install "$LibCrypto not found; run without -SkipBuild" }

# robocopy reports success with exit codes below 8
function Copy-Tree([string]$From, [string]$To, [string[]]$ExcludeDirs = @()) {
    $copyArgs = @($From, $To, '/E', '/NFL', '/NDL', '/NJH', '/NJS', '/NP')
    if ($ExcludeDirs.Count -gt 0) { $copyArgs += @('/XD') + $ExcludeDirs }
    & robocopy.exe @copyArgs | Out-Null
    if ($LASTEXITCODE -ge 8) { Stop-Install "copying $From to $To failed (robocopy $LASTEXITCODE)" }
}

Write-Step 'Assembling CrossPaste'
$Work = Join-Path ([IO.Path]::GetTempPath()) ("crosspaste-install-" + [Guid]::NewGuid().ToString('N'))
$Stage = Join-Path $Work 'CrossPaste'
$StageBin = Join-Path $Stage 'bin'
try {
    Copy-Tree $BuiltApp $StageBin @((Join-Path $BuiltApp 'runtime'))
    Copy-Tree $JbrDir (Join-Path $StageBin 'runtime') @(
        (Join-Path $JbrDir 'jmods'), (Join-Path $JbrDir 'include'), (Join-Path $JbrDir 'demo'), (Join-Path $JbrDir 'man')
    )
    Copy-Item $LibCrypto $StageBin

    $StageResources = Join-Path $Stage 'app'
    New-Item -ItemType Directory -Force (Join-Path $StageResources 'bin') | Out-Null
    Copy-Item (Join-Path $Root 'app\script\win_start.bat') (Join-Path $StageResources 'bin\start.bat')
    $builtResources = Join-Path $StageBin 'app\resources'
    if (Test-Path $builtResources) { Copy-Tree $builtResources $StageResources }

    $AppCfg = Join-Path $StageBin 'app\crosspaste.cfg'
    if (-not (Test-Path $AppCfg)) { Stop-Install "$AppCfg not found" }
    $resourcesOption = 'java-options=-Dcompose.application.resources.dir='
    $cfgLines = @(Get-Content $AppCfg)
    if (-not ($cfgLines -contains '[JavaOptions]')) { Stop-Install "no [JavaOptions] section in $AppCfg" }
    if (@($cfgLines | Where-Object { $_.StartsWith($resourcesOption) }).Count -ne 1) {
        Stop-Install "unexpected compose.application.resources.dir entry in $AppCfg"
    }
    # $APPDIR is <root>\bin\app; WindowsAppPathProvider normalizes the path
    $cfgLines = $cfgLines | ForEach-Object {
        if ($_.StartsWith($resourcesOption)) { $resourcesOption + '$APPDIR\..\..\app' } else { $_ }
    }
    $cfgLines += 'java-options=-Dcrosspaste.localBuild=true'
    # jpackage reads the cfg as UTF-8 without a BOM, which Set-Content cannot write on 5.1
    [IO.File]::WriteAllLines($AppCfg, [string[]]$cfgLines, (New-Object Text.UTF8Encoding $false))
    # endregion

    # region Install
    $running = @(Get-Process -Name 'CrossPaste' -ErrorAction SilentlyContinue)
    if ($running.Count -gt 0) {
        Write-Step 'Quitting running CrossPaste'
        $running | ForEach-Object { $_.CloseMainWindow() | Out-Null }
        $running | Wait-Process -Timeout 10 -ErrorAction SilentlyContinue
        Get-Process -Name 'CrossPaste' -ErrorAction SilentlyContinue | Stop-Process -Force
        Start-Sleep -Seconds 1
    }

    Write-Step "Installing to $InstallDir"
    Assert-ReplaceableInstallDir
    if (Test-Path -LiteralPath $InstallDir) { Remove-Item -Recurse -Force -LiteralPath $InstallDir }
    Copy-Tree $Stage $InstallDir
} finally {
    if (Test-Path $Work) { Remove-Item -Recurse -Force $Work }
}

$Exe = Join-Path $InstallDir 'bin\crosspaste.exe'
$shortcut = (New-Object -ComObject WScript.Shell).CreateShortcut(
    (Join-Path $env:APPDATA 'Microsoft\Windows\Start Menu\Programs\CrossPaste.lnk'))
$shortcut.TargetPath = $Exe
$shortcut.WorkingDirectory = Split-Path -Parent $Exe
$shortcut.Save()
# endregion

if ($NoLaunch) {
    Write-Host "Installed. Start it with: $Exe"
    exit 0
}

# region Launch check
$AppLog = Join-Path $env:USERPROFILE '.crosspaste\logs\crosspaste.log'
$startLine = if (Test-Path $AppLog) { @(Get-Content $AppLog).Count } else { 0 }
Write-Step 'Launching'
Start-Process -FilePath $Exe -WorkingDirectory (Split-Path -Parent $Exe)

function Get-NewLogLines {
    if (Test-Path $AppLog) { @(Get-Content $AppLog | Select-Object -Skip $startLine) } else { @() }
}

$started = $false
for ($i = 0; $i -lt 60; $i++) {
    if (Get-NewLogLines | Where-Object { $_ -match 'Server started at port' }) { $started = $true; break }
    Start-Sleep -Seconds 1
}
if (-not $started) { Stop-Install "app did not report 'Server started' within 60s; check $AppLog" }
$newLines = Get-NewLogLines
if (-not ($newLines | Where-Object { $_ -match 'pairing v3 libcrypto loaded' })) {
    Write-Warning "pairing v3 libcrypto not loaded; check $AppLog"
}
$port = ($newLines | Select-String -Pattern 'Server started at port \d+' | Select-Object -First 1).Matches.Value
$errors = @($newLines | Where-Object { $_ -match ' ERROR ' }).Count
Write-Host "CrossPaste is running ($port); ERROR lines since launch: $errors"
# endregion
