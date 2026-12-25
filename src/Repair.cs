using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using System.Threading;

namespace HomeCenter
{
    /// "Reparieren": sucht den Fehler selbst, behebt ihn und prueft, ob wirklich Bilder ankommen.
    /// Name, Passwort, Modus und alle Einstellungen bleiben unangetastet, nur tote Adressen werden ersetzt.
    static class Repair
    {
        static readonly HashSet<string> busy = new HashSet<string>(); static readonly Dictionary<string, double> lastAuto = new Dictionary<string, double>(); static readonly HashSet<string> learned = new HashSet<string>();
        public static bool Busy(string id) { lock (busy) return busy.Contains(id); }

        public static void Auto(string id)
        {
            lock (lastAuto) { double t; if (lastAuto.TryGetValue(id, out t) && Clock.NowMs() - t < 180000) return; lastAuto[id] = Clock.NowMs(); }
            new Thread(() => { try { Run(id, false, false); } catch { } }) { IsBackground = true }.Start();
        }

        [DllImport("iphlpapi.dll")] static extern int SendARP(uint ip, uint src, byte[] mac, ref int len);
        static string Mac(string host)
        {
            IPAddress a; if (!IPAddress.TryParse(host, out a) || a.AddressFamily != AddressFamily.InterNetwork) return "";
            try
            {
                if (Path.DirectorySeparatorChar == '\\') { var m = new byte[6]; int n = 6; return SendARP(BitConverter.ToUInt32(a.GetAddressBytes(), 0), 0, m, ref n) == 0 && n == 6 ? Net.Hex(m) : ""; }
                foreach (var l in File.ReadAllLines("/proc/net/arp")) { var p = l.Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries); if (p.Length > 3 && p[0] == host) return p[3].Replace(":", ""); }
            }
            catch { }
            return "";
        }
        /// Merkt sich die Hardware-Adresse, sobald ein Bild kam. Damit wird die Kamera nach IP-Wechsel wiedergefunden.
        public static void Learn(string id)
        {
            lock (learned) if (!learned.Add(id)) return;
            new Thread(() => { try { var c = Config.Cam(id); if (c == null) return; string m = Mac(c.Host); if (m != "" && m != "000000000000" && m != c.Mac) Config.Edit(s => c.Mac = m); } catch { } }) { IsBackground = true }.Start();
        }

        /// Wartet auf ein echtes, vollstaendiges Bild. null = ok, sonst Fehlertext
        public static CamException Frames(string url, string user, string pass, bool udp, bool audio, int ms, out string codec)
        {
            string cd = null; CamException err = null; var got = new ManualResetEvent(false);
            if (!url.StartsWith("rtsp", StringComparison.OrdinalIgnoreCase))
            {
                var r = CamStream.MakeReq(url, user, pass); var t = new Thread(() =>
                {
                    try { using (var x = r.GetResponse()) using (var s = x.GetResponseStream()) new JpegReader(s).Run(j => { if (j.Length > 100) { cd = "jpeg"; got.Set(); } }, () => got.WaitOne(0)); }
                    catch (WebException e) { var h = e.Response as HttpWebResponse; if (cd == null) err = h != null && h.StatusCode == HttpStatusCode.Unauthorized ? new CamException("Benutzername oder Passwort falsch", 401) : new CamException("Kamera antwortet nicht"); }
                    catch (Exception e) { if (cd == null) err = new CamException(e.Message); }
                    got.Set();
                }) { IsBackground = true }; t.Start(); got.WaitOne(ms); r.Abort(); codec = cd; return cd != null ? null : err ?? new CamException("Es kommen keine Bilder an");
            }
            RtspClient c; try { c = new RtspClient(url, user, pass); } catch (CamException e) { codec = null; return e; }
            var th = new Thread(() =>
            {
                try
                {
                    c.Open(); c.Options(); c.Describe(); var v = c.Video; if (v == null) throw new CamException("Kein H.264/H.265-Bild in diesem Stream");
                    var info = new VideoInfo { Codec = v.Encoding == "H264" ? "h264" : "h265" }; var dep = new Depacketizer(info, v.Clock, f => { if (f.Key) { cd = info.Codec; got.Set(); } }, () => { });
                    foreach (var k in info.Codec == "h264" ? new[] { "sprop-parameter-sets" } : new[] { "sprop-vps", "sprop-sps", "sprop-pps" }) { string s = RtspClient.FmtpGet(v.Fmtp, k); if (s != null) foreach (var x in s.Split(',')) try { if (x != "") dep.SetParam(Convert.FromBase64String(x)); } catch (FormatException) { } }
                    c.Play(udp, audio, (a, b, o, n) => { if (a || n < 13) return; int hl = 12 + (b[o] & 15) * 4; if ((b[o] & 16) != 0) { if (n < hl + 4) return; hl += 4 + 4 * (b[o + hl + 2] << 8 | b[o + hl + 3]); } int pad = (b[o] & 32) != 0 ? b[o + n - 1] : 0; if (n - hl - pad <= 0 || (b[o + 1] & 127) != v.Pt) return; dep.Packet(b, o + hl, n - hl - pad, (uint)(b[o + 4] << 24 | b[o + 5] << 16 | b[o + 6] << 8 | b[o + 7]), (b[o + 1] & 128) != 0); });
                }
                catch (CamException e) { err = e; }
                catch (Exception) { err = new CamException("Verbindung unterbrochen"); }
                got.Set();
            }) { IsBackground = true }; th.Start();
            got.WaitOne(ms); c.Dispose(); codec = cd; return cd != null ? null : err ?? new CamException("Es kommen keine Bilder an");
        }

