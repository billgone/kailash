@echo off
set "CLI=%LOCALAPPDATA%\Programs\Kailash Tunnel Client\kailash-tunnel-client.exe"
set "LOGDIR=%LOCALAPPDATA%\Kailash Tunnel Client"
if not exist "%LOGDIR%" mkdir "%LOGDIR%"
set "LOG=%LOGDIR%\installer.log"
>>"%LOG%" echo === preremove %DATE% %TIME% ===
if not exist "%CLI%" (
  >>"%LOG%" echo program not found, exit 0
  exit /b 0
)
>>"%LOG%" echo --- version ---
"%CLI%" version >>"%LOG%" 2>&1
"%CLI%" uninstall >>"%LOG%" 2>&1
set "RC=%ERRORLEVEL%"
>>"%LOG%" echo preremove exit code %RC%
exit /b %RC%
