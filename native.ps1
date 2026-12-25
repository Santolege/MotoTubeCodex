param([switch]$Verify)
$ErrorActionPreference="Stop"
$env:RUSTC_BOOTSTRAP='1'
$bin="$env:ANDROID_HOME\ndk\27.2.12479018\toolchains\llvm\prebuilt\windows-x86_64\bin"
$rust=if(Test-Path .gradle/rust/bin/rustc.exe){'.gradle/rust/bin/rustc.exe'}else{'rustc'}
$work='build/native'
New-Item -Force -ItemType Directory $work | Out-Null
& $rust --crate-type=lib --emit=obj -C panic=abort -O core.rs -o "$work/moto.obj"
if($LASTEXITCODE){throw 'Host compile failed'}
$exports=foreach($fn in 'budget','reactions','milestone','voice'){"/export:Java_com_mototube_app_ui_MotoCore_$fn"}
& "$bin/ld.lld.exe" -flavor link /dll /noentry /nodefaultlib "/out:$work/moto.dll" "$work/moto.obj" @exports
if($LASTEXITCODE){throw 'Host link failed'}
foreach($abi in 'arm64-v8a','armeabi-v7a'){
 $target=if($abi -eq 'arm64-v8a'){'aarch64-linux-android'}else{'armv7-linux-androideabi'}
 $dir="app/src/main/jniLibs/$abi"
 New-Item -Force -ItemType Directory $dir | Out-Null
 & $rust --crate-type=lib --emit=obj -C panic=abort -O --target $target core.rs -o "$work/core.o"
 if($LASTEXITCODE){throw 'rustc'}
 & "$bin\ld.lld.exe" -shared --no-undefined -z max-page-size=16384 -soname libmoto.so "$work/core.o" -o "$work/$abi.so"
 if($LASTEXITCODE){throw 'lld'}
 if($Verify){
   if((Get-FileHash "$work/$abi.so").Hash -ne (Get-FileHash "$dir/libmoto.so").Hash){throw "Stale $abi library. Run native.ps1 with rustc 1.100.1"}
 }else{Copy-Item "$work/$abi.so" "$dir/libmoto.so" -Force}
 Write-Output "$abi verified"
}
