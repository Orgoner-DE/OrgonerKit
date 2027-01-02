using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Ports;
using System.Linq;
using System.Management;
using System.Net;
using System.Net.Http;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace Blauzahn
{
    /// ESP32 als zweiter Empfaenger: USB (COM-Port) oder sein eigenes WLAN
    sealed class Esp
    {
        readonly Action<object> send; SerialPort port; volatile int run; volatile bool wifi; public static string Host = "http://192.168.4.1"; static readonly HttpClient http = new HttpClient { Timeout = TimeSpan.FromSeconds(4) };
        public Esp(Action<object> s) { send = s; }

        public static object[] Ports()
        {
            var names = new Dictionary<string, object[]>(StringComparer.OrdinalIgnoreCase);
            try { using (var q = new ManagementObjectSearcher("SELECT Name, DeviceID FROM Win32_PnPEntity WHERE Name LIKE '%(COM%'")) foreach (ManagementBaseObject o in q.Get()) { string n = Convert.ToString(o["Name"]), id = Convert.ToString(o["DeviceID"]); var m = Regex.Match(n, @"\((COM\d+)\)"); if (m.Success) names[m.Groups[1].Value] = new object[] { n.Replace(m.Value, "").Trim(), Regex.IsMatch(id, "VID_(303A|10C4|1A86)", RegexOptions.IgnoreCase) }; } } catch (ManagementException) { } catch (System.Runtime.InteropServices.COMException) { }
            return SerialPort.GetPortNames().Distinct().OrderBy(x => x.Length).ThenBy(x => x).Select(p => { object[] i; bool k = names.TryGetValue(p, out i); return (object)new { id = p, name = k ? i[0] : "Serieller Anschluss", esp = k && (bool)i[1] }; }).ToArray();
        }

        public void Open(string id)
        {
            Shut(); int me = run; State("connecting", "usb", null);
            Task.Run(() =>
            {
                SerialPort p = null; try { p = new SerialPort(id, 115200, Parity.None, 8, StopBits.One) { DtrEnable = false, RtsEnable = false, ReadBufferSize = 65536, WriteTimeout = 1000, ReadTimeout = 500 }; p.Open(); }
                catch (Exception e) { if (p != null) p.Dispose(); State("closed", "", e is UnauthorizedAccessException ? "Der Anschluss ist belegt. Schließe andere Programme, die ihn nutzen." : "Der Anschluss ließ sich nicht öffnen: " + e.Message); return; }
                if (me != run) { p.Dispose(); return; } port = p; State("open", "usb", null); var sb = new StringBuilder(); var b = new byte[16384];
                try { while (me == run) { int n; try { n = p.BaseStream.Read(b, 0, b.Length); } catch (TimeoutException) { continue; } if (n <= 0) continue; sb.Append(Encoding.ASCII.GetString(b, 0, n)); var l = Lines(sb); if (l.Count > 0) send(new { ev = "espLines", l }); } }
                catch (Exception e) when (e is IOException || e is InvalidOperationException || e is UnauthorizedAccessException || e is OperationCanceledException) { if (me == run) Close("USB-Verbindung getrennt"); }
            });
        }
        public static List<string> Lines(StringBuilder sb)
        {
            var l = new List<string>(); string s = sb.ToString(); int e = s.LastIndexOf('\n'); if (e < 0) { if (sb.Length > 16384) sb.Clear(); return l; }
            foreach (var x in s.Substring(0, e).Split('\n')) { var t = x.Trim(); if (t.StartsWith("{", StringComparison.Ordinal)) l.Add(t); } sb.Clear(); sb.Append(s, e + 1, s.Length - e - 1); return l;
        }

        public void Write(string line)
        {
            if (line.Length > 400) return; var p = port; bool w = wifi;
            Task.Run(async () => { try { if (p != null) { var b = Encoding.ASCII.GetBytes(line + "\n"); p.Write(b, 0, b.Length); } else if (w) { var r = await http.PostAsync(Host + "/api/cmd", new StringContent(line, Encoding.ASCII, "application/json")); send(new { ev = "espLines", l = new[] { await r.Content.ReadAsStringAsync() } }); } } catch (Exception) { } });
        }

        public void Wifi()
        {
            Shut(); int me = run; State("connecting", "wifi", null);
            Task.Run(async () =>
            {
                long seq = 0, boot = -1; int fail = 0; bool open = false;
                while (me == run)
                {
                    try { var j = Json.Obj(await http.GetStringAsync(Host + "/api/poll?s=" + seq)); if (me != run) return; if (!open) { open = wifi = true; State("open", "wifi", null); } long bt = Convert.ToInt64(j["boot"]); if (bt != boot) { boot = bt; seq = 0; } else seq = Convert.ToInt64(j["seq"]); var l = (object[])j["l"]; if (l.Length > 0) send(new { ev = "espLines", l }); fail = 0; }
                    catch (Exception) { if (++fail >= (open ? 5 : 2)) { if (me == run) { bool o = open; Close(o ? "WLAN-Verbindung zum ESP32 verloren" : "Der ESP32 antwortet nicht. Ist der PC im Netz „BLAUZAHN-…“?"); } return; } }
                    await Task.Delay(fail > 0 ? 1200 : 500);
                }
            });
        }
        void Shut() { run++; wifi = false; var p = port; port = null; if (p != null) Task.Run(() => { try { p.Dispose(); } catch (Exception) { } }); }
        public void Close(string msg) { Shut(); if (msg != null) State("closed", "", msg); }
        void State(string s, string via, string msg) { send(msg == null ? (object)new { ev = "esp", state = s, via } : new { ev = "esp", state = s, via, msg }); }
    }
}
