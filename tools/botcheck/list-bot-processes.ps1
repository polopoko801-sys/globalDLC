Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
    ForEach-Object {
        $started = $_.CreationDate
        $cmd = $_.CommandLine
        "PID $($_.ProcessId) | start $started | $cmd"
    }
