@echo off
REM GlobalDLC Injector: wstrzykuje klienta do DZIALAJACEGO Minecrafta (najpierw odpal gre, potem to).
cd /d "%~dp0"
if not exist GlobalDLCInjector.jar call Build.bat silent
start "" javaw -jar GlobalDLCInjector.jar
