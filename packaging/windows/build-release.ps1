<#
.SYNOPSIS
    ScrcpyDeX - Windows Release Packaging Script
.DESCRIPTION
    Compiles ScrcpyDex.App into a self-contained single-file win-x64 executable,
    assembles runtime distribution files, generates the release zip, and computes SHA-256 sums.
#>

[CmdletBinding()]
param(
    [string]$Version = "2.1.0",
    [string]$Configuration = "Release",
    [string]$OutputDir = ""
)

$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
if (-not $scriptDir) { $scriptDir = (Get-Location).Path }
$repoRoot = Split-Path -Parent (Split-Path -Parent $scriptDir)
if (-not (Test-Path (Join-Path $repoRoot "src\ScrcpyDex.App\ScrcpyDex.App.csproj"))) {
    $repoRoot = (Get-Location).Path
}

if (-not $OutputDir) {
    $OutputDir = Join-Path $repoRoot "publish"
}

if (-not (Test-Path $OutputDir)) {
    New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
}

Write-Host "=================================================" -ForegroundColor Cyan
Write-Host "   ScrcpyDeX - Windows Release Packaging Builder " -ForegroundColor Cyan
Write-Host "=================================================" -ForegroundColor Cyan
Write-Host "Version:       $Version"
Write-Host "Configuration: $Configuration"
Write-Host "Repository:    $repoRoot"
Write-Host "Output:        $OutputDir"
Write-Host ""

