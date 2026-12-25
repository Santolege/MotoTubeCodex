@echo off
setlocal
set "ADB=%ANDROID_HOME%\platform-tools\adb.exe"
if not exist "%ADB%" set "ADB=adb.exe"
"%ADB%" devices
"%ADB%" -d install -r "%~dp0MotoTubeCodex-1.6.12.apk"
if errorlevel 1 goto end
"%ADB%" -d shell am start -n com.santolege.mototubecodex/com.mototube.app.ui.MainActivity
:end
pause
