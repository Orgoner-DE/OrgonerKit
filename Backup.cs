// 2H4Y // DISKSCOPE  -  Reiter BACKUPS: Backup-Dateien finden, löschen, Sicherungen hinzufügen
// C# 5 kompatibel (eingebauter csc.exe von .NET Framework 4.x)
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Globalization;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Management;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;

namespace DiskScope
{
    // ------------------------------------------------------------------ Datenmodell
    class BackupItem
    {
        public string Path;
        public long Size;
        public int Kind;
        public bool IsDir;
        public DateTime Modified = DateTime.MinValue;
        public Node DirNode, ParentNode;
        public bool CountedHidden, Hidden, Protected, Deleted;
        public string Ext = "";
        public string ShadowId;
    }

    // ------------------------------------------------------------------ Erkennungsregeln
    static class BackupRules
    {
        public const int KFile = 0, KImage = 1, KArchive = 2, KCopy = 3, KSysImage = 4, KWinOld = 5, KFileHistory = 6, KMobile = 7, KFolder = 8, KOwn = 9, KShadow = 10;

        public static readonly string[] Names = {
            "Backup-Datei (.bak/.old …)", "Image-Backup (Acronis, Macrium …)", "Backup-Archiv (ZIP/7z)", "Kopie (\u201E- Kopie\u201C)",
            "Windows-Systemabbild", "Alte Windows-Installation / Update-Reste", "Dateiversionsverlauf", "iPhone/iPad-Backup",
            "Backup-Ordner", "Eigene Sicherung (2H4Y)", "Schattenkopie / Wiederherstellungspunkt" };

        public static readonly Color[] Colors = {
            Color.FromArgb(76, 201, 240), Color.FromArgb(131, 56, 236), Color.FromArgb(58, 134, 255), Color.FromArgb(255, 209, 102),
            Color.FromArgb(0, 168, 120), Color.FromArgb(255, 176, 32), Color.FromArgb(6, 214, 160), Color.FromArgb(239, 71, 111),
            Color.FromArgb(0, 229, 255), Color.FromArgb(57, 255, 136), Color.FromArgb(255, 43, 214) };

        static readonly Regex bakExt = new Regex(@"^\.(bak|bkp|bck|bac|backup|old|orig|sik|prev)\d*$", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        static readonly Regex copyRx = new Regex(@"( - (kopie|copy)( \(\d+\))?$)|^(kopie von|copy of) ", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        static readonly Regex archName = new Regex(@"backup|sicherung|(^|[^a-z])bkp([^a-z]|$)", RegexOptions.IgnoreCase | RegexOptions.Compiled);
        static readonly HashSet<string> imageExt = new HashSet<string>(StringComparer.OrdinalIgnoreCase) {
            ".tib", ".tibx", ".mrimg", ".mrbak", ".vbk", ".vib", ".vbm", ".gho", ".bkf", ".wbcat", ".spf", ".v2i", ".adi", ".pbd", ".nbd" };
        static readonly HashSet<string> archExt = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { ".zip", ".7z", ".rar", ".tar", ".gz", ".tgz", ".zst" };
        static readonly HashSet<string> winOld = new HashSet<string>(StringComparer.OrdinalIgnoreCase) {
            "windows.old", "$windows.~bt", "$windows.~ws", "$sysreset", "$getcurrent", "$winreagent" };
        static readonly HashSet<string> genericDirs = new HashSet<string>(StringComparer.OrdinalIgnoreCase) {
            "backup", "backups", "sicherung", "sicherungen", "sicherungskopien", "datensicherung", "backup files" };
        static HashSet<string> extraExt = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        static HashSet<string> extraDirs = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

        // Eigene Muster aus den Einstellungen (Komma/Semikolon/Leerzeichen getrennt)
        public static void Configure(string exts, string dirs)
        {
            extraExt = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            extraDirs = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            foreach (string e in Split(exts)) extraExt.Add(e.StartsWith(".") ? e : "." + e);
            foreach (string d in (dirs ?? "").Split(new[] { ',', ';' }, StringSplitOptions.RemoveEmptyEntries))
                if (d.Trim().Length > 0) extraDirs.Add(d.Trim());
        }
        static IEnumerable<string> Split(string s)
        {
            return (s ?? "").Split(new[] { ',', ';', ' ' }, StringSplitOptions.RemoveEmptyEntries).Select(x => x.Trim()).Where(x => x.Length > 0);
        }

        public static int FileKind(string name, string ext)
        {
            if (ext.Length > 0)
            {
                if (bakExt.IsMatch(ext) || extraExt.Contains(ext)) return KFile;
                if (imageExt.Contains(ext)) return KImage;
                if (archExt.Contains(ext))
                {
                    if (archName.IsMatch(name)) return KArchive;
                }
            }
            if (name.EndsWith("~")) return KFile;
            if (name.IndexOf("kopie", StringComparison.OrdinalIgnoreCase) >= 0 || name.IndexOf("copy", StringComparison.OrdinalIgnoreCase) >= 0)
            {
                string stem = ext.Length > 0 && name.Length > ext.Length ? name.Substring(0, name.Length - ext.Length) : name;
                if (copyRx.IsMatch(stem)) return KCopy;
            }
            return -1;
        }

        public static int DirKind(string name, string fullPath, int depth)
        {
            if (name.Equals("WindowsImageBackup", StringComparison.OrdinalIgnoreCase)) return KSysImage;
            if (depth == 1 && winOld.Contains(name)) return KWinOld;
            if (name.Equals("FileHistory", StringComparison.OrdinalIgnoreCase)) return KFileHistory;
            if (name.Equals("Backup", StringComparison.OrdinalIgnoreCase) &&
                fullPath.Replace('/', '\\').EndsWith("\\MobileSync\\Backup", StringComparison.OrdinalIgnoreCase)) return KMobile;
            if (name.Equals("2H4Y-Backups", StringComparison.OrdinalIgnoreCase)) return KOwn;
            if (genericDirs.Contains(name) || extraDirs.Contains(name)) return KFolder;
            return -1;
        }
    }

    // ------------------------------------------------------------------ Dateisystem-Werkzeuge (Löschen, Rechte)
    static class NativeFs
    {
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool DeleteFileW(string p);
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool RemoveDirectoryW(string p);
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] static extern bool SetFileAttributesW(string p, uint a);
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)] static extern uint GetFileAttributesW(string p);

        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        struct SHFILEOPSTRUCT
        {
            public IntPtr hwnd; public uint wFunc;
            [MarshalAs(UnmanagedType.LPWStr)] public string pFrom;
            [MarshalAs(UnmanagedType.LPWStr)] public string pTo;
            public ushort fFlags; public bool fAnyOperationsAborted; public IntPtr hNameMappings;
            [MarshalAs(UnmanagedType.LPWStr)] public string lpszProgressTitle;
        }
        [DllImport("shell32.dll", CharSet = CharSet.Unicode)] static extern int SHFileOperationW(ref SHFILEOPSTRUCT op);

        public static bool IsWindows { get { return Environment.OSVersion.Platform == PlatformID.Win32NT; } }
        static string LP(string p) { return p.StartsWith("\\\\?\\") ? p : "\\\\?\\" + p; }

        public static bool Exists(string path)
        {
            if (IsWindows) return GetFileAttributesW(LP(path)) != 0xFFFFFFFF;
            return File.Exists(path) || Directory.Exists(path);
        }

        // In den Papierkorb (Windows-Shell). Warnt selbst, falls etwas zu groß für den Papierkorb ist.
        public static bool Recycle(string path, out string err)
        {
            err = null;
            if (!IsWindows) { err = "Papierkorb nur unter Windows"; return false; }
            SHFILEOPSTRUCT op = new SHFILEOPSTRUCT();
            op.wFunc = 3; // FO_DELETE
            op.pFrom = path + "\0\0";
            op.fFlags = 0x40 | 0x10 | 0x4 | 0x4000; // ALLOWUNDO | NOCONFIRMATION | SILENT | WANTNUKEWARNING
            int r = SHFileOperationW(ref op);
            if (r != 0) err = "Shell-Fehler 0x" + r.ToString("X");
            else if (op.fAnyOperationsAborted) err = "abgebrochen";
            return r == 0 && !op.fAnyOperationsAborted;
        }

