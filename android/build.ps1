param([string]$NdkVersion = "27.2.12479018", [switch]$NativeOnly)
$ErrorActionPreference = "Stop"
$previousPath = $env:Path
Push-Location (Split-Path $PSScriptRoot)
try {
    $sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { $env:ANDROID_SDK_ROOT }
    $bin = Join-Path $sdk "ndk\$NdkVersion\toolchains\llvm\prebuilt\windows-x86_64\bin"
    $env:Path = "$env:USERPROFILE\.cargo\bin;$env:Path"
    foreach ($arch in @("aarch64", "x86_64")) {
        $target = "$arch-linux-android"
        $abi = if ($arch -eq "aarch64") { "arm64-v8a" } else { $arch }
        $clang = Join-Path $bin ($target + "29-clang.cmd")
        if (!(Test-Path -LiteralPath $clang)) { throw "Missing $clang" }
        $key = "CARGO_TARGET_" + $target.ToUpperInvariant().Replace("-", "_") + "_LINKER"
        $original = [Environment]::GetEnvironmentVariable($key)
        try {
            [Environment]::SetEnvironmentVariable($key, $clang)
            rustup run stable cargo build --locked --release -p eaime-android --target $target --target-dir target
            if ($LASTEXITCODE) { throw "Rust build failed for $target" }
        } finally { [Environment]::SetEnvironmentVariable($key, $original) }
        $out = New-Item -Force -ItemType Directory -Path "android/app/build/rust/$abi"
        Copy-Item -LiteralPath "target/$target/release/libeaime_android.so" -Destination $out.FullName
    }
    if ($NativeOnly) { return }
    & "$PSScriptRoot\gradlew.bat" -p $PSScriptRoot :app:assembleDebug :probe:assembleDebug
    if ($LASTEXITCODE) { throw "Android build failed" }
} finally {
    $env:Path = $previousPath
    Pop-Location
}
