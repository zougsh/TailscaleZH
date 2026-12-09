@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

if not defined GOPROXY set GOPROXY=https://goproxy.cn,direct
if not defined GOSUMDB set GOSUMDB=sum.golang.org

echo [1/5] Generate Windows version resources...
go run github.com/josephspurrier/goversioninfo/cmd/goversioninfo@v1.5.0 -64 -o rsrc_windows_amd64.syso versioninfo.json
if errorlevel 1 exit /b 1

echo [2/5] Run Go regression tests...
go test ./...
if errorlevel 1 exit /b 1

echo [3/5] Run UI regression tests...
node --test tests/ui.test.cjs
if errorlevel 1 exit /b 1

echo [4/5] Run packaging safety regression tests...
powershell.exe -NoProfile -NonInteractive -File packaging\bundle.tests.ps1
if errorlevel 1 exit /b 1
powershell.exe -NoProfile -NonInteractive -File packaging\setup.tests.ps1
if errorlevel 1 exit /b 1

echo [5/5] Build TailscaleZH 1.0.6...
go build -trimpath -ldflags "-H windowsgui -s -w" -o TailscaleZH.exe .
if errorlevel 1 exit /b 1

if /i "%1"=="installer" (
  powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File packaging\build-setup.ps1
  if errorlevel 1 exit /b 1
)
echo Build succeeded: TailscaleZH.exe
endlocal
