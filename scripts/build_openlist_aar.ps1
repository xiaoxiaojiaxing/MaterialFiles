# Builds the embedded OpenList core binding (app/libs/openlistlib.aar) with
# gomobile. Requires Go 1.24+, the Android NDK and a JDK on this machine.
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File scripts/build_openlist_aar.ps1
#
# The generated AAR is required at app/libs/openlistlib.aar before
# `./gradlew assembleDebug` (it exceeds GitHub's 100MB file limit so it is not
# committed; rebuild it locally from source).

$ErrorActionPreference = "Continue"
# Adjust these paths for your environment.
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$tools = Join-Path $root "..\build-tools-install"

$env:GOROOT = Join-Path $tools "go"
$env:GOPATH = Join-Path $tools "gopath"
$env:ANDROID_HOME = Join-Path $tools "android-sdk"
$env:ANDROID_NDK_HOME = Join-Path $env:ANDROID_HOME "ndk\30.0.16248370"
$env:JAVA_HOME = Join-Path $tools "jdk21\jdk-21.0.13.1+2"
$env:Path = "$env:GOROOT\bin;$env:GOPATH\bin;$env:JAVA_HOME\bin;" + $env:Path
$env:GOPROXY = "https://goproxy.cn,direct"

# The Go core source (OpenList v4.2.9) with the openlistlib binding package
# expected at $root\..\openlist-core-src (clone OpenListTeam/OpenList and copy
# the openlist-lib/openlistlib bridge package from OpenListTeam/OpenList-Mobile).
$src = Join-Path $root "..\openlist-core-src"

Write-Output "=== go version ==="
go version
Write-Output "=== ensure x/mobile dependency ==="
Set-Location $src
go get -tool golang.org/x/mobile/cmd/gobind 2>&1 | Select-Object -Last 2
go get golang.org/x/mobile/bind 2>&1 | Select-Object -Last 2
go mod tidy 2>&1 | Select-Object -Last 2
Write-Output "=== gomobile bind (all ABIs) ==="
Set-Location (Join-Path $src "openlistlib")
gomobile bind -androidapi 23 -o (Join-Path $root "app\libs\openlistlib.aar") . 2>&1 |
    Select-Object -Last 10
Write-Output "bind_exit=$LASTEXITCODE"
$aar = Join-Path $root "app\libs\openlistlib.aar"
if (Test-Path $aar) {
    Write-Output ("aar_size_MB=" + [math]::Round((Get-Item $aar).Length / 1MB, 1))
}
