@echo off
setlocal
cd /d "%~dp0" || exit /b 1
"%USERPROFILE%\.platformio\penv\Scripts\python.exe" -u "diagnose-logo.py" --build > "diagnose-logo.log" 2>&1
type "diagnose-logo.log"
pause
