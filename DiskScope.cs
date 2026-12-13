// 2H4Y // DISKSCOPE  -  Festplatten-Analyse für Windows 10/11
// Scannt Laufwerke inkl. versteckter und System-Dateien und zeigt die Speicheraufteilung.
// Kompatibel mit C# 5 (eingebauter csc.exe von .NET Framework 4.x) - siehe build.bat
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.Linq;
using System.Net;
using System.Runtime.InteropServices;
using System.Security.Principal;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;

namespace DiskScope
{
    // ------------------------------------------------------------------ Theme
    static class Theme
    {
        public static readonly Color Bg = Color.FromArgb(10, 13, 18);
        public static readonly Color Panel = Color.FromArgb(18, 24, 33);
        public static readonly Color Panel2 = Color.FromArgb(26, 34, 46);
        public static readonly Color Line = Color.FromArgb(40, 52, 68);
        public static readonly Color Text = Color.FromArgb(215, 225, 234);
        public static readonly Color Dim = Color.FromArgb(122, 136, 150);
        public static readonly Color Cyan = Color.FromArgb(0, 229, 255);
        public static readonly Color Magenta = Color.FromArgb(255, 43, 214);
        public static readonly Color Amber = Color.FromArgb(255, 176, 32);
        public static readonly Color Green = Color.FromArgb(57, 255, 136);
        public static readonly Color Free = Color.FromArgb(44, 54, 66);
        public static float Dpi = 96f;
        public static int S(int v) { return (int)Math.Round(v * Dpi / 96f); }

        public static readonly Color[] Palette = new Color[] {
            Color.FromArgb(0, 150, 199), Color.FromArgb(114, 9, 183), Color.FromArgb(58, 134, 255),
            Color.FromArgb(0, 168, 120), Color.FromArgb(247, 37, 133), Color.FromArgb(76, 201, 240),
            Color.FromArgb(181, 23, 158), Color.FromArgb(67, 97, 238), Color.FromArgb(6, 214, 160),
            Color.FromArgb(239, 71, 111), Color.FromArgb(17, 138, 178), Color.FromArgb(131, 56, 236)
        };
    }

    static class Fmt
    {
        public static string Size(long b)
        {
            if (b < 0) b = 0;
            string[] u = { "B", "KB", "MB", "GB", "TB", "PB" };
            double v = b; int i = 0;
            while (v >= 1024 && i < u.Length - 1) { v /= 1024; i++; }
            if (i == 0) return b + " B";
            return v.ToString(v >= 100 ? "0" : (v >= 10 ? "0.0" : "0.00")) + " " + u[i];
        }
        public static string Pct(long part, long total)
        {
            if (total <= 0) return "0 %";
            return (100.0 * part / total).ToString("0.0") + " %";
        }
        public static string Num(long n) { return n.ToString("N0"); }
    }

    // ------------------------------------------------------------------ Data
    class Node
    {
        public string Name;
        public Node Parent;
        public List<Node> Children = new List<Node>();
        public long Size, OwnFiles, FileCount, DirCount, HiddenSize;
        public bool Hidden, SystemAttr, Denied, IsFilesBucket;

        public string FullPath
        {
            get
            {
                if (Parent == null) return Name.EndsWith("\\") ? Name : Name + "\\";
                if (IsFilesBucket) return Parent.FullPath;
                string p = Parent.FullPath;
                return p.EndsWith("\\") ? p + Name : p + "\\" + Name;
            }
        }
        public bool IsHiddenOrSystem { get { return Hidden || SystemAttr; } }
    }

    class FileEntry
    {
        public string Path;
        public long Size;
        public uint Attr;
    }

    static class Categories
    {
        public static readonly string[] Names = { "Videos", "Bilder", "Audio", "Dokumente", "Archive & Abbilder", "Programme & System", "Code & 3D-Druck", "Sonstige" };
        public static readonly Color[] Colors = {
            Color.FromArgb(247, 37, 133), Color.FromArgb(76, 201, 240), Color.FromArgb(6, 214, 160), Color.FromArgb(255, 209, 102),
            Color.FromArgb(131, 56, 236), Color.FromArgb(58, 134, 255), Color.FromArgb(57, 255, 136), Color.FromArgb(122, 136, 150)
        };
        static readonly Dictionary<string, int> map = new Dictionary<string, int>(StringComparer.OrdinalIgnoreCase);
        static Categories()
        {
            Add(0, "mp4 mkv avi mov wmv flv webm m4v mpg mpeg ts m2ts mts 3gp vob");
            Add(1, "jpg jpeg png gif bmp tif tiff webp heic heif raw cr2 cr3 nef arw dng psd svg ico");
            Add(2, "mp3 wav flac aac ogg m4a wma opus aiff aif alac mid midi");
            Add(3, "pdf doc docx xls xlsx ppt pptx odt ods odp txt rtf csv md epub one");
            Add(4, "zip rar 7z tar gz tgz bz2 xz zst iso img vhd vhdx vmdk vdi cab wim esd swm");
            Add(5, "exe dll sys msi msp drv ocx cpl mui cat manifest etl evtx log dat db edb pak bin cache tmp pf nls");
            Add(6, "cs cpp c h hpp py js ts json xml html htm css java kt go rs obj pdb lib nupkg stl gcode 3mf step stp f3d blend fbx glb gltf");
        }
        static void Add(int cat, string exts) { foreach (string e in exts.Split(' ')) map["." + e] = cat; }
        public static int Of(string ext)
        {
            int c;
            if (ext != null && map.TryGetValue(ext, out c)) return c;
            return 7;
        }
    }