        class Log { public readonly List<object> L = new List<object>(); public void Add(string t, bool ok) { L.Add(new { text = t, ok }); } }

        /// manual = Knopf gedrueckt. noH265 = dieser PC kann H.265 nicht anzeigen
        public static object Run(string id, bool manual, bool noH265)
        {
            var cam = Config.Cam(id); if (cam == null) throw new CamException("Kamera nicht gefunden");
            lock (busy) if (!busy.Add(id)) throw new CamException("Die Reparatur läuft schon");
            var log = new Log(); string need = "", info = ""; bool ok = false;
            try
            {
                Talk.Kill(id); Streams.Kick(id); Thread.Sleep(400); // manche Kameras erlauben nur eine Verbindung
                ok = Work(cam, log, manual, noH265, ref need, ref info);
            }
            finally { lock (busy) busy.Remove(id); lock (learned) learned.Remove(id); Streams.Kick(id); }
            return new { ok, steps = log.L, need, info };
        }

        static bool TestAll(Camera cam, string url, Log log, bool noH265, out string fix, out CamException err)
        {
            fix = ""; string codec; bool turbo = cam.Mode == "turbo";
            err = Frames(url, cam.User, cam.Pass, turbo, cam.Audio, 8000, out codec);
            if (err != null && err.Code != 401 && err.Code != 404 && url.StartsWith("rtsp", StringComparison.OrdinalIgnoreCase))
            {   // Verbindung steht, aber kein Bild: andere Uebertragungswege testen
                CamException e2; string c2;
                if (cam.Audio) { e2 = Frames(url, cam.User, cam.Pass, false, false, 8000, out c2); if (e2 == null) { err = null; codec = c2; fix = "stumm"; log.Add("Der Ton hat das Bild blockiert, Bild läuft jetzt ohne Ton", true); } }
                if (err != null && !turbo) { e2 = Frames(url, cam.User, cam.Pass, true, false, 8000, out c2); if (e2 == null) { err = null; codec = c2; fix = "udp,stumm"; log.Add("Kamera sendet nur per UDP, umgestellt", true); } }
            }
            if (err == null && codec == "h265" && noH265) { err = new CamException("Der Stream ist H.265, das kann dieser PC nicht anzeigen", 265); return false; }
            return err == null;
        }

