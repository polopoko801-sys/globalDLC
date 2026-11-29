# Test pomocniczy: ubija bota razem z pętlą Start-Bot.bat, żeby sprawdzić, czy zadanie go podniesie.
$java = @(Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
    Where-Object { $_.CommandLine -like '*GlobalDLC-Bot.jar*' })
foreach ($p in $java) {
    $par = Get-CimInstance Win32_Process -Filter ("ProcessId = " + $p.ParentProcessId)
    if ($par -and $par.Name -eq 'cmd.exe') {
        Stop-Process -Id $par.ProcessId -Force -ErrorAction SilentlyContinue
    }
    Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue
}
"ubitych procesow bota: $($java.Count)"
