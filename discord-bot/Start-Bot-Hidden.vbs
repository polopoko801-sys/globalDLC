' Uruchamia Start-Bot.bat bez okna (autostart z Windowsem). Log bota: bot.log obok.
Set sh = CreateObject("WScript.Shell")
sh.CurrentDirectory = CreateObject("Scripting.FileSystemObject").GetParentFolderName(WScript.ScriptFullName)
sh.Run "cmd /c Start-Bot.bat", 0, False
