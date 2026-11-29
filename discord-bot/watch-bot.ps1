# GlobalDLC Bot - watchdog. Uruchamiany przez zadanie "GlobalDLC Bot" przy logowaniu i co 5 minut.
# Jesli proces bota nie zyje, podnosi go ukrycie (Start-Bot-Hidden.vbs -> Start-Bot.bat, ktory sam restartuje
# jave, gdy ta sie zamknie). Dzieki temu bot wraca sam po crashu, zamknieciu okna albo zerwaniu polaczenia.
$ErrorActionPreference = 'SilentlyContinue'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

$running = Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
    Where-Object { $_.CommandLine -like '*GlobalDLC-Bot.jar*' }
if ($running) {
    exit 0
}

Start-Process -FilePath 'wscript.exe' -ArgumentList ('"' + (Join-Path $root 'Start-Bot-Hidden.vbs') + '"') -WindowStyle Hidden
