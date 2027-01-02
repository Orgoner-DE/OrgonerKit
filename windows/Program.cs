using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

namespace Blauzahn
{
    static class Program
    {
        public static readonly string Version = Assembly.GetExecutingAssembly().GetName().Version.ToString(3);
        public static readonly string Data = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "2H4Y Blauzahn");
        [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
        [DllImport("dwmapi.dll")] public static extern int DwmSetWindowAttribute(IntPtr h, int a, ref int v, int s);

        [STAThread]
        static int Main(string[] args)
        {
            ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12; Application.EnableVisualStyles(); Application.SetCompatibleTextRenderingDefault(false);
            int st = Array.IndexOf(args, "--selftest"); string test = st >= 0 && args.Length > st + 1 ? args[st + 1] : null; bool first; if (test != null && args.Length > st + 2) Esp.Host = args[st + 2]; // Testgegenstelle statt echtem ESP32
            using (var mx = new Mutex(true, "2H4Y-Blauzahn-" + Environment.UserName, out first)) using (var show = new EventWaitHandle(false, EventResetMode.AutoReset, "2H4Y-Blauzahn-show-" + Environment.UserName))
            {
                if (!first) { show.Set(); return 0; }
                var f = new MainForm(test); new Thread(() => { while (show.WaitOne()) try { f.BeginInvoke((Action)f.Reveal); } catch (InvalidOperationException) { } }) { IsBackground = true }.Start();
                Application.Run(f); return f.Code;
            }
        }
    }

    /// JSON ohne Fremdpaket
    static class Json
    {
        public static string Str(object o) { return new JavaScriptSerializer { MaxJsonLength = 1 << 26 }.Serialize(o); }
        public static Dictionary<string, object> Obj(string s) { return (Dictionary<string, object>)new JavaScriptSerializer { MaxJsonLength = 1 << 26 }.DeserializeObject(s); }
        public static string S(this Dictionary<string, object> d, string k) { object v; return d.TryGetValue(k, out v) && v != null ? v.ToString() : ""; }
        public static bool B(this Dictionary<string, object> d, string k, bool def = false) { object v; return d.TryGetValue(k, out v) && v is bool ? (bool)v : def; }
    }

    class MainForm : Form
    {
        const string Origin = "https://blauzahn.invalid/", Repo = "https://github.com/Orgoner-DE/";
        WebView2 web; readonly Radio radio; readonly Esp esp; readonly string test; bool wantScan, le = true, br = true, updating; public int Code;

        public MainForm(string selftest)
        {
            test = selftest; Text = "2H4Y Blauzahn"; BackColor = Color.FromArgb(11, 15, 42); MinimumSize = new Size(420, 520); StartPosition = FormStartPosition.CenterScreen; AutoScaleMode = AutoScaleMode.Dpi;
            var wa = Screen.PrimaryScreen.WorkingArea; ClientSize = new Size(Math.Min(1240, wa.Width - 60), Math.Min(800, wa.Height - 80)); try { Icon = Icon.ExtractAssociatedIcon(Assembly.GetExecutingAssembly().Location); } catch (ArgumentException) { }
            radio = new Radio(Send); esp = new Esp(Send); radio.Changed = () => Ui(async () => { Send(new { ev = "bt", bt = await radio.State() }); if (wantScan && radio.On && !radio.Running) radio.Start(le, br); });
        }
        void Ui(Action a) { try { if (IsHandleCreated && !IsDisposed) BeginInvoke(a); } catch (InvalidOperationException) { } }
        public void Send(object o) { string j = Json.Str(o); Ui(() => { if (web != null && web.CoreWebView2 != null) web.CoreWebView2.PostWebMessageAsJson(j); }); }
        public void Reveal() { if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal; Program.SetForegroundWindow(Handle); }
        protected override void OnHandleCreated(EventArgs e) { base.OnHandleCreated(e); int on = 1; try { Program.DwmSetWindowAttribute(Handle, 20, ref on, 4); } catch (DllNotFoundException) { } }
        protected override void OnShown(EventArgs e) { base.OnShown(e); Init(); }
        protected override void OnSizeChanged(EventArgs e) { base.OnSizeChanged(e); if (web != null) web.Visible = WindowState != FormWindowState.Minimized; } // minimiert: keine Grafiklast
        protected override void OnFormClosing(FormClosingEventArgs e) { radio.Stop(); esp.Close(null); base.OnFormClosing(e); }

