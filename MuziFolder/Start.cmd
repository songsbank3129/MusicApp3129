@echo off
setlocal
cd /d "%~dp0"
set "PATH=%~dp0;%LOCALAPPDATA%\Microsoft\WinGet\Links;%PATH%"
where rclone.exe >nul 2>&1
if errorlevel 1 (
 echo Muzi uses free rclone to read your Google Drive. Approve the Windows installation if you agree.
 winget install --id Rclone.Rclone --exact --source winget
 echo Please reopen Start.cmd after installation. If winget failed, download rclone.exe from https://rclone.org/downloads/ and put it beside Start.cmd
 pause
 exit /b
)
set /p FOLDER=<folder.txt
set "CFG=%LOCALAPPDATA%\MuziFolder\drive.conf"
if not exist "%LOCALAPPDATA%\MuziFolder" mkdir "%LOCALAPPDATA%\MuziFolder"
rclone --config "%CFG%" listremotes | findstr /x "muziread:" >nul
if errorlevel 1 (
 echo Sign in with an account that can view the music folder. Read-only access applies to your entire Drive.
 rclone --config "%CFG%" config create muziread drive scope drive.readonly root_folder_id "%FOLDER%" skip_shortcuts true >nul
 if errorlevel 1 goto fail
)
rclone --config "%CFG%" lsd muziread: --drive-root-folder-id "%FOLDER%" --max-depth 1 >nul
if errorlevel 1 goto fail
echo Keep this window open. Player URL http://127.0.0.1:18647
start "" /b powershell.exe -NoProfile -Command "Start-Sleep -Seconds 3; Start-Process 'http://127.0.0.1:18647'"
rclone --config "%CFG%" serve http muziread: --drive-root-folder-id "%FOLDER%" --drive-skip-shortcuts --addr 127.0.0.1:18647 --template player.html --include-from audio.txt --ignore-case --read-only --dir-cache-time 30s --poll-interval 0
:fail
echo If sign-in failed, check folder access. To reconnect, run rclone config reconnect muziread: --config "%CFG%"
pause
