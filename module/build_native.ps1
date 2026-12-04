param(
  [string]$Src = "",
  [string]$Ndk = "$env:LOCALAPPDATA\Android\Sdk\ndk\26.1.10909125",
  [string]$Out = "",
  [string]$JniLibs = ""
)
$ErrorActionPreference = "Stop"
if (-not $Src) { $Src = (Resolve-Path (Join-Path $PSScriptRoot "..\app\src\main\cpp")).Path }
if (-not $Out) { $Out = (Join-Path $PSScriptRoot "..\app\build\generated\philotNative") }
if (-not $JniLibs) { $JniLibs = (Join-Path $Out "jniLibs\arm64-v8a") }

$include = Join-Path $Out "include"
New-Item -ItemType Directory -Force $include | Out-Null
New-Item -ItemType Directory -Force $JniLibs | Out-Null

$clang = Join-Path $Ndk "toolchains\llvm\prebuilt\windows-x86_64\bin\aarch64-linux-android29-clang++.cmd"
if (-not (Test-Path $clang)) { throw "NDK clang++ not found: $clang" }
$sysrootLib = Join-Path $Ndk "toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\29"

$fontsDir = (Join-Path $Src "fonts").Replace('\', '/')
$pm = "#pragma once`n#define PM_FONTS_DIR `"$fontsDir`"`n#define PM_SERIF_R `"SourceSerif4-Regular.ttf`"`n#define PM_SERIF_B `"SourceSerif4-Bold.ttf`"`n#define PM_SERIF_NAME `"Noto Serif SC`"`n"
[IO.File]::WriteAllText((Join-Path $include "pm_assets.h"), $pm, (New-Object System.Text.UTF8Encoding($false)))

$sources = Get-ChildItem $Src -Filter *.cpp | ForEach-Object { $_.FullName }
$mod = Join-Path $Out "libphilotmod.so"

$args = @(
  "--target=aarch64-linux-android29", "-O2", "-fPIC", "-fno-exceptions", "-fno-rtti",
  "-funwind-tables", "-fno-stack-protector", "-fno-threadsafe-statics", "-Wall", "-mno-outline-atomics",
  "-std=c++17", "-fvisibility=hidden", "-nostdinc++", "-I$include", "-idirafter$Src\third_party\libc",
  "-shared", "-fuse-ld=lld", "-Wl,-z,max-page-size=16384", "-Wl,--build-id", "-Wl,-z,noexecstack",
  "-Wl,--gc-sections", "-Wl,-soname,libphilotmod.so", "-L$sysrootLib", "-nostdlib++"
) + $sources + @("-llog", "-ldl", "-lm", "-lc", "-o", $mod)

Write-Host "compiling $($sources.Count) sources ..."
& $clang @args
if ($LASTEXITCODE -ne 0) { throw "native build failed ($LASTEXITCODE)" }

Copy-Item -LiteralPath $mod -Destination (Join-Path $JniLibs "libphilotmod.so") -Force
Write-Host "built $mod ($((Get-Item $mod).Length) bytes)"
Write-Host "copied to $JniLibs\libphilotmod.so"