        async void Init()
        {
            try
            {
                var v = web = new WebView2 { Dock = DockStyle.Fill, DefaultBackgroundColor = BackColor }; Controls.Add(v);
                await v.EnsureCoreWebView2Async(await CoreWebView2Environment.CreateAsync(null, Path.Combine(Program.Data, "WebView2"), new CoreWebView2EnvironmentOptions("--autoplay-policy=no-user-gesture-required"))); var c = v.CoreWebView2;
                c.Settings.AreDevToolsEnabled = false; c.Settings.AreDefaultContextMenusEnabled = false; c.Settings.IsStatusBarEnabled = false; c.Settings.IsPasswordAutosaveEnabled = false; c.Settings.IsGeneralAutofillEnabled = false; c.Settings.AreBrowserAcceleratorKeysEnabled = false;
                c.SetVirtualHostNameToFolderMapping("blauzahn.invalid", Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "ui"), CoreWebView2HostResourceAccessKind.DenyCors);
                c.NavigationStarting += (s, e) => { if (!e.Uri.StartsWith(Origin, StringComparison.Ordinal)) e.Cancel = true; }; c.NewWindowRequested += (s, e) => { e.Handled = true; Open(e.Uri); };
                c.PermissionRequested += (s, e) => e.State = CoreWebView2PermissionState.Deny; c.WebMessageReceived += (s, e) => { if (e.Source.StartsWith(Origin, StringComparison.Ordinal)) Cmd(Json.Obj(e.WebMessageAsJson)); };
                c.ProcessFailed += (s, e) => Ui(() => { if (e.ProcessFailedKind == CoreWebView2ProcessFailedKind.BrowserProcessExited) { Controls.Remove(v); v.Dispose(); web = null; Init(); } else if (e.ProcessFailedKind == CoreWebView2ProcessFailedKind.RenderProcessExited) c.Reload(); });
                c.Navigate(Origin + "index.html"); v.Focus(); if (test != null) SelfTest();
            }
            catch (WebView2RuntimeNotFoundException)
            {
                if (test != null) { Code = 3; Close(); return; }
                if (MessageBox.Show(this, "Auf diesem PC fehlt die kostenlose Microsoft-Komponente „WebView2 Runtime“.\n\nSoll ich die Downloadseite von Microsoft öffnen? Starte Blauzahn danach neu.", Text, MessageBoxButtons.YesNo, MessageBoxIcon.Information) == DialogResult.Yes) Open("https://developer.microsoft.com/de-de/microsoft-edge/webview2/"); Close();
            }
            catch (Exception e) { if (test != null) { File.WriteAllText(test + ".err.txt", e.ToString()); Code = 4; } else MessageBox.Show(this, "Das Fenster konnte nicht starten:\n" + e.Message, Text, MessageBoxButtons.OK, MessageBoxIcon.Error); Close(); }
        }
        static void Open(string u) { if (u.StartsWith("https://", StringComparison.Ordinal) || u.StartsWith("ms-settings:", StringComparison.Ordinal)) try { Process.Start(new ProcessStartInfo(u) { UseShellExecute = true }); } catch (System.ComponentModel.Win32Exception) { } }

        async void Cmd(Dictionary<string, object> m)
        {
            try
            {
                switch (m.S("cmd"))
                {
                    case "hello": Send(new { ev = "hello", version = Program.Version, name = Environment.MachineName, bt = await radio.State() }); break;
                    case "scan": le = m.B("le", le); br = m.B("br", br); wantScan = m.B("on"); if (!wantScan) { radio.Stop(); break; } var st = await radio.State(); Send(new { ev = "bt", bt = st }); if (radio.On) radio.Start(le, br); else Send(new { ev = "state", on = false }); break;
                    case "btOn": if (!await radio.TurnOn()) Open("ms-settings:bluetooth"); break;
                    case "pair": Open("ms-settings:bluetooth"); break;
                    case "ports": { var l = await Task.Run(() => Esp.Ports()); Send(new { ev = "ports", l }); break; }
                    case "espOpen": esp.Open(m.S("id")); break; case "espWifi": esp.Wifi(); break; case "espClose": esp.Close("Getrennt"); break; case "espSend": esp.Write(m.S("line")); break;
                    case "open": Open(m.S("url")); break;
                    case "save": using (var d = new SaveFileDialog { FileName = m.S("name"), Filter = m.S("name").EndsWith(".csv") ? "CSV-Tabelle|*.csv" : "JSON-Datei|*.json" }) if (d.ShowDialog(this) == DialogResult.OK) { File.WriteAllText(d.FileName, m.S("text").TrimStart('\ufeff'), new UTF8Encoding(true)); Send(new { ev = "saved", ok = true }); } break;
                    case "update": await Update(m.S("url"), m.S("sha256")); break;
                }
            }
            catch (Exception e) { Send(new { ev = "toast", msg = "Fehler: " + e.Message }); }
        }

