<#
Builds libmytv_core.so for the four Android ABIs, validates the artifacts,
strips and copies them into core/data/src/main/jniLibs, and writes BUILD-INFO.md.

Usage:
    pwsh -File rust-core/build.ps1
    pwsh -File rust-core/build.ps1 -Ndk C:\path\to\ndk
#>
param(
    [string]$Ndk = ""
)

$ErrorActionPreference = "Stop"

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Split-Path -Parent $ScriptDir
$JniLibsRoot = Join-Path $RepoRoot "core\data\src\main\jniLibs"

$CargoBin = Join-Path $env:USERPROFILE ".cargo\bin"
if (Test-Path $CargoBin) {
    $env:PATH = "$CargoBin;$env:PATH"
}

if (-not (Get-Command cargo -ErrorAction SilentlyContinue)) {
    throw "cargo was not found. Install Rust stable or add $CargoBin to PATH."
}

# --- NDK resolution ---------------------------------------------------------
if (-not $Ndk) {
    if ($env:ANDROID_NDK_HOME) {
        $Ndk = $env:ANDROID_NDK_HOME
    } elseif ($env:ANDROID_NDK_ROOT) {
        $Ndk = $env:ANDROID_NDK_ROOT
    } else {
        $localProperties = Join-Path $RepoRoot "local.properties"
        if (Test-Path $localProperties) {
            $line = Get-Content $localProperties |
                Where-Object { $_ -match '^\s*sdk\.dir\s*=' } |
                Select-Object -First 1
            if ($line) {
                $sdk = ($line -split '=', 2)[1].Trim()
                $sdk = $sdk.Replace('\:', ':').Replace('\\', '\')
                $candidate = Join-Path $sdk "ndk\29.0.14206865"
                if (Test-Path $candidate) {
                    $Ndk = $candidate
                }
            }
        }
    }
}

if (-not $Ndk -or -not (Test-Path $Ndk)) {
    throw "Android NDK not found. Pass -Ndk <path>, set ANDROID_NDK_HOME/ANDROID_NDK_ROOT, or add sdk.dir to local.properties."
}

$Ndk = (Resolve-Path $Ndk).Path
$NdkBin = Join-Path $Ndk "toolchains\llvm\prebuilt\windows-x86_64\bin"
$tools = @{
    strip   = Join-Path $NdkBin "llvm-strip.exe"
    readelf = Join-Path $NdkBin "llvm-readelf.exe"
    nm      = Join-Path $NdkBin "llvm-nm.exe"
}
foreach ($tool in $tools.Values) {
    if (-not (Test-Path $tool)) {
        throw "Missing NDK tool: $tool"
    }
}

# --- ABI table --------------------------------------------------------------
$abis = @(
    [pscustomobject]@{ Abi = "armeabi-v7a"; Target = "armv7-linux-androideabi"; Clang = "armv7a-linux-androideabi23-clang.cmd"; CheckAlign = $false },
    [pscustomobject]@{ Abi = "arm64-v8a";   Target = "aarch64-linux-android";   Clang = "aarch64-linux-android23-clang.cmd";     CheckAlign = $true  },
    [pscustomobject]@{ Abi = "x86";         Target = "i686-linux-android";      Clang = "i686-linux-android23-clang.cmd";        CheckAlign = $false },
    [pscustomobject]@{ Abi = "x86_64";      Target = "x86_64-linux-android";    Clang = "x86_64-linux-android23-clang.cmd";      CheckAlign = $true  }
)

# --- Build ------------------------------------------------------------------
Push-Location $ScriptDir
try {
    foreach ($abi in $abis) {
        $linker = Join-Path $NdkBin $abi.Clang
        if (-not (Test-Path $linker)) {
            throw "Missing NDK linker wrapper: $linker"
        }
        $envName = "CARGO_TARGET_" + $abi.Target.ToUpperInvariant().Replace('-', '_') + "_LINKER"
        Set-Item -Path "Env:$envName" -Value $linker

        Write-Host "Building $($abi.Abi) ($($abi.Target)) ..."
        & cargo build --release --target $abi.Target -p mytv-jni
        if ($LASTEXITCODE -ne 0) {
            throw "cargo build failed for $($abi.Abi)"
        }
    }
} finally {
    Pop-Location
}

# --- Validate / strip / copy ------------------------------------------------
$allowedNeeded = @("libc.so", "libm.so", "libdl.so", "liblog.so")
$results = @()

foreach ($abi in $abis) {
    $artifact = Join-Path $ScriptDir "target\$($abi.Target)\release\libmytv_core.so"
    if (-not (Test-Path $artifact)) {
        throw "Missing artifact: $artifact"
    }

    $destinationDir = Join-Path $JniLibsRoot $abi.Abi
    New-Item -ItemType Directory -Force -Path $destinationDir | Out-Null
    $destination = Join-Path $destinationDir "libmytv_core.so"
    Copy-Item -Path $artifact -Destination $destination -Force

    & $tools.strip --strip-unneeded $destination
    if ($LASTEXITCODE -ne 0) {
        throw "llvm-strip failed for $($abi.Abi)"
    }

    # NEEDED entries.
    $needed = @()
    & $tools.readelf -d $destination | ForEach-Object {
        if ($_ -match '\(NEEDED\).*\[(.+?)\]') {
            $needed += $Matches[1]
        }
    }
    $unexpected = @($needed | Where-Object { $allowedNeeded -notcontains $_ })
    if ($unexpected.Count -gt 0) {
        throw "$($abi.Abi) has unexpected NEEDED entries: $($unexpected -join ', ') (actual: $($needed -join ', '))"
    }
    Write-Host ("  NEEDED: {0}" -f (($needed | Sort-Object) -join ', '))

    # 64-bit page alignment.
    if ($abi.CheckAlign) {
        $aligns = @()
        & $tools.readelf -l $destination | ForEach-Object {
            if ($_ -match '^\s*LOAD\s+0x[0-9a-fA-F]+\s+0x[0-9a-fA-F]+\s+0x[0-9a-fA-F]+\s+0x[0-9a-fA-F]+\s+0x[0-9a-fA-F]+\s+\S+\s+(0x[0-9a-fA-F]+)') {
                $aligns += [Convert]::ToInt64($Matches[1], 16)
            }
        }
        if ($aligns.Count -eq 0) {
            throw "Could not read LOAD segments for $($abi.Abi)"
        }
        foreach ($align in $aligns) {
            if ($align -lt 0x4000) {
                throw "$($abi.Abi) has a LOAD segment aligned to $('0x{0:x}' -f $align), expected >= 0x4000"
            }
        }
    }

    # Exported symbols.
    $symbols = @()
    & $tools.nm -D --defined-only $destination | ForEach-Object {
        $parts = ($_ -split '\s+') | Where-Object { $_ -ne "" }
        if ($parts.Count -ge 3) {
            $symbols += $parts[-1]
        }
    }
    $unexpectedSymbols = @($symbols | Where-Object { $_ -ne "JNI_OnLoad" })
    if ($unexpectedSymbols.Count -gt 0) {
        throw "$($abi.Abi) exports unexpected symbols: $($unexpectedSymbols -join ', ')"
    }
    if ($symbols -notcontains "JNI_OnLoad") {
        throw "$($abi.Abi) does not export JNI_OnLoad"
    }

    $size = (Get-Item $destination).Length
    $sha256 = (Get-FileHash -Path $destination -Algorithm SHA256).Hash.ToLowerInvariant()
    $results += [pscustomobject]@{ Abi = $abi.Abi; Size = $size; Sha256 = $sha256 }
    Write-Host ("{0,-12} {1,9} bytes  sha256={2}" -f $abi.Abi, $size, $sha256)
}

# --- BUILD-INFO.md ----------------------------------------------------------
$rustcVersion = (& rustc --version).Trim()
$ndkVersion = Split-Path -Leaf $Ndk

# 源码指纹：crates/ 与根配置文件的路径 + 内容的 SHA-256（不含 target 与本文件）。
$sourceFiles = Get-ChildItem -Path $ScriptDir -Recurse -File |
    Where-Object { $_.FullName -notmatch '\\target\\' -and $_.Name -ne 'BUILD-INFO.md' } |
    Sort-Object { [System.IO.Path]::GetRelativePath($ScriptDir, $_.FullName) }
$digestStream = [System.IO.MemoryStream]::new()
foreach ($file in $sourceFiles) {
    $relative = [System.IO.Path]::GetRelativePath($ScriptDir, $file.FullName).Replace('\', '/')
    $relativeBytes = [System.Text.Encoding]::UTF8.GetBytes("$relative`n")
    $digestStream.Write($relativeBytes, 0, $relativeBytes.Length)
    $content = [System.IO.File]::ReadAllBytes($file.FullName)
    $digestStream.Write($content, 0, $content.Length)
}
$sourceDigest = [System.Convert]::ToHexString(
    [System.Security.Cryptography.SHA256]::HashData($digestStream.ToArray())
).ToLowerInvariant()
$digestStream.Dispose()

$lines = @()
$lines += "# Rust core build info"
$lines += ""
$lines += "- rustc: ``$rustcVersion``"
$lines += "- NDK: ``$ndkVersion`` ($Ndk)"
$lines += "- Build directory: ``rust-core/target`` (git-ignored, not committed)"
$lines += "- Source digest (SHA-256): ``$sourceDigest``"
$lines += ""
$lines += "| ABI | Size (bytes) | SHA-256 |"
$lines += "| --- | --- | --- |"
foreach ($result in $results) {
    $lines += "| $($result.Abi) | $($result.Size) | $($result.Sha256) |"
}
$lines += ""
$infoPath = Join-Path $ScriptDir "BUILD-INFO.md"
Set-Content -Path $infoPath -Value $lines -Encoding utf8

Write-Host ""
Write-Host "Validation passed. Artifacts copied to $JniLibsRoot"
Write-Host "Wrote $infoPath"
