@echo off
set "CLI=%LOCALAPPDATA%\Programs\Kailash Tunnel Client\kailash-tunnel-client.exe"
set "LOGDIR=%LOCALAPPDATA%\Kailash Tunnel Client"
if not exist "%LOGDIR%" mkdir "%LOGDIR%"
set "LOG=%LOGDIR%\installer.log"
>>"%LOG%" echo === postinstall %DATE% %TIME% ===
>>"%LOG%" echo --- version ---
"%CLI%" version >>"%LOG%" 2>&1
"%CLI%" install --user >>"%LOG%" 2>&1
set "RC=%ERRORLEVEL%"
>>"%LOG%" echo postinstall exit code %RC%
exit /b %RC%
