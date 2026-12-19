Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()

$AppName = "1312er BRETT PRO X"
$AppVersion = "6.6 NI Traktor S3 + 14-Bit MIDI Fix"
$SourceDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$DefaultDir = Join-Path $env:LOCALAPPDATA "1312er_BRETT_PRO_X"

$form = New-Object System.Windows.Forms.Form
$form.Text = "$AppName - Setup-Assistent"
$form.Size = New-Object System.Drawing.Size(540, 410)
$form.StartPosition = "CenterScreen"
$form.FormBorderStyle = "FixedDialog"
$form.MaximizeBox = $false
$form.MinimizeBox = $true
$form.BackColor = [System.Drawing.Color]::FromArgb(17, 19, 29)
$form.ForeColor = [System.Drawing.Color]::FromArgb(232, 234, 243)

$iconFile = Join-Path $SourceDir "1312er_BRETT_PRO_X.ico"
if (Test-Path $iconFile) {
    $form.Icon = New-Object System.Drawing.Icon($iconFile)
}

$header = New-Object System.Windows.Forms.Panel
$header.Size = New-Object System.Drawing.Size(540, 74)
$header.Location = New-Object System.Drawing.Point(0, 0)
$header.BackColor = [System.Drawing.Color]::FromArgb(10, 12, 19)
$form.Controls.Add($header)

$lblHeaderTitle = New-Object System.Windows.Forms.Label
$lblHeaderTitle.Text = "1312er BRETT PRO X"
$lblHeaderTitle.Font = New-Object System.Drawing.Font("Segoe UI", 15, [System.Drawing.FontStyle]::Bold)
$lblHeaderTitle.ForeColor = [System.Drawing.Color]::FromArgb(194, 168, 255)
$lblHeaderTitle.Location = New-Object System.Drawing.Point(20, 12)
$lblHeaderTitle.AutoSize = $true
$header.Controls.Add($lblHeaderTitle)

$lblHeaderSub = New-Object System.Windows.Forms.Label
$lblHeaderSub.Text = "Windows 10 Setup ($AppVersion) - S3 MIDI/HID & Ordner-Browser"
$lblHeaderSub.Font = New-Object System.Drawing.Font("Segoe UI", 9)
$lblHeaderSub.ForeColor = [System.Drawing.Color]::FromArgb(142, 227, 200)
$lblHeaderSub.Location = New-Object System.Drawing.Point(22, 44)
$lblHeaderSub.AutoSize = $true
$header.Controls.Add($lblHeaderSub)

$footerLine = New-Object System.Windows.Forms.Panel
$footerLine.BackColor = [System.Drawing.Color]::FromArgb(37, 41, 59)
$footerLine.Location = New-Object System.Drawing.Point(0, 314)
$footerLine.Size = New-Object System.Drawing.Size(540, 1)
$form.Controls.Add($footerLine)

function Style-Btn($btn, $accent) {
    $btn.FlatStyle = "Flat"
    $btn.FlatAppearance.BorderColor = [System.Drawing.Color]::FromArgb(55, 62, 88)
    if ($accent) {
        $btn.BackColor = [System.Drawing.Color]::FromArgb(142, 227, 200)
        $btn.ForeColor = [System.Drawing.Color]::FromArgb(11, 22, 19)
    } else {
        $btn.BackColor = [System.Drawing.Color]::FromArgb(26, 30, 44)
        $btn.ForeColor = [System.Drawing.Color]::FromArgb(232, 234, 243)
    }
}

$btnBack = New-Object System.Windows.Forms.Button
$btnBack.Text = "< Zurück"
$btnBack.Location = New-Object System.Drawing.Point(235, 328)
$btnBack.Size = New-Object System.Drawing.Size(85, 30)
$btnBack.Enabled = $false
Style-Btn $btnBack $false
$form.Controls.Add($btnBack)

$btnNext = New-Object System.Windows.Forms.Button
$btnNext.Text = "Weiter >"
$btnNext.Location = New-Object System.Drawing.Point(330, 328)
$btnNext.Size = New-Object System.Drawing.Size(95, 30)
Style-Btn $btnNext $true
$form.Controls.Add($btnNext)

