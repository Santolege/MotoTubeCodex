$ErrorActionPreference="Stop"
$env:RUSTC_BOOTSTRAP='1'
$bin="$env:ANDROID_HOME\ndk\27.2.12479018\toolchains\llvm\prebuilt\windows-x86_64\bin"
foreach($abi in 'arm64-v8a','armeabi-v7a'){
 $target=if($abi -eq 'arm64-v8a'){'aarch64-linux-android'}else{'armv7-linux-androideabi'}
 $dir="app/src/main/jniLibs/$abi"
 New-Item -Force -ItemType Directory $dir | Out-Null
 & rustc --crate-type=lib --emit=obj -C panic=abort -O --target $target core.rs -o core.o
 if($LASTEXITCODE){throw 'rustc'}
 & "$bin\ld.lld.exe" -shared --no-undefined -z max-page-size=16384 -soname libmoto.so core.o -o "$dir/libmoto.so"
 if($LASTEXITCODE){throw 'lld'}
 & "$bin\llvm-nm.exe" -D "$dir/libmoto.so"
}