    // ------------------------------------------------------------------ Scanner
    class Scanner
    {
        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Unicode)]
        internal struct WIN32_FIND_DATAW
        {
            public uint dwFileAttributes;
            public System.Runtime.InteropServices.ComTypes.FILETIME ftCreationTime, ftLastAccessTime, ftLastWriteTime;
            public uint nFileSizeHigh, nFileSizeLow, dwReserved0, dwReserved1;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)] public string cFileName;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 14)] public string cAlternateFileName;
        }
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        internal static extern IntPtr FindFirstFileExW(string name, int infoLevel, out WIN32_FIND_DATAW data, int searchOp, IntPtr filter, int flags);
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        internal static extern bool FindNextFileW(IntPtr h, out WIN32_FIND_DATAW data);
        [DllImport("kernel32.dll")]
        internal static extern bool FindClose(IntPtr h);
        static readonly IntPtr INVALID = new IntPtr(-1);

        const uint A_HIDDEN = 0x2, A_SYSTEM = 0x4, A_DIR = 0x10, A_REPARSE = 0x400, A_OFFLINE = 0x1000, A_RECALL = 0x400000;

        public volatile bool Cancel;
        public volatile bool Done;
        public volatile string Current = "";
        public long Files, Dirs, Bytes;
        public long CloudBytes, CloudCount, ReparseCount, DeniedCount;
        public long[] CatSize = new long[8], CatCount = new long[8];
        public Dictionary<string, long[]> ExtStats = new Dictionary<string, long[]>(StringComparer.OrdinalIgnoreCase);
        public List<FileEntry> TopFiles = new List<FileEntry>();
        public List<FileEntry> HiddenFiles = new List<FileEntry>();
        public List<string> DeniedPaths = new List<string>();
        public Node Root;
        public TimeSpan Elapsed;
        public string Error;
        public List<BackupItem> Backups = new List<BackupItem>();
        readonly List<string> protectedPrefixes = new List<string>();

        long topMin = 0, hidMin = 0;
        const int TopCap = 300, HidCap = 600;
        string rootPath;

        public Scanner(string drive)
        {
            rootPath = drive.TrimEnd('\\');
            Root = new Node();
            Root.Name = rootPath + "\\";
            foreach (Environment.SpecialFolder sf in new[] { Environment.SpecialFolder.Windows, Environment.SpecialFolder.ProgramFiles, Environment.SpecialFolder.ProgramFilesX86 })
            {
                string f = "";
                try { f = Environment.GetFolderPath(sf); } catch { }
                if (f.Length > 3) protectedPrefixes.Add(f.TrimEnd('\\') + "\\");
            }
        }

        bool IsProtected(string path)
        {
            foreach (string pp in protectedPrefixes) if (path.StartsWith(pp, StringComparison.OrdinalIgnoreCase)) return true;
            return path.IndexOf("\\System Volume Information", StringComparison.OrdinalIgnoreCase) >= 0;
        }

        static DateTime FT(System.Runtime.InteropServices.ComTypes.FILETIME ft)
        {
            long v = ((long)(uint)ft.dwHighDateTime << 32) | (uint)ft.dwLowDateTime;
            try { return v > 0 ? DateTime.FromFileTime(v) : DateTime.MinValue; } catch { return DateTime.MinValue; }
        }

        void AddBackup(string path, long size, int kind, bool isDir, DateTime mod, Node dirNode, Node parent, bool countedHidden, bool hidden, string ext)
        {
            if (Backups.Count >= 50000) return;
            BackupItem b = new BackupItem();
            b.Path = path; b.Size = size; b.Kind = kind; b.IsDir = isDir; b.Modified = mod; b.DirNode = dirNode; b.ParentNode = parent;
            b.CountedHidden = countedHidden; b.Hidden = hidden; b.Ext = ext ?? ""; b.Protected = IsProtected(path);
            Backups.Add(b);
        }

        public void Start()
        {
            Thread t = new Thread(Run, 64 * 1024 * 1024);
            t.IsBackground = true;
            t.Priority = ThreadPriority.BelowNormal;
            t.Start();
        }

        void Run()
        {
            Stopwatch sw = Stopwatch.StartNew();
            try
            {
                if (Environment.OSVersion.Platform == PlatformID.Win32NT) ScanDir(Root, rootPath, false, false, 0);
                else ScanManaged(Root, rootPath.Length == 0 ? "/" : rootPath, false, false, 0); // nur für Tests ausserhalb von Windows
                Trim(TopFiles, TopCap, ref topMin);
                Trim(HiddenFiles, HidCap, ref hidMin);
                SortTree(Root);
            }
            catch (Exception ex) { Error = ex.Message; }
            Elapsed = sw.Elapsed;
            Done = true;
        }

        static void SortTree(Node n)
        {
            n.Children.Sort((a, b) => b.Size.CompareTo(a.Size));
            foreach (Node c in n.Children) SortTree(c);
        }

        static void Trim(List<FileEntry> list, int cap, ref long min)
        {
            list.Sort((a, b) => b.Size.CompareTo(a.Size));
            if (list.Count > cap) list.RemoveRange(cap, list.Count - cap);
            min = list.Count >= cap ? list[list.Count - 1].Size : 0;
        }

        void AddCapped(List<FileEntry> list, FileEntry e, int cap, ref long min)
        {
            if (e.Size <= min) return;
            list.Add(e);
            if (list.Count >= cap * 2) Trim(list, cap, ref min);
        }

        void ScanDir(Node node, string path, bool inHidden, bool inBackup, int depth)
        {
            if (Cancel) return;
            Current = path;
            WIN32_FIND_DATAW fd;
            IntPtr h = FindFirstFileExW("\\\\?\\" + path + "\\*", 1 /*Basic*/, out fd, 0, IntPtr.Zero, 2 /*LargeFetch*/);
            if (h == INVALID)
            {
                int err = Marshal.GetLastWin32Error();
                if (err != 2 && err != 18) // nicht "keine Dateien"
                {
                    node.Denied = true;
                    DeniedCount++;
                    if (DeniedPaths.Count < 2000) DeniedPaths.Add(path.Length == 2 ? path + "\\" : path);
                }
                return;
            }
            try
            {
                do
                {
                    if (Cancel) break;
                    string name = fd.cFileName;
                    if (name == "." || name == "..") continue;
                    uint a = fd.dwFileAttributes;
                    bool hid = (a & (A_HIDDEN | A_SYSTEM)) != 0;
                    if ((a & A_DIR) != 0)
                    {
                        if ((a & A_REPARSE) != 0) { ReparseCount++; continue; } // Junctions/Symlinks nicht doppelt zählen
                        Node c = new Node();
                        c.Name = name; c.Parent = node;
                        c.Hidden = (a & A_HIDDEN) != 0; c.SystemAttr = (a & A_SYSTEM) != 0;
                        node.Children.Add(c);
                        Dirs++;
                        string cp = path + "\\" + name;
                        int bk = inBackup ? -1 : BackupRules.DirKind(name, cp, depth + 1);
                        DateTime mod = FT(fd.ftLastWriteTime);
                        ScanDir(c, cp, inHidden || hid, inBackup || bk >= 0, depth + 1);
                        node.Size += c.Size; node.FileCount += c.FileCount;
                        node.HiddenSize += c.HiddenSize; node.DirCount += c.DirCount + 1;
                        if (bk >= 0) AddBackup(cp, c.Size, bk, true, mod, c, node, inHidden || hid, hid, "");
                        if (!inHidden && hid) { /* versteckter Ordner: Inhalt komplett als versteckt gezählt (in c.HiddenSize) */ }
                    }
                    else
                    {
                        long sz = ((long)fd.nFileSizeHigh << 32) | fd.nFileSizeLow;
                        if ((a & (A_RECALL | A_OFFLINE)) != 0) { CloudBytes += sz; CloudCount++; continue; } // nur in der Cloud, belegt keinen Platz
                        node.OwnFiles += sz; node.Size += sz; node.FileCount++;
                        Files++; Bytes += sz;
                        if (hid || inHidden) node.HiddenSize += sz;

                        string ext = "";
                        int dot = name.LastIndexOf('.');
                        if (dot > 0 && name.Length - dot <= 12) ext = name.Substring(dot).ToLowerInvariant();
                        int cat = Categories.Of(ext);
                        CatSize[cat] += sz; CatCount[cat]++;
                        long[] es;
                        string key = ext.Length == 0 ? "(ohne Endung)" : ext;
                        if (!ExtStats.TryGetValue(key, out es)) { es = new long[2]; ExtStats[key] = es; }
                        es[0] += sz; es[1]++;

                        if (!inBackup)
                        {
                            int fk = BackupRules.FileKind(name, ext);
                            if (fk >= 0) AddBackup(path + "\\" + name, sz, fk, false, FT(fd.ftLastWriteTime), null, node, hid || inHidden, hid, ext);
                        }

                        if (sz > topMin || (hid && !inHidden && sz > hidMin))
                        {
                            FileEntry fe = new FileEntry();
                            fe.Path = path + "\\" + name; fe.Size = sz; fe.Attr = a;
                            AddCapped(TopFiles, fe, TopCap, ref topMin);
                            if (hid && !inHidden) AddCapped(HiddenFiles, fe, HidCap, ref hidMin);
                        }
                    }
                } while (FindNextFileW(h, out fd));
            }
            finally { FindClose(h); }
        }

        // Verwaltete Variante (Testlauf unter Mono/Linux)
        void ScanManaged(Node node, string path, bool inHidden, bool inBackup, int depth)
        {
            if (Cancel) return;
            Current = path;
            FileSystemInfo[] entries;
            try { entries = new DirectoryInfo(path).GetFileSystemInfos(); }
            catch { node.Denied = true; DeniedCount++; if (DeniedPaths.Count < 2000) DeniedPaths.Add(path); return; }
            foreach (FileSystemInfo fi in entries)
            {
                uint a; try { a = (uint)fi.Attributes; } catch { continue; }
                bool hid = (a & (A_HIDDEN | A_SYSTEM)) != 0;
                if ((a & A_DIR) != 0)
                {
                    if ((a & A_REPARSE) != 0 || fi.FullName.StartsWith("/proc") || fi.FullName.StartsWith("/sys")) { ReparseCount++; continue; }
                    Node c = new Node(); c.Name = fi.Name; c.Parent = node; c.Hidden = (a & A_HIDDEN) != 0; c.SystemAttr = (a & A_SYSTEM) != 0;
                    node.Children.Add(c); Dirs++;
                    int bk = inBackup ? -1 : BackupRules.DirKind(fi.Name, fi.FullName, depth + 1);
                    ScanManaged(c, fi.FullName, inHidden || hid, inBackup || bk >= 0, depth + 1);
                    node.Size += c.Size; node.FileCount += c.FileCount; node.HiddenSize += c.HiddenSize; node.DirCount += c.DirCount + 1;
                    if (bk >= 0) AddBackup(fi.FullName, c.Size, bk, true, fi.LastWriteTime, c, node, inHidden || hid, hid, "");
                }
                else
                {
                    long sz; try { sz = ((FileInfo)fi).Length; } catch { continue; }
                    node.OwnFiles += sz; node.Size += sz; node.FileCount++; Files++; Bytes += sz;
                    if (hid || inHidden) node.HiddenSize += sz;
                    string ext = fi.Extension.ToLowerInvariant();
                    int cat = Categories.Of(ext); CatSize[cat] += sz; CatCount[cat]++;
                    long[] es; string key = ext.Length == 0 ? "(ohne Endung)" : ext;
                    if (!ExtStats.TryGetValue(key, out es)) { es = new long[2]; ExtStats[key] = es; }
                    es[0] += sz; es[1]++;
                    if (!inBackup) { int fk = BackupRules.FileKind(fi.Name, ext); if (fk >= 0) AddBackup(fi.FullName, sz, fk, false, fi.LastWriteTime, null, node, hid || inHidden, hid, ext); }
                    FileEntry fe = new FileEntry(); fe.Path = fi.FullName; fe.Size = sz; fe.Attr = a;
                    AddCapped(TopFiles, fe, TopCap, ref topMin);
                    if (hid && !inHidden) AddCapped(HiddenFiles, fe, HidCap, ref hidMin);
                }
            }
        }

        // Versteckte/System-Ordner der obersten Ebene (ohne verschachtelte Doppelungen)
        public List<Node> HiddenDirs()
        {
            List<Node> res = new List<Node>();
            Collect(Root, res);
            res.Sort((a, b) => b.Size.CompareTo(a.Size));
            return res;
        }
        static void Collect(Node n, List<Node> res)
        {
            foreach (Node c in n.Children)
            {
                if (c.IsHiddenOrSystem) res.Add(c);
                else Collect(c, res);
            }
        }
    }

    // ------------------------------------------------------------------ Settings
    class Settings
    {
        public string UpdateRepo = "Orgoner-DE/OrgonerKit";
        public bool AutoCheckUpdates = true;
        public string LastDrive = "";
        public string SkipVersion = "";
        public string BackupTarget = "";
        public string ExtraBackupExt = "";
        public string ExtraBackupDirs = "";

        public static string Dir { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "2H4Y-DiskScope"); } }
        static string FilePath { get { return Path.Combine(Dir, "settings.ini"); } }

        public static Settings Load()
        {
            Settings s = new Settings();
            try
            {
                if (File.Exists(FilePath))
                    foreach (string line in File.ReadAllLines(FilePath))
                    {
                        int i = line.IndexOf('=');
                        if (i <= 0) continue;
                        string k = line.Substring(0, i).Trim(), v = line.Substring(i + 1).Trim();
                        if (k == "UpdateRepo" && v.Length > 0 && !v.Equals("orgoner-de/2h4y-diskscope", StringComparison.OrdinalIgnoreCase)) s.UpdateRepo = v;
                        else if (k == "AutoCheckUpdates") s.AutoCheckUpdates = v != "0";
                        else if (k == "LastDrive") s.LastDrive = v;
                        else if (k == "SkipVersion") s.SkipVersion = v;
                        else if (k == "BackupTarget") s.BackupTarget = v;
                        else if (k == "ExtraBackupExt") s.ExtraBackupExt = v;
                        else if (k == "ExtraBackupDirs") s.ExtraBackupDirs = v;
                    }
            }
            catch { }
            return s;
        }
        public void Save()
        {
            try
            {
                Directory.CreateDirectory(Dir);
                File.WriteAllLines(FilePath, new string[] {
                    "UpdateRepo=" + UpdateRepo, "AutoCheckUpdates=" + (AutoCheckUpdates ? "1" : "0"),
                    "LastDrive=" + LastDrive, "SkipVersion=" + SkipVersion,
                    "BackupTarget=" + BackupTarget, "ExtraBackupExt=" + ExtraBackupExt, "ExtraBackupDirs=" + ExtraBackupDirs });
            }
            catch { }
        }
    }

    // ------------------------------------------------------------------ Updater
    class UpdateInfo { public Version Version; public string Tag; public string ExeUrl; public string Notes; }

    static class Updater
    {
        // Releases liegen im Sammel-Repo; DiskScope-Releases erkennt man am Tag-Präfix "diskscope-v"
        public const string TagPrefix = "diskscope-v";

        public static UpdateInfo Fetch(string repo)
        {
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072; // TLS 1.2
            using (WebClient wc = new WebClient())
            {
                wc.Headers[HttpRequestHeader.UserAgent] = "2H4Y-DiskScope/" + Program.Version;
                wc.Headers[HttpRequestHeader.Accept] = "application/vnd.github+json";
                wc.Encoding = Encoding.UTF8;
                Exception first = null;
                try { return Parse(wc.DownloadString("https://api.github.com/repos/" + repo + "/releases?per_page=100")); }
                catch (Exception ex) { first = ex; }
                // Ausweich-Quelle: Branch "diskscope" mit version.txt + DiskScope.exe (fester Link)
                try
                {
                    string raw = "https://raw.githubusercontent.com/" + repo + "/" + Branch + "/";
                    string txt = wc.DownloadString(raw + "version.txt");
                    string[] lines = txt.Replace("\r", "").Split('\n');
                    Version v;
                    if (!Version.TryParse(lines[0].Trim().TrimStart('v'), out v)) throw new Exception("version.txt unlesbar");
                    UpdateInfo u = new UpdateInfo();
                    u.Tag = TagPrefix + v; u.Version = v; u.ExeUrl = raw + "DiskScope.exe";
                    u.Notes = string.Join("\n", lines.Skip(1)).Trim();
                    return u;
                }
                catch (Exception) { throw first; }
            }
        }

        public const string Branch = "diskscope";

        public static UpdateInfo Parse(string json)
        {
            {
                UpdateInfo best = null;
                MatchCollection tags = Regex.Matches(json, "\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
                for (int i = 0; i < tags.Count; i++)
                {
                    string tag = tags[i].Groups[1].Value;
                    // Eigene Tags ("diskscope-v1.2.0") oder, in einem eigenen Repo, reine Versions-Tags ("v1.2.0")
                    bool mine = tag.StartsWith(TagPrefix, StringComparison.OrdinalIgnoreCase) || Regex.IsMatch(tag, "^v?[0-9]+(\\.[0-9]+){1,3}$");
                    if (!mine) continue;
                    int start = tags[i].Index, end = i + 1 < tags.Count ? tags[i + 1].Index : json.Length;
                    string seg = json.Substring(start, end - start);
                    if (Regex.IsMatch(seg, "\"(draft|prerelease)\"\\s*:\\s*true")) continue;
                    Version v;
                    if (!Version.TryParse(Regex.Match(tag, "[0-9]+(\\.[0-9]+){1,3}").Value, out v)) continue;
                    if (best != null && v <= best.Version) continue;
                    UpdateInfo u = new UpdateInfo();
                    u.Tag = tag; u.Version = v;
                    Match exe = Regex.Match(seg, "\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.exe)\"", RegexOptions.IgnoreCase);
                    Match body = Regex.Match(seg, "\"body\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
                    u.ExeUrl = exe.Success ? exe.Groups[1].Value : null;
                    try { u.Notes = body.Success ? Regex.Unescape(body.Groups[1].Value) : ""; } catch { u.Notes = ""; }
                    best = u;
                }
                if (best == null) throw new Exception("Kein DiskScope-Release gefunden.");
                return best;
            }
        }

        public static bool IsNewer(UpdateInfo u) { return u != null && u.Version > new Version(Program.Version); }

        // Lädt die neue EXE, ersetzt die laufende nach dem Beenden und startet neu. Einstellungen in %APPDATA% bleiben erhalten.
        public static void Apply(UpdateInfo u)
        {
            string exe = Application.ExecutablePath;
            string tmp = exe + ".new";
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072;
            using (WebClient wc = new WebClient())
            {
                wc.Headers[HttpRequestHeader.UserAgent] = "2H4Y-DiskScope/" + Program.Version;
                wc.DownloadFile(u.ExeUrl, tmp);
            }
            if (new FileInfo(tmp).Length < 20000) throw new Exception("Download unvollständig.");
            string cmd = Path.Combine(Path.GetTempPath(), "diskscope_update.cmd");
            File.WriteAllText(cmd,
                "@echo off\r\n" +
                "set tries=0\r\n" +
                ":wait\r\n" +
                "timeout /t 1 /nobreak >nul\r\n" +
                "move /y \"" + tmp + "\" \"" + exe + "\" >nul 2>&1\r\n" +
                "if errorlevel 1 (set /a tries+=1 & if %tries% lss 15 goto wait)\r\n" +
                "start \"\" \"" + exe + "\"\r\n" +
                "del \"%~f0\"\r\n", Encoding.ASCII);
            ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", "/c \"" + cmd + "\"");
            psi.WindowStyle = ProcessWindowStyle.Hidden; psi.CreateNoWindow = true;
            Process.Start(psi);
        }
    }

    // ------------------------------------------------------------------ Drive bar
    class DriveBar : Control
    {
        public DriveInfo Drive;
        public bool HasScan;
        public long VisibleBytes, Hidden, Cloud, Unaccounted;
        public bool OverCount;

        public DriveBar()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.UserPaint | ControlStyles.ResizeRedraw, true);
            BackColor = Theme.Panel;
            Font = new Font("Segoe UI", 9f);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.Clear(BackColor);
            if (Drive == null) return;
            long total = 0, free = 0;
            string label = "", fmt = "";
            try { total = Drive.TotalSize; free = Drive.TotalFreeSpace; label = Drive.VolumeLabel; fmt = Drive.DriveFormat; } catch { }
            long used = total - free;
            int pad = Theme.S(14);
            using (Font fb = new Font("Consolas", 11f, FontStyle.Bold))
            using (SolidBrush tb = new SolidBrush(Theme.Text))
            using (SolidBrush db = new SolidBrush(Theme.Dim))
            {
                string head = Drive.Name + (label.Length > 0 ? "  [" + label + "]" : "") + "   " + fmt;
                g.DrawString(head, fb, new SolidBrush(Theme.Cyan), pad, Theme.S(6));
                string right = Fmt.Size(used) + " belegt  /  " + Fmt.Size(free) + " frei  /  " + Fmt.Size(total) + " gesamt";
                SizeF rs = g.MeasureString(right, Font);
                g.DrawString(right, Font, tb, Width - pad - rs.Width, Theme.S(9));

                Rectangle bar = new Rectangle(pad, Theme.S(32), Width - 2 * pad, Theme.S(22));
                using (SolidBrush fbBrush = new SolidBrush(Theme.Free)) g.FillRectangle(fbBrush, bar);
                List<Tuple<string, long, Color>> segs = new List<Tuple<string, long, Color>>();
                if (!HasScan) segs.Add(Tuple.Create("Belegt (noch nicht gescannt)", used, Color.FromArgb(58, 134, 255)));
                else
                {
                    long vis = VisibleBytes, hid = Hidden;
                    if (vis + hid > used && vis + hid > 0) // Hardlinks/Kompression: auf belegt skalieren
                    {
                        double k = (double)used / (vis + hid);
                        vis = (long)(vis * k); hid = (long)(hid * k);
                    }
                    segs.Add(Tuple.Create("Sichtbare Dateien", VisibleBytes, Theme.Cyan));
                    segs.Add(Tuple.Create("Versteckt & System", Hidden, Theme.Magenta));
                    segs.Add(Tuple.Create("Nicht erfasst (MFT, Schattenkopien, kein Zugriff)", Unaccounted, Theme.Amber));
                    // Fuer die Balkenbreite skalierte Werte verwenden
                    segs[0] = Tuple.Create(segs[0].Item1, vis, segs[0].Item3);
                    segs[1] = Tuple.Create(segs[1].Item1, hid, segs[1].Item3);
                }
                float x = bar.X;
                foreach (var s in segs)
                {
                    if (total <= 0) break;
                    float w = (float)((double)s.Item2 / total * bar.Width);
                    if (w <= 0) continue;
                    using (SolidBrush b = new SolidBrush(s.Item3)) g.FillRectangle(b, x, bar.Y, w, bar.Height);
                    x += w;
                }
                using (Pen p = new Pen(Theme.Line)) g.DrawRectangle(p, bar);

                // Legende
                float lx = pad; float ly = bar.Bottom + Theme.S(8);
                List<Tuple<string, long, Color>> legend = new List<Tuple<string, long, Color>>();
                if (!HasScan) legend.Add(Tuple.Create("Belegt", used, Color.FromArgb(58, 134, 255)));
                else
                {
                    legend.Add(Tuple.Create("Sichtbar", VisibleBytes, Theme.Cyan));
                    legend.Add(Tuple.Create("Versteckt & System", Hidden, Theme.Magenta));
                    legend.Add(Tuple.Create("Nicht erfasst", Unaccounted, Theme.Amber));
                    if (Cloud > 0) legend.Add(Tuple.Create("Nur in Cloud (0 lokal)", Cloud, Theme.Dim));
                }
                legend.Add(Tuple.Create("Frei", free, Theme.Free));
                int sq = Theme.S(10);
                foreach (var l in legend)
                {
                    using (SolidBrush b = new SolidBrush(l.Item3)) g.FillRectangle(b, lx, ly + Theme.S(3), sq, sq);
                    string t = l.Item1 + ": " + Fmt.Size(l.Item2) + (l.Item1.StartsWith("Nur in Cloud") ? "" : " (" + Fmt.Pct(l.Item2, total) + ")");
                    g.DrawString(t, Font, tb, lx + sq + Theme.S(5), ly);
                    lx += sq + Theme.S(5) + g.MeasureString(t, Font).Width + Theme.S(18);
                }
                if (HasScan && OverCount)
                    g.DrawString("Hinweis: Gescannt > belegt (Hardlinks in WinSxS / NTFS-Kompression) - Balken anteilig skaliert.", Font, db, pad, ly + Theme.S(20));
            }
        }
    }

    // ------------------------------------------------------------------ Treemap
    class TreemapPanel : Control
    {
        public event Action<Node> NodeActivated;
        public event Action<Node> NodeHovered;
        Node root;
        readonly List<KeyValuePair<RectangleF, Node>> hits = new List<KeyValuePair<RectangleF, Node>>();
        Node hover;

        public TreemapPanel()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.UserPaint | ControlStyles.ResizeRedraw, true);
            BackColor = Theme.Bg;
            Font = new Font("Segoe UI", 8.5f);
        }

        public Node Root { get { return root; } set { root = value; hover = null; Invalidate(); } }

        List<Node> Items(Node n)
        {
            List<Node> items = new List<Node>();
            foreach (Node c in n.Children) if (c.Size > 0) items.Add(c);
            if (n.OwnFiles > 0)
            {
                Node b = new Node();
                b.Name = "[Dateien in diesem Ordner]"; b.IsFilesBucket = true; b.Parent = n; b.Size = n.OwnFiles;
                items.Add(b);
            }
            items.Sort((a, b) => b.Size.CompareTo(a.Size));
            if (items.Count > 250) items.RemoveRange(250, items.Count - 250);
            return items;
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            Graphics g = e.Graphics;
            g.Clear(BackColor);
            hits.Clear();
            if (root == null)
            {
                using (SolidBrush b = new SolidBrush(Theme.Dim))
                {
                    StringFormat sf = new StringFormat(); sf.Alignment = StringAlignment.Center; sf.LineAlignment = StringAlignment.Center;
                    g.DrawString("Laufwerk wählen und SCAN starten", new Font("Consolas", 12f), b, ClientRectangle, sf);
                }
                return;
            }
            List<Node> items = Items(root);
            if (items.Count == 0) return;
            RectangleF area = new RectangleF(2, 2, Width - 4, Height - 4);
            List<RectangleF> rects = Squarify(items.Select(i => (double)i.Size).ToList(), area);
            using (StringFormat sf = new StringFormat(StringFormatFlags.NoWrap))
            using (Font bold = new Font("Segoe UI", 8.5f, FontStyle.Bold))
            using (SolidBrush txt = new SolidBrush(Color.White))
            using (SolidBrush txtDim = new SolidBrush(Color.FromArgb(220, 230, 240)))
            {
                sf.Trimming = StringTrimming.EllipsisCharacter;
                for (int i = 0; i < items.Count; i++)
                {
                    RectangleF r = rects[i];
                    if (r.Width < 1 || r.Height < 1) continue;
                    Node n = items[i];
                    Color c = n.IsFilesBucket ? Color.FromArgb(70, 82, 96) : Theme.Palette[i % Theme.Palette.Length];
                    if (n.Denied) c = Color.FromArgb(150, 100, 20);
                    RectangleF inner = new RectangleF(r.X + 1, r.Y + 1, Math.Max(1, r.Width - 2), Math.Max(1, r.Height - 2));
                    using (LinearGradientBrush lb = new LinearGradientBrush(new RectangleF(inner.X, inner.Y, inner.Width + 1, inner.Height + 1),
                        ControlPaint.Light(c, 0.15f), ControlPaint.Dark(c, 0.25f), 45f))
                        g.FillRectangle(lb, inner);
                    if (n.IsHiddenOrSystem)
                        using (HatchBrush hb = new HatchBrush(HatchStyle.WideUpwardDiagonal, Color.FromArgb(150, Theme.Magenta), Color.Transparent))
                            g.FillRectangle(hb, inner);
                    // Anteil versteckter Daten als magenta Leiste unten
                    if (!n.IsFilesBucket && n.Size > 0 && n.HiddenSize > 0 && inner.Height > 8)
                    {
                        float hw = (float)(inner.Width * ((double)n.HiddenSize / n.Size));
                        using (SolidBrush mb = new SolidBrush(Theme.Magenta)) g.FillRectangle(mb, inner.X, inner.Bottom - Theme.S(4), hw, Theme.S(4));
                    }
                    if (n == hover)
                        using (Pen hp = new Pen(Theme.Cyan, 2)) g.DrawRectangle(hp, inner.X, inner.Y, inner.Width - 1, inner.Height - 1);
                    else
                        using (Pen bp = new Pen(Theme.Bg)) g.DrawRectangle(bp, r.X, r.Y, r.Width, r.Height);
                    if (inner.Width > 50 && inner.Height > 20)
                    {
                        RectangleF tr = new RectangleF(inner.X + 4, inner.Y + 3, inner.Width - 8, Font.Height + 2);
                        g.DrawString((n.IsHiddenOrSystem ? "◆ " : "") + n.Name, bold, txt, tr, sf);
                        if (inner.Height > 36)
                        {
                            tr.Y += Font.Height + 1;
                            g.DrawString(Fmt.Size(n.Size) + "  ·  " + Fmt.Pct(n.Size, root.Size), Font, txtDim, tr, sf);
                        }
                    }
                    hits.Add(new KeyValuePair<RectangleF, Node>(r, n));
                }
            }
        }

        // Squarified Treemap (Bruls et al.)
        static List<RectangleF> Squarify(List<double> values, RectangleF rect)
        {
            List<RectangleF> res = new List<RectangleF>();
            double total = values.Sum();
            if (total <= 0) { foreach (double v in values) res.Add(RectangleF.Empty); return res; }
            double scale = rect.Width * rect.Height / total;
            List<double> areas = values.Select(v => v * scale).ToList();
            double x = rect.X, y = rect.Y, w = rect.Width, h = rect.Height;
            int i = 0;
            while (i < areas.Count)
            {
                double side = Math.Min(w, h);
                if (side <= 0) { while (res.Count < areas.Count) res.Add(RectangleF.Empty); break; }
                int start = i; double sum = 0; double worst = double.MaxValue;
                while (i < areas.Count)
                {
                    double ns = sum + areas[i];
                    double mx = areas[start], mn = areas[i]; // absteigend sortiert
                    double nw = Math.Max(side * side * mx / (ns * ns), ns * ns / (side * side * Math.Max(mn, 1e-9)));
                    if (nw > worst && i > start) break;
                    worst = nw; sum = ns; i++;
                }
                if (w >= h)
                {
                    double rw = sum / h; double cy = y;
                    for (int k = start; k < i; k++) { double ih = areas[k] / rw; res.Add(new RectangleF((float)x, (float)cy, (float)rw, (float)ih)); cy += ih; }
                    x += rw; w -= rw;
                }
                else
                {
                    double rh = sum / w; double cx = x;
                    for (int k = start; k < i; k++) { double iw = areas[k] / rh; res.Add(new RectangleF((float)cx, (float)y, (float)iw, (float)rh)); cx += iw; }
                    y += rh; h -= rh;
                }
            }
            return res;
        }

        Node HitTest(Point p)
        {
            foreach (var kv in hits) if (kv.Key.Contains(p)) return kv.Value;
            return null;
        }

        protected override void OnMouseMove(MouseEventArgs e)
        {
            base.OnMouseMove(e);
            Node n = HitTest(e.Location);
            if (n != hover) { hover = n; Invalidate(); if (NodeHovered != null) NodeHovered(n); }
            Cursor = (n != null && !n.IsFilesBucket && n.Children.Count > 0) ? Cursors.Hand : Cursors.Default;
        }
        protected override void OnMouseLeave(EventArgs e)
        {
            base.OnMouseLeave(e);
            if (hover != null) { hover = null; Invalidate(); if (NodeHovered != null) NodeHovered(null); }
        }
        protected override void OnMouseClick(MouseEventArgs e)
        {
            base.OnMouseClick(e);
            if (root == null) return;
            if (e.Button == MouseButtons.Right) { if (root.Parent != null && NodeActivated != null) NodeActivated(root.Parent); return; }
            Node n = HitTest(e.Location);
            if (n != null && !n.IsFilesBucket && n.Children.Count + (n.OwnFiles > 0 ? 1 : 0) > 0 && NodeActivated != null) NodeActivated(n);
        }
    }

    // ------------------------------------------------------------------ Category chart
    class CategoryPanel : Control
    {
        public Scanner Data;
        public CategoryPanel()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.UserPaint | ControlStyles.ResizeRedraw, true);
            BackColor = Theme.Panel;
            Font = new Font("Segoe UI", 9f);
        }
        protected override void OnPaint(PaintEventArgs e)
        {
            Graphics g = e.Graphics;
            g.Clear(BackColor);
            if (Data == null) return;
            long total = Data.Bytes;
            long max = Math.Max(1, Data.CatSize.Max());
            int[] order = Enumerable.Range(0, 8).OrderByDescending(c => Data.CatSize[c]).ToArray();
            int pad = Theme.S(14), rowH = Theme.S(26), labelW = Theme.S(170), valW = Theme.S(230);
            int y = Theme.S(10);
            using (SolidBrush tb = new SolidBrush(Theme.Text))
            using (SolidBrush db = new SolidBrush(Theme.Dim))
            using (SolidBrush track = new SolidBrush(Theme.Panel2))
            {
                foreach (int i in order)
                {
                    g.DrawString(Categories.Names[i], Font, tb, pad, y + Theme.S(3));
                    Rectangle tr = new Rectangle(pad + labelW, y + Theme.S(4), Math.Max(10, Width - pad * 2 - labelW - valW), rowH - Theme.S(10));
                    g.FillRectangle(track, tr);
                    int w = (int)(tr.Width * ((double)Data.CatSize[i] / max));
                    using (SolidBrush cb = new SolidBrush(Categories.Colors[i])) g.FillRectangle(cb, tr.X, tr.Y, w, tr.Height);
                    string v = Fmt.Size(Data.CatSize[i]) + "  " + Fmt.Pct(Data.CatSize[i], total) + "  ·  " + Fmt.Num(Data.CatCount[i]) + " Dateien";
                    g.DrawString(v, Font, db, tr.Right + Theme.S(10), y + Theme.S(3));
                    y += rowH;
                }
            }
        }
    }

    // ------------------------------------------------------------------ ListView helpers
    class ListSorter : System.Collections.IComparer
    {
        public int Col; public bool Desc = true;
        public int Compare(object x, object y)
        {
            ListViewItem a = (ListViewItem)x, b = (ListViewItem)y;
            if (Col >= a.SubItems.Count || Col >= b.SubItems.Count) return 0;
            object ta = a.SubItems[Col].Tag, tb = b.SubItems[Col].Tag;
            int r;
            if (ta is long && tb is long) r = ((long)ta).CompareTo((long)tb);
            else r = string.Compare(a.SubItems[Col].Text, b.SubItems[Col].Text, StringComparison.CurrentCultureIgnoreCase);
            return Desc ? -r : r;
        }
    }

    // ------------------------------------------------------------------ Main form
    partial class MainForm : Form
    {
        ComboBox cbDrive;
        Button btnScan, btnStop, btnAdmin, btnUpdate, btnSettings, btnExport, btnUp;
        DriveBar driveBar;
        Label lblStatus, lblCrumb, lblHover, lblHiddenSum, lblTopInfo;
        Panel content;
        readonly Dictionary<string, Control> pages = new Dictionary<string, Control>();
        readonly List<Button> navButtons = new List<Button>();
        TreeView tree;
        TreemapPanel map;
        CategoryPanel catPanel;
        ListView lvExt, lvHidden, lvTop, lvDenied;
        System.Windows.Forms.Timer timer;
        Scanner scanner;
        Settings settings;
        UpdateInfo pendingUpdate;
        string startDrive, startTab;
        bool suppressTreeSelect;

        public MainForm(string drive, string tab)
        {
            startDrive = drive; startTab = tab;
            settings = Settings.Load();
            Text = "2H4Y // DISKSCOPE  v" + Program.Version + (Program.IsAdmin() ? "   [Administrator]" : "");
            BackColor = Theme.Bg; ForeColor = Theme.Text;
            Font = new Font("Segoe UI", 9f);
            Size = new Size(Theme.S(1320), Theme.S(860));
            MinimumSize = new Size(Theme.S(900), Theme.S(600));
            StartPosition = FormStartPosition.CenterScreen;
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }
            BuildUi();
            LoadDrives();
            timer = new System.Windows.Forms.Timer();
            timer.Interval = 200;
            timer.Tick += OnTick;
        }

        protected override void OnShown(EventArgs e)
        {
            base.OnShown(e);
            if (!string.IsNullOrEmpty(startDrive)) StartScan();
            if (settings.AutoCheckUpdates) CheckUpdates(true);
        }

        // ---------- UI building
        Button MakeBtn(string text, Color accent)
        {
            Button b = new Button();
            b.Text = text; b.FlatStyle = FlatStyle.Flat; b.AutoSize = true;
            b.BackColor = Theme.Panel2; b.ForeColor = accent;
            b.FlatAppearance.BorderColor = accent; b.FlatAppearance.BorderSize = 1;
            b.FlatAppearance.MouseOverBackColor = Color.FromArgb(40, accent);
            b.Font = new Font("Consolas", 9.5f, FontStyle.Bold);
            b.Padding = new Padding(Theme.S(6), Theme.S(2), Theme.S(6), Theme.S(2));
            b.Margin = new Padding(Theme.S(4), Theme.S(8), Theme.S(4), Theme.S(4));
            b.Cursor = Cursors.Hand;
            return b;
        }

        ListView MakeList(params string[] cols)
        {
            ListView lv = new ListView();
            lv.View = View.Details; lv.FullRowSelect = true; lv.HideSelection = false;
            lv.BackColor = Theme.Bg; lv.ForeColor = Theme.Text; lv.BorderStyle = BorderStyle.None;
            lv.Dock = DockStyle.Fill; lv.OwnerDraw = true;
            foreach (string c in cols)
            {
                string[] p = c.Split('|');
                ColumnHeader h = lv.Columns.Add(p[0], Theme.S(int.Parse(p[1])));
                if (p.Length > 2) h.TextAlign = HorizontalAlignment.Right;
            }
            lv.DrawColumnHeader += (s, e) =>
            {
                using (SolidBrush b = new SolidBrush(Theme.Panel2)) e.Graphics.FillRectangle(b, e.Bounds);
                using (Pen p = new Pen(Theme.Line)) e.Graphics.DrawLine(p, e.Bounds.Right - 1, e.Bounds.Y, e.Bounds.Right - 1, e.Bounds.Bottom);
                TextFormatFlags f = TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis | (e.Header.TextAlign == HorizontalAlignment.Right ? TextFormatFlags.Right : TextFormatFlags.Left);
                Rectangle r = e.Bounds; r.Inflate(-Theme.S(5), 0);
                TextRenderer.DrawText(e.Graphics, e.Header.Text, lv.Font, r, Theme.Cyan, f);
            };
            lv.DrawItem += (s, e) => { e.DrawDefault = true; };
            // letzte Spalte fuellt die Breite (kein heller Header-Rest)
            EventHandler fit = (s, e) =>
            {
                if (lv.Columns.Count == 0) return;
                int sum = 0;
                for (int i = 0; i < lv.Columns.Count - 1; i++) sum += lv.Columns[i].Width;
                int w = lv.ClientSize.Width - sum - 2;
                if (w > Theme.S(60)) lv.Columns[lv.Columns.Count - 1].Width = w;
            };
            lv.Resize += fit;
            lv.ColumnWidthChanged += (s, e) => { if (e.ColumnIndex != lv.Columns.Count - 1) fit(s, EventArgs.Empty); };
            lv.DrawSubItem += (s, e) => { e.DrawDefault = true; };
            ListSorter sorter = new ListSorter();
            sorter.Col = cols.Length > 1 ? 1 : 0;
            lv.ColumnClick += (s, e) =>
            {
                if (sorter.Col == e.Column) sorter.Desc = !sorter.Desc; else { sorter.Col = e.Column; sorter.Desc = true; }
                lv.ListViewItemSorter = sorter; lv.Sort();
            };
            lv.ContextMenuStrip = MakeContextMenu(() => lv.SelectedItems.Count > 0 ? lv.SelectedItems[0].Tag as string : null);
            lv.DoubleClick += (s, e) => { if (lv.SelectedItems.Count > 0) ShowInExplorer(lv.SelectedItems[0].Tag as string); };
            return lv;
        }

        ContextMenuStrip MakeContextMenu(Func<string> getPath)
        {
            ContextMenuStrip cm = new ContextMenuStrip();
            cm.Items.Add("Im Explorer zeigen", null, (s, e) => ShowInExplorer(getPath()));
            cm.Items.Add("Pfad kopieren", null, (s, e) => { string p = getPath(); if (p != null) Clipboard.SetText(p); });
            cm.Items.Add("Eigenschaften (Explorer)", null, (s, e) => ShowProperties(getPath()));
            cm.Items.Add(new ToolStripSeparator());
            cm.Items.Add("Sicherung erstellen …", null, (s, e) => { string p = getPath(); if (p != null && p.StartsWith("Schattenkopie")) p = null; ShowBackupDialog(p); });
            return cm;
        }

        static ListViewItem Row(string tagPath, params object[] cells)
        {
            ListViewItem it = new ListViewItem(cells[0].ToString());
            it.SubItems[0].Tag = null;
            for (int i = 1; i < cells.Length; i++)
            {
                object c = cells[i];
                ListViewItem.ListViewSubItem si;
                if (c is long) { si = new ListViewItem.ListViewSubItem(it, Fmt.Size((long)c)); si.Tag = c; }
                else if (c is KeyValuePair<string, long>) { var kv = (KeyValuePair<string, long>)c; si = new ListViewItem.ListViewSubItem(it, kv.Key); si.Tag = kv.Value; }
                else si = new ListViewItem.ListViewSubItem(it, c == null ? "" : c.ToString());
                it.SubItems.Add(si);
            }
            it.Tag = tagPath;
            return it;
        }
        static KeyValuePair<string, long> N(long v) { return new KeyValuePair<string, long>(Fmt.Num(v), v); }
        static KeyValuePair<string, long> P(long part, long total) { return new KeyValuePair<string, long>(Fmt.Pct(part, total), total > 0 ? part * 10000 / total : 0); }

        void BuildUi()
        {
            // Top bar
            FlowLayoutPanel top = new FlowLayoutPanel();
            top.Dock = DockStyle.Top; top.Height = Theme.S(50); top.BackColor = Theme.Panel;
            top.Padding = new Padding(Theme.S(8), 0, Theme.S(8), 0); top.WrapContents = false;
            Label logo = new Label();
            logo.Text = "2H4Y // DISKSCOPE"; logo.AutoSize = true; logo.ForeColor = Theme.Cyan;
            logo.Font = new Font("Consolas", 14f, FontStyle.Bold);
            logo.Margin = new Padding(Theme.S(4), Theme.S(12), Theme.S(16), 0);
            top.Controls.Add(logo);

            cbDrive = new ComboBox();
            cbDrive.DropDownStyle = ComboBoxStyle.DropDownList; cbDrive.Width = Theme.S(330);
            cbDrive.BackColor = Theme.Panel2; cbDrive.ForeColor = Theme.Text; cbDrive.FlatStyle = FlatStyle.Flat;
            cbDrive.Margin = new Padding(Theme.S(4), Theme.S(13), Theme.S(4), 0);
            cbDrive.SelectedIndexChanged += (s, e) => { if (scanner == null || scanner.Done) { driveBar.Drive = SelectedDrive(); driveBar.HasScan = false; driveBar.Invalidate(); } };
            top.Controls.Add(cbDrive);

            btnScan = MakeBtn("▶ SCAN", Theme.Green); btnScan.Click += (s, e) => StartScan(); top.Controls.Add(btnScan);
            btnStop = MakeBtn("■ STOP", Theme.Amber); btnStop.Enabled = false; btnStop.Click += (s, e) => { if (scanner != null && !scanner.Done) scanner.Cancel = true; BackupJob j = runningJob; if (j != null) j.Cancel = true; }; top.Controls.Add(btnStop);
            btnAdmin = MakeBtn("◈ ALS ADMIN", Theme.Magenta);
            btnAdmin.Visible = !Program.IsAdmin();
            btnAdmin.Click += (s, e) => RestartAsAdmin();
            top.Controls.Add(btnAdmin);
            btnExport = MakeBtn("⇩ BERICHT", Theme.Cyan); btnExport.Enabled = false; btnExport.Click += (s, e) => ExportReport(); top.Controls.Add(btnExport);
            btnUpdate = MakeBtn("↻ UPDATE", Theme.Dim); btnUpdate.Click += (s, e) => OnUpdateClick(); top.Controls.Add(btnUpdate);
            btnSettings = MakeBtn("⚙", Theme.Dim); btnSettings.Click += (s, e) => ShowSettings(); top.Controls.Add(btnSettings);

            ToolTip tt = new ToolTip();
            tt.SetToolTip(btnAdmin, "Neustart mit Administratorrechten: erfasst auch System Volume Information,\nfremde Benutzerprofile und geschützte Windows-Ordner.");
            tt.SetToolTip(btnUpdate, "Auf neue Version prüfen (GitHub-Releases). Einstellungen bleiben erhalten.");
            tt.SetToolTip(btnExport, "HTML-Bericht der Speicheraufteilung speichern");

            driveBar = new DriveBar(); driveBar.Dock = DockStyle.Top; driveBar.Height = Theme.S(108);

            // Navigation
            FlowLayoutPanel nav = new FlowLayoutPanel();
            nav.Dock = DockStyle.Top; nav.Height = Theme.S(40); nav.BackColor = Theme.Bg;
            nav.Padding = new Padding(Theme.S(8), 0, 0, 0);

            content = new Panel(); content.Dock = DockStyle.Fill; content.BackColor = Theme.Bg;

            lblStatus = new Label();
            lblStatus.Dock = DockStyle.Bottom; lblStatus.Height = Theme.S(26); lblStatus.BackColor = Theme.Panel;
            lblStatus.ForeColor = Theme.Dim; lblStatus.TextAlign = ContentAlignment.MiddleLeft;
            lblStatus.Padding = new Padding(Theme.S(10), 0, 0, 0); lblStatus.Font = new Font("Consolas", 9f);
            lblStatus.AutoEllipsis = true;
            lblStatus.Text = Program.IsAdmin() ? "Bereit (Administrator - vollständiger Scan möglich)." : "Bereit. Tipp: \"ALS ADMIN\" erfasst auch geschützte System-Ordner.";

            Controls.Add(content);
            Controls.Add(lblStatus);
            Controls.Add(nav);
            Controls.Add(driveBar);
            Controls.Add(top);

            // --- Page: Uebersicht
            SplitContainer split = new SplitContainer();
            split.Dock = DockStyle.Fill; split.BackColor = Theme.Line; split.SplitterWidth = Theme.S(4);
            split.Panel1.BackColor = Theme.Bg; split.Panel2.BackColor = Theme.Bg;
            tree = new TreeView();
            tree.Dock = DockStyle.Fill; tree.BackColor = Theme.Bg; tree.ForeColor = Theme.Text; tree.BorderStyle = BorderStyle.None;
            tree.LineColor = Theme.Line; tree.HideSelection = false; tree.Font = new Font("Segoe UI", 9f); tree.ItemHeight = Theme.S(22);
            tree.BeforeExpand += (s, e) => Populate(e.Node);
            tree.AfterSelect += (s, e) => { if (suppressTreeSelect) return; Node n = e.Node.Tag as Node; if (n != null && !n.IsFilesBucket) SetMapRoot(n, false); };
            tree.NodeMouseClick += (s, e) => { if (e.Button == MouseButtons.Right) tree.SelectedNode = e.Node; };
            tree.ContextMenuStrip = MakeContextMenu(() => { Node n = tree.SelectedNode == null ? null : tree.SelectedNode.Tag as Node; return n == null ? null : n.FullPath; });
            split.Panel1.Controls.Add(tree);

            Panel mapHead = new Panel(); mapHead.Dock = DockStyle.Top; mapHead.Height = Theme.S(34); mapHead.BackColor = Theme.Panel;
            btnUp = MakeBtn("↑ HOCH", Theme.Cyan); btnUp.Margin = new Padding(0); btnUp.Location = new Point(Theme.S(6), Theme.S(4));
            btnUp.Click += (s, e) => { if (map.Root != null && map.Root.Parent != null) SetMapRoot(map.Root.Parent, true); };
            lblCrumb = new Label(); lblCrumb.AutoSize = false; lblCrumb.ForeColor = Theme.Text; lblCrumb.Font = new Font("Consolas", 9.5f);
            lblCrumb.Location = new Point(Theme.S(90), Theme.S(9)); lblCrumb.Height = Theme.S(20); lblCrumb.AutoEllipsis = true;
            lblCrumb.Anchor = AnchorStyles.Left | AnchorStyles.Right | AnchorStyles.Top;
            mapHead.Controls.Add(btnUp); mapHead.Controls.Add(lblCrumb);
            mapHead.Resize += (s, e) => { lblCrumb.Width = Math.Max(10, mapHead.Width - lblCrumb.Left - Theme.S(8)); };
            lblHover = new Label(); lblHover.Dock = DockStyle.Bottom; lblHover.Height = Theme.S(24); lblHover.BackColor = Theme.Panel;
            lblHover.ForeColor = Theme.Dim; lblHover.TextAlign = ContentAlignment.MiddleLeft; lblHover.Padding = new Padding(Theme.S(8), 0, 0, 0);
            lblHover.AutoEllipsis = true;
            lblHover.Text = "Klick = hineinzoomen · Rechtsklick = Ebene hoch · Schraffiert = versteckt/System · Magenta-Leiste = versteckter Anteil";
            map = new TreemapPanel(); map.Dock = DockStyle.Fill;
            map.NodeActivated += n => SetMapRoot(n, true);
            map.NodeHovered += n =>
            {
                if (n == null) { lblHover.Text = "Klick = hineinzoomen · Rechtsklick = Ebene hoch · Schraffiert = versteckt/System · Magenta-Leiste = versteckter Anteil"; return; }
                lblHover.Text = n.FullPath + "   ·   " + Fmt.Size(n.Size) +
                    (n.IsFilesBucket ? "" : "   ·   " + Fmt.Num(n.FileCount) + " Dateien   ·   versteckt: " + Fmt.Size(n.HiddenSize)) +
                    (n.IsHiddenOrSystem ? "   [" + (n.Hidden ? "VERSTECKT" : "") + (n.Hidden && n.SystemAttr ? "+" : "") + (n.SystemAttr ? "SYSTEM" : "") + "]" : "") +
                    (n.Denied ? "   [KEIN ZUGRIFF]" : "");
            };
            map.ContextMenuStrip = null;
            split.Panel2.Controls.Add(map); split.Panel2.Controls.Add(lblHover); split.Panel2.Controls.Add(mapHead);
            AddPage(nav, "Uebersicht", "▦ ÜBERSICHT", split);
            Load += (s, e) => { try { split.SplitterDistance = Theme.S(420); } catch { } };

            // --- Page: Kategorien
            Panel catPage = new Panel(); catPage.Dock = DockStyle.Fill;
            catPanel = new CategoryPanel(); catPanel.Dock = DockStyle.Top; catPanel.Height = Theme.S(230);
            lvExt = MakeList("Dateityp|140", "Größe|110|r", "Anteil|80|r", "Dateien|100|r", "Kategorie|180");
            catPage.Controls.Add(lvExt); catPage.Controls.Add(catPanel);
            AddPage(nav, "Kategorien", "▤ DATEITYPEN", catPage);

            // --- Page: Versteckt
            Panel hidPage = new Panel(); hidPage.Dock = DockStyle.Fill;
            lblHiddenSum = new Label(); lblHiddenSum.Dock = DockStyle.Top; lblHiddenSum.Height = Theme.S(54); lblHiddenSum.BackColor = Theme.Panel;
            lblHiddenSum.ForeColor = Theme.Magenta; lblHiddenSum.Font = new Font("Consolas", 10f); lblHiddenSum.Padding = new Padding(Theme.S(12), Theme.S(6), 0, 0);
            lblHiddenSum.Text = "Noch kein Scan."; lblHiddenSum.UseMnemonic = false;
            lvHidden = MakeList("Pfad|560", "Größe|110|r", "Anteil|80|r", "Typ|70", "Attribute|110", "Dateien|90|r");
            hidPage.Controls.Add(lvHidden); hidPage.Controls.Add(lblHiddenSum);
            AddPage(nav, "Versteckt", "◆ VERSTECKT && SYSTEM", hidPage);

            // --- Page: Backups (Backup.cs)
            BuildBackupPage(nav);

            // --- Page: Größte Dateien
            Panel topPage = new Panel(); topPage.Dock = DockStyle.Fill;
            lblTopInfo = new Label(); lblTopInfo.Dock = DockStyle.Top; lblTopInfo.Height = Theme.S(30); lblTopInfo.BackColor = Theme.Panel;
            lblTopInfo.ForeColor = Theme.Text; lblTopInfo.Padding = new Padding(Theme.S(12), Theme.S(7), 0, 0);
            lblTopInfo.Text = "Die 300 größten Dateien des Laufwerks (versteckte in Magenta). Doppelklick = im Explorer zeigen.";
            lvTop = MakeList("Datei|330", "Größe|110|r", "Ordner|520", "Attribute|100");
            topPage.Controls.Add(lvTop); topPage.Controls.Add(lblTopInfo);
            AddPage(nav, "Top", "▲ GRÖSSTE DATEIEN", topPage);

            // --- Page: Kein Zugriff
            lvDenied = MakeList("Ordner ohne Lesezugriff (nicht mitgezählt)|800");
            AddPage(nav, "Denied", "⚠ KEIN ZUGRIFF", lvDenied);

            ShowPage("Uebersicht");
        }

        void AddPage(FlowLayoutPanel nav, string key, string title, Control page)
        {
            page.Dock = DockStyle.Fill; page.Visible = false;
            content.Controls.Add(page);
            pages[key] = page;
            Button b = new Button();
            b.Text = title; b.Tag = key; b.FlatStyle = FlatStyle.Flat; b.AutoSize = true;
            b.FlatAppearance.BorderSize = 0; b.BackColor = Theme.Bg; b.ForeColor = Theme.Dim;
            b.FlatAppearance.MouseOverBackColor = Theme.Panel2;
            b.Font = new Font("Consolas", 9.5f, FontStyle.Bold);
            b.Margin = new Padding(0, Theme.S(6), Theme.S(4), 0); b.Padding = new Padding(Theme.S(8), Theme.S(2), Theme.S(8), Theme.S(2));
            b.Cursor = Cursors.Hand;
            b.Click += (s, e) => ShowPage(key);
            nav.Controls.Add(b);
            navButtons.Add(b);
        }

        void ShowPage(string key)
        {
            foreach (var kv in pages) kv.Value.Visible = kv.Key == key;
            foreach (Button b in navButtons)
            {
                bool on = (string)b.Tag == key;
                b.ForeColor = on ? Theme.Cyan : Theme.Dim;
                b.BackColor = on ? Theme.Panel2 : Theme.Bg;
            }
        }

        // ---------- Drives
        class DriveItem
        {
            public DriveInfo D;
            public override string ToString()
            {
                try
                {
                    string l = D.VolumeLabel;
                    return D.Name + (l.Length > 0 ? "  [" + l + "]" : "") + "   " + Fmt.Size(D.TotalFreeSpace) + " frei von " + Fmt.Size(D.TotalSize);
                }
                catch { return D.Name; }
            }
        }

        void LoadDrives()
        {
            cbDrive.Items.Clear();
            foreach (DriveInfo d in DriveInfo.GetDrives())
            {
                try
                {
                    if (!d.IsReady) continue;
                    if (d.DriveType != DriveType.Fixed && d.DriveType != DriveType.Removable) continue;
                    DriveItem it = new DriveItem(); it.D = d;
                    cbDrive.Items.Add(it);
                }
                catch { }
            }
            string want = !string.IsNullOrEmpty(startDrive) ? startDrive : settings.LastDrive;
            int sel = 0;
            for (int i = 0; i < cbDrive.Items.Count; i++)
                if (!string.IsNullOrEmpty(want) && ((DriveItem)cbDrive.Items[i]).D.Name.StartsWith(want.Substring(0, 1), StringComparison.OrdinalIgnoreCase)) sel = i;
            if (cbDrive.Items.Count > 0) cbDrive.SelectedIndex = sel;
            driveBar.Drive = SelectedDrive();
        }

        DriveInfo SelectedDrive() { DriveItem it = cbDrive.SelectedItem as DriveItem; return it == null ? null : it.D; }

        // ---------- Scan
        void StartScan()
        {
            DriveInfo d = SelectedDrive();
            if (d == null) return;
            if (scanner != null && !scanner.Done) return;
            settings.LastDrive = d.Name.Substring(0, 1); settings.Save();
            BackupRules.Configure(settings.ExtraBackupExt, settings.ExtraBackupDirs);
            shadowItems = new List<BackupItem>(); shadowInfo = "";
            scanner = new Scanner(d.Name);
            tree.Nodes.Clear(); map.Root = null; lvExt.Items.Clear(); lvHidden.Items.Clear(); lvTop.Items.Clear(); lvDenied.Items.Clear();
            catPanel.Data = null; catPanel.Invalidate();
            driveBar.Drive = d; driveBar.HasScan = false; driveBar.Invalidate();
            btnScan.Enabled = false; btnStop.Enabled = true; cbDrive.Enabled = false; btnExport.Enabled = false;
            scanner.Start();
            timer.Start();
        }

        void OnTick(object sender, EventArgs e)
        {
            if (scanner == null) return;
            string cur = scanner.Current ?? "";
            lblStatus.ForeColor = Theme.Cyan;
            lblStatus.Text = "SCAN ▸ " + Fmt.Num(scanner.Files) + " Dateien · " + Fmt.Num(scanner.Dirs) + " Ordner · " + Fmt.Size(scanner.Bytes) + "   │  " + cur;
            if (scanner.Done) { timer.Stop(); OnScanDone(); }
        }

        void OnScanDone()
        {
            PopulateResults();
            FillBackups();
            if (Program.IsAdmin() && NativeFs.IsWindows) LoadShadows(false);
            if (startTab == "backup") { ShowPage("Backup"); startTab = null; }
        }

        void PopulateResults()
        {
            Scanner s = scanner;
            Node root = s.Root;
            btnScan.Enabled = true; btnStop.Enabled = false; cbDrive.Enabled = true; btnExport.Enabled = true;
            DriveInfo d = driveBar.Drive;
            long total = 0, free = 0;
            try { total = d.TotalSize; free = d.TotalFreeSpace; } catch { }
            long used = total - free;

            driveBar.HasScan = true;
            driveBar.Hidden = root.HiddenSize;
            driveBar.VisibleBytes = root.Size - root.HiddenSize;
            driveBar.Cloud = s.CloudBytes;
            driveBar.OverCount = root.Size > used;
            driveBar.Unaccounted = Math.Max(0, used - root.Size);
            driveBar.Invalidate();

            // Baum
            tree.BeginUpdate();
            tree.Nodes.Clear();
            TreeNode tn = MakeTreeNode(root, root.Size);
            tree.Nodes.Add(tn);
            Populate(tn);
            tn.Expand();
            tree.EndUpdate();
            SetMapRoot(root, false);

            // Kategorien
            catPanel.Data = s; catPanel.Invalidate();
            lvExt.BeginUpdate(); lvExt.Items.Clear();
            foreach (var kv in s.ExtStats.OrderByDescending(k => k.Value[0]).Take(400))
            {
                string ext = kv.Key;
                lvExt.Items.Add(Row(null, ext, kv.Value[0], P(kv.Value[0], s.Bytes), N(kv.Value[1]), Categories.Names[Categories.Of(ext)]));
            }
            lvExt.EndUpdate();

            // Versteckt
            lvHidden.BeginUpdate(); lvHidden.Items.Clear();
            List<ListViewItem> hidRows = new List<ListViewItem>();
            foreach (Node n in s.HiddenDirs())
            {
                if (n.Size == 0 && n.FileCount == 0 && !n.Denied) continue;
                ListViewItem it = Row(n.FullPath, n.FullPath, n.Size, P(n.Size, root.Size), "Ordner", AttrText(n.Hidden, n.SystemAttr) + (n.Denied ? " ⚠" : ""), N(n.FileCount));
                it.ForeColor = Theme.Magenta;
                hidRows.Add(it);
            }
            foreach (FileEntry f in s.HiddenFiles)
            {
                ListViewItem it = Row(f.Path, f.Path, f.Size, P(f.Size, root.Size), "Datei", AttrText((f.Attr & 2) != 0, (f.Attr & 4) != 0), N(1));
                it.ForeColor = Color.FromArgb(255, 140, 230);
                hidRows.Add(it);
            }
            hidRows.Sort((a, b) => ((long)b.SubItems[1].Tag).CompareTo((long)a.SubItems[1].Tag));
            lvHidden.Items.AddRange(hidRows.ToArray());
            lvHidden.EndUpdate();
            lblHiddenSum.Text = "Versteckt & System gesamt: " + Fmt.Size(root.HiddenSize) + "  (" + Fmt.Pct(root.HiddenSize, root.Size) + " der gescannten Daten)\n" +
                "Nicht erfasst: " + Fmt.Size(driveBar.Unaccounted) + "  ·  Junctions/Links übersprungen: " + Fmt.Num(s.ReparseCount) +
                "  ·  Nur-Cloud-Dateien: " + Fmt.Num(s.CloudCount) + " (" + Fmt.Size(s.CloudBytes) + ")";

            // Größte Dateien
            lvTop.BeginUpdate(); lvTop.Items.Clear();
            foreach (FileEntry f in s.TopFiles)
            {
                bool h = (f.Attr & 6) != 0;
                ListViewItem it = Row(f.Path, Path.GetFileName(f.Path), f.Size, Path.GetDirectoryName(f.Path) ?? "", AttrText((f.Attr & 2) != 0, (f.Attr & 4) != 0));
                if (h) it.ForeColor = Theme.Magenta;
                lvTop.Items.Add(it);
            }
            lvTop.EndUpdate();

            // Kein Zugriff
            lvDenied.BeginUpdate(); lvDenied.Items.Clear();
            foreach (string p in s.DeniedPaths) { ListViewItem it = Row(p, p); it.ForeColor = Theme.Amber; lvDenied.Items.Add(it); }
            lvDenied.EndUpdate();

            lblStatus.ForeColor = s.Cancel ? Theme.Amber : Theme.Green;
            lblStatus.Text = (s.Cancel ? "ABGEBROCHEN (Teilergebnis) ▸ " : (s.Error != null ? "FEHLER: " + s.Error + " ▸ " : "FERTIG ▸ ")) +
                Fmt.Num(s.Files) + " Dateien · " + Fmt.Num(s.Dirs) + " Ordner · " + Fmt.Size(root.Size) + " in " + s.Elapsed.TotalSeconds.ToString("0.0") + " s" +
                " · versteckt: " + Fmt.Size(root.HiddenSize) + " · kein Zugriff: " + Fmt.Num(s.DeniedCount) + " Ordner" +
                (s.DeniedCount > 0 && !Program.IsAdmin() ? "  →  ALS ADMIN für vollständige Erfassung" : "");
        }

        static string AttrText(bool h, bool s)
        {
            if (h && s) return "Versteckt+System";
            if (h) return "Versteckt";
            if (s) return "System";
            return "";
        }

        TreeNode MakeTreeNode(Node n, long parentSize)
        {
            string txt;
            if (n.IsFilesBucket) txt = "[Dateien]   " + Fmt.Size(n.Size) + "   " + Fmt.Pct(n.Size, parentSize);
            else txt = (n.Parent == null ? n.FullPath : n.Name) + "   " + Fmt.Size(n.Size) + "   " + Fmt.Pct(n.Size, parentSize) +
                (n.IsHiddenOrSystem ? "   ◆" + (n.Hidden ? "versteckt" : "system") : "") + (n.Denied ? "   ⚠ kein Zugriff" : "");
            TreeNode tn = new TreeNode(txt);
            tn.Tag = n;
            if (n.Denied) tn.ForeColor = Theme.Amber;
            else if (n.IsHiddenOrSystem) tn.ForeColor = Theme.Magenta;
            else if (n.IsFilesBucket) tn.ForeColor = Theme.Dim;
            if (!n.IsFilesBucket && (n.Children.Count > 0 || n.OwnFiles > 0)) tn.Nodes.Add(new TreeNode("...")); // Platzhalter für Lazy-Load
            return tn;
        }

        void Populate(TreeNode tn)
        {
            Node n = tn.Tag as Node;
            if (n == null || n.IsFilesBucket) return;
            if (tn.Nodes.Count != 1 || tn.Nodes[0].Tag != null) return;
            tree.BeginUpdate();
            tn.Nodes.Clear();
            List<Node> items = new List<Node>(n.Children);
            if (n.OwnFiles > 0)
            {
                Node b = new Node(); b.Name = "[Dateien]"; b.IsFilesBucket = true; b.Parent = n; b.Size = n.OwnFiles; b.FileCount = 0;
                items.Add(b);
            }
            items.Sort((a, c) => c.Size.CompareTo(a.Size));
            int shown = 0; long rest = 0; int restCount = 0;
            foreach (Node c in items)
            {
                if (shown < 400) { tn.Nodes.Add(MakeTreeNode(c, n.Size)); shown++; }
                else { rest += c.Size; restCount++; }
            }
            if (restCount > 0) { TreeNode r = new TreeNode("+" + restCount + " weitere   " + Fmt.Size(rest)); r.ForeColor = Theme.Dim; r.Tag = "rest"; tn.Nodes.Add(r); }
            tree.EndUpdate();
        }

        void SetMapRoot(Node n, bool syncTree)
        {
            map.Root = n;
            List<string> parts = new List<string>();
            for (Node p = n; p != null; p = p.Parent) parts.Insert(0, p.Parent == null ? p.FullPath.TrimEnd('\\') : p.Name);
            lblCrumb.Text = string.Join(" › ", parts) + "     " + Fmt.Size(n.Size) + "  ·  " + Fmt.Num(n.FileCount) + " Dateien  ·  versteckt " + Fmt.Size(n.HiddenSize);
            btnUp.Enabled = n.Parent != null;
            if (syncTree) SelectInTree(n);
        }

        void SelectInTree(Node n)
        {
            List<Node> chain = new List<Node>();
            for (Node p = n; p != null; p = p.Parent) chain.Insert(0, p);
            if (tree.Nodes.Count == 0) return;
            TreeNode cur = tree.Nodes[0];
            for (int i = 1; i < chain.Count && cur != null; i++)
            {
                Populate(cur); cur.Expand();
                TreeNode next = null;
                foreach (TreeNode c in cur.Nodes) if (c.Tag == chain[i]) { next = c; break; }
                cur = next;
            }
            if (cur != null) { suppressTreeSelect = true; tree.SelectedNode = cur; cur.EnsureVisible(); suppressTreeSelect = false; }
        }

        // ---------- Explorer helpers
        static void ShowInExplorer(string path)
        {
            if (string.IsNullOrEmpty(path)) return;
            try
            {
                if (path.Length <= 3 || Directory.Exists(path) && !File.Exists(path)) Process.Start("explorer.exe", "\"" + path + "\"");
                else Process.Start("explorer.exe", "/select,\"" + path + "\"");
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Explorer", MessageBoxButtons.OK, MessageBoxIcon.Warning); }
        }

        [DllImport("shell32.dll", CharSet = CharSet.Unicode)]
        static extern bool SHObjectProperties(IntPtr hwnd, uint type, string name, string page);
        void ShowProperties(string path)
        {
            if (string.IsNullOrEmpty(path)) return;
            try { SHObjectProperties(Handle, 2 /*SHOP_FILEPATH*/, path, null); } catch { }
        }

        void RestartAsAdmin(string tab = null)
        {
            DriveInfo d = SelectedDrive();
            try
            {
                ProcessStartInfo psi = new ProcessStartInfo(Application.ExecutablePath, (d != null ? d.Name.Substring(0, 1) : "C") + (tab != null ? " " + tab : ""));
                psi.Verb = "runas"; psi.UseShellExecute = true;
                Process.Start(psi);
                Close();
            }
            catch (System.ComponentModel.Win32Exception) { /* UAC abgelehnt */ }
        }

        // ---------- Update
        void CheckUpdates(bool silent)
        {
            btnUpdate.Enabled = false;
            if (!silent) btnUpdate.Text = "↻ PRÜFE...";
            ThreadPool.QueueUserWorkItem(_ =>
            {
                UpdateInfo u = null; string err = null;
                try { u = Updater.Fetch(settings.UpdateRepo); } catch (Exception ex) { err = ex.Message; }
                try
                {
                    BeginInvoke((Action)(() =>
                    {
                        btnUpdate.Enabled = true;
                        if (u != null && Updater.IsNewer(u))
                        {
                            pendingUpdate = u;
                            btnUpdate.Text = "⬆ UPDATE v" + u.Version;
                            btnUpdate.ForeColor = Theme.Green; btnUpdate.FlatAppearance.BorderColor = Theme.Green;
                            if (!silent || settings.SkipVersion != u.Version.ToString()) lblStatus.Text = "Neue Version verfügbar: v" + u.Version + "  (installiert: v" + Program.Version + ")  →  UPDATE klicken";
                            if (!silent) OnUpdateClick();
                        }
                        else
                        {
                            btnUpdate.Text = "↻ UPDATE";
                            if (!silent)
                            {
                                if (err != null) MessageBox.Show("Update-Prüfung fehlgeschlagen:\n" + err + "\n\nQuelle: github.com/" + settings.UpdateRepo + "\n(änderbar unter ⚙ Einstellungen)", "Update", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                                else MessageBox.Show("Du hast die aktuelle Version (v" + Program.Version + ").", "Update", MessageBoxButtons.OK, MessageBoxIcon.Information);
                            }
                        }
                    }));
                }
                catch { }
            });
        }

        void OnUpdateClick()
        {
            if (pendingUpdate == null) { CheckUpdates(false); return; }
            UpdateInfo u = pendingUpdate;
            string msg = "Neue Version v" + u.Version + " ist verfügbar (installiert: v" + Program.Version + ").\n\n" +
                (string.IsNullOrEmpty(u.Notes) ? "" : (u.Notes.Length > 600 ? u.Notes.Substring(0, 600) + "..." : u.Notes) + "\n\n") +
                (u.ExeUrl == null ? "Das Release enthält keine .exe - Release-Seite öffnen?" : "Jetzt herunterladen und installieren? Das Programm startet danach neu,\ndeine Einstellungen bleiben erhalten.");
            DialogResult r = MessageBox.Show(msg, "Update verfügbar", MessageBoxButtons.YesNo, MessageBoxIcon.Question);
            if (r != DialogResult.Yes) { settings.SkipVersion = u.Version.ToString(); settings.Save(); return; }
            if (u.ExeUrl == null) { Process.Start("https://github.com/" + settings.UpdateRepo + "/releases/tag/" + u.Tag); return; }
            try
            {
                Cursor = Cursors.WaitCursor;
                Updater.Apply(u);
                Application.Exit();
            }
            catch (Exception ex)
            {
                Cursor = Cursors.Default;
                MessageBox.Show("Update fehlgeschlagen:\n" + ex.Message + "\n\nTipp: Liegt die EXE in einem geschützten Ordner (z. B. Programme), einmal als Admin starten.", "Update", MessageBoxButtons.OK, MessageBoxIcon.Error);
            }
        }

        void ShowSettings()
        {
            Form f = new Form();
            f.Text = "Einstellungen"; f.FormBorderStyle = FormBorderStyle.FixedDialog; f.MaximizeBox = false; f.MinimizeBox = false;
            f.StartPosition = FormStartPosition.CenterParent; f.BackColor = Theme.Panel; f.ForeColor = Theme.Text; f.Font = Font;
            f.ClientSize = new Size(Theme.S(480), Theme.S(390));
            int x = Theme.S(14), w = Theme.S(450);
            Label l1 = new Label(); l1.Text = "Update-Quelle (GitHub \"benutzer/repo\"):"; l1.AutoSize = true; l1.Location = new Point(x, Theme.S(14));
            TextBox tb = DlgBox(settings.UpdateRepo, x, Theme.S(36), w);
            CheckBox cb = new CheckBox(); cb.Text = "Beim Start automatisch nach Updates suchen"; cb.Checked = settings.AutoCheckUpdates;
            cb.AutoSize = true; cb.Location = new Point(x, Theme.S(68));
            Label l3 = new Label(); l3.Text = "Backup-Ziel f\u00FCr neue Sicherungen (leer = automatisch):"; l3.AutoSize = true; l3.Location = new Point(x, Theme.S(104));
            TextBox tTarget = DlgBox(settings.BackupTarget, x, Theme.S(126), w);
            Label l4 = new Label(); l4.Text = "Zus\u00E4tzliche Backup-Endungen (z. B. .sav, .bak3, .dump):"; l4.AutoSize = true; l4.Location = new Point(x, Theme.S(162));
            TextBox tExt = DlgBox(settings.ExtraBackupExt, x, Theme.S(184), w);
            Label l5 = new Label(); l5.Text = "Zus\u00E4tzliche Backup-Ordnernamen (Komma-getrennt, z. B. Archiv, Alt):"; l5.AutoSize = true; l5.Location = new Point(x, Theme.S(220));
            TextBox tDirs = DlgBox(settings.ExtraBackupDirs, x, Theme.S(242), w);
            Label l2 = new Label(); l2.Text = "Version v" + Program.Version + "  \u00B7  Einstellungen: " + Settings.Dir + "\nMuster gelten ab dem n\u00E4chsten Scan."; l2.ForeColor = Theme.Dim;
            l2.AutoSize = false; l2.AutoEllipsis = true; l2.Location = new Point(x, Theme.S(278)); l2.Size = new Size(w, Theme.S(40));
            Button ok = MakeBtn("SPEICHERN", Theme.Green); ok.Location = new Point(Theme.S(270), Theme.S(340)); ok.Margin = new Padding(0); ok.DialogResult = DialogResult.OK;
            Button cancel = MakeBtn("ABBRECHEN", Theme.Dim); cancel.Location = new Point(Theme.S(372), Theme.S(340)); cancel.Margin = new Padding(0); cancel.DialogResult = DialogResult.Cancel;
            f.Controls.AddRange(new Control[] { l1, tb, cb, l3, tTarget, l4, tExt, l5, tDirs, l2, ok, cancel });
            f.AcceptButton = ok; f.CancelButton = cancel;
            if (f.ShowDialog(this) == DialogResult.OK)
            {
                string repo = tb.Text.Trim().Trim('/');
                if (Regex.IsMatch(repo, "^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")) settings.UpdateRepo = repo;
                settings.AutoCheckUpdates = cb.Checked;
                settings.BackupTarget = tTarget.Text.Trim();
                settings.ExtraBackupExt = tExt.Text.Trim();
                settings.ExtraBackupDirs = tDirs.Text.Trim();
                settings.Save();
            }
        }

        // ---------- Report
        void ExportReport()
        {
            if (scanner == null || !scanner.Done) return;
            SaveFileDialog sfd = new SaveFileDialog();
            sfd.Filter = "HTML-Bericht (*.html)|*.html";
            sfd.FileName = "DiskScope_" + scanner.Root.Name.Substring(0, 1) + "_" + DateTime.Now.ToString("yyyy-MM-dd_HHmm") + ".html";
            if (sfd.ShowDialog(this) != DialogResult.OK) return;
            try
            {
                File.WriteAllText(sfd.FileName, BuildHtml(), Encoding.UTF8);
                Process.Start(sfd.FileName);
            }
            catch (Exception ex) { MessageBox.Show(ex.Message, "Bericht", MessageBoxButtons.OK, MessageBoxIcon.Error); }
        }

        static string H(string s) { return System.Net.WebUtility.HtmlEncode(s ?? ""); }

        string BuildHtml()
        {
            Scanner s = scanner; Node root = s.Root; DriveInfo d = driveBar.Drive;
            long total = 0, free = 0; try { total = d.TotalSize; free = d.TotalFreeSpace; } catch { }
            StringBuilder sb = new StringBuilder();
            sb.Append("<!DOCTYPE html><html lang=\"de\"><head><meta charset=\"utf-8\"><title>DiskScope ").Append(H(root.Name)).Append("</title><style>");
            sb.Append("body{background:#0a0d12;color:#d7e1ea;font:14px Segoe UI,sans-serif;margin:24px}h1{color:#00e5ff;font-family:Consolas,monospace}h2{color:#00e5ff;border-bottom:1px solid #283444;padding-bottom:4px;margin-top:28px}");
            sb.Append("table{border-collapse:collapse;width:100%}td,th{padding:4px 8px;border-bottom:1px solid #1a222e;text-align:left}th{color:#7a8896}td.r{text-align:right;font-family:Consolas,monospace}.h{color:#ff2bd6}");
            sb.Append(".bar{display:flex;height:22px;border:1px solid #283444;margin:8px 0}.bar div{height:100%}.lg span{display:inline-block;margin-right:18px}.lg i{display:inline-block;width:10px;height:10px;margin-right:6px}");
            sb.Append("</style></head><body>");
            sb.Append("<h1>2H4Y // DISKSCOPE &mdash; ").Append(H(root.Name)).Append("</h1>");
            sb.Append("<p>Erstellt ").Append(DateTime.Now.ToString("dd.MM.yyyy HH:mm")).Append(" &middot; v").Append(Program.Version).Append(Program.IsAdmin() ? " &middot; Administrator" : " &middot; ohne Adminrechte").Append("</p>");
            long used = total - free;
            var segs = new[] {
                Tuple.Create("Sichtbar", driveBar.VisibleBytes, "#00e5ff"), Tuple.Create("Versteckt &amp; System", driveBar.Hidden, "#ff2bd6"),
                Tuple.Create("Nicht erfasst", driveBar.Unaccounted, "#ffb020"), Tuple.Create("Frei", free, "#2c3642") };
            double scanned = driveBar.VisibleBytes + driveBar.Hidden; double k = scanned > used && scanned > 0 ? used / scanned : 1;
            sb.Append("<div class=\"bar\">");
            for (int i = 0; i < segs.Length; i++)
            {
                double v = i < 2 ? segs[i].Item2 * k : segs[i].Item2;
                sb.Append("<div style=\"width:").Append((total > 0 ? 100.0 * v / total : 0).ToString("0.00", System.Globalization.CultureInfo.InvariantCulture)).Append("%;background:").Append(segs[i].Item3).Append("\"></div>");
            }
            sb.Append("</div><div class=\"lg\">");
            foreach (var sg in segs) sb.Append("<span><i style=\"background:").Append(sg.Item3).Append("\"></i>").Append(sg.Item1).Append(": ").Append(Fmt.Size(sg.Item2)).Append(" (").Append(Fmt.Pct(sg.Item2, total)).Append(")</span>");
            sb.Append("</div><p>Gesamt ").Append(Fmt.Size(total)).Append(" &middot; ").Append(Fmt.Num(s.Files)).Append(" Dateien &middot; ").Append(Fmt.Num(s.Dirs)).Append(" Ordner &middot; kein Zugriff: ").Append(Fmt.Num(s.DeniedCount)).Append(" Ordner</p>");

            sb.Append("<h2>Dateitypen</h2><table><tr><th>Kategorie</th><th class=r>Gr&ouml;&szlig;e</th><th class=r>Anteil</th><th class=r>Dateien</th></tr>");
            foreach (int i in Enumerable.Range(0, 8).OrderByDescending(c => s.CatSize[c]))
                sb.Append("<tr><td>").Append(H(Categories.Names[i])).Append("</td><td class=r>").Append(Fmt.Size(s.CatSize[i])).Append("</td><td class=r>").Append(Fmt.Pct(s.CatSize[i], s.Bytes)).Append("</td><td class=r>").Append(Fmt.Num(s.CatCount[i])).Append("</td></tr>");
            sb.Append("</table>");

            sb.Append("<h2>Gr&ouml;&szlig;te Ordner (2 Ebenen)</h2><table><tr><th>Ordner</th><th class=r>Gr&ouml;&szlig;e</th><th class=r>Anteil</th><th class=r>davon versteckt</th></tr>");
            List<Node> lvl = new List<Node>();
            foreach (Node c in root.Children) { lvl.Add(c); lvl.AddRange(c.Children); }
            foreach (Node n in lvl.OrderByDescending(n => n.Size).Take(40))
                sb.Append("<tr").Append(n.IsHiddenOrSystem ? " class=h" : "").Append("><td>").Append(H(n.FullPath)).Append("</td><td class=r>").Append(Fmt.Size(n.Size)).Append("</td><td class=r>").Append(Fmt.Pct(n.Size, root.Size)).Append("</td><td class=r>").Append(Fmt.Size(n.HiddenSize)).Append("</td></tr>");
            sb.Append("</table>");

            sb.Append("<h2 class=h>Versteckt &amp; System (").Append(Fmt.Size(root.HiddenSize)).Append(")</h2><table><tr><th>Pfad</th><th>Typ</th><th class=r>Gr&ouml;&szlig;e</th></tr>");
            var hid = s.HiddenDirs().Select(n => Tuple.Create(n.FullPath, "Ordner", n.Size)).Concat(s.HiddenFiles.Select(f => Tuple.Create(f.Path, "Datei", f.Size)))
                .OrderByDescending(t => t.Item3).Take(60);
            foreach (var t in hid) sb.Append("<tr class=h><td>").Append(H(t.Item1)).Append("</td><td>").Append(t.Item2).Append("</td><td class=r>").Append(Fmt.Size(t.Item3)).Append("</td></tr>");
            sb.Append("</table>");

            List<BackupItem> bks = s.Backups.Where(b => !b.Deleted).OrderByDescending(b => b.Size).ToList();
            sb.Append("<h2>Backups (").Append(Fmt.Size(bks.Sum(b => b.Size))).Append(" in ").Append(bks.Count).Append(" Eintr&auml;gen)</h2><table><tr><th>Pfad</th><th>Typ</th><th>Ge&auml;ndert</th><th class=r>Gr&ouml;&szlig;e</th></tr>");
            foreach (BackupItem b in bks.Take(60))
                sb.Append("<tr").Append(b.Protected ? " style=\"color:#7a8896\"" : "").Append("><td>").Append(H(b.Path)).Append("</td><td>").Append(H(BackupRules.Names[b.Kind])).Append("</td><td>")
                  .Append(b.Modified == DateTime.MinValue ? "" : b.Modified.ToString("dd.MM.yyyy")).Append("</td><td class=r>").Append(Fmt.Size(b.Size)).Append("</td></tr>");
            if (shadowItems.Count > 0) sb.Append("<tr><td colspan=4 class=h>").Append(H(shadowInfo)).Append("</td></tr>");
            sb.Append("</table>");

            sb.Append("<h2>Gr&ouml;&szlig;te Dateien</h2><table><tr><th>Datei</th><th class=r>Gr&ouml;&szlig;e</th></tr>");
            foreach (FileEntry f in s.TopFiles.Take(50)) sb.Append("<tr").Append((f.Attr & 6) != 0 ? " class=h" : "").Append("><td>").Append(H(f.Path)).Append("</td><td class=r>").Append(Fmt.Size(f.Size)).Append("</td></tr>");
            sb.Append("</table></body></html>");
            return sb.ToString();
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (scanner != null) scanner.Cancel = true;
            base.OnFormClosing(e);
        }
    }

    // ------------------------------------------------------------------ Program
    static class Program
    {
        public const string Version = "1.1.0";

        [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
        [DllImport("user32.dll")] static extern bool SetProcessDpiAwarenessContext(IntPtr v);

        public static bool IsAdmin()
        {
            try { return new WindowsPrincipal(WindowsIdentity.GetCurrent()).IsInRole(WindowsBuiltInRole.Administrator); }
            catch { return false; }
        }

        [STAThread]
        static void Main(string[] args)
        {
            try { if (!SetProcessDpiAwarenessContext(new IntPtr(-2))) SetProcessDPIAware(); }
            catch { try { SetProcessDPIAware(); } catch { } }
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            using (Graphics g = Graphics.FromHwnd(IntPtr.Zero)) Theme.Dpi = g.DpiX;
            Application.ThreadException += (s, e) => MessageBox.Show(e.Exception.Message, "DiskScope - Fehler", MessageBoxButtons.OK, MessageBoxIcon.Error);
            string drive = args.Length > 0 && args[0].Length >= 1 && char.IsLetter(args[0][0]) ? args[0].Substring(0, 1).ToUpperInvariant() : null;
            Application.Run(new MainForm(drive, args.Length > 1 ? args[1] : null));
        }
    }
}
