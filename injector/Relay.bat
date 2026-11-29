@echo off
REM Uruchamia relay GlobalDLC: maly serwer, przez ktory gracze lacza sie z aplikacja z kazdego komputera.
REM Postaw go na maszynie z publicznym adresem (VPS) i wklej wypisany adres w aplikacji (zakladka AKTUALIZACJE).
cd /d "%~dp0"
if not exist GlobalDLCApp.jar call Build.bat silent
echo.
echo Token: %~dp0data\relay-token.txt
echo Adres do wklejenia w aplikacji: http://TWOJ-PUBLICZNY-ADRES:7333/t/TOKEN
echo.
java -cp GlobalDLCApp.jar Relay --port 7333 %*
pause
