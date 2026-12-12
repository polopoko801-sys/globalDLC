@echo off
REM Kompiluje Injector + Panel Admina + Watch + GlobalDLC App. Wbudowuje klienta do injectora i GlobalDLC App.
REM "Build.bat silent" - bez pause (dla launcherow .vbs)
setlocal enabledelayedexpansion
cd /d "%~dp0"
set "HOLD=pause"
if /i "%~1"=="silent" set "HOLD=rem"

echo [Gombal] Kompilacja...
if not exist out mkdir out
javac -encoding UTF-8 -d out src\*.java
if errorlevel 1 (
    echo [BLAD] Kompilacja nie powiodla sie.
    %HOLD%
    exit /b 1
)

REM --- logo GlobalDLC jako ikona aplikacji (pasek zadan / Alt+Tab) ---
if exist "..\src\main\resources\icon.png" copy /y "..\src\main\resources\icon.png" "out\app_icon.png" >nul
REM --- tlo aplikacji: nocne niebo z gwiazdami (pod szkliste panele) ---
if exist "..\src\main\resources\assets\gombal\backgrounds\deep-nebula.jpg" copy /y "..\src\main\resources\assets\gombal\backgrounds\deep-nebula.jpg" "out\app_bg.jpg" >nul

REM --- wbuduj klienta (pomijajac -sources) do zasobow injectora i Gombal App ---
REM Jar nazywa sie GombalBeta-*.jar; stara nazwa thunderhack-*.jar tez lapana, zeby
REM build ze starszego checkoutu dalej dzialal.
REM Kolejnosc ma znaczenie: kopiowany jest po kolei kazdy pasujacy plik, wiec ostatni wygrywa -
REM dlatego stara nazwa leci pierwsza, a GombalBeta na koncu ja nadpisuje.
if exist out\client.jar del /q out\client.jar
for %%f in ("..\build\libs\thunderhack-*.jar") do (
    echo %%~nxf | findstr /i "sources" >nul || copy /y "%%f" "out\client.jar" >nul
)
for %%f in ("..\build\libs\GombalBeta-*.jar") do (
    echo %%~nxf | findstr /i "sources" >nul || copy /y "%%f" "out\client.jar" >nul
)
if exist out\client.jar (
    echo [OK] Wbudowano klienta: client.jar
) else (
    echo [UWAGA] Brak jara klienta w ..\build\libs - injector uzyje fallbacku.
)

REM --- agent wstrzykiwany do DZIALAJACEGO Minecrafta (Attach API) ---
REM Osobny katalog i osobny jar: agent musi miec wlasny manifest Agent-Class,
REM a jego klasy nie moga sie mieszac z klasami aplikacji.
if exist out-agent rmdir /s /q out-agent
mkdir out-agent
REM --release 21: agent dziala W SRODKU Minecrafta (Java 21) - klasy pod nowsza Jave zostalyby odrzucone
javac --release 21 -encoding UTF-8 -d out-agent src-agent\dlc\*.java
if errorlevel 1 (
    echo [BLAD] Kompilacja agenta nie powiodla sie.
    %HOLD%
    exit /b 1
)
echo Agent-Class: dlc.DlcAgent> out-agent\manifest.txt
echo Can-Retransform-Classes: true>> out-agent\manifest.txt
jar cfm out\agent.jar out-agent\manifest.txt -C out-agent .
if errorlevel 1 (
    echo [BLAD] Nie zapisano out\agent.jar
    %HOLD%
    exit /b 1
)
echo [OK] Zbudowano agenta: out\agent.jar

REM Kazdy jar sprawdzany osobno: otwarta aplikacja trzyma swoj plik i jar sie na nim wywala.
REM Bez tego skrypt wypisywal stos bledu, a zaraz pod nim "[OK] Zbudowano" - czyli klamal.
set "FAILED="

REM (stary ThunderInjector.jar nie jest juz budowany - jedynym injectorem jest GlobalDLCInjector.jar;
REM  klasa ThunderInjector zostaje w zrodlach, bo nowy injector bierze z niej elementy wygladu)

REM GlobalDLC App tez niesie klienta: stempluje go UID-em przy eksporcie.
REM Injector do wstrzykiwania w dzialajaca gre (osobne, male okno).
echo Main-Class: GlobalDLCInjector> out\mj.txt
jar cfm GlobalDLCInjector.jar out\mj.txt -C out .
if errorlevel 1 set "FAILED=!FAILED! GlobalDLCInjector.jar"

echo Main-Class: GlobalDLCApp> out\mg.txt
jar cfm GlobalDLCApp.jar out\mg.txt -C out .
if errorlevel 1 set "FAILED=!FAILED! GlobalDLCApp.jar"

REM Panel admina i Watch nie potrzebuja klienta ani agenta - usun je przed pakowaniem
if exist out\client.jar del /q out\client.jar
if exist out\agent.jar del /q out\agent.jar
echo Main-Class: ThunderAdmin> out\ma.txt
jar cfm ThunderAdmin.jar out\ma.txt -C out .
if errorlevel 1 set "FAILED=!FAILED! ThunderAdmin.jar"

echo Main-Class: ThunderWatch> out\mwa.txt
jar cfm ThunderWatch.jar out\mwa.txt -C out .
if errorlevel 1 set "FAILED=!FAILED! ThunderWatch.jar"

echo.
if defined FAILED (
    echo [BLAD] Nie zapisano:!FAILED!
    echo        Plik jest uzywany - zamknij ta aplikacje i odpal build jeszcze raz.
    %HOLD%
    exit /b 1
)
echo [OK] Zbudowano GlobalDLCInjector.jar i GlobalDLCApp.jar (z wbudowanym klientem i agentem), ThunderAdmin.jar oraz ThunderWatch.jar
%HOLD%
