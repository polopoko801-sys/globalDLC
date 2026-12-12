@echo off
cd /d "%~dp0"
if not exist node_modules (
  echo Instalacja zaleznosci ^(pierwsze uruchomienie^)...
  call npm install || goto :error
)
call npm start
if errorlevel 1 goto :error
exit /b 0

:error
echo.
echo Blad uruchomienia. Upewnij sie, ze masz zainstalowane Node.js 20+.
pause
exit /b 1
