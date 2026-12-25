using System;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Net;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Runtime.Versioning;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;

[assembly: AssemblyTitle("2H4Y HomeCenter")]
[assembly: AssemblyProduct("2H4Y HomeCenter")]
[assembly: AssemblyCompany("2HARD4YOU // Mittelthüringen 777")]
[assembly: AssemblyVersion(HomeCenter.Program.Version + ".0")]
[assembly: AssemblyFileVersion(HomeCenter.Program.Version + ".0")]
[assembly: TargetFramework(".NETFramework,Version=v4.6.2", FrameworkDisplayName = ".NET Framework 4.6.2")]

namespace HomeCenter
{
    static class Program
    {
        public const string Version = "1.4.1";
        [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr h);

        [STAThread]
        static int Main(string[] args)
        {
            ServicePointManager.DefaultConnectionLimit = 64; ServicePointManager.Expect100Continue = false;
            ThreadPool.SetMinThreads(64, 64); try { System.Runtime.GCSettings.LatencyMode = System.Runtime.GCLatencyMode.SustainedLowLatency; } catch { }
            if (Array.IndexOf(args, "--server") >= 0)
            {   // nur Kern, fuer Tests
                Config.Load(); Web.Start(args.Length > 1 ? int.Parse(args[1]) : 0); Console.WriteLine(Web.Url); Console.Out.Flush(); Thread.Sleep(Timeout.Infinite);
            }
            bool first; using (var mx = new Mutex(true, "2H4Y-HomeCenter-" + Environment.UserName, out first))
            using (var show = new EventWaitHandle(false, EventResetMode.AutoReset, "2H4Y-HomeCenter-show-" + Environment.UserName))
            {
                if (!first) { show.Set(); return 0; }
                Config.Load(); Web.Start(); return Gui(args, show);
            }
        }

        static int Gui(string[] args, EventWaitHandle show)
        {
            Application.EnableVisualStyles(); Application.SetCompatibleTextRenderingDefault(false);
            var f = new MainForm(Array.IndexOf(args, "--tray") >= 0);
            var t = new Thread(() => { while (show.WaitOne()) try { f.BeginInvoke((Action)f.Reveal); } catch { } }) { IsBackground = true }; t.Start();
            Application.Run(f); return 0;
        }

        public static void SetAutostart(bool on)
        {
            using (var k = Microsoft.Win32.Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\Run"))
                if (on) k.SetValue("2H4Y HomeCenter", "\"" + Assembly.GetExecutingAssembly().Location + "\" --tray"); else k.DeleteValue("2H4Y HomeCenter", false);
        }
        [DllImport("user32.dll")] public static extern bool ReleaseCapture();
        [DllImport("dwmapi.dll")] public static extern int DwmSetWindowAttribute(IntPtr h, int a, ref int v, int s);
        [DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint f);
        public static void Front(IntPtr h) { SetForegroundWindow(h); }
    }

    class MainForm : Form
    {
        WebView2 web; readonly NotifyIcon tray; bool quit, full, startHidden; FormBorderStyle oldStyle; FormWindowState oldState; readonly System.Windows.Forms.Timer awake = new System.Windows.Forms.Timer { Interval = 30000 };

        public MainForm(bool hidden)
        {
            startHidden = hidden; Text = "ISSE WO IHR NUSS IS // HOME CENTER"; BackColor = Color.FromArgb(9, 11, 18); MinimumSize = new Size(480, 420); StartPosition = FormStartPosition.CenterScreen;
            var wa = Screen.PrimaryScreen.WorkingArea; ClientSize = new Size(Math.Min(1360, wa.Width - 80), Math.Min(840, wa.Height - 100)); AutoScaleMode = AutoScaleMode.Dpi;
            try { Icon = Icon.ExtractAssociatedIcon(Assembly.GetExecutingAssembly().Location); } catch { }
            var menu = new ContextMenuStrip(); menu.Items.Add("Öffnen", null, (s, e) => Reveal()); menu.Items.Add("Beenden", null, (s, e) => { quit = true; Close(); });
            tray = new NotifyIcon { Icon = Icon, Text = "2H4Y HomeCenter", ContextMenuStrip = menu, Visible = hidden }; tray.DoubleClick += (s, e) => Reveal();
            Web.Host = c => { try { BeginInvoke((Action)(() => Cmd(c))); } catch { } };
            string clicked = ""; tray.BalloonTipClicked += (s, e) => { Reveal(); if (clicked != "" && web != null && web.CoreWebView2 != null) web.CoreWebView2.ExecuteScriptAsync("window.focusCam&&focusCam(" + Json.Str(clicked) + ")"); };
            Motion.Toast = (t, x, id) => { try { BeginInvoke((Action)(() => { clicked = id; tray.Visible = true; tray.ShowBalloonTip(8000, t, x, ToolTipIcon.Info); })); } catch { } };
            Motion.Changed = () => { try { BeginInvoke((Action)TrayIcon); } catch { } };
            awake.Tick += (s, e) => { if (Streams.AnyRec || Motion.Any) Program.SetThreadExecutionState(1); }; awake.Start(); // PC bleibt waehrend Aufnahmen wach
        }
        void TrayIcon() { tray.Visible = !Visible || Motion.Any; }
        void Cmd(string c) { if (c == "quit") { quit = true; Close(); } else if (c == "browser") OpenEdge(); }

        protected override void OnHandleCreated(EventArgs e) { base.OnHandleCreated(e); try { int on = 1; Program.DwmSetWindowAttribute(Handle, 20, ref on, 4); } catch { } }
        protected override void OnShown(EventArgs e) { base.OnShown(e); TrayIcon(); if (startHidden) { startHidden = false; Hide(); TrayIcon(); if (Motion.Any) Init(); return; } Init(); }
        public void Reveal() { Show(); if (WindowState == FormWindowState.Minimized) WindowState = FormWindowState.Normal; TrayIcon(); if (web != null) web.Visible = true; Program.Front(Handle); if (web == null) Init(); }

