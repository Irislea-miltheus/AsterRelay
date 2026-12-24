@echo off
setlocal
cd /d "%~dp0" || exit /b 1
set "PY=%USERPROFILE%\.platformio\penv\Scripts\python.exe"
set "ESP=%USERPROFILE%\.platformio\packages\tool-esptoolpy\esptool.py"
"%PY%" -m platformio run -e yd_s3 || goto fail
"%PY%" "%ESP%" --chip esp32s3 --port COM7 flash_id > "%TEMP%\magic-flash-id.txt" 2>&1
if errorlevel 1 goto port
findstr /C:"Detected flash size: 16MB" "%TEMP%\magic-flash-id.txt" >nul || goto port
"%PY%" "%ESP%" --chip esp32s3 --port COM7 --baud 460800 write_flash 0x10000 ".pio\build\yd_s3\firmware.bin" > flash-logo.log 2>&1
if errorlevel 1 (
  type flash-logo.log
  goto fail
)
type flash-logo.log
echo Application written. Rebooting to standby.
pause
exit /b 0
:port
type "%TEMP%\magic-flash-id.txt"
echo Check COM7 and the 16MB ESP32-S3 board. Close serial monitors.
:fail
pause
exit /b 1
