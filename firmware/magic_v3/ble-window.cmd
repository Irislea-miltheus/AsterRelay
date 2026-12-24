@echo off
setlocal
cd /d "%~dp0"
set "PY=%USERPROFILE%\.platformio\penv\Scripts\python.exe"
if not exist "%PY%" set "PY=python"
"%PY%" -X utf8 ble-window.py %*
if errorlevel 1 pause