        static bool Work(Camera cam, Log log, bool manual, bool noH265, ref string need, ref string info)
        {
            string fix = ""; CamException err = new CamException("Keine Adresse eingetragen");
            if (cam.Url != "" && TestAll(cam, cam.Url, log, noH265, out fix, out err)) { log.Add("Kamera liefert Bilder, Verbindung neu gestartet", true); if (cam.Fix != fix) Config.Edit(s => cam.Fix = fix); return true; }
            log.Add("Bisherige Adresse: " + err.Message, false);
            if (err.Code == 401) { need = "pass"; info = "Benutzername und Passwort eintragen und nochmal reparieren. Bei vielen Kameras ist das ein eigenes ONVIF-Passwort aus der Hama-App, nicht dein App-Login."; return false; }
            if (err.Code == 265 && cam.Sub != "") { string c2; if (Frames(cam.Sub, cam.User, cam.Pass, false, false, 8000, out c2) == null && c2 != "h265") { Config.Edit(s => cam.Url = cam.Sub); log.Add("Auf den kleineren H.264-Stream umgestellt", true); return true; } }
            if (err.Code == 265) { info = "Stell die Kamera in ihrer App auf H.264 um oder installiere die „HEVC-Videoerweiterungen“ aus dem Microsoft Store."; return false; }

            // 1. gleiche IP, richtige Adresse suchen
            string host = cam.Host; bool alive = false;
            if (host != "")
            {
                var r = Discovery.Probe(host, cam.User, cam.Pass, cam.Onvif); var ports = r["ports"] as int[] ?? new int[0]; alive = ports.Length > 0;
                log.Add(alive ? "Kamera antwortet unter " + host : "Unter " + host + " antwortet nichts mehr", alive);
                if (Take(cam, r, log, noH265)) return true;
                string t = r.S("info"); if (alive) { info = t; if (t.Contains("Benutzername")) { need = "pass"; return false; } }
            }
            // 2. Router hat eine neue IP vergeben? Kamera ueber ihre Hardware-Adresse wiederfinden
            if (!alive)
            {
                var own = Config.S.Cams.Where(c => c.Id != cam.Id).Select(c => c.Host).ToList(); var found = Discovery.Scan().Where(x => x.S("ip") != host && !own.Contains(x.S("ip"))).ToList();
                var same = cam.Mac != "" ? found.Where(x => Mac(x.S("ip")) == cam.Mac).ToList() : new List<Dictionary<string, object>>();
                if (same.Count == 0 && manual) same = found.Where(x => x.S("kind") == "cam").ToList();
                // Ohne sichere Zuordnung nur, wenn es genau eine Kandidatin gibt. Sonst koennte die falsche Kamera landen.
                if (same.Count == 1)
                {
                    string ip = same[0].S("ip"); log.Add("Kamera hat eine neue Adresse: " + ip, true); var r = Discovery.Probe(ip, cam.User, cam.Pass, same[0].S("onvif")); if (Take(cam, r, log, noH265)) return true;
                    info = r.S("info"); if (info.Contains("Benutzername")) need = "pass"; return false;
                }
                info = same.Count > 1 ? "Ich habe mehrere Kameras gefunden (" + string.Join(", ", same.Select(x => x.S("ip"))) + ") und weiß nicht sicher, welche es ist. Trag die richtige IP unter „Bearbeiten“ ein." : "Die Kamera ist im WLAN nicht zu finden. Steck sie 10 Sekunden aus und wieder ein, warte eine Minute und drück nochmal auf Reparieren. PC und Kamera müssen im selben WLAN sein, nicht im Gastnetz.";
                log.Add("Im WLAN gesucht, keine eindeutige Kamera gefunden", false);
            }
            return false;
        }
        static bool Take(Camera cam, Dictionary<string, object> r, Log log, bool noH265)
        {
            if (!r.B("ok")) return false; string fix; CamException err; string main = r.S("main"), sub = r.S("sub");
            if (!TestAll(cam, main, log, noH265, out fix, out err))
            {
                if (sub == "" || !TestAll(cam, sub, log, noH265, out fix, out err)) { log.Add("Adresse gefunden, aber: " + err.Message, false); return false; }
                main = sub; sub = "";
            }
            Config.Edit(s => { cam.Url = main; cam.Sub = sub; cam.Fix = fix; if (r.S("onvif") != "") { cam.Onvif = r.S("onvif"); cam.Profile = r.S("profile"); } if (r.S("ptz") != "") cam.Ptz = r.S("ptz"); });
            log.Add("Richtige Adresse gefunden, Bild kommt an", true); return true;
        }
    }
}
