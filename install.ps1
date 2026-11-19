# Installs Dumb Mode on the phone plugged into this PC and switches it on.
# Run from this folder:  powershell -ExecutionPolicy Bypass -File install.ps1
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { throw "adb not found at $adb" }
if (-not (Test-Path dist\DumbMode.apk)) { throw "dist\DumbMode.apk not found. Run build.ps1 first." }

$devices = (& $adb devices) | Select-Object -Skip 1 | Where-Object { $_ -match '\S' }
if (-not $devices) { throw "No phone found. Plug it in, turn on USB debugging, and try again." }
if ($devices -match 'unauthorized') { throw "Unlock the phone and tap Allow on the 'Allow USB debugging?' box, then try again." }
if (@($devices).Count -gt 1) { throw "More than one device is connected. Unplug the others." }

$pkg = 'app.dumbmode'
$service = "$pkg/$pkg.BlockerService"

"Installing the app..."
& $adb install -r dist\DumbMode.apk
if ($LASTEXITCODE -ne 0) { throw "Install failed" }

"Granting the permission for black-and-white and for keeping the blocker on..."
& $adb shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS

"Allowing the smart-mode countdown notification..."
& $adb shell pm grant $pkg android.permission.POST_NOTIFICATIONS

"Turning the blocker on..."
$current = (& $adb shell settings get secure enabled_accessibility_services | Out-String).Trim()
if ($current -notmatch [regex]::Escape($pkg)) {
    $next = if ($current -and $current -ne 'null') { "${current}:$service" } else { $service }
    & $adb shell settings put secure enabled_accessibility_services "'$next'"
    & $adb shell settings put secure accessibility_enabled 1
}

"Making Dumb Mode the home screen..."
& $adb shell cmd package set-home-activity "$pkg/.HomeActivity"

"Opening it..."
& $adb shell am start -n "$pkg/.HomeActivity" | Out-Null

""
"Done. On the phone: tap 'Open setup', choose your apps and hurdles, then 'Lock into dumb mode'."
"To remove it at any time:  & `"$adb`" uninstall $pkg"
