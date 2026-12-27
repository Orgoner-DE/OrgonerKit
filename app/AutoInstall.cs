// 2H4Y // AUTO-INSTALL  -  2HARD4YOU // MITTELTHUERINGEN 777
// Windows-Programm: USB-Stick waehlen -> formatieren -> Windows 10 (Autoskript) + 2H4Y System + StickDoc.
// Die Arbeit macht AutoInstall.ps1 (gleicher Ordner); dieses Fenster startet es und zeigt den Fortschritt.
// C# 5 (csc aus .NET Framework 4) - keine neueren Sprachmittel.
using System;
using System.Collections;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Web.Script.Serialization;
using System.Windows.Forms;

[assembly: AssemblyTitle("2H4Y AutoInstall")]
[assembly: AssemblyProduct("2H4Y AutoInstall")]
[assembly: AssemblyCompany("2HARD4YOU // Mittelthueringen 777")]
[assembly: AssemblyVersion("1.0.0.0")]

namespace H4Y
{
    static class Program
    {
        [STAThread]
        static void Main()
        {
            ServicePointManager.SecurityProtocol = (SecurityProtocolType)3072; // TLS 1.2
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new MainForm());
        }
    }

    class Stick
    {
        public int Number; public string Name; public double SizeGB; public string Letters;
        public override string ToString()
        {
            return string.Format("Datentraeger {0}:  {1}  ({2:0.0} GB){3}", Number, Name, SizeGB, string.IsNullOrEmpty(Letters) ? "" : "  [" + Letters + "]");
        }
    }

    class MainForm : Form
    {
        static readonly Color BG = Color.FromArgb(7, 7, 13), PANEL = Color.FromArgb(18, 18, 31), MAG = Color.FromArgb(255, 43, 214),
            CYAN = Color.FromArgb(24, 224, 255), GREEN = Color.FromArgb(43, 255, 136), YEL = Color.FromArgb(255, 210, 31),
            RED = Color.FromArgb(255, 59, 92), TXT = Color.FromArgb(216, 216, 240), DIM = Color.FromArgb(122, 122, 153);
        const string REPO = "Orgoner-DE/OrgonerKit";

        readonly string version, engine;
        ComboBox cbStick; Button btRefresh, btGo, btCancel, btIso, btUpdate;
        CheckBox chWin, chSys, chAuto; RadioButton rbPro, rbHome, rbIsoAuto, rbIsoFile;
        TextBox tbIso; Label lbAuto, lbStatus, lbUpdate; ProgressBar pb; RichTextBox log;
        Process proc; string bootDiskText = "";

        public MainForm()
        {
            version = Assembly.GetExecutingAssembly().GetName().Version.ToString(3);
            engine = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "AutoInstall.ps1");
            Text = "2H4Y // AUTO-INSTALL  v" + version;
            BackColor = BG; ForeColor = TXT; Font = new Font("Segoe UI", 9.5f);
            ClientSize = new Size(820, 700); MinimumSize = new Size(760, 640);
            StartPosition = FormStartPosition.CenterScreen;
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { }
            Build();
            Load += delegate { RefreshSticks(); CheckUpdate(false); };
            FormClosing += delegate(object s, FormClosingEventArgs e)
            {
                if (proc != null && !proc.HasExited)
                {
                    if (MessageBox.Show(this, "Es laeuft gerade etwas. Wirklich abbrechen? Der Stick ist dann unvollstaendig.", "2H4Y", MessageBoxButtons.YesNo, MessageBoxIcon.Warning) != DialogResult.Yes) { e.Cancel = true; return; }
                    KillTree();
                }
            };
        }

        Label L(string t, int x, int y, Color c, float size, bool bold)
        {
            Label l = new Label(); l.Text = t; l.Left = x; l.Top = y; l.AutoSize = true; l.ForeColor = c; l.BackColor = Color.Transparent;
            l.Font = new Font(bold ? "Consolas" : "Segoe UI", size, bold ? FontStyle.Bold : FontStyle.Regular);
            Controls.Add(l); return l;
        }

        Button B(string t, int x, int y, int w, int h, Color c)
        {
            Button b = new Button(); b.Text = t; b.Left = x; b.Top = y; b.Width = w; b.Height = h;
            b.FlatStyle = FlatStyle.Flat; b.FlatAppearance.BorderColor = c; b.FlatAppearance.BorderSize = 1;
            b.ForeColor = c; b.BackColor = Color.FromArgb(13, 13, 24); b.Font = new Font("Consolas", 10f, FontStyle.Bold);
            b.Cursor = Cursors.Hand; Controls.Add(b); return b;
        }

        CheckBox C(string t, int x, int y, bool on, Color c)
        {
            CheckBox k = new CheckBox(); k.Text = t; k.Left = x; k.Top = y; k.AutoSize = true; k.Checked = on; k.ForeColor = c; Controls.Add(k); return k;
        }

        RadioButton R(string t, int x, int y, bool on, Control parent)
        {
            RadioButton r = new RadioButton(); r.Text = t; r.Left = x; r.Top = y; r.AutoSize = true; r.Checked = on; r.ForeColor = TXT; parent.Controls.Add(r); return r;
        }

        void Build()
        {
            L("2H4Y // AUTO-INSTALL", 18, 12, MAG, 20f, true);
            L("2HARD4YOU // MITTELTHUERINGEN 777  ·  Stick bootfaehig machen + Windows 10 mit Autoskript", 20, 50, CYAN, 9f, false);

            L("1 · USB-Stick", 20, 84, CYAN, 10.5f, true);
            cbStick = new ComboBox(); cbStick.Left = 20; cbStick.Top = 110; cbStick.Width = 640; cbStick.DropDownStyle = ComboBoxStyle.DropDownList;
            cbStick.BackColor = PANEL; cbStick.ForeColor = TXT; cbStick.FlatStyle = FlatStyle.Flat; Controls.Add(cbStick);
            btRefresh = B("NEU LADEN", 670, 108, 130, 28, CYAN); btRefresh.Click += delegate { RefreshSticks(); };
            L("Alles auf dem gewaehlten Stick wird GELOESCHT.", 20, 140, YEL, 9f, false);

            L("2 · Was soll drauf?", 20, 170, CYAN, 10.5f, true);
            chWin = C("Windows 10 Installation (bootfaehig, Autoskript: Sprache, Lizenzvertrag, Edition, Datenschutz automatisch)", 24, 198, true, TXT);
            Panel pEd = new Panel(); pEd.Left = 44; pEd.Top = 222; pEd.Width = 400; pEd.Height = 26; Controls.Add(pEd);
            rbPro = R("Windows 10 Pro", 0, 2, true, pEd); rbHome = R("Windows 10 Home", 150, 2, false, pEd);
            chSys = C("2H4Y System dazu (eigenes Linux mit Menue: Boot-Doktor, Virenscan, Daten retten ...) - ab 16 GB", 24, 252, true, TXT);
            chAuto = C("VOLLAUTOMATIK fuer DIESEN PC (ohne jeden Klick - Festplatte wird komplett geloescht)", 24, 278, false, RED);
            lbAuto = L("", 44, 300, DIM, 8.5f, false);
            chAuto.CheckedChanged += delegate { if (chAuto.Checked && !ConfirmAuto()) chAuto.Checked = false; };
            chWin.CheckedChanged += delegate { pEd.Enabled = chWin.Checked; chAuto.Enabled = chWin.Checked; if (!chWin.Checked) chAuto.Checked = false; };

            L("3 · Windows-10-ISO", 20, 330, CYAN, 10.5f, true);
            Panel pIso = new Panel(); pIso.Left = 24; pIso.Top = 356; pIso.Width = 780; pIso.Height = 56; Controls.Add(pIso);
            rbIsoAuto = R("automatisch direkt von Microsoft laden (ca. 6 GB)", 0, 0, true, pIso);
            rbIsoFile = R("eigene ISO-Datei:", 0, 28, false, pIso);
            tbIso = new TextBox(); tbIso.Left = 150; tbIso.Top = 26; tbIso.Width = 480; tbIso.BackColor = PANEL; tbIso.ForeColor = TXT; tbIso.BorderStyle = BorderStyle.FixedSingle; pIso.Controls.Add(tbIso);
            btIso = new Button(); btIso.Text = "..."; btIso.Left = 640; btIso.Top = 24; btIso.Width = 40; btIso.FlatStyle = FlatStyle.Flat; btIso.ForeColor = CYAN; pIso.Controls.Add(btIso);
            btIso.Click += delegate
            {
                OpenFileDialog d = new OpenFileDialog(); d.Filter = "Windows-ISO (*.iso)|*.iso"; d.Title = "Windows-10-ISO waehlen";
                if (d.ShowDialog(this) == DialogResult.OK) { tbIso.Text = d.FileName; rbIsoFile.Checked = true; }
            };

            btGo = B("STICK BAUEN", 20, 420, 360, 44, MAG); btGo.Font = new Font("Consolas", 14f, FontStyle.Bold);
            btGo.Click += delegate { Go(); };
            btCancel = B("ABBRECHEN", 392, 420, 140, 44, RED); btCancel.Enabled = false;
            btCancel.Click += delegate { if (MessageBox.Show(this, "Wirklich abbrechen? Der Stick ist dann unvollstaendig.", "2H4Y", MessageBoxButtons.YesNo) == DialogResult.Yes) KillTree(); };

            pb = new ProgressBar(); pb.Left = 20; pb.Top = 474; pb.Width = 780; pb.Height = 14; pb.Maximum = 100; Controls.Add(pb);
            lbStatus = L("bereit", 20, 492, DIM, 9f, false);

            log = new RichTextBox(); log.Left = 20; log.Top = 514; log.Width = 780; log.Height = 140; log.ReadOnly = true;
            log.BackColor = PANEL; log.ForeColor = TXT; log.BorderStyle = BorderStyle.None; log.Font = new Font("Consolas", 9f);
            log.Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right; Controls.Add(log);

            lbUpdate = L("", 20, 664, DIM, 8.5f, false); lbUpdate.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
            btUpdate = B("UPDATE SUCHEN", 660, 660, 140, 28, CYAN); btUpdate.Anchor = AnchorStyles.Bottom | AnchorStyles.Right;
            btUpdate.Click += delegate { CheckUpdate(true); };
        }

        void Log(string t, Color c)
        {
            if (InvokeRequired) { BeginInvoke(new Action(delegate { Log(t, c); })); return; }
            log.SelectionStart = log.TextLength; log.SelectionColor = c; log.AppendText(t + "\r\n"); log.ScrollToCaret();
        }

        // ---------------------------------------------------------------- Sticks laden
        void RefreshSticks()
        {
            cbStick.Items.Clear();
            string json = RunCapture("-List");
            if (json == null) { Log("Liste der Sticks nicht lesbar (AutoInstall.ps1 fehlt?)", RED); return; }
            try
            {
                JavaScriptSerializer js = new JavaScriptSerializer();
                Dictionary<string, object> o = (Dictionary<string, object>)js.DeserializeObject(json);
                ArrayList sticks = o["Sticks"] as ArrayList;
                object[] arr = o["Sticks"] as object[];
                IEnumerable list = (IEnumerable)sticks ?? (IEnumerable)arr ?? new object[0];
                foreach (object x in list)
                {
                    Dictionary<string, object> d = (Dictionary<string, object>)x;
                    Stick s = new Stick();
                    s.Number = Convert.ToInt32(d["Number"]); s.Name = Convert.ToString(d["Name"]);
                    s.SizeGB = Convert.ToDouble(d["SizeGB"]); s.Letters = Convert.ToString(d["Letters"]);
                    cbStick.Items.Add(s);
                }
                if (o.ContainsKey("Edition") && Convert.ToString(o["Edition"]) == "Home") rbHome.Checked = true;
                Dictionary<string, object> bd = o.ContainsKey("BootDisk") ? o["BootDisk"] as Dictionary<string, object> : null;
                if (bd != null)
                {
                    bootDiskText = string.Format("{0} ({1} GB, Datentraeger {2})", bd["Name"], bd["SizeGB"], bd["Number"]);
                    lbAuto.Text = "Zielplatte waere: " + bootDiskText + " - nur an diesem PC, nur einmal. Andere PCs: normales Setup.";
                }
            }
            catch (Exception e) { Log("Liste: " + e.Message, RED); }
            if (cbStick.Items.Count > 0) cbStick.SelectedIndex = 0;
            Log(cbStick.Items.Count == 0 ? "Kein USB-Stick gefunden - Stick einstecken und NEU LADEN." : cbStick.Items.Count + " USB-Stick(s) gefunden.", cbStick.Items.Count == 0 ? YEL : GREEN);
        }

        string RunCapture(string args)
        {
            if (!File.Exists(engine)) return null;
            try
            {
                ProcessStartInfo si = Psi(args);
                using (Process p = Process.Start(si))
                {
                    string o = p.StandardOutput.ReadToEnd(); p.WaitForExit(60000);
                    int i = o.IndexOf('{'); return i >= 0 ? o.Substring(i) : null;
                }
            }
            catch { return null; }
        }

        ProcessStartInfo Psi(string args)
        {
            ProcessStartInfo si = new ProcessStartInfo("powershell.exe", "-NoProfile -ExecutionPolicy Bypass -File \"" + engine + "\" " + args);
            si.UseShellExecute = false; si.CreateNoWindow = true;
            si.RedirectStandardOutput = true; si.RedirectStandardError = true;
            si.StandardOutputEncoding = Encoding.UTF8; si.StandardErrorEncoding = Encoding.UTF8;
            return si;
        }

        bool ConfirmAuto()
        {
            string t = "VOLLAUTOMATIK\r\n\r\nWenn dieser PC vom Stick startet, wird OHNE weitere Frage die Festplatte\r\n\r\n   " + bootDiskText +
                "\r\n\r\nKOMPLETT GELOESCHT und Windows 10 neu installiert. Alle Dateien darauf sind dann weg.\r\n\r\n" +
                "Das gilt nur fuer diesen PC (die Platte wird an ihrer Kennung erkannt) und nur einmal.\r\nAn anderen PCs laeuft das normale Setup mit Auswahl von Hand.\r\n\r\nVorher Daten sichern! Einschalten?";
            return MessageBox.Show(this, t, "2H4Y - Vollautomatik", MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) == DialogResult.Yes;
        }

        // ---------------------------------------------------------------- Bauen
        void Go()
        {
            Stick s = cbStick.SelectedItem as Stick;
            if (s == null) { MessageBox.Show(this, "Erst einen USB-Stick waehlen.", "2H4Y"); return; }
            if (!chWin.Checked && !chSys.Checked) { MessageBox.Show(this, "Mindestens Windows 10 oder das 2H4Y System waehlen.", "2H4Y"); return; }
            if (chWin.Checked && rbIsoFile.Checked && !File.Exists(tbIso.Text)) { MessageBox.Show(this, "ISO-Datei nicht gefunden.", "2H4Y"); return; }
            double need = chWin.Checked && chSys.Checked ? 14 : chWin.Checked ? 7.4 : 3.5;
            if (s.SizeGB < need) { MessageBox.Show(this, string.Format("Der Stick ist zu klein ({0:0.0} GB). Noetig: mind. {1} GB.", s.SizeGB, Math.Ceiling(need)), "2H4Y"); return; }
            string q = "ALLES auf\r\n\r\n   " + s + "\r\n\r\nwird geloescht. Weiter?";
            if (MessageBox.Show(this, q, "2H4Y - Stick loeschen", MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;

            StringBuilder a = new StringBuilder();
            a.Append("-Disk ").Append(s.Number);
            if (chWin.Checked) a.Append(" -Edition ").Append(rbHome.Checked ? "Home" : "Pro"); else a.Append(" -NoWin10");
            if (chSys.Checked) a.Append(" -System");
            if (chWin.Checked && chAuto.Checked) a.Append(" -FullAuto");
            if (chWin.Checked && rbIsoFile.Checked) a.Append(" -Iso \"").Append(tbIso.Text).Append("\"");

            log.Clear(); pb.Value = 0;
            SetBusy(true);
            Log("Start: " + s, CYAN);
            ProcessStartInfo si = Psi(a.ToString());
            try { proc = Process.Start(si); }
            catch (Exception e) { Log("Start fehlgeschlagen: " + e.Message, RED); SetBusy(false); return; }
            Thread t = new Thread(delegate () { Pump(proc); }); t.IsBackground = true; t.Start();
        }

        void Pump(Process p)
        {
            bool done = false, fail = false;
            p.ErrorDataReceived += delegate(object s, DataReceivedEventArgs e) { if (!string.IsNullOrEmpty(e.Data)) Log(e.Data, DIM); };
            p.BeginErrorReadLine();
            string line;
            while ((line = p.StandardOutput.ReadLine()) != null)
            {
                if (line.StartsWith("##STEP "))
                {
                    string rest = line.Substring(7); int sp = rest.IndexOf(' ');
                    string[] nm = rest.Substring(0, sp).Split('/');
                    int n = int.Parse(nm[0]), m = int.Parse(nm[1]);
                    string txt = rest.Substring(sp + 1);
                    BeginInvoke(new Action(delegate { pb.Value = Math.Min(100, (n - 1) * 100 / m); lbStatus.Text = string.Format("Schritt {0}/{1}: {2}", n, m, txt); }));
                    Log(">> " + txt, MAG);
                }
                else if (line.StartsWith("##OK ")) Log("[OK] " + line.Substring(5), GREEN);
                else if (line.StartsWith("##WARN ")) Log("[!!] " + line.Substring(7), YEL);
                else if (line.StartsWith("##FAIL ")) { fail = true; Log("[XX] " + line.Substring(7), RED); }
                else if (line.StartsWith("##DONE")) done = true;
                else Log(line, line.Contains("[XX]") ? RED : line.Contains("[OK]") ? GREEN : line.Contains("[!!]") ? YEL : TXT);
            }
            p.WaitForExit();
            bool ok = done && !fail && p.ExitCode == 0;
            BeginInvoke(new Action(delegate
            {
                SetBusy(false);
                pb.Value = ok ? 100 : pb.Value;
                lbStatus.Text = ok ? "FERTIG" : "abgebrochen / Fehler - siehe Protokoll";
                lbStatus.ForeColor = ok ? GREEN : RED;
                SaveLog();
                if (ok)
                    MessageBox.Show(this, "Der Stick ist fertig.\r\n\r\nPC neu starten, beim Einschalten das Boot-Menue (F12 / F11 / Esc / F8) oeffnen und den Stick (UEFI) waehlen.\r\n" +
                        (chAuto.Checked ? "\r\nVOLLAUTOMATIK: an diesem PC laeuft dann alles von allein (Festplatte wird geloescht).\r\n" : "\r\nIm Setup bei der Partitionsauswahl die Partitionen der internen Platte loeschen, dann Weiter.\r\n"),
                        "2H4Y - fertig", MessageBoxButtons.OK, MessageBoxIcon.Information);
                RefreshSticks();
            }));
        }

        void SaveLog()
        {
            try
            {
                string dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.CommonApplicationData), "2H4Y", "AutoInstall");
                Directory.CreateDirectory(dir);
                File.WriteAllText(Path.Combine(dir, "AutoInstall-" + DateTime.Now.ToString("yyyyMMdd-HHmmss") + ".log"), log.Text, Encoding.UTF8);
            }
            catch { }
        }

        void SetBusy(bool b)
        {
            btGo.Enabled = !b; btCancel.Enabled = b; btRefresh.Enabled = !b; cbStick.Enabled = !b;
            chWin.Enabled = !b; chSys.Enabled = !b; chAuto.Enabled = !b && chWin.Checked; btUpdate.Enabled = !b;
            lbStatus.ForeColor = b ? CYAN : DIM;
            if (b) lbStatus.Text = "laeuft ...";
        }

        void KillTree()
        {
            try
            {
                if (proc != null && !proc.HasExited)
                {
                    Process k = Process.Start(new ProcessStartInfo("taskkill.exe", "/T /F /PID " + proc.Id) { CreateNoWindow = true, UseShellExecute = false });
                    k.WaitForExit(10000);
                    Log("abgebrochen.", YEL);
                }
            }
            catch (Exception e) { Log("Abbrechen: " + e.Message, RED); }
        }

        // ---------------------------------------------------------------- Update
        static Version Ver(string s) { try { return new Version(s); } catch { return new Version(0, 0); } }

        void CheckUpdate(bool loud)
        {
            Thread t = new Thread(delegate ()
            {
                try
                {
                    WebClient wc = new WebClient(); wc.Headers.Add("User-Agent", "2H4Y-AutoInstall"); wc.Encoding = Encoding.UTF8;
                    string json = wc.DownloadString("https://api.github.com/repos/" + REPO + "/releases?per_page=60");
                    object[] rels = (object[])new JavaScriptSerializer().DeserializeObject(json);
                    Version best = Ver(version); string url = null, sha = null, tag = null;
                    foreach (object o in rels)
                    {
                        Dictionary<string, object> r = (Dictionary<string, object>)o;
                        string tg = Convert.ToString(r["tag_name"]);
                        if (!tg.StartsWith("autoinstall-") || Convert.ToBoolean(r["draft"])) continue;
                        Version v = Ver(tg.Substring(12));
                        if (v <= best) continue;
                        string u = null, h = null;
                        foreach (object ao in (object[])r["assets"])
                        {
                            Dictionary<string, object> a = (Dictionary<string, object>)ao;
                            string n = Convert.ToString(a["name"]);
                            if (n.EndsWith("-Setup.exe")) u = Convert.ToString(a["browser_download_url"]);
                            if (n.EndsWith("-Setup.exe.sha256")) h = Convert.ToString(a["browser_download_url"]);
                        }
                        if (u != null) { best = v; url = u; sha = h; tag = tg; }
                    }
                    if (url == null)
                    {
                        BeginInvoke(new Action(delegate { lbUpdate.Text = "aktuell (v" + version + ")"; if (loud) Log("Programm ist aktuell (v" + version + ").", GREEN); }));
                        return;
                    }
                    string nv = best.ToString(3);
                    BeginInvoke(new Action(delegate
                    {
                        lbUpdate.Text = "NEUE VERSION v" + nv + " verfuegbar"; lbUpdate.ForeColor = YEL;
                        if (MessageBox.Show(this, "Neue Version v" + nv + " ist da. Jetzt installieren? (Einstellungen bleiben, das Programm startet neu)", "2H4Y - Update", MessageBoxButtons.YesNo) == DialogResult.Yes)
                            InstallUpdate(url, sha, nv);
                    }));
                }
                catch (Exception e) { if (loud) Log("Update-Pruefung: " + e.Message, YEL); }
            });
            t.IsBackground = true; t.Start();
        }

        void InstallUpdate(string url, string shaUrl, string nv)
        {
            try
            {
                string f = Path.Combine(Path.GetTempPath(), "2H4Y-AutoInstall-" + nv + "-Setup.exe");
                WebClient wc = new WebClient(); wc.Headers.Add("User-Agent", "2H4Y-AutoInstall");
                Log("lade Update v" + nv + " ...", CYAN);
                wc.DownloadFile(url, f);
                if (shaUrl != null)
                {
                    string want = wc.DownloadString(shaUrl).Trim().Split(' ')[0].ToLowerInvariant();
                    string have;
                    using (SHA256 h = SHA256.Create()) using (FileStream fs = File.OpenRead(f)) have = BitConverter.ToString(h.ComputeHash(fs)).Replace("-", "").ToLowerInvariant();
                    if (want != have) { File.Delete(f); Log("Update: Pruefsumme falsch - verworfen", RED); return; }
                }
                Process.Start(new ProcessStartInfo(f, "/S /RUN") { UseShellExecute = true });
                Application.Exit();
            }
            catch (Exception e) { Log("Update: " + e.Message, RED); }
        }
    }
}