        /// Update nur aus dem eigenen GitHub-Konto und nur mit passender Pruefsumme
        async Task Update(string url, string sha)
        {
            if (updating) return; if (!url.StartsWith(Repo, StringComparison.Ordinal) || sha.Length != 64) { Send(new { ev = "update", err = "Die Update-Adresse ist ungültig." }); return; }
            updating = true; try
            {
                var dir = Path.Combine(Program.Data, "Update"); Directory.CreateDirectory(dir); var f = Path.Combine(dir, "Blauzahn-Setup.exe");
                using (var w = new WebClient()) { int last = -1; w.DownloadProgressChanged += (s, e) => { if (e.ProgressPercentage != last) { last = e.ProgressPercentage; Send(new { ev = "update", pct = last }); } }; await w.DownloadFileTaskAsync(new Uri(url), f); }
                string h; using (var s = File.OpenRead(f)) using (var a = SHA256.Create()) h = BitConverter.ToString(a.ComputeHash(s)).Replace("-", ""); if (!h.Equals(sha, StringComparison.OrdinalIgnoreCase)) { File.Delete(f); throw new InvalidDataException("Prüfsumme stimmt nicht"); }
                Process.Start(new ProcessStartInfo(f, "/S /UPDATE") { UseShellExecute = true }); Close();
            }
            catch (Exception e) { Send(new { ev = "update", err = "Update fehlgeschlagen: " + e.Message }); }
            finally { updating = false; }
        }

        /// Fuer den automatischen Test: startet, prueft die Bruecke, zeigt Beispielgeraete und macht ein Bild
        async void SelfTest()
        {
            try
            {
                await Task.Delay(4000); var c = web.CoreWebView2; var r = new Dictionary<string, object> { { "version", Program.Version }, { "hello", await c.ExecuteScriptAsync("H.ready+'|'+H.version+'|'+JSON.stringify(H.bt)") }, { "notice", await c.ExecuteScriptAsync("document.querySelector('#notice').innerText") } };
                await c.ExecuteScriptAsync("H.call('scan',{on:true,le:true,br:true})"); await Task.Delay(6000); r["scan"] = await c.ExecuteScriptAsync("H.scanning+'|'+devs.size"); await c.ExecuteScriptAsync("H.call('scan',{on:false});H.call('ports')"); await Task.Delay(1500); r["ports"] = await c.ExecuteScriptAsync("JSON.stringify(ports)");
                r["probe"] = await Radio.Probe();
                if (!Esp.Host.Contains("192.168")) { await c.ExecuteScriptAsync("H.call('espWifi')"); await Task.Delay(4000); r["esp"] = await c.ExecuteScriptAsync("esp.on+'|'+(esp.info||{}).fw+'|'+[...document.querySelectorAll('#list li')].map(x=>x.innerText.replace(/\\n/g,' ')).join(';')"); await c.ExecuteScriptAsync("esp.close()"); await Task.Delay(800); r["espZu"] = await c.ExecuteScriptAsync("String(esp.on)"); }
                await c.ExecuteScriptAsync("startDemo()"); await Task.Delay(7000); r["demo"] = await c.ExecuteScriptAsync("document.querySelectorAll('#list li').length"); r["oui"] = await c.ExecuteScriptAsync("BT.oui('24:0A:C4:00:00:01')"); r["store"] = await c.ExecuteScriptAsync("store.set('t',1);store.get('t',0)");
                using (var s = File.Create(test)) await c.CapturePreviewAsync(CoreWebView2CapturePreviewImageFormat.Png, s); File.WriteAllText(test + ".json", Json.Str(r));
            }
            catch (Exception e) { File.WriteAllText(test + ".err.txt", e.ToString()); Code = 5; }
            Close();
        }
    }
}
