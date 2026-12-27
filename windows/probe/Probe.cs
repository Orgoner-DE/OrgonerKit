// DeskBlick Probe: liest Messwerte aus Windows und gibt sie als JSON-Zeilen aus.
// Liest nur, aendert nichts. Einzige Ausnahme: Befehle "extend"/"clone" schalten einen angeschlossenen Bildschirm dazu.
// Beendet sich, sobald die Eingabe endet (also zusammen mit DeskBlick).
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Diagnostics.Eventing.Reader;
using System.Globalization;
using System.IO;
using System.Management;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;

static class Probe
{
    static readonly object outLock = new object();
    static volatile int rate = 1000;
    static volatile bool wantUsb = true, wantLog = true, wantSlow = true;
    static readonly AutoResetEvent wake = new AutoResetEvent(false);
    static readonly AutoResetEvent wakeFast = new AutoResetEvent(false);

    static int Main(string[] args)
    {
        Console.OutputEncoding = new UTF8Encoding(false);
        bool once = Array.IndexOf(args, "--once") >= 0;
        Fast fast = new Fast();
        if (once)
        {
            fast.Sample(); Thread.Sleep(1000);
            Emit(SysInfo()); Emit(fast.Sample()); Emit(Slow()); Emit(Usb()); Emit(Log());
            return 0;
        }
        Thread cmd = new Thread(Commands); cmd.IsBackground = true; cmd.Start();
        Thread slow = new Thread(SlowLoop); slow.IsBackground = true; slow.Priority = ThreadPriority.BelowNormal; slow.Start();
        fast.Sample();
        Stopwatch sw = Stopwatch.StartNew(); long next = 700;
        while (true)
        {
            long wait = next - sw.ElapsedMilliseconds;
            if (wait > 0) wakeFast.WaitOne((int)wait);
            try { Emit(fast.Sample()); } catch (Exception e) { Emit("{\"t\":\"err\",\"at\":\"fast\",\"msg\":" + J(e.Message) + "}"); }
            next = sw.ElapsedMilliseconds + rate;
        }
    }

    static void Commands()
    {
        string l;
        while ((l = Console.In.ReadLine()) != null)
        {
            l = l.Trim();
            if (l.StartsWith("rate ")) { int r; if (int.TryParse(l.Substring(5), out r) && r >= 250 && r <= 60000) { rate = r; wakeFast.Set(); } }
            else if (l == "usb") { wantUsb = true; wantSlow = true; wake.Set(); }
            else if (l == "log") { wantLog = true; wake.Set(); }
            else if (l == "slow") { wantSlow = true; wake.Set(); }
            else if (l == "extend" || l == "clone")
            {
                int rc = N.SetDisplayConfig(0, IntPtr.Zero, 0, IntPtr.Zero, 0x80u | (l == "extend" ? 4u : 2u));
                Emit("{\"t\":\"topology\",\"mode\":" + J(l) + ",\"rc\":" + rc + "}");
                Thread.Sleep(1200); wantSlow = true; wake.Set();
            }
        }
        Environment.Exit(0);
    }

    static void SlowLoop()
    {
        Part("sys", SysInfo);
        long lastSlow = -100000, lastLog = -1000000; Stopwatch sw = Stopwatch.StartNew();
        while (true)
        {
            if (wantSlow || sw.ElapsedMilliseconds - lastSlow > Math.Max(8000, rate * 8)) { wantSlow = false; Part("slow", Slow); lastSlow = sw.ElapsedMilliseconds; }
            if (wantUsb) { wantUsb = false; Part("usb", Usb); }
            if (wantLog || sw.ElapsedMilliseconds - lastLog > 120000) { wantLog = false; Part("log", Log); lastLog = sw.ElapsedMilliseconds; }
            wake.WaitOne(2000);
        }
    }
    delegate string Maker();
    static void Part(string name, Maker m) { try { Emit(m()); } catch (Exception e) { Emit("{\"t\":\"err\",\"at\":" + J(name) + ",\"msg\":" + J(e.Message) + "}"); } }
    static void Emit(string s) { lock (outLock) { Console.Out.WriteLine(s); Console.Out.Flush(); } }

