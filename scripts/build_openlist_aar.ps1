$ErrorActionPreference = "Continue"
$root = "C:\Users\WINPC\WorkBuddy\2026-11-30-19-47-07"
$env:GOROOT = "$root\build-tools-install\go"
$env:GOPATH = "$root\build-tools-install\gopath"
$env:ANDROID_HOME = "$root\build-tools-install\android-sdk"
$env:ANDROID_NDK_HOME = "$env:ANDROID_HOME\ndk\30.0.16248370"
$env:JAVA_HOME = "$root\build-tools-install\jdk21\jdk-21.0.13.1+2"
$env:Path = "$env:GOROOT\bin;$env:GOPATH\bin;$env:JAVA_HOME\bin;" + $env:Path
$env:GOPROXY = "https://goproxy.cn,direct"
$env:GOFLAGS = "-trimpath"

Write-Output "=== go version ==="
go version
Write-Output "=== add x/mobile dependency ==="
Set-Location "$root\openlist-core-src"
go get -tool golang.org/x/mobile/cmd/gobind 2>&1 | Select-Object -Last 3
Write-Output "get_tool_exit=$LASTEXITCODE"
go get golang.org/x/mobile/bind 2>&1 | Select-Object -Last 3
Write-Output "get_bind_exit=$LASTEXITCODE"
go mod tidy 2>&1 | Select-Object -Last 3
Write-Output "tidy_exit=$LASTEXITCODE"
Select-String -Path go.mod -Pattern "golang.org/x/mobile" | Select-Object -First 3
Write-Output "=== gomobile bind (all ABIs) ==="
Set-Location "$root\openlist-core-src\openlistlib"
gomobile bind -androidapi 23 -target="android/arm,android/arm64" -ldflags="-s -w" -o "$root\openlistlib.aar" . 2>&1 | Select-Object -Last 15
Write-Output "bind_exit=$LASTEXITCODE"
if (Test-Path "$root\openlistlib.aar") {
    Write-Output ("aar_size_MB=" + [math]::Round((Get-Item "$root\openlistlib.aar").Length / 1MB, 1))
}
