# Requires a fresh, headless Pixel 5 AVD. Installs only disposable test packages.
param([string]$Serial = 'emulator-5590', [string]$ReleaseApk)
$ErrorActionPreference = 'Stop'
if ($Serial -notmatch '^emulator-\d+$') { throw 'Use the dedicated emulator.' }
function Invoke-LabDevice {
    $result = & adb -s $Serial @args
    if ($LASTEXITCODE) { throw "ADB returned $LASTEXITCODE" }
    $result
}
function Invoke-LabTap([int]$X, [int]$Y, [int]$Delay = 550) {
    Invoke-LabDevice shell input tap $X $Y
    Start-Sleep -Milliseconds $Delay
}
function Get-LabScreen([string]$Name) {
    & adb -s $Serial exec-out screencap -p > (Join-Path $evidence "$Name.png")
    if ($LASTEXITCODE) { throw 'Screenshot failed' }
}
function Get-LabEditor {
    Invoke-LabDevice shell uiautomator dump /sdcard/eaime.xml | Out-Null
    [xml]$ui = Invoke-LabDevice shell cat /sdcard/eaime.xml
    $ui
}
function Assert-KeyboardHidden {
    if (!((Invoke-LabDevice shell dumpsys input_method) -match 'mInputShown=false')) { throw 'Hidden check failed' }
}
function Invoke-SetupButton([xml]$Screen, [string]$Label) {
    $node = $Screen.SelectSingleNode("//node[@text='$Label']")
    if (!$node -or $node.bounds -notmatch '^\[(\d+),(\d+)\]\[(\d+),(\d+)\]$') {
        throw "Setup button missing: $Label"
    }
    Invoke-LabTap (([int]$Matches[1] + [int]$Matches[3])/2) (([int]$Matches[2] + [int]$Matches[4])/2) 950
}
if ((Invoke-LabDevice emu avd name | Select-Object -First 1).Trim() -ne 'eaime_lab34' -or
    (Invoke-LabDevice shell wm size) -ne 'Physical size: 1080x2340' -or
    (Invoke-LabDevice shell wm density) -ne 'Physical density: 440' -or
    (Invoke-LabDevice shell getprop ro.build.version.sdk) -ne '34') {
    throw 'This coordinate test requires the dedicated Android 14 eaime_lab34 AVD.'
}
if (Invoke-LabDevice shell pm list packages cc.alinko.eaime) { throw 'Start with a fresh AVD without EaIme packages.' }
$original = (Invoke-LabDevice shell settings get secure default_input_method).Trim()
$appId = if ($ReleaseApk) { 'cc.alinko.eaime' } else { 'cc.alinko.eaime.lab' }
$ime = if ($ReleaseApk) { "$appId/.Keyboard" } else { "$appId/cc.alinko.eaime.Keyboard" }
$evidence = (New-Item -ItemType Directory -Path "$PSScriptRoot/../.tmp/evidence" -Force).FullName
$installed = @()
try {
    foreach ($module in @("app", "probe")) {
        $package = if ($module -eq 'app') { $appId } else { 'cc.alinko.eaime.probe' }
        $apk = if ($module -eq 'app' -and $ReleaseApk) { $ReleaseApk } else {
            "$PSScriptRoot/$module/build/outputs/apk/debug/$module-debug.apk"
        }
        Invoke-LabDevice install $apk
        $installed += $package
    }
    Invoke-LabDevice shell pm list packages -U cc.alinko.eaime
    $instrumentation = "$PSScriptRoot/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
    if (!$ReleaseApk -and (Test-Path -LiteralPath $instrumentation)) {
        Invoke-LabDevice install $instrumentation
        $installed += 'cc.alinko.eaime.lab.test'
        $test = Invoke-LabDevice shell am instrument -w -e class cc.alinko.eaime.DeviceSyncTest cc.alinko.eaime.lab.test/androidx.test.runner.AndroidJUnitRunner
        if (!($test -match 'OK \(1 test\)')) { throw "Device account test failed: $test" }
        'PASS account sign-in, share preview, encrypted screenshot, upload, acknowledgement, account separation, logout'
        $browser = Invoke-LabDevice shell am instrument -w -e class cc.alinko.eaime.LibraryDeviceTest cc.alinko.eaime.lab.test/androidx.test.runner.AndroidJUnitRunner
        if (!($browser -match 'OK \(1 test\)')) { throw "Library UI test failed: $browser" }
        'PASS offline index, picture previews, detail, compact layout, combined search, folder and category filters'
    }
    for ($attempt = 0; $attempt -lt 15; $attempt++) {
        if ((Invoke-LabDevice shell ime list -a -s) -contains $ime) { break }
        Start-Sleep -Milliseconds 500
    }
    Invoke-LabDevice shell ime enable $ime
    Invoke-LabDevice shell ime set $ime
    Invoke-LabDevice shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$appId/cc.alinko.eaime.Setup" | Out-Null
    Start-Sleep -Seconds 1
    $collectionHome = Get-LabEditor
    if (!$collectionHome.SelectSingleNode('//node[@text="我的收藏"]')) { throw 'App launcher did not show the collection' }
    Invoke-LabTap 996 160 800
    Start-Sleep -Seconds 2
    Get-LabScreen setup
    $setup = Get-LabEditor
    if (!$setup.SelectSingleNode('//node[@text="检查更新"]')) { throw 'Updates missing in settings' }
    Invoke-SetupButton $setup '记录新复制的文字'
    Invoke-LabDevice shell input swipe 495 1920 495 820 400
    Start-Sleep -Milliseconds 500
    Invoke-SetupButton (Get-LabEditor) '载入示例'
    Start-Sleep -Seconds 1
    Invoke-LabDevice shell am start -W -n cc.alinko.eaime.probe/.Source | Out-Null
    Start-Sleep -Seconds 2

    Assert-KeyboardHidden
    Invoke-LabTap 510 302 950
    Invoke-LabTap 510 429 950
    Invoke-LabTap 530 555 950
    Assert-KeyboardHidden
    Invoke-LabTap 501 730 2000
    Get-LabScreen keys
    Invoke-LabTap 606 1477 900
    Get-LabScreen clips
    # Save the second visible entry. If the intervening sensitive copy got
    # through or if the IME only read the latest clip, the exact check fails.
    Invoke-LabTap 950 1934 1000
    Invoke-LabTap 108 1475
    Invoke-LabTap 754 1979
    Invoke-LabTap 803 1650
    Invoke-LabTap 646 1830
    Invoke-LabTap 100 1830
    Invoke-LabTap 907 1650
    Get-LabScreen pinyin
    Invoke-LabTap 528 2115
    Invoke-LabTap 340 1475 1000
    Get-LabScreen phrases
    Invoke-LabTap 319 1740 900
    Invoke-LabTap 510 944 700
    Get-LabScreen verify
    $ui = Get-LabEditor
    if (!$ui.SelectSingleNode('//node[@text="exact=true clipboard=true"]')) { throw 'Exact text or clipboard check failed.' }
    Invoke-LabTap 334 1475 900
    Invoke-LabTap 239 1600 900
    Invoke-LabTap 325 1740 760
    $ui = Get-LabEditor
    $result = $ui.SelectSingleNode('//node[@class="android.widget.EditText"]').text
    if (!$result.EndsWith("收到，我先核对一下。" + [char]10 + "有进展就回复你。")) { throw 'Work tab commit failed.' }
    'PASS hidden capture, sensitive skip, nihao, exact favorite, unchanged clipboard, Work folder'

    # Select only 你 from the expanded strip and then accept the remaining hao.
    foreach ($point in @('750 1970','804 1660','643 1822','111 1822','909 1660','877 1474','933 1645','530 2120')) {
        $x,$y = $point.Split(' ')
        Invoke-LabTap $x $y 210
    }
    $editor = (Get-LabEditor).SelectSingleNode('//node[@class="android.widget.EditText"]')
    if ($editor.text -cne ($result + '你好')) { throw "Partial candidate did not keep hao: $($editor.text)" }
    Invoke-LabTap 100 1478
    foreach ($point in @('792 1810','276 1810','276 1810','545 1650','792 1810')) {
        $x,$y = $point.Split(' ')
        Invoke-LabTap $x $y 165
    }
    Get-LabScreen nine
    Invoke-LabTap 530 2120
    Invoke-LabTap 100 1478
    Invoke-LabTap 754 1979 140
    Invoke-LabTap 643 1822 140
    Invoke-LabTap 530 2120
    $editor = (Get-LabEditor).SelectSingleNode('//node[@class="android.widget.EditText"]')
    if ($editor.text -cne ($result + '你好你好你好')) { throw 'Nine-key or initials failed' }
    'PASS partial candidates, 64426 and nh'

    Invoke-LabDevice shell input swipe 530 2120 485 2120 390
    Invoke-LabTap 710 2118
    $editor = (Get-LabEditor).SelectSingleNode('//node[@class="android.widget.EditText"]')
    if ($editor.text -cne ($result + '你好你好你。好')) { throw "Cursor drag failed: $($editor.text)" }
    Invoke-LabDevice shell input swipe 62 1660 62 1560 290
    $editor = (Get-LabEditor).SelectSingleNode('//node[@class="android.widget.EditText"]')
    if ($editor.text -cne ($result + '你好你好你。1好')) { throw 'Upper symbol failed' }
    Invoke-LabDevice shell input swipe 985 1977 985 1977 670
    $after = (Get-LabEditor).SelectSingleNode('//node[@class="android.widget.EditText"]').text
    if ($after.Length -ge $editor.text.Length-1 -or !$after.EndsWith('好')) { throw 'Hold delete failed' }
    'PASS space cursor, flick symbol, hold delete'
} finally {
    if ($installed -contains $appId) {
        & adb -s $Serial shell ime set $original
        & adb -s $Serial shell ime disable $ime
    }
    foreach ($package in $installed) { & adb -s $Serial uninstall $package }
}
