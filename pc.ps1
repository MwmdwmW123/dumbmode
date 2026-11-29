# Change Dumb Mode from this PC. The phone must be plugged in with USB debugging on.
#
#   powershell -ExecutionPolicy Bypass -File pc.ps1 status
#   powershell -ExecutionPolicy Bypass -File pc.ps1 smart | dumb
#   powershell -ExecutionPolicy Bypass -File pc.ps1 allow com.spotify.music
#   powershell -ExecutionPolicy Bypass -File pc.ps1 disallow com.spotify.music
#   powershell -ExecutionPolicy Bypass -File pc.ps1 never com.instagram.android
#   powershell -ExecutionPolicy Bypass -File pc.ps1 unnever com.instagram.android
#   powershell -ExecutionPolicy Bypass -File pc.ps1 block-site youtube.com
#   powershell -ExecutionPolicy Bypass -File pc.ps1 unblock-site youtube.com
#   powershell -ExecutionPolicy Bypass -File pc.ps1 browsers on | off
#   powershell -ExecutionPolicy Bypass -File pc.ps1 find spotify    (look up an app's package name)
#   powershell -ExecutionPolicy Bypass -File pc.ps1 github-token     (asks for the PhD-scouting token and sends it to the phone)
param([string]$cmd = 'status', [string]$arg = '')
$ErrorActionPreference = 'Stop'
$adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) {
    $found = Get-Command adb -ErrorAction SilentlyContinue
    if ($found) { $adb = $found.Source }
    else {
        Write-Host "adb was not found at $adb or on PATH. Run this from a normal (not administrator) PowerShell as the user who installed Android Studio ($env:USERNAME here)."
        exit 1
    }
}
$rx = 'app.dumbmode/.PcReceiver'

function Send($action, [string[]]$extra) {
    $out = & $adb shell am broadcast -n $rx -a "app.dumbmode.$action" @extra | Out-String
    if ($out -match 'data="([^"]*)"') { $Matches[1] } else { $out.Trim() }
}

switch ($cmd) {
    'smart'        { Send 'SMART' @() }
    'dumb'         { Send 'DUMB' @() }
    'allow'        { Send 'ALLOW' @('--es', 'pkg', $arg) }
    'disallow'     { Send 'DISALLOW' @('--es', 'pkg', $arg) }
    'never'        { Send 'NEVER' @('--es', 'pkg', $arg) }
    'unnever'      { Send 'UNNEVER' @('--es', 'pkg', $arg) }
    'block-site'   { Send 'BLOCK_SITE' @('--es', 'site', $arg) }
    'unblock-site' { Send 'UNBLOCK_SITE' @('--es', 'site', $arg) }
    'browsers'     { Send 'BROWSERS' @('--ez', 'on', $(if ($arg -eq 'on') { 'true' } else { 'false' })) }
    'github-token' {
        $secure = Read-Host 'Paste the GitHub token (it is not shown or saved on this PC)' -AsSecureString
        $plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
        Send 'GITHUB_TOKEN' @('--es', 'token', $plain.Trim())
    }
    'find'         { & $adb shell pm list packages | Select-String $arg | ForEach-Object { $_ -replace 'package:', '' } }
    'status' {
        $xml = & $adb shell run-as app.dumbmode cat shared_prefs/dumbmode.xml | Out-String
        foreach ($k in 'allowed', 'neverApps', 'blockedSites') {
            $set = [regex]::Match($xml, "<set name=`"$k`">(.*?)</set>", 'Singleline').Groups[1].Value
            $items = [regex]::Matches($set, '<string>(.*?)</string>') | ForEach-Object { $_.Groups[1].Value }
            "${k}: " + ($(if ($items) { ($items | Sort-Object) -join ', ' } else { '(default)' }))
        }
        $b = [regex]::Match($xml, 'name="blockAllSites" value="(\w+)"').Groups[1].Value
        "blockAllSites: " + $(if ($b) { $b } else { 'false (default)' })
        $until = [regex]::Match($xml, 'name="smartUntil" value="(\d+)"').Groups[1].Value
        $now = [int64](& $adb shell date +%s) * 1000
        if ($until -and [int64]$until -gt $now) { "mode: smart, $([math]::Round(([int64]$until - $now) / 60000, 1)) min left" } else { "mode: dumb" }
    }
    default { "Unknown command: $cmd" }
}
