# Builds the app and copies the result to dist\DumbMode.apk.
# Run from this folder:  powershell -ExecutionPolicy Bypass -File build.ps1
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$jdk = Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $jdk) { throw "Java 17 not found in $env:USERPROFILE\.jdks" }
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
if (-not (Test-Path "$sdk\platforms")) { throw "Android SDK not found in $sdk" }
$gradle = "$env:USERPROFILE\.gradle\manual\gradle-8.9\bin\gradle.bat"
if (-not (Test-Path $gradle)) { throw "Gradle not found at $gradle" }

$env:JAVA_HOME = $jdk.FullName
$env:ANDROID_HOME = $sdk
"sdk.dir=$($sdk -replace '\\', '/')" | Out-File -Encoding ascii local.properties

# Build into a short folder. Windows refuses paths longer than 260 characters.
$buildRoot = "$env:USERPROFILE\.dumbmode-build" -replace '\\', '/'

& $gradle --no-daemon --console=plain "-Pdumbmode.buildRoot=$buildRoot" testDebugUnitTest assembleDebug
if ($LASTEXITCODE -ne 0) { throw "Build failed" }

New-Item -ItemType Directory -Force dist | Out-Null
Copy-Item "$buildRoot/app/outputs/apk/debug/app-debug.apk" dist\DumbMode.apk -Force
"Built: $PSScriptRoot\dist\DumbMode.apk"