$btnCancel = New-Object System.Windows.Forms.Button
$btnCancel.Text = "Abbrechen"
$btnCancel.Location = New-Object System.Drawing.Point(435, 328)
$btnCancel.Size = New-Object System.Drawing.Size(80, 30)
Style-Btn $btnCancel $false
$form.Controls.Add($btnCancel)

# SEITE 1
$p1 = New-Object System.Windows.Forms.Panel
$p1.Location = New-Object System.Drawing.Point(20, 88)
$p1.Size = New-Object System.Drawing.Size(490, 212)
$form.Controls.Add($p1)

$p1Title = New-Object System.Windows.Forms.Label
$p1Title.Text = "Willkommen beim Setup von $AppName"
$p1Title.Font = New-Object System.Drawing.Font("Segoe UI", 12, [System.Drawing.FontStyle]::Bold)
$p1Title.ForeColor = [System.Drawing.Color]::FromArgb(246, 179, 148)
$p1Title.Location = New-Object System.Drawing.Point(0, 6)
$p1Title.Size = New-Object System.Drawing.Size(480, 28)
$p1.Controls.Add($p1Title)

$p1Text = New-Object System.Windows.Forms.Label
$p1Text.Text = "Installiert die 4-Deck Club DJ Suite im Dark-Pastel-Design komplett offline unter Windows 10.`r`n`r`nNeu enthalten:`r`n- Native-Instruments Traktor-Pro Oberfläche (Dark Pastel) mit S3-Mixer (C-A-B-D)`r`n- Traktor Kontrol S3 Steuerung (WebMIDI & WebHID + 1-Klick-Anlernen)`r`n- Echter Ordner- & Crate-Browser (+ Ordner hinzufügen, Suche, Vorhören)`r`n- Desktop-Verknüpfung, Startmenü-Eintrag & Deinstaller`r`n`r`nKlicke auf 'Weiter', um fortzufahren."
$p1Text.Font = New-Object System.Drawing.Font("Segoe UI", 9.5)
$p1Text.Location = New-Object System.Drawing.Point(0, 40)
$p1Text.Size = New-Object System.Drawing.Size(480, 168)
$p1.Controls.Add($p1Text)

# SEITE 2
$p2 = New-Object System.Windows.Forms.Panel
$p2.Location = New-Object System.Drawing.Point(20, 88)
$p2.Size = New-Object System.Drawing.Size(490, 212)
$p2.Visible = $false
$form.Controls.Add($p2)

$p2Lbl = New-Object System.Windows.Forms.Label
$p2Lbl.Text = "Zielordner auswählen:"
$p2Lbl.Font = New-Object System.Drawing.Font("Segoe UI", 10, [System.Drawing.FontStyle]::Bold)
$p2Lbl.Location = New-Object System.Drawing.Point(0, 8)
$p2Lbl.AutoSize = $true
$p2.Controls.Add($p2Lbl)

$txtPath = New-Object System.Windows.Forms.TextBox
$txtPath.Text = $DefaultDir
$txtPath.Location = New-Object System.Drawing.Point(0, 34)
$txtPath.Size = New-Object System.Drawing.Size(375, 26)
$txtPath.BackColor = [System.Drawing.Color]::FromArgb(10, 12, 19)
$txtPath.ForeColor = [System.Drawing.Color]::FromArgb(232, 234, 243)
$txtPath.Font = New-Object System.Drawing.Font("Segoe UI", 9.5)
$p2.Controls.Add($txtPath)

$btnBrowse = New-Object System.Windows.Forms.Button
$btnBrowse.Text = "Durchsuchen..."
$btnBrowse.Location = New-Object System.Drawing.Point(385, 33)
$btnBrowse.Size = New-Object System.Drawing.Size(100, 27)
Style-Btn $btnBrowse $false
$btnBrowse.Add_Click({
    $fbd = New-Object System.Windows.Forms.FolderBrowserDialog
    $fbd.SelectedPath = $txtPath.Text
    if ($fbd.ShowDialog() -eq "OK") {
        $txtPath.Text = Join-Path $fbd.SelectedPath "1312er_BRETT_PRO_X"
    }
})
$p2.Controls.Add($btnBrowse)

