@echo off
REM Uruchamia bota GlobalDLC i podnosi go znowu, jesli kiedykolwiek sie wylaczy (24/7, dopoki komputer dziala).
cd /d "%~dp0"
title GlobalDLC Bot
:loop
echo [%date% %time%] Start bota... (log: bot.log)
java -jar GlobalDLC-Bot.jar bot.properties >> bot.log 2>&1
REM kod 3 = bot juz dziala w innym oknie / w tle: ta kopia konczy petle zamiast restartowac co 10 s
if %errorlevel% equ 3 (
    echo [%date% %time%] Bot juz dziala - ta kopia sie zamyka.
    exit /b 0
)
echo [%date% %time%] Bot sie zatrzymal - restart za 10 s (Ctrl+C zeby zakonczyc)
timeout /t 10 /nobreak >nul
goto loop