        // Endgültig löschen, auch sehr lange Pfade; Schreibschutz/Versteckt-Attribute werden entfernt.
        public static int Delete(string path, bool isDir, ref string lastErr)
        {
            int errors = 0;
            if (!IsWindows)
            {
                try { if (isDir) Directory.Delete(path, true); else File.Delete(path); }
                catch (Exception ex) { errors++; lastErr = ex.Message; }
                return errors;
            }
            if (isDir) DeleteTree(path, ref errors, ref lastErr);
            else
            {
                SetFileAttributesW(LP(path), 0x80);
                if (!DeleteFileW(LP(path))) { errors++; lastErr = Err(Marshal.GetLastWin32Error()); }
            }
            return errors;
        }

        static void DeleteTree(string path, ref int errors, ref string lastErr)
        {
            Scanner.WIN32_FIND_DATAW fd;
            IntPtr h = Scanner.FindFirstFileExW(LP(path) + "\\*", 1, out fd, 0, IntPtr.Zero, 2);
            if (h != new IntPtr(-1))
            {
                try
                {
                    do
                    {
                        string n = fd.cFileName;
                        if (n == "." || n == "..") continue;
                        string full = path + "\\" + n;
                        uint a = fd.dwFileAttributes;
                        if ((a & 0x10) != 0)
                        {
                            if ((a & 0x400) == 0) DeleteTree(full, ref errors, ref lastErr);
                            else { SetFileAttributesW(LP(full), 0x80); if (!RemoveDirectoryW(LP(full))) { errors++; lastErr = Err(Marshal.GetLastWin32Error()); } } // Junction nur entfernen, Ziel bleibt
                        }
                        else
                        {
                            if ((a & 0x7) != 0) SetFileAttributesW(LP(full), 0x80);
                            if (!DeleteFileW(LP(full))) { errors++; lastErr = Err(Marshal.GetLastWin32Error()) + ": " + full; }
                        }
                    } while (Scanner.FindNextFileW(h, out fd));
                }
                finally { Scanner.FindClose(h); }
            }
            SetFileAttributesW(LP(path), 0x10);
            if (!RemoveDirectoryW(LP(path))) { errors++; lastErr = Err(Marshal.GetLastWin32Error()) + ": " + path; }
        }

        static string Err(int code)
        {
            if (code == 5) return "Zugriff verweigert";
            if (code == 32) return "Datei wird gerade verwendet";
            if (code == 145) return "Ordner nicht leer";
            return new System.ComponentModel.Win32Exception(code).Message;
        }

        // Besitz an die Administratoren-Gruppe übertragen und Vollzugriff setzen (nur als Admin)
        public static void TakeOwnership(string path, bool isDir)
        {
            string yes = CultureInfo.CurrentUICulture.TwoLetterISOLanguageName == "de" ? "J" : "Y";
            string o;
            Run("takeown.exe", "/f \"" + path + "\" /a" + (isDir ? " /r /d " + yes : ""), 900000, out o);
            Run("icacls.exe", "\"" + path + "\" /grant *S-1-5-32-544:F" + (isDir ? " /t" : "") + " /c /q", 900000, out o);
        }