$chkDesktop = New-Object System.Windows.Forms.CheckBox
$chkDesktop.Text = "Verknüpfung auf dem Desktop erstellen"
$chkDesktop.Checked = $true
$chkDesktop.Location = New-Object System.Drawing.Point(0, 84)
$chkDesktop.Size = New-Object System.Drawing.Size(450, 24)
$chkDesktop.Font = New-Object System.Drawing.Font("Segoe UI", 9.5)
$p2.Controls.Add($chkDesktop)

$chkStartMenu = New-Object System.Windows.Forms.CheckBox
$chkStartMenu.Text = "Startmenü-Eintrag & Deinstaller erstellen (inkl. Windows Apps & Features)"
$chkStartMenu.Checked = $true
$chkStartMenu.Location = New-Object System.Drawing.Point(0, 114)
$chkStartMenu.Size = New-Object System.Drawing.Size(470, 24)
$chkStartMenu.Font = New-Object System.Drawing.Font("Segoe UI", 9.5)
$p2.Controls.Add($chkStartMenu)

$p2Note = New-Object System.Windows.Forms.Label
$p2Note.Text = "Hinweis: Keine Administrator-Rechte nötig. Startet lokal für vollen S3 MIDI/HID- & Ordner-Zugriff."
$p2Note.ForeColor = [System.Drawing.Color]::FromArgb(138, 144, 168)
$p2Note.Location = New-Object System.Drawing.Point(0, 162)
$p2Note.Size = New-Object System.Drawing.Size(480, 36)
$p2.Controls.Add($p2Note)

# SEITE 3
$p3 = New-Object System.Windows.Forms.Panel
$p3.Location = New-Object System.Drawing.Point(20, 88)
$p3.Size = New-Object System.Drawing.Size(490, 212)
$p3.Visible = $false
$form.Controls.Add($p3)

$p3Title = New-Object System.Windows.Forms.Label
$p3Title.Text = "Installiere $AppName..."
$p3Title.Font = New-Object System.Drawing.Font("Segoe UI", 11, [System.Drawing.FontStyle]::Bold)
$p3Title.ForeColor = [System.Drawing.Color]::FromArgb(155, 201, 255)
$p3Title.Location = New-Object System.Drawing.Point(0, 15)
$p3Title.Size = New-Object System.Drawing.Size(480, 25)
$p3.Controls.Add($p3Title)

$lblStatus = New-Object System.Windows.Forms.Label
$lblStatus.Text = "Bereite Dateien vor..."
$lblStatus.Font = New-Object System.Drawing.Font("Segoe UI", 9.5)
$lblStatus.Location = New-Object System.Drawing.Point(0, 50)
$lblStatus.Size = New-Object System.Drawing.Size(480, 24)
$p3.Controls.Add($lblStatus)

$progress = New-Object System.Windows.Forms.ProgressBar
$progress.Location = New-Object System.Drawing.Point(0, 86)
$progress.Size = New-Object System.Drawing.Size(480, 26)
$progress.Minimum = 0
$progress.Maximum = 100
$p3.Controls.Add($progress)

# SEITE 4
$p4 = New-Object System.Windows.Forms.Panel
$p4.Location = New-Object System.Drawing.Point(20, 88)
$p4.Size = New-Object System.Drawing.Size(490, 212)
$p4.Visible = $false
$form.Controls.Add($p4)

$p4Title = New-Object System.Windows.Forms.Label
$p4Title.Text = "Installation erfolgreich abgeschlossen!"
$p4Title.Font = New-Object System.Drawing.Font("Segoe UI", 12, [System.Drawing.FontStyle]::Bold)
$p4Title.ForeColor = [System.Drawing.Color]::FromArgb(142, 227, 200)
$p4Title.Location = New-Object System.Drawing.Point(0, 12)
$p4Title.Size = New-Object System.Drawing.Size(480, 28)
$p4.Controls.Add($p4Title)

