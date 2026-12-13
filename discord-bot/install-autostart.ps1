# Wlacza "bot caly czas online":
#  - rejestruje zadanie "GlobalDLC Bot" (przy logowaniu + co 5 minut -> watch-bot.ps1),
#  - restartuje bota pod tym zadaniem, zeby nie byl zalezny od okna, z ktorego go uruchomiono.
# Uruchom raz: powershell -NoProfile -ExecutionPolicy Bypass -File install-autostart.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$watch = Join-Path $root 'watch-bot.ps1'
$task = 'GlobalDLC Bot'

# conhost --headless: bez okna. Samo -WindowStyle Hidden nie wystarcza na Windows 11, gdzie domyslnym
# terminalem jest Windows Terminal - wtedy co 5 minut wyskakiwalo puste okno PowerShella.
$action = New-ScheduledTaskAction -Execute 'conhost.exe' `
    -Argument ('--headless powershell.exe -NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File "' + $watch + '"')
$logon = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$repeat = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) `
    -RepetitionInterval (New-TimeSpan -Minutes 5) -RepetitionDuration (New-TimeSpan -Days 3650)
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -MultipleInstances IgnoreNew `
    -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero)
$principal = New-ScheduledTaskPrincipal -UserId $env:USERNAME -LogonType Interactive -RunLevel Limited
Register-ScheduledTask -TaskName $task -Action $action -Trigger $logon, $repeat -Settings $settings `
    -Principal $principal -Force | Out-Null
Write-Output ("Zadanie '" + $task + "' zarejestrowane.")

# restart pod zadaniem: najpierw petla Start-Bot.bat, potem sama java (inaczej petla podniesie ja z powrotem)
$java = @(Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
    Where-Object { $_.CommandLine -like '*GlobalDLC-Bot.jar*' })
foreach ($p in $java) {
    $par = Get-CimInstance Win32_Process -Filter ("ProcessId = " + $p.ParentProcessId)
    if ($par -and $par.Name -eq 'cmd.exe') {
        Stop-Process -Id $par.ProcessId -Force -ErrorAction SilentlyContinue
    }
}
Start-Sleep -Seconds 1
foreach ($p in $java) {
    Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue
}
Start-Sleep -Seconds 3

Start-ScheduledTask -TaskName $task
Start-Sleep -Seconds 22

$up = @(Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
    Where-Object { $_.CommandLine -like '*GlobalDLC-Bot.jar*' })
if ($up.Count -gt 0) {
    Write-Output ("OK: bot dziala pod zadaniem '" + $task + "', PID " + (($up | ForEach-Object { $_.ProcessId }) -join ', '))
} else {
    Write-Output 'UWAGA: bot nie wystartowal - sprawdz discord-bot\bot.log'
}