$stageDir = Join-Path ([System.IO.Path]::GetTempPath()) ("scrcpydex-win-stage-" + [System.Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $stageDir -Force | Out-Null

try {
    $appProject = Join-Path $repoRoot "src\ScrcpyDex.App\ScrcpyDex.App.csproj"
    if (-not (Test-Path $appProject)) {
        throw "ScrcpyDex.App project not found at $appProject"
    }

    $dotnetCmd = "dotnet"
    if ($env:LOCALAPPDATA) {
        $userDotnet = Join-Path $env:LOCALAPPDATA "Microsoft\dotnet\dotnet.exe"
        if (Test-Path $userDotnet) {
            $dotnetCmd = $userDotnet
        }
    }

    Write-Host "[1/4] Publishing ScrcpyDex.App (win-x64 single file)..." -ForegroundColor Yellow
    & $dotnetCmd publish $appProject `
        -c $Configuration `
        -r win-x64 `
        --self-contained true `
        -p:PublishSingleFile=true `
        -p:IncludeNativeLibrariesForSelfExtract=true `
        -p:EnableCompressionInSingleFile=true `
        -p:Version=$Version `
        -p:AssemblyVersion="${Version}.0" `
        -p:FileVersion="${Version}.0" `
        -o $stageDir
    if ($LASTEXITCODE -ne 0) {
        throw "dotnet publish failed with exit code $LASTEXITCODE"
    }

    $ScrcpyVersion = "5.0.1"
    Write-Host "[2/5] Downloading and verifying official scrcpy $ScrcpyVersion..." -ForegroundColor Yellow
    $ScrcpyArchiveUrl = "https://github.com/Genymobile/scrcpy/releases/download/v$ScrcpyVersion/scrcpy-win64-v$ScrcpyVersion.zip"
    $ScrcpyArchiveSha256 = "b12a2c4ee8be317422451fc7dcf8ee20a71b5ea7ef9ad73ddd825a25316227a5"
    $ScrcpyArchive = Join-Path $stageDir "scrcpy-win64-v$ScrcpyVersion.zip"
    $ScrcpyExtractDir = Join-Path $stageDir "_scrcpy-extract"
    $ScrcpyTargetDir = Join-Path $stageDir "scrcpy"

    $previousProgressPreference = $ProgressPreference
    try {
        $ProgressPreference = "SilentlyContinue"
        Invoke-WebRequest -Uri $ScrcpyArchiveUrl -OutFile $ScrcpyArchive
    }
    finally {
        $ProgressPreference = $previousProgressPreference
    }

    $actualArchiveSha256 = (Get-FileHash -LiteralPath $ScrcpyArchive -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualArchiveSha256 -ne $ScrcpyArchiveSha256) {
        throw "Official scrcpy archive SHA-256 mismatch. Expected $ScrcpyArchiveSha256, got $actualArchiveSha256."
    }

    Expand-Archive -LiteralPath $ScrcpyArchive -DestinationPath $ScrcpyExtractDir -Force
    $scrcpyExe = Get-ChildItem -LiteralPath $ScrcpyExtractDir -Filter "scrcpy.exe" -File -Recurse |
        Select-Object -First 1
    if ($null -eq $scrcpyExe) {
        throw "Official scrcpy archive did not contain scrcpy.exe."
    }

    $scrcpySourceDir = $scrcpyExe.Directory.FullName
    foreach ($requiredFile in @("scrcpy.exe", "scrcpy-server", "adb.exe")) {
        if (-not (Test-Path (Join-Path $scrcpySourceDir $requiredFile) -PathType Leaf)) {
            throw "Official scrcpy archive is missing required runtime file '$requiredFile'."
        }
    }

    New-Item -ItemType Directory -Path $ScrcpyTargetDir -Force | Out-Null
    Get-ChildItem -LiteralPath $scrcpySourceDir -Force | ForEach-Object {
        Copy-Item -LiteralPath $_.FullName -Destination $ScrcpyTargetDir -Recurse -Force
    }

    $bundledScrcpyExe = Join-Path $ScrcpyTargetDir "scrcpy.exe"
    $bundledScrcpyVersion = (& $bundledScrcpyExe --version 2>&1 | Out-String).Trim()
    if ($LASTEXITCODE -ne 0 -or $bundledScrcpyVersion -notmatch [regex]::Escape($ScrcpyVersion)) {
        throw "Bundled scrcpy version verification failed. Expected $ScrcpyVersion; got '$bundledScrcpyVersion'."
    }

    # Preserve the upstream Apache-2.0 license even if the binary archive omits it.
    $scrcpyLicense = Join-Path $ScrcpyTargetDir "LICENSE"
    if (-not (Test-Path $scrcpyLicense -PathType Leaf)) {
        $licenseUrl = "https://raw.githubusercontent.com/Genymobile/scrcpy/v$ScrcpyVersion/LICENSE"
        Invoke-WebRequest -Uri $licenseUrl -OutFile $scrcpyLicense
    }
    if (-not (Test-Path $scrcpyLicense -PathType Leaf) -or (Get-Item $scrcpyLicense).Length -lt 1000) {
        throw "Could not stage the upstream scrcpy license."
    }

    @(
        "scrcpy_version=$ScrcpyVersion",
        "upstream_archive=$ScrcpyArchiveUrl",
        "upstream_archive_sha256=$ScrcpyArchiveSha256",
        "upstream_license=https://github.com/Genymobile/scrcpy/blob/v$ScrcpyVersion/LICENSE"
    ) | Set-Content -Path (Join-Path $ScrcpyTargetDir "scrcpy-version.txt") -Encoding utf8

    Remove-Item -LiteralPath $ScrcpyArchive -Force
    Remove-Item -LiteralPath $ScrcpyExtractDir -Recurse -Force

    Write-Host "Bundled official scrcpy $ScrcpyVersion (SHA-256 verified)." -ForegroundColor Green

    function Copy-IfNotSame($src, $dst) {
        if (-not $src -or -not (Test-Path $src)) { return }
        $srcFull = (Resolve-Path $src).Path
        $parent = Split-Path -Parent $dst
        if ($parent -and -not (Test-Path $parent)) {
            New-Item -ItemType Directory -Path $parent -Force | Out-Null
        }
        if (Test-Path $dst) {
            $dstFull = (Resolve-Path $dst).Path
            if ($srcFull -eq $dstFull) { return }
        }
        Copy-Item -Path $srcFull -Destination $dst -Force
    }

    Write-Host "[3/5] Staging release companion files..." -ForegroundColor Yellow
    
    # Server JAR
    $jarPath = Join-Path $repoRoot "server\scrcpydex-server.jar"
    if (-not (Test-Path $jarPath)) { $jarPath = Join-Path $OutputDir "scrcpydex-server.jar" }
    Copy-IfNotSame $jarPath (Join-Path $stageDir "scrcpydex-server.jar")
    Copy-IfNotSame $jarPath (Join-Path $OutputDir "scrcpydex-server.jar")

    # Stop script
    $stopBat = Join-Path $repoRoot "scripts\windows\stop-dex.bat"
    if (Test-Path $stopBat) {
        Copy-IfNotSame $stopBat (Join-Path $stageDir "stop-dex.bat")
        Copy-IfNotSame $stopBat (Join-Path $OutputDir "stop-dex.bat")
    }

    # Documentation & Licenses
    $readme = Join-Path $repoRoot "README.md"
    Copy-IfNotSame $readme (Join-Path $stageDir "README.md")
    Copy-IfNotSame $readme (Join-Path $OutputDir "README.md")

    $disclaimer = Join-Path $repoRoot "docs\DISCLAIMER.md"
    if (-not (Test-Path $disclaimer)) { $disclaimer = Join-Path $OutputDir "DISCLAIMER.md" }
    Copy-IfNotSame $disclaimer (Join-Path $stageDir "DISCLAIMER.md")
    Copy-IfNotSame $disclaimer (Join-Path $OutputDir "DISCLAIMER.md")

    $license = Join-Path $OutputDir "LICENSE"
    if (-not (Test-Path $license)) { $license = Join-Path $repoRoot "LICENSE" }
    Copy-IfNotSame $license (Join-Path $stageDir "LICENSE")
    Copy-IfNotSame $license (Join-Path $OutputDir "LICENSE")

    $notices = Join-Path $repoRoot "docs\THIRD_PARTY_NOTICES.md"
    if (-not (Test-Path $notices)) { $notices = Join-Path $OutputDir "THIRD_PARTY_NOTICES.md" }
    Copy-IfNotSame $notices (Join-Path $stageDir "THIRD_PARTY_NOTICES.md")
    Copy-IfNotSame $notices (Join-Path $OutputDir "THIRD_PARTY_NOTICES.md")

    # Config Templates
    $configDir = Join-Path $repoRoot "config"
    Copy-IfNotSame (Join-Path $configDir "settings.json") (Join-Path $stageDir "config\settings.json")
    Copy-IfNotSame (Join-Path $configDir "settings.json") (Join-Path $OutputDir "config\settings.json")
    Copy-IfNotSame (Join-Path $configDir "settings.schema.json") (Join-Path $stageDir "config\settings.schema.json")
    Copy-IfNotSame (Join-Path $configDir "settings.schema.json") (Join-Path $OutputDir "config\settings.schema.json")

    # Copy published exe and pdb to output directory
    Copy-IfNotSame (Join-Path $stageDir "ScrcpyDex.App.exe") (Join-Path $OutputDir "ScrcpyDex.App.exe")
    Copy-IfNotSame (Join-Path $stageDir "ScrcpyDex.App.pdb") (Join-Path $OutputDir "ScrcpyDex.App.pdb")

    Write-Host "[4/5] Creating ZIP distribution package..." -ForegroundColor Yellow
    $zipName = "ScrcpyDeX-v${Version}-win-x64.zip"
    $zipPath = Join-Path $OutputDir $zipName
    if (Test-Path $zipPath) { Remove-Item $zipPath -Force }
    Compress-Archive -Path (Join-Path $stageDir "*") -DestinationPath $zipPath -CompressionLevel Optimal

    # Verify the final ZIP retains the complete bundled runtime in the path used by ScrcpyPathResolver.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zipArchive = [System.IO.Compression.ZipFile]::OpenRead($zipPath)
    try {
        $zipEntries = @($zipArchive.Entries | ForEach-Object { $_.FullName.Replace("\", "/") })
        foreach ($requiredEntry in @(
            "scrcpy/scrcpy.exe",
            "scrcpy/scrcpy-server",
            "scrcpy/adb.exe",
            "scrcpy/LICENSE",
            "scrcpy/scrcpy-version.txt"
        )) {
            if ($zipEntries -notcontains $requiredEntry) {
                throw "Release ZIP is missing required bundled scrcpy entry '$requiredEntry'."
            }
        }
    }
    finally {
        $zipArchive.Dispose()
    }
    Write-Host "Verified bundled scrcpy runtime inside release ZIP." -ForegroundColor Green

    Write-Host "[5/5] Calculating SHA-256 checksums..." -ForegroundColor Yellow
    $hashFiles = @(
        $zipName,
        "ScrcpyDex.App.exe",
        "scrcpydex-server.jar",
        "stop-dex.bat",
        "README.md",
        "DISCLAIMER.md",
        "LICENSE",
        "THIRD_PARTY_NOTICES.md",
        "ScrcpyDex.App.pdb",
        "config/settings.json",
        "config/settings.schema.json"
    )

    $hashLines = [System.Collections.Generic.List[string]]::new()
    foreach ($item in $hashFiles) {
        $localPath = Join-Path $OutputDir $item
        if (Test-Path $localPath) {
            $hash = (Get-FileHash -Path $localPath -Algorithm SHA256).Hash.ToLowerInvariant()
            $hashLines.Add("$hash  $item")
        }
    }

    $shaFile = Join-Path $OutputDir "SHA256SUMS.txt"
    Set-Content -Path $shaFile -Value $hashLines -Encoding utf8

    Write-Host "=================================================" -ForegroundColor Cyan
    Write-Host "Package created: $zipPath" -ForegroundColor Green
    Write-Host "Checksums saved: $shaFile" -ForegroundColor Green
    Write-Host "=================================================" -ForegroundColor Cyan
}
finally {
    if (Test-Path $stageDir) {
        Remove-Item -Path $stageDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