        async void Init()
        {
            try
            {
                var v = web = new WebView2 { Dock = DockStyle.Fill, DefaultBackgroundColor = BackColor };
                Controls.Add(v);
                var env = await CoreWebView2Environment.CreateAsync(null, Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "2H4Y HomeCenter", "WebView2"), new CoreWebView2EnvironmentOptions("--autoplay-policy=no-user-gesture-required --force_high_performance_gpu --disable-features=CalculateNativeWinOcclusion"));
                await v.EnsureCoreWebView2Async(env); var c = v.CoreWebView2; string home = "http://127.0.0.1:" + Web.Port + "/";
                c.Settings.AreDevToolsEnabled = false; c.Settings.AreDefaultContextMenusEnabled = false; c.Settings.IsStatusBarEnabled = false; c.Settings.IsZoomControlEnabled = true; c.Settings.IsPasswordAutosaveEnabled = false; c.Settings.IsGeneralAutofillEnabled = false; c.Settings.AreBrowserAcceleratorKeysEnabled = false;
                c.NavigationStarting += (s, e) => { if (!e.Uri.StartsWith(home, StringComparison.Ordinal)) e.Cancel = true; };
                c.PermissionRequested += (s, e) => { e.State = e.PermissionKind == CoreWebView2PermissionKind.Microphone && e.Uri.StartsWith(home, StringComparison.Ordinal) ? CoreWebView2PermissionState.Allow : CoreWebView2PermissionState.Deny; }; // nur das Mikrofon, nur fuer das eigene Fenster
                c.NewWindowRequested += (s, e) => { e.Handled = true; if (e.Uri.StartsWith("https://", StringComparison.Ordinal)) Process.Start(new ProcessStartInfo(e.Uri) { UseShellExecute = true }); };
                c.ContainsFullScreenElementChanged += (s, e) => Full(c.ContainsFullScreenElement);
                c.ProcessFailed += (s, e) => { if (e.ProcessFailedKind == CoreWebView2ProcessFailedKind.BrowserProcessExited) BeginInvoke((Action)(() => { Controls.Remove(v); v.Dispose(); web = null; Init(); })); else if (e.ProcessFailedKind == CoreWebView2ProcessFailedKind.RenderProcessExited || e.ProcessFailedKind == CoreWebView2ProcessFailedKind.RenderProcessUnresponsive) BeginInvoke((Action)(() => c.Reload())); };
                c.Navigate(Web.Url); v.Focus();
            }
            catch (WebView2RuntimeNotFoundException) { NoRuntime(); }
            catch (Exception e) { MessageBox.Show(this, "Das Anzeigefenster konnte nicht starten:\n" + e.Message + "\n\nIch öffne die Oberfläche stattdessen in Microsoft Edge.", Text, MessageBoxButtons.OK, MessageBoxIcon.Information); OpenEdge(); }
        }

        void NoRuntime()
        {
            if (MessageBox.Show(this, "Auf diesem PC fehlt die kostenlose Microsoft-Komponente „WebView2 Runtime“.\n\nJa = Microsoft-Downloadseite öffnen (danach HomeCenter neu starten)\nNein = vorerst in Microsoft Edge anzeigen", Text, MessageBoxButtons.YesNo, MessageBoxIcon.Information) == DialogResult.Yes) Process.Start(new ProcessStartInfo("https://developer.microsoft.com/de-de/microsoft-edge/webview2/#download") { UseShellExecute = true });
            else OpenEdge();
        }
        void OpenEdge() { try { Process.Start(new ProcessStartInfo("msedge.exe", "--app=\"" + Web.Url + "\"") { UseShellExecute = true }); } catch { Process.Start(new ProcessStartInfo(Web.Url) { UseShellExecute = true }); } }

        protected override void OnSizeChanged(EventArgs e) { base.OnSizeChanged(e); if (web != null) web.Visible = WindowState != FormWindowState.Minimized; } // minimiert = keine Last

        void Full(bool on)
        {
            if (on == full) return; full = on;
            if (on) { oldStyle = FormBorderStyle; oldState = WindowState; if (WindowState == FormWindowState.Maximized) WindowState = FormWindowState.Normal; FormBorderStyle = FormBorderStyle.None; WindowState = FormWindowState.Maximized; }
            else { WindowState = FormWindowState.Normal; FormBorderStyle = oldStyle; WindowState = oldState; }
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (!quit && e.CloseReason == CloseReason.UserClosing)
            {
                if (Config.S.Tray) { e.Cancel = true; tray.Visible = true; Hide(); if (Motion.Any) { if (web != null) web.Visible = false; return; } if (web != null) { Controls.Remove(web); web.Dispose(); web = null; } return; } // ohne Anzeige: 0 % Grafiklast, Aufnahmen laufen weiter
                if (Motion.Any && MessageBox.Show(this, "Der Bewegungswächter ist an und stoppt, wenn du das Programm schließt.\n\nTipp: Mit „Beim Schließen im Infobereich weiterlaufen“ (Einstellungen) wacht er weiter.\n\nTrotzdem schließen?", Text, MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) { e.Cancel = true; return; }
                if (Streams.AnyRec && MessageBox.Show(this, "Es läuft noch eine Aufnahme. Aufnahme beenden und schließen?", Text, MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes) { e.Cancel = true; return; }
            }
            Tv.Stop(); Streams.Kill(null); tray.Visible = false; base.OnFormClosing(e);
        }
    }
}
