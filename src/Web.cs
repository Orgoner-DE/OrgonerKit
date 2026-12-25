using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Reflection;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace HomeCenter
{
    /// Kleiner Server nur fuer das eigene Fenster (127.0.0.1 + Einmal-Schluessel, von aussen nicht erreichbar)
    static class Web
    {
        static TcpListener srv; public static int Port; public static string Token; public static Action<string> Host = _ => { };
        public static string Url { get { return "http://127.0.0.1:" + Port + "/?t=" + Token; } }
        static readonly Dictionary<string, Func<Dictionary<string, object>, object>> api = new Dictionary<string, Func<Dictionary<string, object>, object>>();

        public static void Start(int port = 0)
        {
            var b = new byte[24]; using (var r = RandomNumberGenerator.Create()) r.GetBytes(b); Token = Net.Hex(b);
            srv = new TcpListener(IPAddress.Loopback, port); srv.Start(64); Port = ((IPEndPoint)srv.LocalEndpoint).Port; Routes();
            new Thread(() => { while (true) { try { var c = srv.AcceptTcpClient(); new Thread(() => { try { Handle(c); } catch { } finally { try { c.Close(); } catch { } } }) { IsBackground = true }.Start(); } catch (SocketException) { return; } catch (ObjectDisposedException) { return; } } }) { IsBackground = true }.Start();
        }

        static void Handle(TcpClient c)
        {
            c.NoDelay = true; c.ReceiveTimeout = 10000; c.SendTimeout = 15000; var s = c.GetStream(); var bs = new BufferedStream(s, 16384);
            string first = Line(bs); if (first == null) return; var m = Regex.Match(first, @"^(GET|POST) (\S+) HTTP/1"); if (!m.Success) return;
            var h = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase); string l; while (!string.IsNullOrEmpty(l = Line(bs))) { int i = l.IndexOf(':'); if (i > 0) h[l.Substring(0, i).Trim()] = l.Substring(i + 1).Trim(); }
            string me = "127.0.0.1:" + Port, v; if (!h.TryGetValue("Host", out v) || v != me) { Reply(s, 403, "text/plain", "nein"); return; }
            string path = m.Groups[2].Value, q = ""; int qi = path.IndexOf('?'); if (qi >= 0) { q = path.Substring(qi + 1); path = path.Substring(0, qi); }
            if (path == "/" && Q(q, "t") == Token) { Reply(s, 302, "text/plain", "", "Set-Cookie: hc=" + Token + "; Path=/; HttpOnly; SameSite=Strict\r\nLocation: /\r\n"); return; }
            string ck; h.TryGetValue("Cookie", out ck); if (ck == null || !Regex.IsMatch(ck, @"(^|;\s*)hc=" + Token + "(;|$)")) { Reply(s, 403, "text/plain; charset=utf-8", "Bitte über das Programm öffnen."); return; }
            string org; if (h.TryGetValue("Origin", out org) && org != "http://" + me) { Reply(s, 403, "text/plain", "nein"); return; }
            if (path == "/mic") { if (org == null) return; Mic(c, s, bs, h, Q(q, "id")); return; }
            if (path == "/ws") { if (org == null) return; WebSocket(c, s, bs, h, Q(q, "id"), Q(q, "q")); return; }
            if (m.Groups[1].Value == "POST" && path.StartsWith("/api/"))
            {
                int n; h.TryGetValue("Content-Length", out v); int.TryParse(v ?? "0", out n); if (n < 0 || n > 60000000) return; var b = new byte[n]; int o = 0; while (o < n) { int r = bs.Read(b, o, n - o); if (r <= 0) return; o += r; }
                Func<Dictionary<string, object>, object> f; if (!api.TryGetValue(path.Substring(5), out f)) { Reply(s, 404, "text/plain", ""); return; }
                object res; try { res = f(path == "/api/snap" || path == "/api/pad/load" || path == "/api/talk" || path == "/api/motion/event" ? new Dictionary<string, object> { { "name", Q(q, "name") }, { "n", Q(q, "n") }, { "id", Q(q, "id") }, { "raw", b } } : Json.Obj(n == 0 ? "{}" : Encoding.UTF8.GetString(b))) ?? new { ok = true }; }
                catch (Exception e) { res = new { error = e is CamException ? e.Message : "Fehler: " + e.Message }; }
                Reply(s, 200, "application/json; charset=utf-8", Json.Str(res)); return;
            }
            var pm = Regex.Match(path, @"^/pad/(\d{1,2})$"); if (pm.Success) { string pf = Pads.Audio(int.Parse(pm.Groups[1].Value)); if (File.Exists(pf)) Reply(s, 200, "application/octet-stream", File.ReadAllBytes(pf), "Cache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n"); else Reply(s, 404, "text/plain", ""); return; }
            if (path == "/shot") { string sf = Path.GetFileName(Q(q, "f")), sp = Path.Combine(Config.SnapDir, sf); if (Regex.IsMatch(sf, @"^[\w\-]+\.jpg$") && File.Exists(sp)) Reply(s, 200, "image/jpeg", File.ReadAllBytes(sp)); else Reply(s, 404, "text/plain", ""); return; }
            string file = path == "/" ? "index.html" : path.Substring(1); var a = Regex.IsMatch(file, @"^[a-z0-9.\-]+$") ? Assembly.GetExecutingAssembly().GetManifestResourceStream("ui." + file) : null;
            if (a == null) { Reply(s, 404, "text/plain", ""); return; }
            var ms = new MemoryStream(); a.CopyTo(ms); string ct = file.EndsWith(".html") ? "text/html; charset=utf-8" : file.EndsWith(".js") ? "text/javascript; charset=utf-8" : file.EndsWith(".css") ? "text/css; charset=utf-8" : file.EndsWith(".svg") ? "image/svg+xml" : "image/png";
            Reply(s, 200, ct, ms.ToArray(), "Content-Security-Policy: default-src 'self'; img-src 'self' data: blob:; connect-src 'self' ws://" + me + "; frame-ancestors 'none'\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\n");
        }
        static string Q(string q, string k) { foreach (var p in q.Split('&')) { int i = p.IndexOf('='); if (i > 0 && p.Substring(0, i) == k) return Uri.UnescapeDataString(p.Substring(i + 1)); } return ""; }
        static string Line(Stream s) { var sb = new StringBuilder(); for (; ; ) { int c = s.ReadByte(); if (c < 0) return null; if (c == '\n') return sb.ToString().TrimEnd('\r'); sb.Append((char)c); if (sb.Length > 16384) return null; } }
        static void Reply(Stream s, int code, string ct, string body, string extra = "") { Reply(s, code, ct, Encoding.UTF8.GetBytes(body), extra); }
        static void Reply(Stream s, int code, string ct, byte[] body, string extra = "") { var h = Encoding.ASCII.GetBytes("HTTP/1.1 " + code + " X\r\nContent-Type: " + ct + "\r\nContent-Length: " + body.Length + "\r\nConnection: close\r\n" + extra + "\r\n"); s.Write(h, 0, h.Length); s.Write(body, 0, body.Length); }

        static void Ws(Stream s, int op, byte[] d, object l)
        {
            byte[] h; if (d.Length < 126) h = new[] { (byte)(0x80 | op), (byte)d.Length }; else if (d.Length < 65536) h = new byte[] { (byte)(0x80 | op), 126, (byte)(d.Length >> 8), (byte)d.Length }; else h = new byte[] { (byte)(0x80 | op), 127, 0, 0, 0, 0, (byte)(d.Length >> 24), (byte)(d.Length >> 16), (byte)(d.Length >> 8), (byte)d.Length };
            lock (l) { if (d.Length < 1400) { var x = new byte[h.Length + d.Length]; h.CopyTo(x, 0); d.CopyTo(x, h.Length); s.Write(x, 0, x.Length); } else { s.Write(h, 0, h.Length); s.Write(d, 0, d.Length); } }
        }
        /// Mikrofon -> Kamera. Solange die Verbindung offen ist, wird gesprochen.
        static void Mic(TcpClient c, Stream s, Stream inp, Dictionary<string, string> h, string id)
        {
            string k; if (!h.TryGetValue("Sec-WebSocket-Key", out k) || Config.Cam(id) == null) return; string acc; using (var sh = SHA1.Create()) acc = Convert.ToBase64String(sh.ComputeHash(Encoding.ASCII.GetBytes(k + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")));
            var r = Encoding.ASCII.GetBytes("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acc + "\r\n\r\n"); s.Write(r, 0, r.Length); var l = new object(); Talk t;
            try { t = Talk.Open(id); } catch (CamException e) { Ws(s, 1, Encoding.UTF8.GetBytes(Json.Str(new { err = e.Message })), l); Ws(s, 8, new byte[0], l); return; }
            c.ReceiveTimeout = 3000; t.LiveStart(); Ws(s, 1, Encoding.UTF8.GetBytes("{\"ready\":true}"), l); // kommt 3 s nichts, wird das Mikrofon sicher geschlossen
            try
            {
                var m = new byte[4]; while (!t.Dead) { int a = inp.ReadByte(), b = inp.ReadByte(); if (a < 0 || b < 0 || (a & 15) == 8) break; int n = b & 127; if (n == 126) n = inp.ReadByte() << 8 | inp.ReadByte(); else if (n == 127) break; if ((b & 128) == 0 || n < 0) break; var d = new byte[n + 4]; int o = 0; while (o < d.Length) { int x = inp.Read(d, o, d.Length - o); if (x <= 0) return; o += x; } var p = new byte[n]; for (int i = 0; i < n; i++) p[i] = (byte)(d[i + 4] ^ d[i & 3]); if ((a & 15) == 2) t.LivePush(p, n); }
                if (t.Dead) Ws(s, 1, Encoding.UTF8.GetBytes(Json.Str(new { err = "Die Kamera hat den Sprechkanal beendet" })), l);
            }
            catch (IOException) { }
            finally { t.LiveEnd(); }
        }
        static void WebSocket(TcpClient c, Stream s, Stream inp, Dictionary<string, string> h, string id, string q)
        {
            string k; if (!h.TryGetValue("Sec-WebSocket-Key", out k) || Config.Cam(id) == null) return; string acc; using (var sh = SHA1.Create()) acc = Convert.ToBase64String(sh.ComputeHash(Encoding.ASCII.GetBytes(k + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")));
            var r = Encoding.ASCII.GetBytes("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + acc + "\r\n\r\n"); s.Write(r, 0, r.Length);
            c.ReceiveTimeout = 0; c.SendBufferSize = 1 << 20; var sub = new Subscriber(); var st = Streams.Get(id, q == "sub" ? "sub" : "main", sub); var l = new object();
            new Thread(() =>
            {   // Browser sendet nichts ausser Close/Ping
                try { for (; ; ) { int a = inp.ReadByte(), b = inp.ReadByte(); if (a < 0 || b < 0 || (a & 15) == 8) break; int n = b & 127; if (n == 126) n = inp.ReadByte() << 8 | inp.ReadByte(); else if (n == 127) break; for (int i = 0; i < n + 4; i++) if (inp.ReadByte() < 0) break; } } catch { }
                sub.Closed = true; sub.Signal.Set();
            }) { IsBackground = true }.Start();
            try { while (!sub.Closed && !st.Dead) { object o = sub.Take(); if (o == null) { sub.Signal.WaitOne(1000); continue; } var b = o as byte[]; if (b != null) Ws(s, 2, b, l); else Ws(s, 1, Encoding.UTF8.GetBytes((string)o), l); } }
            finally { sub.Closed = true; st.Remove(sub); }
        }

        static object CamView(Camera c) { var r = Streams.Rec(c.Id); return new { c.Id, c.Name, c.Url, c.Sub, c.User, HasPass = c.PassEnc != "", c.Mode, c.Ptz, c.Onvif, c.Profile, c.Audio, Rec = r != null, RecSince = r != null ? r.RecSince : 0 }; }
        static Camera Need(Dictionary<string, object> d) { var c = Config.Cam(d.S("id")); if (c == null) throw new CamException("Kamera nicht gefunden"); return c; }
        static Device NeedDev(Dictionary<string, object> d) { var c = Config.Dev(d.S("id")); if (c == null) throw new CamException("Gerät nicht gefunden"); return c; }
        static string CleanUrl(string u) { u = u.Trim(); if (u != "" && !Regex.IsMatch(u, @"^(rtsp|http|https)://[^\s]+$", RegexOptions.IgnoreCase)) throw new CamException("Adresse muss mit rtsp:// oder http:// beginnen"); return u; }

        static void Routes()
        {
            api["state"] = d => new { version = Program.Version, cams = Config.S.Cams.ConvertAll(CamView), devices = Config.S.Devices.ConvertAll(x => (object)new { x.Id, x.Name, x.Ip, x.Ver, HasKey = x.KeyEnc != "" }), settings = new { Config.S.AutoUpdate, Config.S.Hd, Config.S.Tray, Config.S.Autostart, Config.S.Columns, RecDir = Config.RecDir, SnapDir = Config.SnapDir }, update = Update.Last };
            api["scan"] = d => Discovery.Scan();
            api["probe"] = d =>
            {
                string h = d.S("host").Trim(); if (!Regex.IsMatch(h, @"^[A-Za-z0-9.\-]+(:\d+)?$")) throw new CamException("Bitte eine IP-Adresse wie 192.168.178.40 eingeben");
                string pw = d.S("pass"); if (pw == "" && d.S("id") != "") pw = Need(d).Pass; return Discovery.Probe(h, d.S("user"), pw, d.S("onvif"));
            };
            api["cam/save"] = d =>
            {
                string id = d.S("Id"), url = CleanUrl(d.S("Url")), sub = CleanUrl(d.S("Sub")); if (url == "") throw new CamException("Stream-Adresse fehlt"); bool neu = id == ""; if (neu) id = Guid.NewGuid().ToString("N").Substring(0, 10);
                Config.Edit(s =>
                {
                    var c = s.Cams.Find(x => x.Id == id); if (c == null) { if (!neu) throw new CamException("Kamera nicht gefunden"); c = new Camera { Id = id }; s.Cams.Add(c); }
                    c.Name = d.S("Name").Trim() == "" ? "Kamera " + s.Cams.Count : d.S("Name").Trim(); if (c.Url != url) { c.Fix = ""; c.Mac = ""; } c.Url = url; c.Sub = sub; c.User = d.S("User"); if (d.S("Pass") != "") c.Pass = d.S("Pass"); if (d.B("ClearPass")) c.PassEnc = "";
                    string mo = d.S("Mode"); c.Mode = mo == "turbo" || mo == "weit" ? mo : "auto"; c.Onvif = d.S("Onvif"); c.Profile = d.S("Profile"); c.Ptz = d.S("Ptz"); c.Audio = d.B("Audio", true);
                });
                Streams.Kill(id); Talk.Kill(id); return new { id };
            };
            api["cam/delete"] = d => { var c = Need(d); Streams.Kill(c.Id); Config.Edit(s => s.Cams.Remove(c)); return null; };
            api["cam/move"] = d => { var c = Need(d); Config.Edit(s => { int i = s.Cams.IndexOf(c), n = Math.Max(0, Math.Min(s.Cams.Count - 1, i + (int)d.N("by"))); s.Cams.RemoveAt(i); s.Cams.Insert(n, c); }); return null; };
            api["ptz"] = d => { Discovery.PtzMove(Need(d), d.N("x"), d.N("y"), d.N("z")); return null; };
            api["radio"] = d => Discovery.Radio(Need(d).Host);
            api["rec"] = d =>
            {
                var c = Need(d); var r = Streams.Rec(c.Id); if (d.B("on")) { if (r == null) Streams.Get(c.Id, "main").StartRec(Config.RecDir, Config.Safe(c.Name)); return null; }
                Motion.Forget(c.Id); string f = r != null ? r.StopRec() : ""; return new { file = f != "" && File.Exists(f) ? Path.GetFileName(f) : "" };
            };
            api["snap"] = d => { var b = (byte[])d["raw"]; if (b.Length < 100 || b[0] != 0xFF || b[1] != 0xD8) throw new CamException("Kein Bild"); Directory.CreateDirectory(Config.SnapDir); string f = Config.Safe(d.S("name")) + "_" + DateTime.Now.ToString("yyyy-MM-dd_HH-mm-ss-fff") + ".jpg"; File.WriteAllBytes(Path.Combine(Config.SnapDir, f), b); return new { file = f }; };
            api["open"] = d => { string p = d.S("what") == "snap" ? Config.SnapDir : Config.RecDir; Directory.CreateDirectory(p); Process.Start(new ProcessStartInfo("explorer.exe", "\"" + p + "\"")); return null; };
            api["dev/save"] = d =>
            {
                string id = d.S("Id").Trim(), ip = d.S("Ip").Trim(), key = d.S("Key").Trim(), ver = d.S("Ver"); IPAddress a; if (!Regex.IsMatch(id, @"^[A-Za-z0-9]{10,40}$")) throw new CamException("Geräte-ID fehlt oder ist ungültig"); if (!IPAddress.TryParse(ip, out a)) throw new CamException("IP-Adresse ungültig"); if (key != "" && key.Length != 16) throw new CamException("Der lokale Schlüssel muss 16 Zeichen haben");
                Config.Edit(s => { var x = s.Devices.Find(y => y.Id == id); if (x == null) { if (key == "") throw new CamException("Lokaler Schlüssel fehlt"); s.Devices.Add(x = new Device { Id = id }); } x.Name = d.S("Name").Trim() == "" ? "Gerät" : d.S("Name").Trim(); x.Ip = ip; x.Ver = ver == "3.4" ? "3.4" : "3.3"; if (key != "") x.Key = key; }); return null;
            };
            api["dev/delete"] = d => { var x = NeedDev(d); Config.Edit(s => s.Devices.Remove(x)); return null; };
            api["dev/status"] = d => new { dps = Tuya.Status(NeedDev(d)) };
            api["dev/set"] = d => { Tuya.Set(NeedDev(d), d.S("dp"), d["val"]); return null; };
            api["repair"] = d => Repair.Run(Need(d).Id, true, d.B("noH265"));
            api["cam/login"] = d => { var c = Need(d); Config.Edit(s => { c.User = d.S("user").Trim(); if (d.S("pass") != "") c.Pass = d.S("pass"); }); return null; };
            api["motion"] = d => Motion.Get();
            api["motion/set"] = d =>
            {
                Func<string, string, string> tm = (k, old) => Regex.IsMatch(d.S(k), @"^([01]\d|2[0-3]):[0-5]\d$") ? d.S(k) : old;
                Motion.Edit(m => { m.Sens = (int)Math.Max(1, Math.Min(3, d.N("Sens", m.Sens))); m.Always = d.B("Always", m.Always); m.From = tm("From", m.From); m.To = tm("To", m.To); m.Notify = d.B("Notify", m.Notify); m.Snap = d.B("Snap", m.Snap); m.Rec = d.B("Rec", m.Rec); m.Sound = d.B("Sound", m.Sound); if (d.S("cam") != "") { m.Cams.Remove(d.S("cam")); if (d.B("on") && Config.Cam(d.S("cam")) != null) m.Cams.Add(d.S("cam")); } if (d.B("clear")) m.Events.Clear(); });
                return Motion.Get();
            };
            api["motion/event"] = d => new { fresh = Motion.Event(Need(d), (byte[])d["raw"]) };
            api["motion/test"] = d => { Motion.Toast("HomeCenter", "So sieht eine Bewegungsmeldung aus.", ""); return null; };
            api["tv/find"] = d => Tv.Find();
            api["tv/state"] = d => new { tv = Tv.State() };
            api["tv/play"] = d => new { tv = Tv.Play(d.S("dev"), Need(d).Id) };
            api["tv/stop"] = d => { Tv.Stop(); return null; };
            api["tv/mirror"] = d => { Process.Start(new ProcessStartInfo("ms-settings-connectabledevices:devicediscovery") { UseShellExecute = true }); return null; };
            api["fx"] = d => CamCtl.FxGet();
            api["fx/set"] = d => { var f = d["f"] as Dictionary<string, object>; if (f == null) throw new CamException("Ungültiger Filter"); CamCtl.FxSet(Need(d).Id, f); return null; };
            api["ir"] = d => { string st = CamCtl.Ir(Need(d)); return new { state = st }; };
            api["ir/set"] = d => { CamCtl.IrSet(Need(d), d.B("on")); return new { state = d.B("on") ? "on" : "off" }; };
            api["hud"] = d => CamCtl.HudGet();
            api["hud/set"] = d => { CamCtl.HudSet(d); return null; };
            api["ctl"] = d => CamCtl.Get(Need(d));
            api["ctl/set"] = d => { CamCtl.Set(Need(d), d.S("key"), d.S("val")); return null; };
            api["ctl/restore"] = d => new { n = CamCtl.Restore(Need(d)) };
            api["pads"] = d => Pads.Get();
            api["pads/set"] = d => { Pads.Edit(b => { if (d.ContainsKey("Boost")) b.Boost = Math.Max(0, Math.Min(18, d.N("Boost"))); if (d.ContainsKey("Target")) b.Target = d.S("Target"); if (d.ContainsKey("Open")) b.Open = d.B("Open"); }); return null; };
            api["pad/load"] = d => { Pads.Load((int)d.N("n"), d.S("name"), (byte[])d["raw"]); return null; };
            api["pad/edit"] = d => { int n = (int)d.N("n"); Pads.Edit(b => { var p = b.Pads.Find(x => x.N == n); if (p == null) return; if (d.S("name").Trim() != "") p.Name = d.S("name").Trim(); p.Db = Math.Max(-24, Math.Min(12, d.N("db", p.Db))); }); return null; };
            api["pad/clear"] = d => { Pads.Clear((int)d.N("n")); return null; };
            api["talk/open"] = d => { Talk.Open(Need(d).Id); return null; };
            api["talk"] = d => { Talk.Open(Need(d).Id).Play((byte[])d["raw"]); return null; };
            api["talk/stop"] = d => { Talk.Stop(d.S("id")); return null; };
            api["settings"] = d => { Config.Edit(s => { s.AutoUpdate = d.B("AutoUpdate", s.AutoUpdate); s.Tray = d.B("Tray", s.Tray); s.Hd = d.B("Hd", s.Hd); s.Columns = (int)d.N("Columns", s.Columns); if (d.ContainsKey("Autostart")) { s.Autostart = d.B("Autostart"); Program.SetAutostart(s.Autostart); } }); return null; };
            api["update/check"] = d => Update.Check();
            api["update/install"] = d => { Update.Install(); return null; };
            api["host"] = d => { Host(d.S("cmd")); return null; };
        }
    }

    /// Fester Update-Link: Branch "homecenter" im Repo OrgonerKit
    static class Update
    {
        const string Base = "https://raw.githubusercontent.com/Orgoner-DE/OrgonerKit/homecenter/";
        public static object Last;
        static WebClient Client() { ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12; var c = new WebClient { Encoding = Encoding.UTF8 }; c.Headers["User-Agent"] = "2H4Y-HomeCenter/" + Program.Version; return c; }
        static Dictionary<string, object> Fetch() { try { using (var c = Client()) return Json.Obj(c.DownloadString(Base + "version.json?" + DateTime.UtcNow.Ticks / 600000000L)); } catch (WebException) { throw new CamException("Update-Server nicht erreichbar"); } }
        public static bool Newer(string a, string b) { System.Version x, y; return System.Version.TryParse(a, out x) && System.Version.TryParse(b, out y) && x > y; }
        public static object Check() { var j = Fetch(); string v = j.S("version"); return Last = new { current = Program.Version, latest = v, available = Newer(v, Program.Version), notes = j.S("notes") }; }
        public static void Install()
        {
            if (Streams.AnyRec) throw new CamException("Bitte zuerst die laufende Aufnahme beenden");
            var j = Fetch(); if (!Newer(j.S("version"), Program.Version)) throw new CamException("Du hast schon die neueste Version"); string file = j.S("setup"), sha = j.S("sha256").ToLowerInvariant(); if (!Regex.IsMatch(file, @"^[A-Za-z0-9._\-]+\.exe$") || !Regex.IsMatch(sha, "^[0-9a-f]{64}$")) throw new CamException("Update-Datei ungültig");
            byte[] b; try { using (var c = Client()) b = c.DownloadData(Base + file); } catch (WebException) { throw new CamException("Download fehlgeschlagen"); }
            using (var h = SHA256.Create()) if (Net.Hex(h.ComputeHash(b)) != sha) throw new CamException("Prüfsumme stimmt nicht – Update abgebrochen, nichts wurde geändert");
            string dir = Path.Combine(Path.GetTempPath(), "2H4Y-HC-" + Guid.NewGuid().ToString("N").Substring(0, 8)); Directory.CreateDirectory(dir); string p = Path.Combine(dir, file); File.WriteAllBytes(p, b);
            Process.Start(new ProcessStartInfo(p, "/S /UPDATE") { UseShellExecute = false }); Web.Host("quit");
        }
    }
}
