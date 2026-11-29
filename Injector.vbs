' GlobalDLC Injector - dwuklik: okno wykrywa uruchomiony Minecraft 1.21.11 (Fabric)
' i wstrzykuje do niego klienta agentem, bez zamykania gry. Bez terminala.
Option Explicit
Dim fso, sh, base, inj
Set fso = CreateObject("Scripting.FileSystemObject")
Set sh  = CreateObject("WScript.Shell")
base = fso.GetParentFolderName(WScript.ScriptFullName)
inj  = base & "\injector"

If Not fso.FileExists(inj & "\GlobalDLCInjector.jar") Then
    sh.Run """" & inj & "\Build.bat"" silent", 0, True
End If

sh.CurrentDirectory = inj
' --add-modules jdk.attach: Attach API musi byc widoczne dla injectora
sh.Run "javaw --add-modules jdk.attach -jar ""GlobalDLCInjector.jar""", 0, False
