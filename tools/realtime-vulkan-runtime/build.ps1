[CmdletBinding()]
param(
    [string]$NdkPath = "$env:LOCALAPPDATA\Android\Sdk\ndk\28.2.13676358",
    [string]$CmakePath = "$env:LOCALAPPDATA\Android\Sdk\cmake\3.22.1",
    [string]$NcnnRoot = "$env:USERPROFILE\Downloads\ncnn-20260526-android-vulkan-shared-extracted\ncnn-20260526-android-vulkan-shared",
    [string]$ModelRoot = "$PSScriptRoot\..\..\build\realtime-source\models",
    [string]$OutputRoot = "$PSScriptRoot\..\..\build\realtime-release",
    [string[]]$Abis = @("armeabi-v7a", "arm64-v8a", "x86", "x86_64"),
    [string]$Version = "0.1.0"
)

$ErrorActionPreference = "Stop"

$cmake = Join-Path $CmakePath "bin\cmake.exe"
$ninja = Join-Path $CmakePath "bin\ninja.exe"
$toolchain = Join-Path $NdkPath "build\cmake\android.toolchain.cmake"
$sourceRoot = (Resolve-Path $PSScriptRoot).Path
$resolvedOutputRoot = [System.IO.Path]::GetFullPath($OutputRoot)
$resolvedModelRoot = [System.IO.Path]::GetFullPath($ModelRoot)
$resolvedNcnnRoot = (Resolve-Path $NcnnRoot).Path

foreach ($requiredPath in @($cmake, $ninja, $toolchain, $resolvedModelRoot, $resolvedNcnnRoot)) {
    if (-not (Test-Path -LiteralPath $requiredPath)) {
        throw "Required build input was not found: $requiredPath"
    }
}

New-Item -ItemType Directory -Force -Path $resolvedOutputRoot | Out-Null

foreach ($kind in @(
    @{ Id = "rife-vulkan"; Bridge = "mytv_rife_vulkan"; Model = "rife"; Files = @("flownet.param", "flownet.bin") },
    @{ Id = "real-esrgan-vulkan"; Bridge = "mytv_real_esrgan_vulkan"; Model = "real-esrgan"; Files = @("x4.param", "x4.bin") }
)) {
    foreach ($abi in $Abis) {
        $buildDirectory = Join-Path $resolvedOutputRoot "native\$($kind.Id)\$abi"
        New-Item -ItemType Directory -Force -Path $buildDirectory | Out-Null

        & $cmake -S $sourceRoot -B $buildDirectory -G Ninja `
            -DCMAKE_MAKE_PROGRAM="$ninja" `
            -DCMAKE_TOOLCHAIN_FILE="$toolchain" `
            -DANDROID_ABI="$abi" `
            -DANDROID_PLATFORM=android-23 `
            -DNCNN_ROOT="$resolvedNcnnRoot" `
            -DREALTIME_BRIDGE_NAME="$($kind.Bridge)" `
            -DCMAKE_BUILD_TYPE=Release
        if ($LASTEXITCODE -ne 0) { throw "CMake configure failed for $($kind.Id)/$abi" }

        & $cmake --build $buildDirectory --parallel 4
        if ($LASTEXITCODE -ne 0) { throw "Native build failed for $($kind.Id)/$abi" }

        $stage = Join-Path $resolvedOutputRoot "stage\$($kind.Id)\$abi"
        if (Test-Path -LiteralPath $stage) {
            Remove-Item -LiteralPath $stage -Recurse -Force
        }
        New-Item -ItemType Directory -Force -Path $stage | Out-Null

        Copy-Item -LiteralPath (Join-Path $buildDirectory "lib$($kind.Bridge).so") -Destination $stage
        Copy-Item -LiteralPath (Join-Path $resolvedNcnnRoot "$abi\lib\libncnn.so") -Destination $stage

        $cxxLibrary = Join-Path $NdkPath "toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib"
        $cxxTriple = @{
            "armeabi-v7a" = "arm-linux-androideabi"
            "arm64-v8a" = "aarch64-linux-android"
            "x86" = "i686-linux-android"
            "x86_64" = "x86_64-linux-android"
        }[$abi]
        Copy-Item -LiteralPath (Join-Path $cxxLibrary "$cxxTriple\libc++_shared.so") -Destination $stage

        $modelDirectory = Join-Path $resolvedModelRoot $kind.Model
        $modelStage = Join-Path $stage "models\$($kind.Model)"
        New-Item -ItemType Directory -Force -Path $modelStage | Out-Null
        foreach ($modelFile in $kind.Files) {
            Copy-Item -LiteralPath (Join-Path $modelDirectory $modelFile) -Destination $modelStage
        }

        Set-Content -LiteralPath (Join-Path $stage "runtime-version.txt") -Value $Version -NoNewline
        $archive = Join-Path $resolvedOutputRoot "$($kind.Id)-$Version-$abi.tar.bz2"
        if (Test-Path -LiteralPath $archive) {
            Remove-Item -LiteralPath $archive -Force
        }
        & tar.exe -cjf $archive -C $stage .
        if ($LASTEXITCODE -ne 0) { throw "Archive creation failed for $($kind.Id)/$abi" }
    }
}

Get-ChildItem -LiteralPath $resolvedOutputRoot -Filter "*.tar.bz2" |
    Get-FileHash -Algorithm SHA256 |
    Select-Object Path, Hash |
    Format-Table -AutoSize