$p4Text = New-Object System.Windows.Forms.Label
$p4Text.Text = "$AppName wurde erfolgreich installiert und die Verknüpfungen wurden erstellt.`r`n`r`nDu kannst das DJ-Tool jederzeit über den Desktop oder das Startmenü starten."
$p4Text.Font = New-Object System.Drawing.Font("Segoe UI", 9.5)
$p4Text.Location = New-Object System.Drawing.Point(0, 50)
$p4Text.Size = New-Object System.Drawing.Size(480, 72)
$p4.Controls.Add($p4Text)

$chkLaunch = New-Object System.Windows.Forms.CheckBox
$chkLaunch.Text = "$AppName jetzt direkt starten"
$chkLaunch.Checked = $true
$chkLaunch.Location = New-Object System.Drawing.Point(0, 140)
$chkLaunch.Size = New-Object System.Drawing.Size(350, 26)
$chkLaunch.Font = New-Object System.Drawing.Font("Segoe UI", 10, [System.Drawing.FontStyle]::Bold)
$p4.Controls.Add($chkLaunch)

$script:step = 1
$script:installedLauncher = ""

function Update-StepUI {
    $p1.Visible = ($script:step -eq 1)
    $p2.Visible = ($script:step -eq 2)
    $p3.Visible = ($script:step -eq 3)
    $p4.Visible = ($script:step -eq 4)
    $btnBack.Enabled = ($script:step -eq 2)
    if ($script:step -eq 1) { $btnNext.Text = "Weiter >"; $btnNext.Enabled = $true }
    elseif ($script:step -eq 2) { $btnNext.Text = "Installieren"; $btnNext.Enabled = $true }
    elseif ($script:step -eq 3) { $btnNext.Enabled = $false; $btnCancel.Enabled = $false }
    elseif ($script:step -eq 4) { $btnNext.Text = "Fertigstellen"; $btnNext.Enabled = $true; $btnCancel.Enabled = $false }
}

function Set-Progress($val, $msg) {
    $progress.Value = $val
    $lblStatus.Text = $msg
    [System.Windows.Forms.Application]::DoEvents()
    Start-Sleep -Milliseconds 160
}

