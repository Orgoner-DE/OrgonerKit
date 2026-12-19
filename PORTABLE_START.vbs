Set fso = CreateObject("Scripting.FileSystemObject")
Set sh = CreateObject("WScript.Shell")
q = Chr(34)
dir = fso.GetParentFolderName(WScript.ScriptFullName)
psScript = dir & "\local_server.ps1"
If fso.FileExists(psScript) Then
  cmd = "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File " & q & psScript & q
  sh.Run cmd, 0, False
Else
  htmlPath = dir & "\1312er-BRETT-PRO-X.html"
  sh.Run q & htmlPath & q, 1, False
End If