    // ---------- JSON ----------
    public static string J(string s)
    {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder("\"");
        foreach (char c in s)
        {
            if (c == '"' || c == '\\') b.Append('\\').Append(c);
            else if (c < 32 || c == 0x2028 || c == 0x2029 || char.IsSurrogate(c)) b.Append("\\u").Append(((int)c).ToString("x4"));
            else b.Append(c);
        }
        return b.Append('"').ToString();
    }
    public static string D(double v) { return double.IsNaN(v) || double.IsInfinity(v) ? "null" : Math.Round(v, 1).ToString(CultureInfo.InvariantCulture); }
    public static string B(bool v) { return v ? "true" : "false"; }
    static string Join(List<string> l) { return "[" + string.Join(",", l.ToArray()) + "]"; }

    // ---------- Stammdaten ----------
    static string SysInfo()
    {
        string vendor = "", model = "", family = "", cpu = "", os = "", build = "";
        try { using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT Manufacturer,Model,SystemFamily FROM Win32_ComputerSystem")) foreach (ManagementObject o in q.Get()) { vendor = S(o, "Manufacturer"); model = S(o, "Model"); family = S(o, "SystemFamily"); } } catch (Exception) { }
        try { using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT Name FROM Win32_Processor")) foreach (ManagementObject o in q.Get()) { cpu = S(o, "Name"); break; } } catch (Exception) { }
        try { using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT Caption,BuildNumber FROM Win32_OperatingSystem")) foreach (ManagementObject o in q.Get()) { os = S(o, "Caption"); build = S(o, "BuildNumber"); } } catch (Exception) { }
        return "{\"t\":\"sys\",\"vendor\":" + J(vendor) + ",\"model\":" + J(model) + ",\"family\":" + J(family) + ",\"cpu\":" + J(cpu) + ",\"os\":" + J(os) + ",\"build\":" + J(build) + ",\"host\":" + J(Environment.MachineName) + ",\"cores\":" + Environment.ProcessorCount + "}";
    }
    static string S(ManagementBaseObject o, string p) { object v = null; try { v = o[p]; } catch (ManagementException) { } return v == null ? "" : v.ToString().Trim(); }

    // ---------- alle paar Sekunden: Laufwerke, Netz, Bildschirme ----------
    static string Slow()
    {
        List<string> dr = new List<string>();
        foreach (DriveInfo d in DriveInfo.GetDrives())
        {
            try
            {
                if (d.DriveType != DriveType.Fixed && d.DriveType != DriveType.Removable) continue;
                if (!d.IsReady || d.TotalSize == 0) continue;
                dr.Add("{\"id\":" + J(d.Name.TrimEnd('\\')) + ",\"label\":" + J(d.VolumeLabel) + ",\"total\":" + d.TotalSize + ",\"free\":" + d.TotalFreeSpace + ",\"stick\":" + B(d.DriveType == DriveType.Removable) + "}");
            }
            catch (IOException) { }
            catch (UnauthorizedAccessException) { }
        }
        List<string> ad = new List<string>(); IPAddress gw = null;
        foreach (NetworkInterface n in Nets())
        {
            string ip = null; IPInterfaceProperties p = n.GetIPProperties();
            foreach (UnicastIPAddressInformation u in p.UnicastAddresses) if (u.Address.AddressFamily == AddressFamily.InterNetwork && ip == null) ip = u.Address.ToString();
            foreach (GatewayIPAddressInformation g in p.GatewayAddresses) if (gw == null && g.Address.AddressFamily == AddressFamily.InterNetwork && !g.Address.Equals(IPAddress.Any)) gw = g.Address;
            ad.Add("{\"name\":" + J(n.Name) + ",\"kind\":" + J(n.NetworkInterfaceType == NetworkInterfaceType.Wireless80211 ? "wlan" : "lan") + ",\"ip\":" + J(ip) + ",\"speed\":" + n.Speed + "}");
        }
        string ping = "null";
        if (gw != null) try { using (Ping p = new Ping()) { PingReply r = p.Send(gw, 900); if (r.Status == IPStatus.Success) ping = r.RoundtripTime.ToString(); } } catch (Exception) { }
        return "{\"t\":\"slow\",\"drives\":" + Join(dr) + ",\"adapters\":" + Join(ad) + ",\"internet\":" + Internet() + ",\"router\":" + ping + ",\"displays\":" + Displays.List() + "}";
    }
    static object nlm; static bool nlmTried;
    static string Internet()
    {
        try
        {
            if (!nlmTried) { nlmTried = true; nlm = Activator.CreateInstance(Type.GetTypeFromCLSID(new Guid("DCB00C01-570F-4A9B-8D69-199FDBA5723B"))); }
            if (nlm == null) return "null";
            return B((bool)nlm.GetType().InvokeMember("IsConnectedToInternet", System.Reflection.BindingFlags.GetProperty, null, nlm, null));
        }
        catch (Exception) { return "null"; }
    }
    /// <summary>Netzwerkkarten, die wirklich ins Netz fuehren (mit Gateway). Gibt es keine, alle aktiven ausser Loopback.</summary>
    public static List<NetworkInterface> Nets()
    {
        List<NetworkInterface> all = new List<NetworkInterface>(), r = new List<NetworkInterface>();
        foreach (NetworkInterface n in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (n.OperationalStatus != OperationalStatus.Up || n.NetworkInterfaceType == NetworkInterfaceType.Loopback || n.NetworkInterfaceType == NetworkInterfaceType.Tunnel) continue;
            all.Add(n);
            try { foreach (GatewayIPAddressInformation g in n.GetIPProperties().GatewayAddresses) if (!g.Address.Equals(IPAddress.Any) && !g.Address.Equals(IPAddress.IPv6Any)) { r.Add(n); break; } } catch (NetworkInformationException) { }
        }
        return r.Count > 0 ? r : all;
    }

    // ---------- USB: Verteiler, HDMI-Eingaenge, Meldung "kein Bild ueber USB-C" ----------
    static string Usb()
    {
        List<string> l = new List<string>();
        using (ManagementObjectSearcher q = new ManagementObjectSearcher("SELECT Name,DeviceID,CompatibleID,Service,ConfigManagerErrorCode,PNPClass FROM Win32_PnPEntity WHERE DeviceID LIKE 'USB%'"))
            foreach (ManagementObject o in q.Get())
            {
                string id = S(o, "DeviceID"), svc = S(o, "Service").ToLowerInvariant(), cls = S(o, "PNPClass"); string comp = "";
                string[] c = null; try { c = o["CompatibleID"] as string[]; } catch (ManagementException) { }
                if (c != null) comp = string.Join(";", c).ToLowerInvariant();
                bool root = id.IndexOf("ROOT_HUB", StringComparison.OrdinalIgnoreCase) >= 0;
                string kind = root ? "root" : comp.Contains("class_11") ? "billboard" : (svc.StartsWith("usbhub") || comp.Contains("class_09")) ? "hub" : (svc == "usbvideo" || comp.Contains("class_0e")) ? "video" : comp.Contains("class_08") ? "stick" : comp.Contains("class_03") ? "eingabe" : comp.Contains("class_01") ? "ton" : (cls == "Net" || comp.Contains("class_02&subclass_0")) ? "netz" : (cls == "Display" || svc.Contains("dlcdc") || svc.Contains("displaylink")) ? "usbgrafik" : "geraet";
                if (root) continue;
                int err = 0; int.TryParse(S(o, "ConfigManagerErrorCode"), out err);
                l.Add("{\"name\":" + J(S(o, "Name")) + ",\"kind\":" + J(kind) + ",\"id\":" + J(id.Length > 60 ? id.Substring(0, 60) : id) + ",\"err\":" + err + "}");
            }
        return "{\"t\":\"usb\",\"list\":" + Join(l) + "}";
    }

    // ---------- Fehlermeldungen der letzten 24 Stunden ----------
    static string Log()
    {
        List<string> l = new List<string>();
        foreach (string ch in new string[] { "System", "Application" })
        {
            try
            {
                EventLogQuery q = new EventLogQuery(ch, PathType.LogName, "*[System[(Level=1 or Level=2) and TimeCreated[timediff(@SystemTime) <= 86400000]]]"); q.ReverseDirection = true;
                using (EventLogReader r = new EventLogReader(q))
                {
                    EventRecord e; int n = 0;
                    while (n++ < 60 && (e = r.ReadEvent()) != null) using (e)
                        {
                            string text = null, p0 = null, p1 = null;
                            try { text = e.FormatDescription(); } catch (Exception) { }
                            try { if (e.Properties.Count > 0) p0 = Convert.ToString(e.Properties[0].Value); if (e.Properties.Count > 1) p1 = Convert.ToString(e.Properties[1].Value); } catch (Exception) { }
                            if (text != null) { text = text.Replace("\r", " ").Replace("\n", " ").Trim(); if (text.Length > 240) text = text.Substring(0, 240) + "…"; }
                            if (p0 != null && p0.Length > 120) p0 = p0.Substring(0, 120); if (p1 != null && p1.Length > 120) p1 = p1.Substring(0, 120);
                            long at = e.TimeCreated.HasValue ? (long)(e.TimeCreated.Value.ToUniversalTime() - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalMilliseconds : 0;
                            l.Add("{\"at\":" + at + ",\"level\":" + (e.Level.HasValue ? (int)e.Level.Value : 2) + ",\"src\":" + J(e.ProviderName) + ",\"id\":" + e.Id + ",\"text\":" + J(text) + ",\"p0\":" + J(p0) + ",\"p1\":" + J(p1) + "}");
                        }
                }
            }
            catch (Exception) { /* Protokoll nicht lesbar: dann eben ohne */ }
        }
        return "{\"t\":\"log\",\"list\":" + Join(l) + "}";
    }
}

/// <summary>Jede Sekunde: Prozessor, Speicher, Temperatur, Grafik, Festplatte, Netz, Programme.</summary>
sealed class Fast
{
    IntPtr query = IntPtr.Zero, cIdle, cRead, cWrite, cTemp, cTempHp, cGpu;
    long[] coreIdle, coreAll; long lastTick, lastRx = -1, lastTx = -1; string lastNets = "";
    Dictionary<long, long> procTime = new Dictionary<long, long>();
    readonly Dictionary<string, string> nice = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);

    public Fast()
    {
        if (N.PdhOpenQueryW(null, IntPtr.Zero, out query) == 0)
        {
            cIdle = Add(@"\PhysicalDisk(_Total)\% Idle Time"); cRead = Add(@"\PhysicalDisk(_Total)\Disk Read Bytes/sec"); cWrite = Add(@"\PhysicalDisk(_Total)\Disk Write Bytes/sec");
            cTemp = Add(@"\Thermal Zone Information(*)\Temperature"); cTempHp = Add(@"\Thermal Zone Information(*)\High Precision Temperature"); cGpu = Add(@"\GPU Engine(*)\Utilization Percentage");
        }
        nice["System"] = "Windows"; nice["Memory Compression"] = "Windows-Speicherkomprimierung"; nice["Registry"] = "Windows-Registrierung"; nice["Secure System"] = "Windows (geschützt)";
        nice["MsMpEng.exe"] = "Windows-Virenschutz"; nice["svchost.exe"] = "Windows-Dienste"; nice["dwm.exe"] = "Windows-Bildaufbau"; nice["explorer.exe"] = "Windows-Explorer"; nice["TiWorker.exe"] = "Windows-Update"; nice["TrustedInstaller.exe"] = "Windows-Update"; nice["SearchIndexer.exe"] = "Windows-Suche"; nice["Probe.exe"] = "DeskBlick (Messung)";
    }
    IntPtr Add(string path) { IntPtr c; return N.PdhAddEnglishCounterW(query, path, IntPtr.Zero, out c) == 0 ? c : IntPtr.Zero; }
    static double One(IntPtr c)
    {
        if (c == IntPtr.Zero) return double.NaN; uint t; N.PDH_VALUE v;
        return N.PdhGetFormattedCounterValue(c, 0x200, out t, out v) == 0 && v.status <= 1 ? v.d : double.NaN;
    }
    static List<KeyValuePair<string, double>> Many(IntPtr c)
    {
        List<KeyValuePair<string, double>> r = new List<KeyValuePair<string, double>>(); if (c == IntPtr.Zero) return r;
        uint size = 0, n; uint rc = N.PdhGetFormattedCounterArrayW(c, 0x200, ref size, out n, IntPtr.Zero); if (rc != 0x800007D2 || size == 0) return r;
        IntPtr b = Marshal.AllocHGlobal((int)size);
        try
        {
            if (N.PdhGetFormattedCounterArrayW(c, 0x200, ref size, out n, b) != 0) return r;
            for (int i = 0; i < n; i++)
            {
                IntPtr p = new IntPtr(b.ToInt64() + i * 24L); if ((uint)Marshal.ReadInt32(p, 8) > 1) continue;
                r.Add(new KeyValuePair<string, double>(Marshal.PtrToStringUni(Marshal.ReadIntPtr(p)), BitConverter.Int64BitsToDouble(Marshal.ReadInt64(p, 16))));
            }
        }
        finally { Marshal.FreeHGlobal(b); }
        return r;
    }

    public string Sample()
    {
        long now = Stopwatch.GetTimestamp(); double dt = lastTick == 0 ? 0 : (now - lastTick) / (double)Stopwatch.Frequency; lastTick = now;
        StringBuilder s = new StringBuilder("{\"t\":\"fast\"");
        // Prozessor
        int n = Environment.ProcessorCount; byte[] buf = new byte[48 * Math.Max(64, n)]; int got; double cpu = double.NaN; List<string> cores = new List<string>();
        if (N.NtQuerySystemInformation(8, buf, buf.Length, out got) == 0)
        {
            int k = got / 48; bool first = coreIdle == null || coreIdle.Length != k; if (first) { coreIdle = new long[k]; coreAll = new long[k]; } double si = 0, sa = 0;
            for (int i = 0; i < k; i++)
            {
                long idle = BitConverter.ToInt64(buf, i * 48), all = BitConverter.ToInt64(buf, i * 48 + 8) + BitConverter.ToInt64(buf, i * 48 + 16), di = idle - coreIdle[i], da = all - coreAll[i]; coreIdle[i] = idle; coreAll[i] = all;
                if (first || da <= 0) continue; si += di; sa += da; cores.Add(Math.Max(0, Math.Min(100, 100.0 - 100.0 * di / da)).ToString("0", CultureInfo.InvariantCulture));
            }
            if (sa > 0) cpu = Math.Max(0, Math.Min(100, 100.0 - 100.0 * si / sa));
        }
        s.Append(",\"cpu\":").Append(Probe.D(cpu)).Append(",\"cores\":[").Append(string.Join(",", cores.ToArray())).Append("]");
        // Arbeitsspeicher
        N.MEMORYSTATUSEX m = new N.MEMORYSTATUSEX(); m.dwLength = (uint)Marshal.SizeOf(typeof(N.MEMORYSTATUSEX));
        if (N.GlobalMemoryStatusEx(ref m)) s.Append(",\"mem\":{\"used\":").Append(m.ullTotalPhys - m.ullAvailPhys).Append(",\"total\":").Append(m.ullTotalPhys).Append("}");
        // Temperatur, Grafik, Festplatte
        if (query != IntPtr.Zero) N.PdhCollectQueryData(query);
        double temp = double.NaN; foreach (KeyValuePair<string, double> t in Many(cTempHp)) temp = Pick(temp, t.Value / 10 - 273.15);
        if (double.IsNaN(temp)) foreach (KeyValuePair<string, double> t in Many(cTemp)) temp = Pick(temp, t.Value - 273.15);
        s.Append(",\"temp\":").Append(Probe.D(temp));
        double gpu = double.NaN; Dictionary<string, double> eng = new Dictionary<string, double>();
        foreach (KeyValuePair<string, double> g in Many(cGpu)) { int i = g.Key.IndexOf("luid", StringComparison.Ordinal); string key = i < 0 ? g.Key : g.Key.Substring(i); double v; eng.TryGetValue(key, out v); eng[key] = v + g.Value; }
        foreach (double v in eng.Values) if (double.IsNaN(gpu) || v > gpu) gpu = v; if (gpu > 100) gpu = 100;
        s.Append(",\"gpu\":").Append(Probe.D(gpu));
        double idl = One(cIdle); s.Append(",\"disk\":{\"busy\":").Append(Probe.D(double.IsNaN(idl) ? idl : Math.Max(0, Math.Min(100, 100 - idl)))).Append(",\"read\":").Append(Probe.D(One(cRead))).Append(",\"write\":").Append(Probe.D(One(cWrite))).Append("}");
        // Netz
        long rx = 0, tx = 0; string names = "";
        foreach (NetworkInterface ni in Probe.Nets()) try { IPv4InterfaceStatistics st = ni.GetIPv4Statistics(); rx += st.BytesReceived; tx += st.BytesSent; names += ni.Id; } catch (NetworkInformationException) { }
        bool same = names == lastNets && lastRx >= 0 && dt > 0; s.Append(",\"net\":{\"down\":").Append(same ? Probe.D(Math.Max(0, (rx - lastRx) / dt)) : "null").Append(",\"up\":").Append(same ? Probe.D(Math.Max(0, (tx - lastTx) / dt)) : "null").Append("}"); lastRx = rx; lastTx = tx; lastNets = names;
        s.Append(",\"uptime\":").Append(N.GetTickCount64() / 1000);
        s.Append(",\"top\":").Append(Top(dt, n)).Append("}");
        return s.ToString();
    }
    static double Pick(double old, double v) { if (v < 5 || v > 125) return old; return double.IsNaN(old) || v > old ? v : old; }

    sealed class App { public string Name; public int Count, Pid; public double Cpu; public long Mem; }
    int procBuf = 1 << 20;
    string Top(double dt, int ncpu)
    {
        Dictionary<string, App> apps = new Dictionary<string, App>(StringComparer.OrdinalIgnoreCase); Dictionary<long, long> seen = new Dictionary<long, long>();
        IntPtr b = IntPtr.Zero; int rc, need;
        try
        {
            while (true) { b = Marshal.AllocHGlobal(procBuf); rc = N.NtQuerySystemInformationP(5, b, procBuf, out need); if (rc != unchecked((int)0xC0000004)) break; Marshal.FreeHGlobal(b); b = IntPtr.Zero; procBuf = Math.Max(procBuf * 2, need + 65536); if (procBuf > 1 << 26) return "[]"; }
            if (rc != 0) return "[]";
            IntPtr p = b;
            while (true)
            {
                int nextOff = Marshal.ReadInt32(p); long pid = Marshal.ReadInt64(p, 80);
                if (pid != 0)
                {
                    int len = (ushort)Marshal.ReadInt16(p, 56); IntPtr sp = Marshal.ReadIntPtr(p, 64); string name = len > 0 && sp != IntPtr.Zero ? Marshal.PtrToStringUni(sp, len / 2) : pid == 4 ? "System" : "?";
                    long time = Marshal.ReadInt64(p, 40) + Marshal.ReadInt64(p, 48), key = pid ^ (Marshal.ReadInt64(p, 32) << 8), before; seen[key] = time;
                    App a; if (!apps.TryGetValue(name, out a)) { a = new App(); a.Name = name; a.Pid = (int)pid; apps[name] = a; }
                    a.Count++; a.Mem += Marshal.ReadInt64(p, 8); if (dt > 0 && procTime.TryGetValue(key, out before)) a.Cpu += (time - before) / 1e7 / dt / ncpu * 100;
                }
                if (nextOff == 0) break; p = new IntPtr(p.ToInt64() + nextOff);
            }
        }
        finally { if (b != IntPtr.Zero) Marshal.FreeHGlobal(b); }
        procTime = seen;
        List<App> l = new List<App>(apps.Values), pick = new List<App>();
        l.Sort(delegate(App x, App y) { int c = y.Cpu.CompareTo(x.Cpu); return c != 0 ? c : y.Mem.CompareTo(x.Mem); }); for (int i = 0; i < l.Count && i < 8; i++) pick.Add(l[i]);
        l.Sort(delegate(App x, App y) { return y.Mem.CompareTo(x.Mem); }); for (int i = 0; i < l.Count && i < 8; i++) if (!pick.Contains(l[i])) pick.Add(l[i]);
        List<string> o = new List<string>(); foreach (App a in pick) o.Add("{\"name\":" + Probe.J(Nice(a)) + ",\"exe\":" + Probe.J(a.Name) + ",\"n\":" + a.Count + ",\"cpu\":" + Probe.D(Math.Min(100, a.Cpu)) + ",\"mem\":" + a.Mem + "}");
        return "[" + string.Join(",", o.ToArray()) + "]";
    }
    string Nice(App a)
    {
        string r; if (nice.TryGetValue(a.Name, out r)) return r; r = a.Name.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) ? a.Name.Substring(0, a.Name.Length - 4) : a.Name;
        IntPtr h = N.OpenProcess(0x1000, false, a.Pid);
        if (h != IntPtr.Zero)
        {
            try { StringBuilder sb = new StringBuilder(1024); int len = sb.Capacity; if (N.QueryFullProcessImageNameW(h, 0, sb, ref len)) { string d = FileVersionInfo.GetVersionInfo(sb.ToString()).FileDescription; if (!string.IsNullOrEmpty(d) && d.Trim().Length > 1 && d.Length <= 60) r = d.Trim(); } } catch (Exception) { } finally { N.CloseHandle(h); }
        }
        if (nice.Count > 2000) nice.Clear(); nice[a.Name] = r; return r;
    }
}

/// <summary>Welche Bildschirme erkennt Windows, und ueber welchen Anschluss?</summary>
static class Displays
{
    static string Tech(int t)
    {
        switch (t) { case 0: return "VGA"; case 4: return "DVI"; case 5: return "HDMI"; case 6: return "intern"; case 10: return "DisplayPort"; case 11: return "intern"; case 15: return "Miracast"; case 16: return "USB-Grafik"; case 17: return "virtuell"; case unchecked((int)0x80000000): return "intern"; default: return "unbekannt"; }
    }
    static byte[] Info(int type, int size, byte[] path, int idOff, int target)
    {
        byte[] b = new byte[size]; BitConverter.GetBytes(type).CopyTo(b, 0); BitConverter.GetBytes(size).CopyTo(b, 4); Array.Copy(path, idOff, b, 8, 8); BitConverter.GetBytes(target).CopyTo(b, 16);
        return N.DisplayConfigGetDeviceInfo(b) == 0 ? b : null;
    }
    static string Str(byte[] b, int off, int chars) { string s = Encoding.Unicode.GetString(b, off, chars * 2); int z = s.IndexOf('\0'); return z >= 0 ? s.Substring(0, z) : s; }
    public static string List()
    {
        List<string> r = new List<string>(); Dictionary<string, bool> seen = new Dictionary<string, bool>();
        // erst die eingeschalteten (2), dann angeschlossene, aber abgeschaltete (1 = alle Wege)
        foreach (uint flag in new uint[] { 2, 1 })
        {
            uint np, nm; if (N.GetDisplayConfigBufferSizes(flag, out np, out nm) != 0) continue; byte[] paths = new byte[np * 72 + 72], modes = new byte[nm * 64 + 64];
            if (N.QueryDisplayConfig(flag, ref np, paths, ref nm, modes, IntPtr.Zero) != 0) continue;
            for (int i = 0; i < np; i++)
            {
                byte[] p = new byte[72]; Array.Copy(paths, i * 72, p, 0, 72); int tid = BitConverter.ToInt32(p, 28), tech = BitConverter.ToInt32(p, 36); bool avail = BitConverter.ToInt32(p, 60) != 0, active = (BitConverter.ToInt32(p, 68) & 1) != 0;
                if (flag == 1 && (active || !avail)) continue; string key = BitConverter.ToString(p, 20, 12); if (seen.ContainsKey(key)) continue; seen[key] = true;
                byte[] t = Info(2, 420, p, 20, tid); string name = t == null ? "" : Str(t, 36, 64); if (t != null) tech = BitConverter.ToInt32(t, 24);
                int w = 0, h = 0, x = 0, y = 0; double hz = 0; string gdi = "";
                if (active)
                {
                    int mi = BitConverter.ToInt32(p, 12); if (mi >= 0 && mi < nm && BitConverter.ToInt32(modes, mi * 64) == 1) { w = BitConverter.ToInt32(modes, mi * 64 + 16); h = BitConverter.ToInt32(modes, mi * 64 + 20); x = BitConverter.ToInt32(modes, mi * 64 + 28); y = BitConverter.ToInt32(modes, mi * 64 + 32); }
                    uint num = BitConverter.ToUInt32(p, 48), den = BitConverter.ToUInt32(p, 52); if (den != 0) hz = num / (double)den; byte[] src = Info(1, 84, p, 0, BitConverter.ToInt32(p, 8)); if (src != null) gdi = Str(src, 20, 32);
                }
                r.Add("{\"name\":" + Probe.J(name) + ",\"tech\":" + Probe.J(Tech(tech)) + ",\"active\":" + Probe.B(active) + ",\"w\":" + w + ",\"h\":" + h + ",\"x\":" + x + ",\"y\":" + y + ",\"hz\":" + Probe.D(hz) + ",\"gdi\":" + Probe.J(gdi) + "}");
            }
        }
        return "[" + string.Join(",", r.ToArray()) + "]";
    }
}

static class N
{
    [StructLayout(LayoutKind.Sequential)] public struct MEMORYSTATUSEX { public uint dwLength, dwMemoryLoad; public ulong ullTotalPhys, ullAvailPhys, ullTotalPageFile, ullAvailPageFile, ullTotalVirtual, ullAvailVirtual, ullAvailExtendedVirtual; }
    [StructLayout(LayoutKind.Explicit, Size = 16)] public struct PDH_VALUE { [FieldOffset(0)] public uint status; [FieldOffset(8)] public double d; }
    [DllImport("kernel32.dll")] public static extern bool GlobalMemoryStatusEx(ref MEMORYSTATUSEX m);
    [DllImport("kernel32.dll")] public static extern ulong GetTickCount64();
    [DllImport("kernel32.dll", SetLastError = true)] public static extern IntPtr OpenProcess(uint access, bool inherit, int pid);
    [DllImport("kernel32.dll")] public static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)] public static extern bool QueryFullProcessImageNameW(IntPtr h, uint flags, StringBuilder name, ref int len);
    [DllImport("ntdll.dll")] public static extern int NtQuerySystemInformation(int cls, byte[] buf, int len, out int ret);
    [DllImport("ntdll.dll", EntryPoint = "NtQuerySystemInformation")] public static extern int NtQuerySystemInformationP(int cls, IntPtr buf, int len, out int ret);
    [DllImport("pdh.dll", CharSet = CharSet.Unicode)] public static extern uint PdhOpenQueryW(string src, IntPtr user, out IntPtr q);
    [DllImport("pdh.dll", CharSet = CharSet.Unicode)] public static extern uint PdhAddEnglishCounterW(IntPtr q, string path, IntPtr user, out IntPtr c);
    [DllImport("pdh.dll")] public static extern uint PdhCollectQueryData(IntPtr q);
    [DllImport("pdh.dll")] public static extern uint PdhGetFormattedCounterValue(IntPtr c, uint fmt, out uint type, out PDH_VALUE v);
    [DllImport("pdh.dll", CharSet = CharSet.Unicode)] public static extern uint PdhGetFormattedCounterArrayW(IntPtr c, uint fmt, ref uint size, out uint count, IntPtr items);
    [DllImport("user32.dll")] public static extern int GetDisplayConfigBufferSizes(uint flags, out uint paths, out uint modes);
    [DllImport("user32.dll")] public static extern int QueryDisplayConfig(uint flags, ref uint np, [Out] byte[] paths, ref uint nm, [Out] byte[] modes, IntPtr topology);
    [DllImport("user32.dll")] public static extern int DisplayConfigGetDeviceInfo([In, Out] byte[] packet);
    [DllImport("user32.dll")] public static extern int SetDisplayConfig(uint np, IntPtr paths, uint nm, IntPtr modes, uint flags);
}
