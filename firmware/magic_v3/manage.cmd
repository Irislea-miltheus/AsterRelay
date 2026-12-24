@echo off
cd /d "%~dp0"
"%USERPROFILE%\.platformio\penv\Scripts\python.exe" -X utf8 console.py
if errorlevel 1 pause
