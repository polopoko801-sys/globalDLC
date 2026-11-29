@echo off
REM Uruchamia bota GlobalDLC i podnosi go znowu, jesli kiedykolwiek sie wylaczy (24/7, dopoki komputer dziala).
cd /d "%~dp0"
title GlobalDLC Bot
:loop
echo [%date% %time%] Start bota... (log: bot.log)
java -jar GlobalDLC-Bot.jar bot.properties >> bot.log 2>&1
set "CODE=%errorlevel%"
REM kod 3 = bot juz dziala w innym oknie / w tle: ta kopia konczy petle zamiast restartowac co 10 s
if "%CODE%"=="3" (
    echo [%date% %time%] Bot juz dziala - ta kopia sie zamyka.
    exit /b 0
)
REM kod 10 = bot sam zauwazyl nowy kod w src (UpdateWatcher): przebuduj GlobalDLC-Bot.jar i od razu wlacz
if "%CODE%"=="10" (
    echo [%date% %time%] [Bot] Aktualizacja: buduje nowa wersje bota...>> bot.log
    call "%~dp0..\gradlew.bat" -p "%~dp0." botJar -q --console=plain >> bot.log 2>&1
    if errorlevel 1 echo [%date% %time%] [Bot] Budowanie nie wyszlo - startuje poprzednia wersje.>> bot.log
    goto loop
)
echo [%date% %time%] Bot sie zatrzymal - restart za 10 s (Ctrl+C zeby zakonczyc)
timeout /t 10 /nobreak >nul
goto loop
