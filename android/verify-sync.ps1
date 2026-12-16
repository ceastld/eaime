# Full local verification. Uses synthetic data only.
param(
    [string]$FavoritesDir = (Join-Path $PSScriptRoot '../../../alinko/services/favorites'),
    [string]$Serial
)
$ErrorActionPreference = 'Stop'
$previousPath = $env:Path
$previousService = $env:ALINKO_FAVORITES_DIR
$previousFixture = $env:EAIME_DESKTOP_FIXTURE
Push-Location (Split-Path $PSScriptRoot)
try {
    $env:Path = "$env:USERPROFILE\.cargo\bin;$env:Path"
    $env:ALINKO_FAVORITES_DIR = (Resolve-Path -LiteralPath $FavoritesDir).ProviderPath
    if (!(Test-Path -LiteralPath "$env:ALINKO_FAVORITES_DIR/fixture.mjs")) { throw 'Missing Alinko service fixture' }
    $env:EAIME_DESKTOP_FIXTURE = "$PWD\tools\desktop-fixture\target\debug\eaime-desktop-fixture.exe"
    rustup run stable cargo test --locked --release --workspace
    if ($LASTEXITCODE) { throw 'Rust tests failed' }
    rustup run stable cargo build --locked --manifest-path tools/desktop-fixture/Cargo.toml --target-dir tools/desktop-fixture/target
    if ($LASTEXITCODE) { throw 'Desktop fixture build failed' }
    rustup run stable cargo build --locked --release -p eaime-android --target-dir target
    if ($LASTEXITCODE) { throw 'JNI test build failed' }
    & "$PSScriptRoot/build.ps1" -NativeOnly
    & "$PSScriptRoot/gradlew.bat" -p $PSScriptRoot :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest :probe:assembleDebug
    if ($LASTEXITCODE) { throw 'Android tests or build failed' }
    $result = Get-Item -LiteralPath "$PSScriptRoot/app/build/test-results/testDebugUnitTest/TEST-cc.alinko.eaime.SyncTest.xml"
    if ([int]$result.Attributes -band 0x441400) { throw 'Cannot read non-local test result' }
    $tests = [xml](Get-Content -LiteralPath $result.FullName -Raw -Encoding UTF8)
    if (!$tests.SelectSingleNode('//testcase[@name="realServiceAndDesktopStore" and not(skipped) and not(failure)]')) {
        throw 'Desktop round-trip integration test was not executed'
    }
    if ($Serial) { & "$PSScriptRoot/verify-lab.ps1" -Serial $Serial }
} finally {
    $env:Path = $previousPath
    $env:ALINKO_FAVORITES_DIR = $previousService
    $env:EAIME_DESKTOP_FIXTURE = $previousFixture
    Pop-Location
}
