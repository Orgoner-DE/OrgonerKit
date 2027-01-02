// 2H4Y // AUTO-INSTALL  -  2HARD4YOU // MITTELTHUERINGEN 777
// Windows-Programm: USB-Stick waehlen -> Windows-10-ISO -> bootfaehiger Installationsstick mit Autoskript.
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
[assembly: AssemblyCompany("2h4ycompany")]
[assembly: AssemblyCopyright("Hergestellt von 2h4ycompany - alle Rechte vorbehalten")]
[assembly: AssemblyVersion("2.0.0.0")]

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
        RadioButton rbPro, rbHome, rbIsoAuto, rbIsoFile; CheckBox chDev;
        TextBox tbIso; Label lbStatus, lbUpdate; ProgressBar pb; RichTextBox log;
        Process proc; bool busy;

        public MainForm()
        {
            version = Assembly.GetExecutingAssembly().GetName().Version.ToString(3);
            engine = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "AutoInstall.ps1");
            Text = "2H4Y // AUTO-INSTALL  v" + version;
            BackColor = BG; ForeColor = TXT; Font = new Font("Segoe UI", 9.5f);
            ClientSize = new Size(820, 656); MinimumSize = new Size(760, 616);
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

        RadioButton R(string t, int x, int y, bool on, Control parent)
        {
            RadioButton r = new RadioButton(); r.Text = t; r.Left = x; r.Top = y; r.AutoSize = true; r.Checked = on; r.ForeColor = TXT; parent.Controls.Add(r); return r;
        }

        void Build()
        {
            L("2H4Y // AUTO-INSTALL", 18, 12, MAG, 20f, true);
            L("2HARD4YOU // MITTELTHUERINGEN 777  ·  Windows-10-Installationsstick mit Autoskript", 20, 50, CYAN, 9f, false);

            L("1 · USB-Stick", 20, 84, CYAN, 10.5f, true);
            cbStick = new ComboBox(); cbStick.Left = 20; cbStick.Top = 110; cbStick.Width = 640; cbStick.DropDownStyle = ComboBoxStyle.DropDownList;
            cbStick.BackColor = PANEL; cbStick.ForeColor = TXT; cbStick.FlatStyle = FlatStyle.Flat; Controls.Add(cbStick);
            btRefresh = B("NEU LADEN", 670, 108, 130, 28, CYAN); btRefresh.Click += delegate { RefreshSticks(); };
            L("Mind. 8 GB. Alles auf dem Stick wird GELOESCHT - aber erst, wenn die ISO fertig da ist.", 20, 140, YEL, 9f, false);

            L("2 · Edition", 20, 172, CYAN, 10.5f, true);
            Panel pEd = new Panel(); pEd.Left = 24; pEd.Top = 198; pEd.Width = 400; pEd.Height = 26; Controls.Add(pEd);
            rbPro = R("Windows 10 Pro", 0, 2, true, pEd); rbHome = R("Windows 10 Home", 150, 2, false, pEd);

            L("3 · Windows-10-ISO", 20, 234, CYAN, 10.5f, true);
            Panel pIso = new Panel(); pIso.Left = 24; pIso.Top = 260; pIso.Width = 780; pIso.Height = 56; Controls.Add(pIso);
            rbIsoAuto = R("automatisch (vorhandene Win10-ISO in Downloads, sonst direkt von Microsoft, ca. 6 GB)", 0, 0, true, pIso);
            rbIsoFile = R("eigene ISO-Datei:", 0, 28, false, pIso);
            tbIso = new TextBox(); tbIso.Left = 150; tbIso.Top = 26; tbIso.Width = 480; tbIso.BackColor = PANEL; tbIso.ForeColor = TXT; tbIso.BorderStyle = BorderStyle.FixedSingle; pIso.Controls.Add(tbIso);
            btIso = new Button(); btIso.Text = "..."; btIso.Left = 640; btIso.Top = 24; btIso.Width = 40; btIso.FlatStyle = FlatStyle.Flat; btIso.ForeColor = CYAN; pIso.Controls.Add(btIso);
            btIso.Click += delegate
            {
                OpenFileDialog d = new OpenFileDialog(); d.Filter = "Windows-ISO (*.iso)|*.iso"; d.Title = "Windows-10-ISO waehlen";
                if (d.ShowDialog(this) == DialogResult.OK) { tbIso.Text = d.FileName; rbIsoFile.Checked = true; }
            };
            tbIso.TextChanged += delegate { if (tbIso.Focused) rbIsoFile.Checked = true; };

            chDev = new CheckBox(); chDev.Left = 24; chDev.Top = 324; chDev.AutoSize = true; chDev.ForeColor = TXT;
            chDev.Text = "Extra: Visual Studio 2026 + VS Code nach der Installation automatisch einrichten (Internet, ca. 20 GB)";
            Controls.Add(chDev);
            Label lbBy = L("Hergestellt von 2h4ycompany", 600, 14, DIM, 8.5f, false); lbBy.Anchor = AnchorStyles.Top | AnchorStyles.Right;

            btGo = B("STICK BAUEN", 20, 362, 360, 44, MAG); btGo.Font = new Font("Consolas", 14f, FontStyle.Bold);
            btGo.Click += delegate { Go(); };
            btCancel = B("ABBRECHEN", 392, 362, 140, 44, RED); btCancel.Enabled = false;
            btCancel.Click += delegate { if (MessageBox.Show(this, "Wirklich abbrechen? Der Stick ist dann unvollstaendig.", "2H4Y", MessageBoxButtons.YesNo) == DialogResult.Yes) KillTree(); };

            pb = new ProgressBar(); pb.Left = 20; pb.Top = 416; pb.Width = 780; pb.Height = 14; pb.Maximum = 100; Controls.Add(pb);
            lbStatus = L("bereit", 20, 434, DIM, 9f, false);

            log = new RichTextBox(); log.Left = 20; log.Top = 456; log.Width = 780; log.Height = 154; log.ReadOnly = true;
            log.BackColor = PANEL; log.ForeColor = TXT; log.BorderStyle = BorderStyle.None; log.Font = new Font("Consolas", 9f);
            log.Anchor = AnchorStyles.Top | AnchorStyles.Bottom | AnchorStyles.Left | AnchorStyles.Right; Controls.Add(log);

            lbUpdate = L("", 20, 622, DIM, 8.5f, false); lbUpdate.Anchor = AnchorStyles.Bottom | AnchorStyles.Left;
            btUpdate = B("UPDATE SUCHEN", 660, 618, 140, 28, CYAN); btUpdate.Anchor = AnchorStyles.Bottom | AnchorStyles.Right;
            btUpdate.Click += delegate { CheckUpdate(true); };
        }

        void Log(string t, Color c)
        {
            if (InvokeRequired) { BeginInvoke(new Action(delegate { Log(t, c); })); return; }
            log.SelectionStart = log.TextLength; log.SelectionColor = c; log.AppendText(t + "\r\n"); log.ScrollToCaret();
        }

        // ---------------------------------------------------------------- Sticks laden (im Hintergrund, Fenster bleibt bedienbar)
        void RefreshSticks()
        {
            btRefresh.Enabled = false; btGo.Enabled = false; cbStick.Items.Clear(); lbStatus.Text = "suche USB-Sticks ...";
            Thread t = new Thread(delegate ()
            {
                string json = RunCapture("-List");
                BeginInvoke(new Action(delegate { FillSticks(json); }));
            });
            t.IsBackground = true; t.Start();
        }

        void FillSticks(string json)
        {
            btRefresh.Enabled = !busy; btGo.Enabled = !busy; lbStatus.Text = busy ? lbStatus.Text : "bereit";
            if (json == null) { Log("Liste der Sticks nicht lesbar (AutoInstall.ps1 fehlt neben dem Programm?)", RED); return; }
            try
            {
                Dictionary<string, object> o = (Dictionary<string, object>)new JavaScriptSerializer().DeserializeObject(json);
                IEnumerable list = (o["Sticks"] as IEnumerable) ?? new object[0];
                foreach (object x in list)
                {
                    Dictionary<string, object> d = (Dictionary<string, object>)x;
                    Stick s = new Stick();
                    s.Number = Convert.ToInt32(d["Number"]); s.Name = Convert.ToString(d["Name"]);
                    s.SizeGB = Convert.ToDouble(d["SizeGB"]); s.Letters = Convert.ToString(d["Letters"]);
                    cbStick.Items.Add(s);
                }
                if (Convert.ToString(o["Edition"]) == "Home") rbHome.Checked = true;
                string iso = Convert.ToString(o["Iso"]);
                if (!string.IsNullOrEmpty(iso) && rbIsoAuto.Checked) Log("ISO gefunden, wird benutzt: " + iso, GREEN);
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
                using (Process p = Process.Start(Psi(args)))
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

        // ---------------------------------------------------------------- Bauen
        void Go()
        {
            Stick s = cbStick.SelectedItem as Stick;
            if (s == null) { MessageBox.Show(this, "Erst einen USB-Stick waehlen (einstecken, NEU LADEN).", "2H4Y"); return; }
            if (s.SizeGB < 7) { MessageBox.Show(this, string.Format("Der Stick ist zu klein ({0:0.0} GB). Noetig: mind. 8 GB.", s.SizeGB), "2H4Y"); return; }
            if (rbIsoFile.Checked && !File.Exists(tbIso.Text)) { MessageBox.Show(this, "ISO-Datei nicht gefunden.", "2H4Y"); return; }
            string q = "ALLES auf\r\n\r\n   " + s + "\r\n\r\nwird geloescht (erst wenn die ISO bereit ist). Weiter?";
            if (MessageBox.Show(this, q, "2H4Y - Stick loeschen", MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) != DialogResult.Yes) return;

            string a = "-Disk " + s.Number + " -Edition " + (rbHome.Checked ? "Home" : "Pro");
            if (rbIsoFile.Checked) a += " -Iso \"" + tbIso.Text + "\"";
            if (chDev.Checked) a += " -Dev VS,CODE";

            log.Clear(); pb.Value = 0; lbStatus.ForeColor = CYAN;
            SetBusy(true);
            Log("Start: " + s, CYAN);
            try { proc = Process.Start(Psi(a)); }
            catch (Exception e) { Log("Start fehlgeschlagen: " + e.Message, RED); SetBusy(false); return; }
            Thread t = new Thread(delegate () { Pump(proc); }); t.IsBackground = true; t.Start();
        }

        void Pump(Process p)
        {
            bool done = false, fail = false; string lastFail = "";
            p.ErrorDataReceived += delegate(object s, DataReceivedEventArgs e) { if (!string.IsNullOrEmpty(e.Data)) Log(e.Data, DIM); };
            p.BeginErrorReadLine();
            string line;
            while ((line = p.StandardOutput.ReadLine()) != null)
            {
                if (line.StartsWith("##STEP "))
                {
                    try
                    {
                        string rest = line.Substring(7); int sp = rest.IndexOf(' ');
                        string[] nm = rest.Substring(0, sp).Split('/');
                        int n = int.Parse(nm[0]), m = int.Parse(nm[1]);
                        string txt = rest.Substring(sp + 1);
                        BeginInvoke(new Action(delegate { pb.Value = Math.Max(0, Math.Min(100, (n - 1) * 100 / m)); lbStatus.Text = string.Format("Schritt {0}/{1}: {2}", n, m, txt); }));
                        Log(">> " + txt, MAG);
                    }
                    catch { Log(line, TXT); }
                }
                else if (line.StartsWith("##OK ")) Log("[OK] " + line.Substring(5), GREEN);
                else if (line.StartsWith("##WARN ")) Log("[!!] " + line.Substring(7), YEL);
                else if (line.StartsWith("##FAIL ")) { fail = true; lastFail = line.Substring(7); Log("[XX] " + lastFail, RED); }
                else if (line.StartsWith("##DONE")) done = true;
                else Log(line, TXT);
            }
            p.WaitForExit();
            bool ok = done && !fail && p.ExitCode == 0;
            BeginInvoke(new Action(delegate
            {
                SetBusy(false);
                if (ok) pb.Value = 100;
                lbStatus.Text = ok ? "FERTIG" : "nicht fertig - siehe Protokoll";
                lbStatus.ForeColor = ok ? GREEN : RED;
                if (ok)
                    MessageBox.Show(this, "Der Stick ist fertig und geprueft.\r\n\r\nPC neu starten, beim Einschalten das Boot-Menue (F12 / F11 / Esc / F8) oeffnen und den Stick waehlen.\r\n" +
                        "\r\nIm Setup bei der Partitionsauswahl die Partitionen der internen Platte loeschen, dann Weiter - der Rest laeuft von allein.", "2H4Y - fertig", MessageBoxButtons.OK, MessageBoxIcon.Information);
                else if (lastFail != "")
                    MessageBox.Show(this, lastFail, "2H4Y - nicht fertig", MessageBoxButtons.OK, MessageBoxIcon.Warning);
                RefreshSticks();
            }));
        }

        void SetBusy(bool b)
        {
            busy = b;
            btGo.Enabled = !b; btCancel.Enabled = b; btRefresh.Enabled = !b; cbStick.Enabled = !b; btUpdate.Enabled = !b;
            rbPro.Enabled = rbHome.Enabled = rbIsoAuto.Enabled = rbIsoFile.Enabled = tbIso.Enabled = btIso.Enabled = chDev.Enabled = !b;
            if (b) lbStatus.Text = "laeuft ...";
        }

        void KillTree()
        {
            try
            {
                if (proc != null && !proc.HasExited)
                {
                    ProcessStartInfo si = new ProcessStartInfo("taskkill.exe", "/T /F /PID " + proc.Id); si.CreateNoWindow = true; si.UseShellExecute = false;
                    Process.Start(si).WaitForExit(10000);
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
                        {
                            Thread th = new Thread(delegate () { InstallUpdate(url, sha, nv); }); th.IsBackground = true; th.Start();
                        }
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
                BeginInvoke(new Action(delegate { Application.Exit(); }));
            }
            catch (Exception e) { Log("Update: " + e.Message, RED); }
        }
    }
}