        public static int Run(string file, string args, int timeoutMs, out string output)
        {
            ProcessStartInfo psi = new ProcessStartInfo(file, args);
            psi.UseShellExecute = false; psi.CreateNoWindow = true; psi.WindowStyle = ProcessWindowStyle.Hidden;
            psi.RedirectStandardOutput = true; psi.RedirectStandardError = true;
            try { psi.StandardOutputEncoding = Encoding.GetEncoding(CultureInfo.CurrentCulture.TextInfo.OEMCodePage); psi.StandardErrorEncoding = psi.StandardOutputEncoding; } catch { }
            using (Process p = Process.Start(psi))
            {
                StringBuilder sb = new StringBuilder();
                p.OutputDataReceived += (s, e) => { if (e.Data != null) lock (sb) sb.AppendLine(e.Data); };
                p.ErrorDataReceived += (s, e) => { if (e.Data != null) lock (sb) sb.AppendLine(e.Data); };
                p.BeginOutputReadLine(); p.BeginErrorReadLine();
                if (!p.WaitForExit(timeoutMs)) { try { p.Kill(); } catch { } output = sb.ToString() + "\n(Zeitüberschreitung)"; return -1; }
                p.WaitForExit();
                output = sb.ToString().Trim();
                return p.ExitCode;
            }
        }
    }

    // ------------------------------------------------------------------ Sicherung erstellen / wiederherstellen
    class BackupJob
    {
        public long Files, Bytes;
        public List<string> Skipped = new List<string>();
        public volatile bool Cancel;
        public string Result;

        IEnumerable<string> Enumerate(string dir, bool hidden)
        {
            Stack<string> st = new Stack<string>();
            st.Push(dir);
            while (st.Count > 0)
            {
                string d = st.Pop();
                string[] files = null, dirs = null;
                try { files = Directory.GetFiles(d); dirs = Directory.GetDirectories(d); }
                catch (Exception ex) { Skipped.Add(d + "  (" + ex.Message + ")"); continue; }
                foreach (string f in files)
                {
                    if (!hidden) { try { if ((File.GetAttributes(f) & (FileAttributes.Hidden | FileAttributes.System)) != 0) continue; } catch { } }
                    yield return f;
                }
                foreach (string sd in dirs)
                {
                    try
                    {
                        FileAttributes a = File.GetAttributes(sd);
                        if ((a & FileAttributes.ReparsePoint) != 0) continue;
                        if (!hidden && (a & (FileAttributes.Hidden | FileAttributes.System)) != 0) continue;
                    }
                    catch { continue; }
                    st.Push(sd);
                }
            }
        }

        static void CopyStream(Stream src, Stream dst, BackupJob job)
        {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = src.Read(buf, 0, buf.Length)) > 0)
            {
                if (job.Cancel) throw new OperationCanceledException();
                dst.Write(buf, 0, n);
                Interlocked.Add(ref job.Bytes, n);
            }
        }

        public static string Stamp() { return DateTime.Now.ToString("yyyy-MM-dd_HHmm"); }

        // Quelle (Datei oder Ordner) -> ZIP oder 1:1-Kopie im Zielordner
        public void Create(string source, string targetDir, bool zip, bool hidden)
        {
            bool isDir = Directory.Exists(source);
            string baseName = source.TrimEnd('\\', '/');
            string name = Path.GetFileName(baseName);
            if (string.IsNullOrEmpty(name)) name = "Laufwerk_" + baseName.Replace(":", "").Replace("\\", "");
            Directory.CreateDirectory(targetDir);
            string dest = Path.Combine(targetDir, name + "_" + Stamp() + (zip ? ".zip" : ""));
            int i = 2;
            while (File.Exists(dest) || Directory.Exists(dest)) dest = Path.Combine(targetDir, name + "_" + Stamp() + "_" + (i++) + (zip ? ".zip" : ""));
            List<string> files = isDir ? Enumerate(baseName, hidden).ToList() : new List<string> { source };
            string root = isDir ? baseName : Path.GetDirectoryName(source);

            if (zip)
            {
                using (FileStream fs = new FileStream(dest, FileMode.CreateNew))
                using (ZipArchive za = new ZipArchive(fs, ZipArchiveMode.Create))
                {
                    foreach (string f in files)
                    {
                        if (Cancel) break;
                        try
                        {
                            using (FileStream src = new FileStream(f, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
                            {
                                string rel = Rel(root, f);
                                if (isDir) rel = name + "/" + rel;
                                ZipArchiveEntry e = za.CreateEntry(rel, CompressionLevel.Optimal);
                                try { e.LastWriteTime = File.GetLastWriteTime(f); } catch { }
                                using (Stream dst = e.Open()) CopyStream(src, dst, this);
                            }
                            Files++;
                        }
                        catch (OperationCanceledException) { break; }
                        catch (Exception ex) { Skipped.Add(f + "  (" + ex.Message + ")"); }
                    }
                }
            }
            else
            {
                string destRoot = isDir ? dest : dest; // Ordner bzw. Ordner mit einzelner Datei
                Directory.CreateDirectory(destRoot);
                foreach (string f in files)
                {
                    if (Cancel) break;
                    try
                    {
                        string to = Path.Combine(destRoot, Rel(root, f));
                        CopyFile(f, to);
                        Files++;
                    }
                    catch (OperationCanceledException) { break; }
                    catch (Exception ex) { Skipped.Add(f + "  (" + ex.Message + ")"); }
                }
            }
            Result = dest;
        }

        void CopyFile(string from, string to)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(to));
            using (FileStream src = new FileStream(from, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete))
            using (FileStream dst = new FileStream(to, FileMode.Create, FileAccess.Write))
                CopyStream(src, dst, this);
            try { File.SetLastWriteTime(to, File.GetLastWriteTime(from)); File.SetAttributes(to, File.GetAttributes(from) & ~FileAttributes.ReadOnly); } catch { }
        }

        static string Rel(string root, string f)
        {
            string r = root.TrimEnd('\\', '/');
            string rel = f.Length > r.Length && f.StartsWith(r, StringComparison.OrdinalIgnoreCase) ? f.Substring(r.Length).TrimStart('\\', '/') : Path.GetFileName(f);
            return rel.Replace('\\', '/');
        }

        // ZIP entpacken oder Sicherungsordner zurückkopieren
        public void Restore(string backupPath, string targetDir, bool overwrite)
        {
            Directory.CreateDirectory(targetDir);
            string fullTarget = Path.GetFullPath(targetDir).TrimEnd('\\', '/') + Path.DirectorySeparatorChar;
            if (Directory.Exists(backupPath))
            {
                foreach (string f in Enumerate(backupPath, true))
                {
                    if (Cancel) break;
                    string to = Path.Combine(targetDir, Rel(backupPath, f).Replace('/', Path.DirectorySeparatorChar));
                    try
                    {
                        if (File.Exists(to) && !overwrite) { Skipped.Add(to + "  (existiert)"); continue; }
                        CopyFile(f, to); Files++;
                    }
                    catch (OperationCanceledException) { break; }
                    catch (Exception ex) { Skipped.Add(f + "  (" + ex.Message + ")"); }
                }
            }
            else
            {
                using (ZipArchive za = new ZipArchive(new FileStream(backupPath, FileMode.Open, FileAccess.Read, FileShare.Read), ZipArchiveMode.Read))
                {
                    foreach (ZipArchiveEntry e in za.Entries)
                    {
                        if (Cancel) break;
                        if (e.FullName.EndsWith("/")) continue;
                        string to = Path.GetFullPath(Path.Combine(targetDir, e.FullName.Replace('/', Path.DirectorySeparatorChar)));
                        if (!to.StartsWith(fullTarget, StringComparison.OrdinalIgnoreCase)) { Skipped.Add(e.FullName + "  (ungültiger Pfad)"); continue; } // Zip-Slip-Schutz
                        try
                        {
                            if (File.Exists(to) && !overwrite) { Skipped.Add(to + "  (existiert)"); continue; }
                            Directory.CreateDirectory(Path.GetDirectoryName(to));
                            using (Stream src = e.Open())
                            using (FileStream dst = new FileStream(to, FileMode.Create, FileAccess.Write)) CopyStream(src, dst, this);
                            try { File.SetLastWriteTime(to, e.LastWriteTime.LocalDateTime); } catch { }
                            Files++;
                        }
                        catch (OperationCanceledException) { break; }
                        catch (Exception ex) { Skipped.Add(e.FullName + "  (" + ex.Message + ")"); }
                    }
                }
            }
            Result = targetDir;
        }

        public static bool AnyExists(string backupPath, string targetDir)
        {
            try
            {
                if (Directory.Exists(backupPath))
                    return Directory.EnumerateFiles(backupPath, "*", SearchOption.AllDirectories).Take(5000)
                        .Any(f => File.Exists(Path.Combine(targetDir, f.Substring(backupPath.TrimEnd('\\', '/').Length).TrimStart('\\', '/'))));
                using (ZipArchive za = ZipFile.OpenRead(backupPath))
                    return za.Entries.Take(5000).Any(e => !e.FullName.EndsWith("/") && File.Exists(Path.Combine(targetDir, e.FullName.Replace('/', Path.DirectorySeparatorChar))));
            }
            catch { return false; }
        }
    }

    // ------------------------------------------------------------------ Reiter BACKUPS
    partial class MainForm
    {
        ListView lvBackup;
        ComboBox cbBackupKind;
        CheckBox chkHideProtected;
        Label lblBackupSum, lblRights;
        Button btnBkAll, btnBkRecycle, btnBkDelete, btnBkCreate, btnBkRestore, btnBkPoint, btnBkShadow, btnBkTarget, btnBkAdmin;
        List<BackupItem> shadowItems = new List<BackupItem>();
        string shadowInfo = "";
        volatile bool backupBusy;
        BackupJob runningJob;
        static readonly Color Red = Color.FromArgb(255, 70, 90);

        void BuildBackupPage(FlowLayoutPanel nav)
        {
            Panel page = new Panel(); page.Dock = DockStyle.Fill;

            Panel head = new Panel(); head.Dock = DockStyle.Top; head.Height = Theme.S(70); head.BackColor = Theme.Panel;
            lblBackupSum = new Label(); lblBackupSum.UseMnemonic = false; lblBackupSum.ForeColor = Theme.Cyan; lblBackupSum.Font = new Font("Consolas", 9.5f);
            lblBackupSum.Location = new Point(Theme.S(12), Theme.S(6)); lblBackupSum.AutoSize = false; lblBackupSum.AutoEllipsis = true;
            lblBackupSum.Anchor = AnchorStyles.Left | AnchorStyles.Right | AnchorStyles.Top;
            lblBackupSum.Text = "Noch kein Scan. Backups werden beim SCAN automatisch erkannt.";
            lblRights = new Label(); lblRights.UseMnemonic = false; lblRights.Font = new Font("Segoe UI", 9f);
            lblRights.Location = new Point(Theme.S(12), Theme.S(46)); lblRights.AutoSize = false; lblRights.AutoEllipsis = true;
            lblRights.Anchor = AnchorStyles.Left | AnchorStyles.Right | AnchorStyles.Top;
            head.Controls.Add(lblBackupSum); head.Controls.Add(lblRights);
            head.Resize += (s, e) =>
            {
                lblBackupSum.Size = new Size(Math.Max(10, head.Width - Theme.S(24)), Theme.S(38));
                lblRights.Size = new Size(Math.Max(10, head.Width - Theme.S(24)), Theme.S(20));
            };
            UpdateRightsLabel();

            FlowLayoutPanel bar = new FlowLayoutPanel();
            bar.Dock = DockStyle.Top; bar.AutoSize = true; bar.AutoSizeMode = AutoSizeMode.GrowAndShrink; bar.WrapContents = true;
            bar.BackColor = Theme.Bg; bar.Padding = new Padding(Theme.S(6), 0, Theme.S(6), Theme.S(4));

            btnBkAll = MakeBtn("\u2611 ALLE", Theme.Dim);
            btnBkAll.Click += (s, e) =>
            {
                bool any = lvBackup.Items.Cast<ListViewItem>().Any(i => !i.Checked);
                lvBackup.BeginUpdate();
                foreach (ListViewItem it in lvBackup.Items) it.Checked = any && !((BackupItem)it.SubItems[0].Tag).Protected;
                lvBackup.EndUpdate();
            };
            btnBkRecycle = MakeBtn("\u267B PAPIERKORB", Theme.Amber); btnBkRecycle.Click += (s, e) => DeleteBackups(true);
            btnBkDelete = MakeBtn("\u2715 ENDG\u00DCLTIG L\u00D6SCHEN", Red); btnBkDelete.Click += (s, e) => DeleteBackups(false);
            btnBkCreate = MakeBtn("+ SICHERUNG ERSTELLEN", Theme.Green); btnBkCreate.Click += (s, e) => ShowBackupDialog(null);
            btnBkRestore = MakeBtn("\u21BA WIEDERHERSTELLEN", Theme.Cyan); btnBkRestore.Click += (s, e) => RestoreBackup();
            btnBkPoint = MakeBtn("+ WIEDERHERSTELLUNGSPUNKT", Theme.Magenta); btnBkPoint.Click += (s, e) => CreateRestorePoint();
            btnBkShadow = MakeBtn("\u27F3 SCHATTENKOPIEN", Theme.Magenta); btnBkShadow.Click += (s, e) => LoadShadows(true);
            btnBkTarget = MakeBtn("\u25B8 BACKUP-ZIEL", Theme.Dim);
            btnBkTarget.Click += (s, e) =>
            {
                string t = BackupTarget();
                try { Directory.CreateDirectory(t); Process.Start("explorer.exe", "\"" + t + "\""); } catch (Exception ex) { MessageBox.Show(ex.Message); }
            };
            btnBkAdmin = MakeBtn("\u25C8 ALS ADMIN", Theme.Magenta); btnBkAdmin.Visible = !Program.IsAdmin();
            btnBkAdmin.Click += (s, e) => RestartAsAdmin("backup");

            cbBackupKind = new ComboBox(); cbBackupKind.DropDownStyle = ComboBoxStyle.DropDownList; cbBackupKind.Width = Theme.S(270);
            cbBackupKind.BackColor = Theme.Panel2; cbBackupKind.ForeColor = Theme.Text; cbBackupKind.FlatStyle = FlatStyle.Flat;
            cbBackupKind.Margin = new Padding(Theme.S(12), Theme.S(12), Theme.S(4), 0);
            cbBackupKind.Items.Add("Alle Backup-Typen");
            foreach (string n in BackupRules.Names) cbBackupKind.Items.Add(n);
            cbBackupKind.SelectedIndex = 0;
            cbBackupKind.SelectedIndexChanged += (s, e) => FillBackups();
            chkHideProtected = new CheckBox(); chkHideProtected.Text = "Gesperrte ausblenden"; chkHideProtected.AutoSize = true;
            chkHideProtected.ForeColor = Theme.Dim; chkHideProtected.Margin = new Padding(Theme.S(8), Theme.S(14), Theme.S(4), 0);
            chkHideProtected.CheckedChanged += (s, e) => FillBackups();

            bar.Controls.AddRange(new Control[] { btnBkAll, btnBkRecycle, btnBkDelete, btnBkCreate, btnBkRestore, btnBkPoint, btnBkShadow, btnBkTarget, btnBkAdmin, cbBackupKind, chkHideProtected });

            ToolTip tt = new ToolTip();
            tt.SetToolTip(btnBkAll, "Alle sichtbaren (nicht gesperrten) Einträge an-/abhaken");
            tt.SetToolTip(btnBkRecycle, "Angehakte (oder markierte) Einträge in den Papierkorb verschieben - rückgängig machbar");
            tt.SetToolTip(btnBkDelete, "Angehakte Einträge endgültig löschen. Als Admin wird bei Bedarf der Besitz übernommen\n(z. B. Windows.old). Schattenkopien werden über vssadmin entfernt.");
            tt.SetToolTip(btnBkCreate, "Neue Sicherung einer Datei / eines Ordners als ZIP oder 1:1-Kopie anlegen");
            tt.SetToolTip(btnBkRestore, "Markierte ZIP-Sicherung entpacken bzw. Sicherungsordner zurückkopieren");
            tt.SetToolTip(btnBkPoint, "Windows-Wiederherstellungspunkt anlegen (Admin, Computerschutz muss aktiv sein)");
            tt.SetToolTip(btnBkShadow, "Schattenkopien / Wiederherstellungspunkte des Laufwerks einlesen (Admin)");

            lvBackup = MakeList("Pfad|520", "Größe|100|r", "Typ|250", "Geändert|125", "Alter|70|r", "Status|140");
            lvBackup.CheckBoxes = true;
            lvBackup.ItemCheck += (s, e) =>
            {
                BackupItem b = lvBackup.Items[e.Index].SubItems[0].Tag as BackupItem;
                if (b != null && b.Protected && e.NewValue == CheckState.Checked) e.NewValue = CheckState.Unchecked;
            };
            lvBackup.ItemChecked += (s, e) => UpdateBackupSelectionInfo();

            page.Controls.Add(lvBackup); page.Controls.Add(bar); page.Controls.Add(head);
            AddPage(nav, "Backup", "\u25A3 BACKUPS", page);
            SetBackupButtons();
        }

        void UpdateRightsLabel()
        {
            if (Program.IsAdmin())
            {
                lblRights.ForeColor = Theme.Green;
                lblRights.Text = "Rechte: ADMINISTRATOR \u2713  L\u00F6schen mit Besitz\u00FCbernahme, Schattenkopien und Wiederherstellungspunkte verf\u00FCgbar. Gesperrt bleibt nur, was Windows zum Laufen braucht.";
            }
            else
            {
                lblRights.ForeColor = Theme.Amber;
                lblRights.Text = "Rechte: Standardbenutzer. Eigene Backups l\u00F6schen/hinzuf\u00FCgen geht. F\u00FCr Windows.old, fremde Profile, Schattenkopien und Wiederherstellungspunkte: ALS ADMIN.";
            }
        }

        void SetBackupButtons()
        {
            bool has = scanner != null && scanner.Done;
            bool idle = !backupBusy;
            btnBkRecycle.Enabled = has && idle; btnBkDelete.Enabled = has && idle; btnBkAll.Enabled = has;
            btnBkRestore.Enabled = idle; btnBkCreate.Enabled = idle; btnBkPoint.Enabled = idle; btnBkShadow.Enabled = idle && has;
        }

        string BackupTarget()
        {
            if (!string.IsNullOrEmpty(settings.BackupTarget)) return settings.BackupTarget;
            string win = Environment.GetFolderPath(Environment.SpecialFolder.Windows);
            string sys = string.IsNullOrEmpty(win) ? "" : Path.GetPathRoot(win);
            try
            {
                foreach (DriveInfo d in DriveInfo.GetDrives())
                    if (d.IsReady && d.DriveType == DriveType.Fixed && !d.Name.Equals(sys, StringComparison.OrdinalIgnoreCase) && d.TotalFreeSpace > 5L << 30)
                        return Path.Combine(d.Name, "2H4Y-Backups");
            }
            catch { }
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments), "2H4Y-Backups");
        }

        IEnumerable<BackupItem> AllBackups()
        {
            if (scanner == null) return Enumerable.Empty<BackupItem>();
            return scanner.Backups.Where(b => !b.Deleted).Concat(shadowItems);
        }

        void FillBackups()
        {
            if (lvBackup == null) return;
            UpdateRightsLabel();
            btnBkAdmin.Visible = !Program.IsAdmin();
            if (scanner == null || !scanner.Done) { lvBackup.Items.Clear(); SetBackupButtons(); return; }
            int kf = cbBackupKind.SelectedIndex - 1;
            bool admin = Program.IsAdmin();
            List<BackupItem> all = AllBackups().ToList();
            List<ListViewItem> rows = new List<ListViewItem>();
            foreach (BackupItem b in all.OrderByDescending(x => x.Size))
            {
                if (kf >= 0 && b.Kind != kf) continue;
                if (chkHideProtected.Checked && b.Protected) continue;
                string status;
                if (b.Protected) status = "gesperrt (System)";
                else if (b.Kind == BackupRules.KShadow || b.Kind == BackupRules.KWinOld) status = admin ? "l\u00F6schbar (Admin)" : "Admin n\u00F6tig";
                else status = "l\u00F6schbar";
                object sizeCell = b.Kind == BackupRules.KShadow ? (object)new KeyValuePair<string, long>("im Speicher", 0) : b.Size;
                object date = b.Modified == DateTime.MinValue ? (object)"" : new KeyValuePair<string, long>(b.Modified.ToString("dd.MM.yyyy HH:mm"), b.Modified.Ticks);
                long days = b.Modified == DateTime.MinValue ? 0 : (long)Math.Max(0, (DateTime.Now - b.Modified).TotalDays);
                object age = b.Modified == DateTime.MinValue ? (object)"" : new KeyValuePair<string, long>(days + " T", days);
                string shown = b.Kind == BackupRules.KShadow ? b.Path : b.Path + (b.IsDir ? "\\" : "");
                ListViewItem it = Row(b.Kind == BackupRules.KShadow ? null : b.Path, shown, sizeCell, BackupRules.Names[b.Kind], date, age, status);
                it.SubItems[0].Tag = b;
                it.UseItemStyleForSubItems = true;
                if (b.Protected) it.ForeColor = Theme.Dim;
                else if (b.Kind == BackupRules.KShadow) it.ForeColor = Theme.Magenta;
                else if (b.Kind == BackupRules.KWinOld) it.ForeColor = Theme.Amber;
                else if (b.Kind == BackupRules.KOwn) it.ForeColor = Theme.Green;
                else if (b.Hidden) it.ForeColor = Color.FromArgb(255, 140, 230);
                rows.Add(it);
            }
            lvBackup.BeginUpdate();
            lvBackup.Items.Clear();
            lvBackup.Items.AddRange(rows.ToArray());
            lvBackup.EndUpdate();

            List<BackupItem> files = all.Where(b => b.Kind != BackupRules.KShadow).ToList();
            long onDrive = files.Where(b => b.DirNode != null || b.ParentNode != null).Sum(b => b.Size);
            long total = files.Sum(b => b.Size), deletable = files.Where(b => !b.Protected).Sum(b => b.Size);
            var byKind = files.GroupBy(b => b.Kind).Select(g => new { K = g.Key, S = g.Sum(x => x.Size), N = g.Count() }).OrderByDescending(x => x.S).Take(4);
            string kinds = string.Join("  \u00B7  ", byKind.Select(x => ShortKind(x.K) + " " + Fmt.Size(x.S) + " (" + x.N + ")"));
            lblBackupSum.Text = "BACKUPS: " + Fmt.Size(total) + " in " + Fmt.Num(files.Count) + " Eintr\u00E4gen (" + Fmt.Pct(onDrive, scanner.Root.Size) + " des Laufwerks)  \u00B7  davon l\u00F6schbar: " + Fmt.Size(deletable) +
                (shadowInfo.Length > 0 ? "  \u00B7  " + shadowInfo : "") + "\n" + (kinds.Length > 0 ? kinds : "Keine Backup-Dateien gefunden.");
            SetBackupButtons();
            UpdateBackupSelectionInfo();
        }

        static string ShortKind(int k)
        {
            string n = BackupRules.Names[k];
            int i = n.IndexOf(" (");
            return i > 0 ? n.Substring(0, i) : n;
        }

        void UpdateBackupSelectionInfo()
        {
            if (lvBackup == null || backupBusy) return;
            List<BackupItem> t = GetBackupTargets();
            if (t.Count == 0) return;
            lblStatus.ForeColor = Theme.Cyan;
            lblStatus.Text = "BACKUPS \u25B8 " + t.Count + " ausgew\u00E4hlt \u00B7 " + Fmt.Size(t.Sum(b => b.Size)) +
                (t.Any(b => b.Kind == BackupRules.KShadow) ? " + " + t.Count(b => b.Kind == BackupRules.KShadow) + " Schattenkopie(n)" : "");
        }

        List<BackupItem> GetBackupTargets()
        {
            IEnumerable<ListViewItem> src = lvBackup.CheckedItems.Count > 0 ? lvBackup.CheckedItems.Cast<ListViewItem>() : lvBackup.SelectedItems.Cast<ListViewItem>();
            return src.Select(i => i.SubItems[0].Tag as BackupItem).Where(b => b != null).ToList();
        }

        // ---------- Löschen
        void DeleteBackups(bool recycle)
        {
            if (backupBusy) return;
            List<BackupItem> targets = GetBackupTargets();
            if (targets.Count == 0) { MessageBox.Show("Erst Eintr\u00E4ge anhaken oder markieren.", "Backups", MessageBoxButtons.OK, MessageBoxIcon.Information); return; }
            int blocked = targets.Count(b => b.Protected);
            targets = targets.Where(b => !b.Protected).ToList();
            int shadowSkipped = 0;
            if (recycle) { shadowSkipped = targets.Count(b => b.Kind == BackupRules.KShadow); targets = targets.Where(b => b.Kind != BackupRules.KShadow).ToList(); }
            if (targets.Count == 0)
            {
                MessageBox.Show(blocked > 0 ? "Die Auswahl ist von Windows gesperrt (System-Ordner) und wird nicht angetastet." : "Schattenkopien k\u00F6nnen nicht in den Papierkorb - dazu ENDG\u00DCLTIG L\u00D6SCHEN nutzen.", "Backups", MessageBoxButtons.OK, MessageBoxIcon.Information);
                return;
            }
            bool admin = Program.IsAdmin();
            bool needsAdmin = targets.Any(b => b.Kind == BackupRules.KShadow || b.Kind == BackupRules.KWinOld);
            if (needsAdmin && !admin)
            {
                DialogResult ar = MessageBox.Show("Ein Teil der Auswahl (Windows.old / Schattenkopien) braucht Administratorrechte.\n\nJetzt als Administrator neu starten?\n(Nein = trotzdem versuchen, gesch\u00FCtzte Teile werden \u00FCbersprungen)",
                    "Rechte", MessageBoxButtons.YesNoCancel, MessageBoxIcon.Question);
                if (ar == DialogResult.Cancel) return;
                if (ar == DialogResult.Yes) { RestartAsAdmin("backup"); return; }
            }
            long sum = targets.Sum(b => b.Size);
            StringBuilder sb = new StringBuilder();
            sb.AppendLine((recycle ? "In den PAPIERKORB verschieben:" : "ENDG\u00DCLTIG L\u00D6SCHEN - nicht r\u00FCckg\u00E4ngig zu machen!"));
            sb.AppendLine();
            sb.AppendLine(targets.Count + " Eintr\u00E4ge, " + Fmt.Size(sum) + (targets.Any(b => b.Kind == BackupRules.KShadow) ? " + Schattenkopien" : ""));
            sb.AppendLine();
            foreach (BackupItem b in targets.Take(10)) sb.AppendLine("\u2022 " + (b.Path.Length > 90 ? "\u2026" + b.Path.Substring(b.Path.Length - 89) : b.Path) + "   " + (b.Kind == BackupRules.KShadow ? "" : Fmt.Size(b.Size)));
            if (targets.Count > 10) sb.AppendLine("\u2026 und " + (targets.Count - 10) + " weitere");
            if (blocked > 0) sb.AppendLine("\n" + blocked + " gesperrte System-Eintr\u00E4ge werden \u00FCbersprungen.");
            if (shadowSkipped > 0) sb.AppendLine(shadowSkipped + " Schattenkopie(n) \u00FCbersprungen (nur endg\u00FCltig l\u00F6schbar).");
            if (!recycle && targets.Any(b => b.Kind == BackupRules.KWinOld)) sb.AppendLine("\nHinweis: Nach dem L\u00F6schen von Windows.old ist kein Zur\u00FCcksetzen auf die vorherige Windows-Version mehr m\u00F6glich.");
            if (!recycle && targets.Any(b => b.Kind == BackupRules.KShadow)) sb.AppendLine("Gel\u00F6schte Wiederherstellungspunkte sind weg.");
            if (MessageBox.Show(sb.ToString(), recycle ? "Papierkorb" : "Endg\u00FCltig l\u00F6schen", MessageBoxButtons.YesNo,
                recycle ? MessageBoxIcon.Question : MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;

            backupBusy = true; SetBackupButtons(); btnScan.Enabled = false;
            List<BackupItem> ok = new List<BackupItem>();
            List<string> errors = new List<string>();
            int partial = 0;
            Thread t = new Thread(() =>
            {
                int idx = 0;
                foreach (BackupItem b in targets)
                {
                    idx++;
                    BackupItem cur = b; int n = idx;
                    try { BeginInvoke((Action)(() => { lblStatus.ForeColor = Theme.Amber; lblStatus.Text = (recycle ? "PAPIERKORB" : "L\u00D6SCHE") + " \u25B8 " + n + "/" + targets.Count + "  " + cur.Path; })); } catch { }
                    try
                    {
                        if (b.Kind == BackupRules.KShadow)
                        {
                            string o;
                            int rc = NativeFs.Run("vssadmin.exe", "delete shadows /shadow=" + b.ShadowId + " /quiet", 120000, out o);
                            if (rc == 0) ok.Add(b); else errors.Add(b.Path + ": " + FirstLine(o));
                            continue;
                        }
                        string err = null;
                        if (recycle)
                        {
                            NativeFs.Recycle(b.Path, out err);
                        }
                        else
                        {
                            int e1 = NativeFs.Delete(b.Path, b.IsDir, ref err);
                            if (e1 > 0 && NativeFs.Exists(b.Path) && admin)
                            {
                                try { BeginInvoke((Action)(() => { lblStatus.Text = "RECHTE \u25B8 Besitz \u00FCbernehmen: " + cur.Path; })); } catch { }
                                NativeFs.TakeOwnership(b.Path, b.IsDir);
                                err = null;
                                NativeFs.Delete(b.Path, b.IsDir, ref err);
                            }
                        }
                        if (!NativeFs.Exists(b.Path)) ok.Add(b);
                        else { if (b.IsDir) partial++; errors.Add(b.Path + ": " + (err ?? "konnte nicht entfernt werden")); }
                    }
                    catch (Exception ex) { errors.Add(b.Path + ": " + ex.Message); }
                }
                try { BeginInvoke((Action)(() => FinishDelete(ok, errors, partial, recycle))); } catch { }
            });
            t.SetApartmentState(ApartmentState.STA);
            t.IsBackground = true;
            t.Start();
        }

        static string FirstLine(string s)
        {
            if (string.IsNullOrEmpty(s)) return "Fehler";
            string[] l = s.Split(new[] { '\r', '\n' }, StringSplitOptions.RemoveEmptyEntries);
            return l.Length == 0 ? "Fehler" : l[l.Length - 1].Trim();
        }

        void FinishDelete(List<BackupItem> ok, List<string> errors, int partial, bool recycle)
        {
            backupBusy = false; btnScan.Enabled = true;
            long freed = 0; bool shadows = false;
            foreach (BackupItem b in ok)
            {
                if (b.Kind == BackupRules.KShadow) { shadowItems.Remove(b); shadows = true; continue; }
                b.Deleted = true; freed += b.Size;
                RemoveFromModel(b);
            }
            PopulateResults();
            FillBackups();
            if (shadows) LoadShadows(false);
            string msg = ok.Count + " Eintr\u00E4ge " + (recycle ? "in den Papierkorb verschoben" : "gel\u00F6scht") + ", " + Fmt.Size(freed) + " " + (recycle ? "verschoben (Platz wird erst beim Leeren des Papierkorbs frei)" : "freigegeben") + ".";
            lblStatus.ForeColor = errors.Count == 0 ? Theme.Green : Theme.Amber;
            lblStatus.Text = "BACKUPS \u25B8 " + msg + (errors.Count > 0 ? "  \u00B7  " + errors.Count + " Fehler" : "");
            if (errors.Count > 0)
            {
                string e = string.Join("\n", errors.Take(8).Select(x => "\u2022 " + x));
                MessageBox.Show(msg + "\n\n" + errors.Count + " Fehler:\n" + e + (errors.Count > 8 ? "\n\u2026" : "") +
                    (partial > 0 ? "\n\nOrdner wurden teilweise gel\u00F6scht - f\u00FCr exakte Zahlen neu scannen." : "") +
                    (!Program.IsAdmin() ? "\n\nTipp: ALS ADMIN starten - dann wird bei 'Zugriff verweigert' automatisch der Besitz \u00FCbernommen." : ""),
                    "Backups", MessageBoxButtons.OK, MessageBoxIcon.Warning);
            }
            ShowPage("Backup");
        }

        // Nach dem Löschen Zahlen im Baum/Treemap nachführen, ohne neu zu scannen
        void RemoveFromModel(BackupItem b)
        {
            Scanner s = scanner;
            if (s == null) return;
            if (b.IsDir && b.DirNode != null && b.DirNode.Parent != null)
            {
                Node dn = b.DirNode;
                dn.Parent.Children.Remove(dn);
                for (Node a = dn.Parent; a != null; a = a.Parent)
                { a.Size -= dn.Size; a.HiddenSize -= dn.HiddenSize; a.FileCount -= dn.FileCount; a.DirCount -= dn.DirCount + 1; }
                s.Bytes -= dn.Size; s.Files -= dn.FileCount; s.Dirs -= dn.DirCount + 1;
            }
            else if (!b.IsDir && b.ParentNode != null)
            {
                b.ParentNode.OwnFiles -= b.Size;
                for (Node a = b.ParentNode; a != null; a = a.Parent)
                { a.Size -= b.Size; a.FileCount--; if (b.CountedHidden) a.HiddenSize -= b.Size; }
                s.Bytes -= b.Size; s.Files--;
                int cat = Categories.Of(b.Ext);
                s.CatSize[cat] -= b.Size; s.CatCount[cat]--;
                long[] es;
                if (s.ExtStats.TryGetValue(b.Ext.Length == 0 ? "(ohne Endung)" : b.Ext, out es)) { es[0] -= b.Size; es[1]--; }
            }
            string prefix = b.Path.TrimEnd('\\') + "\\";
            Predicate<FileEntry> gone = f => f.Path.Equals(b.Path, StringComparison.OrdinalIgnoreCase) || f.Path.StartsWith(prefix, StringComparison.OrdinalIgnoreCase);
            s.TopFiles.RemoveAll(gone);
            s.HiddenFiles.RemoveAll(gone);
        }

        // ---------- Hinzufügen: neue Sicherung
        void ShowBackupDialog(string presetSource)
        {
            if (backupBusy) return;
            Form f = new Form();
            f.Text = "Sicherung erstellen"; f.FormBorderStyle = FormBorderStyle.FixedDialog; f.MaximizeBox = false; f.MinimizeBox = false;
            f.StartPosition = FormStartPosition.CenterParent; f.BackColor = Theme.Panel; f.ForeColor = Theme.Text; f.Font = Font;
            f.ClientSize = new Size(Theme.S(600), Theme.S(290));
            int x = Theme.S(14), w = Theme.S(400);
            Label l1 = new Label(); l1.Text = "Was sichern (Datei oder Ordner):"; l1.AutoSize = true; l1.Location = new Point(x, Theme.S(14));
            TextBox src = DlgBox(presetSource ?? "", x, Theme.S(36), w);
            Button bFile = MakeBtn("DATEI\u2026", Theme.Cyan); bFile.Location = new Point(x + w + Theme.S(6), Theme.S(31)); bFile.Margin = new Padding(0);
            Button bDir = MakeBtn("ORDNER\u2026", Theme.Cyan); bDir.Location = new Point(x + w + Theme.S(86), Theme.S(31)); bDir.Margin = new Padding(0);
            Label l2 = new Label(); l2.Text = "Wohin (Backup-Ziel):"; l2.AutoSize = true; l2.Location = new Point(x, Theme.S(72));
            TextBox dst = DlgBox(BackupTarget(), x, Theme.S(94), w);
            Button bDst = MakeBtn("ORDNER\u2026", Theme.Cyan); bDst.Location = new Point(x + w + Theme.S(6), Theme.S(89)); bDst.Margin = new Padding(0);
            RadioButton rZip = new RadioButton(); rZip.Text = "ZIP (komprimiert, eine Datei)"; rZip.Checked = true; rZip.AutoSize = true; rZip.Location = new Point(x, Theme.S(132));
            RadioButton rCopy = new RadioButton(); rCopy.Text = "1:1-Kopie (Ordner)"; rCopy.AutoSize = true; rCopy.Location = new Point(x + Theme.S(240), Theme.S(132));
            CheckBox cHid = new CheckBox(); cHid.Text = "Versteckte und System-Dateien mitsichern"; cHid.Checked = true; cHid.AutoSize = true; cHid.Location = new Point(x, Theme.S(162));
            Label info = new Label(); info.ForeColor = Theme.Dim; info.AutoSize = false; info.Location = new Point(x, Theme.S(190)); info.Size = new Size(Theme.S(570), Theme.S(36));
            info.Text = "Name: <Quelle>_<Datum_Uhrzeit>. Gesperrte/geöffnete Dateien werden gelesen, soweit Windows es erlaubt.";
            Button ok = MakeBtn("SICHERN", Theme.Green); ok.Location = new Point(Theme.S(390), Theme.S(242)); ok.Margin = new Padding(0);
            Button cancel = MakeBtn("ABBRECHEN", Theme.Dim); cancel.Location = new Point(Theme.S(488), Theme.S(242)); cancel.Margin = new Padding(0); cancel.DialogResult = DialogResult.Cancel;
            bFile.Click += (s, e) => { using (OpenFileDialog o = new OpenFileDialog()) { o.Title = "Datei sichern"; if (o.ShowDialog(f) == DialogResult.OK) src.Text = o.FileName; } };
            bDir.Click += (s, e) => { using (FolderBrowserDialog o = new FolderBrowserDialog()) { o.Description = "Ordner sichern"; if (o.ShowDialog(f) == DialogResult.OK) src.Text = o.SelectedPath; } };
            bDst.Click += (s, e) => { using (FolderBrowserDialog o = new FolderBrowserDialog()) { o.Description = "Backup-Ziel"; o.ShowNewFolderButton = true; if (o.ShowDialog(f) == DialogResult.OK) dst.Text = o.SelectedPath; } };
            ok.Click += (s, e) =>
            {
                string sp = src.Text.Trim(), dp = dst.Text.Trim();
                if (!File.Exists(sp) && !Directory.Exists(sp)) { MessageBox.Show(f, "Quelle nicht gefunden.", "Sicherung"); return; }
                if (dp.Length == 0) { MessageBox.Show(f, "Bitte ein Ziel w\u00E4hlen.", "Sicherung"); return; }
                string a = Path.GetFullPath(sp).TrimEnd('\\') + "\\", b = Path.GetFullPath(dp).TrimEnd('\\') + "\\";
                if (Directory.Exists(sp) && b.StartsWith(a, StringComparison.OrdinalIgnoreCase)) { MessageBox.Show(f, "Das Ziel darf nicht im gesicherten Ordner liegen.", "Sicherung"); return; }
                f.DialogResult = DialogResult.OK;
            };
            f.Controls.AddRange(new Control[] { l1, src, bFile, bDir, l2, dst, bDst, rZip, rCopy, cHid, info, ok, cancel });
            f.CancelButton = cancel;
            if (f.ShowDialog(this) != DialogResult.OK) return;
            settings.BackupTarget = dst.Text.Trim(); settings.Save();
            RunJob("SICHERUNG", job => job.Create(src.Text.Trim(), dst.Text.Trim(), rZip.Checked, cHid.Checked), job =>
            {
                long size = 0;
                try { size = File.Exists(job.Result) ? new FileInfo(job.Result).Length : job.Bytes; } catch { }
                if (scanner != null && scanner.Done && job.Result != null)
                {
                    BackupItem bi = new BackupItem();
                    bi.Path = job.Result; bi.Size = size; bi.Kind = BackupRules.KOwn; bi.IsDir = Directory.Exists(job.Result); bi.Modified = DateTime.Now;
                    bi.Ext = bi.IsDir ? "" : Path.GetExtension(job.Result).ToLowerInvariant();
                    scanner.Backups.Add(bi);
                    FillBackups();
                }
                return "Sicherung fertig: " + job.Result + "\n" + Fmt.Num(job.Files) + " Dateien, " + Fmt.Size(job.Bytes) + " gelesen" + (size > 0 ? ", " + Fmt.Size(size) + " auf dem Ziel" : "") + ".";
            });
        }

        TextBox DlgBox(string text, int x, int y, int w)
        {
            TextBox t = new TextBox(); t.Text = text; t.Location = new Point(x, y); t.Width = w;
            t.BackColor = Theme.Panel2; t.ForeColor = Theme.Text; t.BorderStyle = BorderStyle.FixedSingle;
            return t;
        }

        // Gemeinsamer Hintergrund-Ablauf für Sichern/Wiederherstellen mit Fortschritt in der Statuszeile
        void RunJob(string title, Action<BackupJob> work, Func<BackupJob, string> done)
        {
            BackupJob job = new BackupJob();
            runningJob = job;
            backupBusy = true; SetBackupButtons();
            btnStop.Enabled = true;
            System.Windows.Forms.Timer prog = new System.Windows.Forms.Timer(); prog.Interval = 250;
            prog.Tick += (s, e) => { lblStatus.ForeColor = Theme.Green; lblStatus.Text = title + " \u25B8 " + Fmt.Num(job.Files) + " Dateien \u00B7 " + Fmt.Size(Interlocked.Read(ref job.Bytes)) + "   (STOP bricht ab)"; };
            prog.Start();
            Exception fail = null;
            Thread t = new Thread(() =>
            {
                try { work(job); } catch (Exception ex) { fail = ex; }
                try
                {
                    BeginInvoke((Action)(() =>
                    {
                        prog.Stop(); prog.Dispose();
                        runningJob = null; backupBusy = false; SetBackupButtons();
                        btnStop.Enabled = scanner != null && !scanner.Done;
                        if (fail != null) { lblStatus.ForeColor = Theme.Amber; lblStatus.Text = title + " fehlgeschlagen: " + fail.Message; MessageBox.Show(fail.Message, title, MessageBoxButtons.OK, MessageBoxIcon.Error); return; }
                        string msg = done(job) + (job.Cancel ? "\n\nABGEBROCHEN - Ergebnis unvollst\u00E4ndig." : "");
                        lblStatus.ForeColor = job.Skipped.Count == 0 && !job.Cancel ? Theme.Green : Theme.Amber;
                        lblStatus.Text = title + " \u25B8 " + msg.Split('\n')[0] + (job.Skipped.Count > 0 ? "  \u00B7  " + job.Skipped.Count + " \u00FCbersprungen" : "");
                        if (job.Skipped.Count > 0) msg += "\n\n" + job.Skipped.Count + " \u00FCbersprungen:\n" + string.Join("\n", job.Skipped.Take(8).Select(x => "\u2022 " + x)) + (job.Skipped.Count > 8 ? "\n\u2026" : "");
                        MessageBox.Show(msg, title, MessageBoxButtons.OK, job.Skipped.Count == 0 && !job.Cancel ? MessageBoxIcon.Information : MessageBoxIcon.Warning);
                    }));
                }
                catch { }
            });
            t.IsBackground = true;
            t.Start();
        }

        // ---------- Hinzufügen: zurückspielen
        void RestoreBackup()
        {
            if (backupBusy) return;
            BackupItem b = null;
            if (lvBackup.SelectedItems.Count > 0) b = lvBackup.SelectedItems[0].SubItems[0].Tag as BackupItem;
            else if (lvBackup.CheckedItems.Count == 1) b = lvBackup.CheckedItems[0].SubItems[0].Tag as BackupItem;
            string path = null;
            if (b != null && ((b.IsDir && b.Kind == BackupRules.KOwn) || (!b.IsDir && b.Ext == ".zip"))) path = b.Path;
            if (path == null)
            {
                using (OpenFileDialog o = new OpenFileDialog())
                {
                    o.Title = "ZIP-Sicherung w\u00E4hlen"; o.Filter = "ZIP-Sicherung (*.zip)|*.zip";
                    try { o.InitialDirectory = BackupTarget(); } catch { }
                    if (o.ShowDialog(this) != DialogResult.OK) return;
                    path = o.FileName;
                }
            }
            string target;
            using (FolderBrowserDialog fb = new FolderBrowserDialog())
            {
                fb.Description = "Wohin wiederherstellen?\n" + Path.GetFileName(path);
                fb.ShowNewFolderButton = true;
                try { fb.SelectedPath = Path.GetDirectoryName(path); } catch { }
                if (fb.ShowDialog(this) != DialogResult.OK) return;
                target = fb.SelectedPath;
            }
            bool overwrite = false;
            if (BackupJob.AnyExists(path, target))
            {
                DialogResult r = MessageBox.Show("Im Ziel gibt es schon Dateien mit gleichem Namen.\n\nJa = \u00FCberschreiben\nNein = vorhandene behalten (\u00FCberspringen)", "Wiederherstellen",
                    MessageBoxButtons.YesNoCancel, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2);
                if (r == DialogResult.Cancel) return;
                overwrite = r == DialogResult.Yes;
            }
            RunJob("WIEDERHERSTELLEN", job => job.Restore(path, target, overwrite),
                job => "Wiederhergestellt nach " + target + "\n" + Fmt.Num(job.Files) + " Dateien, " + Fmt.Size(job.Bytes) + ".");
        }

        // ---------- Hinzufügen: Windows-Wiederherstellungspunkt
        void CreateRestorePoint()
        {
            if (backupBusy) return;
            if (!Program.IsAdmin())
            {
                if (MessageBox.Show("Wiederherstellungspunkte brauchen Administratorrechte.\nJetzt als Administrator neu starten?", "Rechte", MessageBoxButtons.YesNo, MessageBoxIcon.Question) == DialogResult.Yes)
                    RestartAsAdmin("backup");
                return;
            }
            string desc = "2H4Y DiskScope " + DateTime.Now.ToString("dd.MM.yyyy HH:mm");
            if (MessageBox.Show("Wiederherstellungspunkt \"" + desc + "\" f\u00FCr das Systemlaufwerk anlegen?\n\nHinweis: Windows erlaubt standardm\u00E4\u00DFig nur einen Punkt pro 24 Stunden, und der Computerschutz muss aktiv sein.",
                "Wiederherstellungspunkt", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) return;
            backupBusy = true; SetBackupButtons();
            lblStatus.ForeColor = Theme.Magenta; lblStatus.Text = "WIEDERHERSTELLUNGSPUNKT \u25B8 wird angelegt (kann 1-2 Minuten dauern) \u2026";
            ThreadPool.QueueUserWorkItem(_ =>
            {
                string o; int rc;
                try
                {
                    rc = NativeFs.Run("powershell.exe", "-NoProfile -ExecutionPolicy Bypass -Command \"Checkpoint-Computer -Description '" + desc + "' -RestorePointType MODIFY_SETTINGS -WarningVariable w; if ($w) { Write-Output ('WARNUNG: ' + $w) }\"", 300000, out o);
                }
                catch (Exception ex) { rc = -1; o = ex.Message; }
                try
                {
                    BeginInvoke((Action)(() =>
                    {
                        backupBusy = false; SetBackupButtons();
                        bool warn = o.IndexOf("WARNUNG", StringComparison.OrdinalIgnoreCase) >= 0 || o.IndexOf("1440", StringComparison.Ordinal) >= 0;
                        bool good = rc == 0 && !warn;
                        lblStatus.ForeColor = good ? Theme.Green : Theme.Amber;
                        lblStatus.Text = good ? "WIEDERHERSTELLUNGSPUNKT \u25B8 angelegt: " + desc : "WIEDERHERSTELLUNGSPUNKT \u25B8 nicht angelegt";
                        MessageBox.Show(good ? "Wiederherstellungspunkt angelegt:\n" + desc :
                            "Windows hat keinen neuen Punkt angelegt.\n\n" + (o.Length > 700 ? o.Substring(0, 700) : o) +
                            "\n\nM\u00F6gliche Gr\u00FCnde: Computerschutz f\u00FCr C: ist aus (Systemsteuerung \u2192 System \u2192 Computerschutz) oder in den letzten 24 h wurde schon ein Punkt erstellt.",
                            "Wiederherstellungspunkt", MessageBoxButtons.OK, good ? MessageBoxIcon.Information : MessageBoxIcon.Warning);
                        if (scanner != null && scanner.Done) LoadShadows(false);
                    }));
                }
                catch { }
            });
        }

        // ---------- Schattenkopien (WMI, nur lesen; löschen über vssadmin)
        void LoadShadows(bool interactive)
        {
            if (scanner == null) return;
            string letter = scanner.Root.Name.Substring(0, Math.Min(2, scanner.Root.Name.Length)).ToUpperInvariant();
            if (interactive && !Program.IsAdmin())
            {
                if (MessageBox.Show("Schattenkopien lassen sich nur als Administrator auslesen und l\u00F6schen.\nJetzt als Administrator neu starten?", "Rechte", MessageBoxButtons.YesNo, MessageBoxIcon.Question) == DialogResult.Yes)
                    RestartAsAdmin("backup");
                return;
            }
            btnBkShadow.Enabled = false;
            ThreadPool.QueueUserWorkItem(_ =>
            {
                List<BackupItem> items = new List<BackupItem>();
                long used = 0, max = 0; string err = null;
                try
                {
                    Regex guid = new Regex(@"\{[0-9A-Fa-f-]+\}");
                    Dictionary<string, string> vol = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
                    using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT DeviceID, DriveLetter FROM Win32_Volume"))
                        foreach (ManagementObject m in q.Get())
                        {
                            Match g = guid.Match(Convert.ToString(m["DeviceID"]));
                            if (g.Success && m["DriveLetter"] != null) vol[g.Value] = Convert.ToString(m["DriveLetter"]).ToUpperInvariant();
                        }
                    using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT UsedSpace, MaxSpace, Volume FROM Win32_ShadowStorage"))
                        foreach (ManagementObject m in q.Get())
                        {
                            Match g = guid.Match(Convert.ToString(m["Volume"]));
                            string l;
                            if (g.Success && vol.TryGetValue(g.Value, out l) && l == letter)
                            {
                                used += (long)Math.Min((ulong)long.MaxValue, Convert.ToUInt64(m["UsedSpace"]));
                                ulong mx = Convert.ToUInt64(m["MaxSpace"]);
                                max = mx >= (ulong)long.MaxValue ? -1 : (long)mx;
                            }
                        }
                    using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT ID, InstallDate, VolumeName FROM Win32_ShadowCopy"))
                        foreach (ManagementObject m in q.Get())
                        {
                            Match g = guid.Match(Convert.ToString(m["VolumeName"]));
                            string l;
                            if (!g.Success || !vol.TryGetValue(g.Value, out l) || l != letter) continue;
                            BackupItem b = new BackupItem();
                            b.Kind = BackupRules.KShadow; b.ShadowId = Convert.ToString(m["ID"]);
                            try { b.Modified = ManagementDateTimeConverter.ToDateTime(Convert.ToString(m["InstallDate"])); } catch { }
                            b.Path = "Schattenkopie " + letter + "  " + (b.Modified == DateTime.MinValue ? "" : b.Modified.ToString("dd.MM.yyyy HH:mm")) + "   " + b.ShadowId;
                            items.Add(b);
                        }
                }
                catch (Exception ex) { err = ex.Message; }
                try
                {
                    BeginInvoke((Action)(() =>
                    {
                        btnBkShadow.Enabled = !backupBusy;
                        if (err != null)
                        {
                            shadowItems = new List<BackupItem>();
                            shadowInfo = Program.IsAdmin() ? "Schattenkopien: nicht lesbar (" + err + ")" : "Schattenkopien: nur als Admin sichtbar";
                        }
                        else
                        {
                            shadowItems = items;
                            shadowInfo = "Schattenkopien: " + items.Count + " St\u00FCck, " + Fmt.Size(used) + " belegt" + (max > 0 ? " (max. " + Fmt.Size(max) + ")" : (max < 0 ? " (max. unbegrenzt)" : ""));
                        }
                        FillBackups();
                    }));
                }
                catch { }
            });
        }
    }
}
