@echo off
setlocal
call "%~dp0..\build.bat"
if errorlevel 1 exit /b 1
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "%~dp0bundle.ps1" -Action Build
exit /b %errorlevel%
