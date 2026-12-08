@echo off
setlocal
"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "%~dp0bundle.ps1" -Action Uninstall
set RESULT=%errorlevel%
pause
exit /b %RESULT%