function Run-Install {
    $targetDir = $txtPath.Text.Trim()
    try {
        Set-Progress 10 "Erstelle Zielordner: $targetDir"
        if (-not (Test-Path $targetDir)) { New-Item -ItemType Directory -Path $targetDir -Force | Out-Null }

        Set-Progress 30 "Kopiere Programmdateien (App, Icon & lokaler S3/MIDI-Server)..."
        Copy-Item (Join-Path $SourceDir "1312er-BRETT-PRO-X.html") (Join-Path $targetDir "1312er-BRETT-PRO-X.html") -Force
        Copy-Item (Join-Path $SourceDir "local_server.ps1") (Join-Path $targetDir "local_server.ps1") -Force
        if (Test-Path $iconFile) {
            Copy-Item $iconFile (Join-Path $targetDir "1312er_BRETT_PRO_X.ico") -Force
        }
        $uninstSrc = Join-Path $SourceDir "uninstall_gui.ps1"
        if (Test-Path $uninstSrc) {
            Copy-Item $uninstSrc (Join-Path $targetDir "uninstall_gui.ps1") -Force
        }

        Set-Progress 55 "Erstelle nativen Windows-10 App-Launcher..."
        $vbsSrc = Join-Path $SourceDir "PORTABLE_START.vbs"
        $launcherPath = Join-Path $targetDir "Start_1312er_BRETT.vbs"
        Copy-Item $vbsSrc $launcherPath -Force
        $script:installedLauncher = $launcherPath

        $uninstBat = "@echo off`r`npowershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"%~dp0uninstall_gui.ps1`"`r`n"
        $uninstBatPath = Join-Path $targetDir "Deinstallieren.bat"
        [System.IO.File]::WriteAllText($uninstBatPath, $uninstBat, [System.Text.Encoding]::ASCII)

        $wsh = New-Object -ComObject WScript.Shell
        $installedIcon = Join-Path $targetDir "1312er_BRETT_PRO_X.ico"

        if ($chkDesktop.Checked) {
            Set-Progress 75 "Erstelle Desktop-Verknüpfung..."
            $desk = [Environment]::GetFolderPath("Desktop")
            $lnk = $wsh.CreateShortcut((Join-Path $desk "$AppName.lnk"))
            $lnk.TargetPath = "wscript.exe"
            $lnk.Arguments = "`"$launcherPath`""
            $lnk.WorkingDirectory = $targetDir
            if (Test-Path $installedIcon) { $lnk.IconLocation = "$installedIcon,0" }
            $lnk.Description = "$AppName - Dark Pastel S3 Club DJ Suite"
            $lnk.Save()
        }

        if ($chkStartMenu.Checked) {
            Set-Progress 90 "Erstelle Startmenü-Einträge & Windows-Registrierung..."
            $smDir = Join-Path ([Environment]::GetFolderPath("Programs")) $AppName
            if (-not (Test-Path $smDir)) { New-Item -ItemType Directory -Path $smDir -Force | Out-Null }

            $lnk1 = $wsh.CreateShortcut((Join-Path $smDir "$AppName.lnk"))
            $lnk1.TargetPath = "wscript.exe"
            $lnk1.Arguments = "`"$launcherPath`""
            $lnk1.WorkingDirectory = $targetDir
            if (Test-Path $installedIcon) { $lnk1.IconLocation = "$installedIcon,0" }
            $lnk1.Save()

            $lnk2 = $wsh.CreateShortcut((Join-Path $smDir "$AppName deinstallieren.lnk"))
            $lnk2.TargetPath = $uninstBatPath
            $lnk2.WorkingDirectory = $targetDir
            $lnk2.Save()

            $regPath = "HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\1312erBrettProX"
            New-Item -Path $regPath -Force | Out-Null
            Set-ItemProperty -Path $regPath -Name "DisplayName" -Value $AppName
            Set-ItemProperty -Path $regPath -Name "DisplayVersion" -Value $AppVersion
            Set-ItemProperty -Path $regPath -Name "Publisher" -Value "1312er BRETT Audio"
            Set-ItemProperty -Path $regPath -Name "InstallLocation" -Value $targetDir
            Set-ItemProperty -Path $regPath -Name "DisplayIcon" -Value $installedIcon
            Set-ItemProperty -Path $regPath -Name "UninstallString" -Value "powershell.exe -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$targetDir\uninstall_gui.ps1`""
        }

        Set-Progress 100 "Fertig!"
        $script:step = 4
        Update-StepUI
    } catch {
        [System.Windows.Forms.MessageBox]::Show("Fehler bei der Installation:`r`n$($_.Exception.Message)", "$AppName Setup", "OK", "Error") | Out-Null
        $script:step = 2
        $btnCancel.Enabled = $true
        Update-StepUI
    }
}

$btnBack.Add_Click({ if ($script:step -eq 2) { $script:step = 1; Update-StepUI } })
$btnNext.Add_Click({
    if ($script:step -eq 1) { $script:step = 2; Update-StepUI }
    elseif ($script:step -eq 2) { $script:step = 3; Update-StepUI; Run-Install }
    elseif ($script:step -eq 4) {
        if ($chkLaunch.Checked -and (Test-Path $script:installedLauncher)) {
            Start-Process "wscript.exe" -ArgumentList "`"$($script:installedLauncher)`""
        }
        $form.Close()
    }
})
$btnCancel.Add_Click({
    $res = [System.Windows.Forms.MessageBox]::Show("Möchtest du das Setup wirklich abbrechen?", "$AppName Setup", "YesNo", "Question")
    if ($res -eq "Yes") { $form.Close() }
})

Update-StepUI
[void]$form.ShowDialog()
