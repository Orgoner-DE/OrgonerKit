using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace HomeCenter
{
    class Subscriber
    {
        public readonly Queue<object> Q = new Queue<object>(); public readonly AutoResetEvent Signal = new AutoResetEvent(false);
        public bool NeedKey = true; public bool Closed; long bytes;
        public void Push(Frame f, VideoInfo v)
        {
            lock (Q)
            {
                if (f.Kind == 1 || f.Kind == 3)
                {
                    if (NeedKey) { if (!f.Key) return; NeedKey = false; }
                    if (Q.Count > 400 || bytes > 24000000) { Q.Clear(); bytes = 0; if (!f.Key) { NeedKey = true; return; } } // Anzeige haengt: nie Rueckstau aufbauen
                    if (f.Kind == 3 && Q.Count > 2) { Q.Clear(); bytes = 0; }
                }
                var p = f.Pack(v); bytes += p.Length; Q.Enqueue(p);
            }
            Signal.Set();
        }
        public void Text(string s) { lock (Q) Q.Enqueue(s); Signal.Set(); }
        public object Take() { lock (Q) { if (Q.Count == 0) return null; var o = Q.Dequeue(); var b = o as byte[]; if (b != null) bytes -= b.Length; return o; } }
    }

    class CamStream
    {
        public readonly string CamId, Quality; public string State = "verbinde", Error = ""; public VideoInfo Info; public double Fps, Kbps, Lag; public int Loss; public string Transport = "";
        readonly List<Subscriber> subs = new List<Subscriber>(); readonly List<Frame> gop = new List<Frame>(); readonly object l = new object();
        Thread th; volatile bool stop; IDisposable active; double idleSince; IRecorder rec; string recDir, recName; bool recWanted; VideoInfo recInfo; double recStart; bool authFail; bool preferTcp; volatile bool kick;
        int frames; long bytes; double statT, minOff = double.MaxValue, minOffT; string audioCfg;
        public CamStream(string id, string q) { CamId = id; Quality = q; }

        public void Start() { idleSince = Clock.NowMs(); th = new Thread(Run) { IsBackground = true, Priority = ThreadPriority.AboveNormal, Name = "cam-" + CamId }; th.Start(); }
        public void Stop() { stop = true; var a = active; if (a != null) try { a.Dispose(); } catch { } }
        /// Verbindung sofort neu aufbauen, laufende Zuschauer/Aufnahme bleiben angemeldet
        public void Kick() { kick = true; preferTcp = false; var a = active; if (a != null) try { a.Dispose(); } catch { } }
        public bool Dead { get { return stop; } }
        public bool Recording { get { return recWanted; } }
        public string RecFile { get { var r = rec; return r == null ? "" : r.Path; } }
        public double RecSince { get { return recStart; } }

        public void Add(Subscriber s)
        {
            lock (l) { subs.Add(s); if (Info != null && Info.CodecString != null) s.Text(CfgJson()); s.Text(StatJson()); foreach (var f in gop) s.Push(f, Info); }
        }
        readonly List<RawSub> raws = new List<RawSub>();
        public void Raw(RawSub r, bool on) { lock (l) { if (on) { raws.Add(r); foreach (var f in gop) r.Push(f); } else { raws.Remove(r); idleSince = Clock.NowMs(); } } }
        public void Remove(Subscriber s) { lock (l) { subs.Remove(s); if (subs.Count == 0) idleSince = Clock.NowMs(); } }
        public bool Idle(double now) { lock (l) return subs.Count == 0 && raws.Count == 0 && !recWanted && now - idleSince > 4000; }

        string CfgJson() { return Json.Str(new Dictionary<string, object> { { "t", "cfg" }, { "codec", Info.Codec }, { "cs", Info.CodecString }, { "w", Info.Width }, { "h", Info.Height }, { "audio", audioCfg } }); }
        string StatJson() { return Json.Str(new Dictionary<string, object> { { "t", "st" }, { "state", State }, { "err", Error }, { "fps", Math.Round(Fps, 1) }, { "kbps", Math.Round(Kbps) }, { "lag", Math.Round(Lag) }, { "loss", Loss }, { "tr", Transport }, { "rec", recWanted }, { "q", Quality } }); }
        void Broadcast(string s) { lock (l) foreach (var x in subs) x.Text(s); }
        void Set(string st, string err = "") { State = st; Error = err; Broadcast(StatJson()); }

        public void StartRec(string dir, string name) { lock (l) { if (recWanted) return; recDir = dir; recName = name; recWanted = true; recStart = Clock.NowMs(); if (Info != null) foreach (var f in gop) RecAdd(f); } }
        public string StopRec() { lock (l) { recWanted = false; string p = RecFile; CloseRec(); idleSince = Clock.NowMs(); return p; } }
        void CloseRec() { if (rec != null) { try { rec.Dispose(); } catch { } rec = null; recInfo = null; } }
        void RecAdd(Frame f)
        {
            if (!recWanted || f.Kind == 2) return;
            try
            {
                if (rec != null && f.Key && (recInfo != Info || Clock.NowMs() - recStart > 30 * 60000)) { CloseRec(); recStart = Clock.NowMs(); }
                if (rec == null)
                {
                    if (!f.Key) return; Directory.CreateDirectory(recDir);
                    string p = Path.Combine(recDir, recName + "_" + DateTime.Now.ToString("yyyy-MM-dd_HH-mm-ss"));
                    string ext = f.Kind == 3 ? ".avi" : ".mp4"; int i = 1; string full = p + ext; while (File.Exists(full)) full = p + "-" + (++i) + ext;
                    rec = f.Kind == 3 ? (IRecorder)new AviRecorder(full) : new Mp4Recorder(full, Info); recInfo = Info;
                }
                rec.Add(f);
            }
            catch (Exception e) { CloseRec(); recWanted = false; Error = "Aufnahme gestoppt: " + e.Message; }
        }

        void Emit(Frame f)
        {
            double off = f.RecvMs - f.TsUs / 1000;
            lock (l)
            {
                if (f.Kind != 2)
                {
                    frames++;
                    // Rueckstand gegenueber dem schnellsten Bild = Stau auf der Funkstrecke. Minimum driftet langsam mit (Uhrenabweichung)
                    if (f.Kind == 1) { if (off < minOff) { minOff = off; } else minOff += Math.Min(0.002 * Math.Max(0, f.RecvMs - minOffT), 5); minOffT = f.RecvMs; Lag = Lag * 0.8 + (off - minOff) * 0.2; }
                    if (f.Key) gop.Clear();
                    if (f.Key || gop.Count > 0) { gop.Add(f); if (gop.Count > 600) gop.Clear(); }
                }
                foreach (var s in subs) s.Push(f, Info);
                foreach (var r in raws) r.Push(f);
                RecAdd(f);
            }
            double now = f.RecvMs; if (statT == 0) statT = now;
            if (now - statT >= 1000) { Fps = frames * 1000 / (now - statT); Kbps = bytes * 8 / (now - statT); frames = 0; bytes = 0; statT = now; if (State != "live") { State = "live"; Repair.Learn(CamId); } Error = ""; Broadcast(StatJson()); }
        }

        void Run()
        {
            int fails = 0;
            while (!stop)
            {
                if (Repair.Busy(CamId)) { if (State != "repariert") Set("repariert"); Thread.Sleep(100); fails = 0; continue; }
                double t0 = Clock.NowMs();
                try
                {
                    var cam = Config.Cam(CamId); if (cam == null) { stop = true; break; }
                    string url = Quality == "sub" && !string.IsNullOrEmpty(cam.Sub) ? cam.Sub : cam.Url;
                    if (string.IsNullOrEmpty(url)) throw new CamException("Keine Stream-Adresse eingetragen");
                    Set("verbinde"); minOff = double.MaxValue; Lag = 0; statT = 0; frames = 0; bytes = 0;
                    if (url.StartsWith("rtsp", StringComparison.OrdinalIgnoreCase)) Rtsp(cam, url); else Http(cam, url);
                    throw new CamException("Stream beendet");
                }
                catch (Exception e)
                {
                    if (stop) break;
                    var ce = e as CamException; authFail = ce != null && ce.Code == 401;
                    if (ce != null && ce.Code == 461) { preferTcp = true; continue; }
                    string msg = ce != null ? ce.Message : e is WebException ? HttpErr((WebException)e) : e is IOException || e is System.Net.Sockets.SocketException || e is ObjectDisposedException ? "Verbindung unterbrochen" : e.Message;
                    if (msg.IndexOf("Passwort", StringComparison.Ordinal) >= 0) authFail = true;
                    if (Clock.NowMs() - t0 > 10000) fails = 0;
                    Set(authFail ? "gesperrt" : "getrennt", msg); fails++; if (!authFail && fails >= 4 && !Repair.Busy(CamId)) Repair.Auto(CamId);
                }
                finally { active = null; lock (l) { gop.Clear(); foreach (var s in subs) s.NeedKey = true; } }
                // falsches Passwort: selten probieren, sonst sperren manche Kameras das Konto
                double wait = authFail ? 60000 : Math.Min(5000, 400 * Math.Pow(1.7, fails)); double end = Clock.NowMs() + wait; while (!stop && !kick && !Repair.Busy(CamId) && Clock.NowMs() < end) Thread.Sleep(50); kick = false;
            }
            lock (l) { recWanted = false; CloseRec(); }
        }
        static string HttpErr(WebException e) { var r = e.Response as HttpWebResponse; if (r == null) return "Kamera nicht erreichbar"; int c = (int)r.StatusCode; r.Close(); return c == 401 ? "Benutzername oder Passwort falsch" : "Kamera antwortet mit Fehler " + c; }

        void Rtsp(Camera cam, string url)
        {
            using (var c = new RtspClient(url, cam.User, cam.Pass))
            {
                active = c; if (stop) return; c.Open(); c.Options(); c.Describe();
                var v = c.Video; if (v == null) throw new CamException(c.Media.Exists(m => m.Encoding == "JPEG") ? "RTSP-MJPEG wird nicht unterstützt – bitte die HTTP-Adresse nutzen" : "Kein H.264/H.265-Bild in diesem Stream");
                var info = new VideoInfo { Codec = v.Encoding == "H264" ? "h264" : "h265" };
                Info = null; bool sent = false; string last = null;
                var dep = new Depacketizer(info, v.Clock, Emit, () => { lock (l) { Info = info; string j = CfgJson(); if (!sent || j != last) { sent = true; last = j; Broadcast(j); } } });
                var a = c.Audio; audioCfg = a == null ? null : a.Encoding == "MPEG4-GENERIC" ? "aac," + a.Clock + "," + a.Channels + "," + RtspClient.FmtpGet(a.Fmtp, "config") : a.Encoding.ToLowerInvariant() + "," + a.Clock + "," + a.Channels;
                foreach (var k in v.Encoding == "H264" ? new[] { "sprop-parameter-sets" } : new[] { "sprop-vps", "sprop-sps", "sprop-pps" })
                { string s = RtspClient.FmtpGet(v.Fmtp, k); if (s != null) foreach (var x in s.Split(',')) try { if (x != "") dep.SetParam(Convert.FromBase64String(x)); } catch (FormatException) { } }
                bool udp = (cam.Mode == "turbo" && !preferTcp) || cam.Fix.Contains("udp"); Transport = udp ? "UDP" : "TCP"; int lastSeq = -1; long lb = 0;
                c.Play(udp, cam.Audio && !cam.Fix.Contains("stumm"), (aud, b, o, n) =>
                {
                    if (n < 12 || (b[o] & 0xC0) != 0x80) return;
                    int cc = b[o] & 15, hl = 12 + cc * 4; if ((b[o] & 0x10) != 0) { if (n < hl + 4) return; hl += 4 + 4 * (b[o + hl + 2] << 8 | b[o + hl + 3]); }
                    int pad = (b[o] & 0x20) != 0 ? b[o + n - 1] : 0; int len = n - hl - pad; if (len <= 0) return;
                    int pt = b[o + 1] & 127; uint ts = (uint)(b[o + 4] << 24 | b[o + 5] << 16 | b[o + 6] << 8 | b[o + 7]);
                    if (aud) { if (a != null && pt == a.Pt) Audio(a, b, o + hl, len, ts); return; }
                    if (pt != v.Pt) return;
                    int seq = b[o + 2] << 8 | b[o + 3]; if (lastSeq >= 0) { int d = (seq - lastSeq) & 0xFFFF; if (d != 1 && d < 32768) { Loss += d - 1; dep.Lost(); } } lastSeq = seq;
                    bytes += c.Bytes - lb; lb = c.Bytes;
                    dep.Packet(b, o + hl, len, ts, (b[o + 1] & 0x80) != 0);
                });
            }
        }

        void Audio(SdpMedia a, byte[] b, int o, int n, uint ts)
        {
            if (a.Encoding != "MPEG4-GENERIC") { EmitAudio(b, o, n, ts * 1e6 / a.Clock); return; }
            if (n < 4) return; int hb = b[o] << 8 | b[o + 1], cnt = hb / 16, p = o + 2 + cnt * 2;
            for (int i = 0; i < cnt; i++) { if (o + 3 + i * 2 >= o + n) return; int sz = (b[o + 2 + i * 2] << 8 | b[o + 3 + i * 2]) >> 3; if (sz <= 0 || p + sz > o + n) return; EmitAudio(b, p, sz, (ts + i * 1024.0) * 1e6 / a.Clock); p += sz; }
        }
        void EmitAudio(byte[] b, int o, int n, double us) { var d = new byte[n]; Buffer.BlockCopy(b, o, d, 0, n); Emit(new Frame { Kind = 2, Key = true, TsUs = us, RecvMs = Clock.NowMs(), Data = d }); }

        class Req : IDisposable { public HttpWebRequest R; public void Dispose() { R.Abort(); } }

        public static HttpWebRequest MakeReq(string url, string user, string pass)
        {
            url = url.Replace("[USERNAME]", Uri.EscapeDataString(user ?? "")).Replace("[PASSWORD]", Uri.EscapeDataString(pass ?? ""));
            var r = (HttpWebRequest)WebRequest.Create(url); r.Proxy = null; r.Timeout = 5000; r.ReadWriteTimeout = 8000; r.UserAgent = "2H4Y-HomeCenter"; r.ServicePoint.ConnectionLimit = 16; r.AllowAutoRedirect = false;
            if (!string.IsNullOrEmpty(user)) r.Credentials = new NetworkCredential(user, pass);
            return r;
        }

        void Http(Camera cam, string url)
        {
            Info = new VideoInfo { Codec = "jpeg", CodecString = "jpeg" }; audioCfg = null; Transport = "HTTP"; bool first = true; double min = 0;
            Action<byte[]> img = j => { if (first) { first = false; AviRecorder.Size(j, out Info.Width, out Info.Height); Broadcast(CfgJson()); } bytes += j.Length; double n = Clock.NowMs(); Emit(new Frame { Kind = 3, Key = true, Data = j, RecvMs = n, TsUs = n * 1000 }); };
            while (!stop)
            {
                var r = MakeReq(url, cam.User, cam.Pass); active = new Req { R = r }; double t = Clock.NowMs();
                using (var resp = r.GetResponse()) using (var s = resp.GetResponseStream())
                {
                    string ct = resp.ContentType ?? "";
                    if (ct.StartsWith("text/html", StringComparison.OrdinalIgnoreCase)) throw new CamException("Diese Adresse liefert eine Webseite, kein Bild");
                    if (ct.StartsWith("image/", StringComparison.OrdinalIgnoreCase)) { var j = JpegReader.All(s); if (j.Length < 4 || j[0] != 0xFF) throw new CamException("Kein JPEG-Bild"); img(j); min = 100; }
                    else { new JpegReader(s).Run(img, () => stop); if (!first && min == 0) return; }
                }
                if (min == 0) return;
                int w = (int)(min - (Clock.NowMs() - t)); if (w > 0) Thread.Sleep(w); // Einzelbild-Kameras: max. 10 Bilder/s
            }
        }
    }

    /// Schneidet JPEGs aus einem multipart-Strom. Nutzt Content-Length, sonst die JPEG-Endemarke.
    class JpegReader
    {
        readonly Stream s; byte[] b = new byte[1 << 18]; int n;
        public JpegReader(Stream s) { this.s = s; }
        public static byte[] All(Stream s) { var m = new MemoryStream(); var t = new byte[16384]; int r; while ((r = s.Read(t, 0, t.Length)) > 0 && m.Length < 20000000) m.Write(t, 0, r); return m.ToArray(); }
        public void Run(Action<byte[]> img, Func<bool> stop)
        {
            int scan = 0;
            while (!stop())
            {
                if (n == b.Length) { if (n > 16000000) throw new CamException("Unlesbarer Bildstrom"); Array.Resize(ref b, n * 2); }
                int r = s.Read(b, n, b.Length - n); if (r <= 0) return; n += r;
                for (; ; )
                {
                    int soi = Find(0xD8, 0); if (soi < 0) { if (n > 1) { scan = 0; Shift(Math.Max(0, n - 400)); } break; }
                    string head = Encoding.ASCII.GetString(b, 0, soi); var m = Regex.Match(head, @"Content-Length:\s*(\d+)", RegexOptions.IgnoreCase | RegexOptions.RightToLeft); int end = -1, cl;
                    if (m.Success && int.TryParse(m.Groups[1].Value, out cl) && cl > 100 && cl < 16000000) { if (n - soi >= cl) end = soi + cl; else break; }
                    else { int e = Find(0xD9, Math.Max(soi + 2, scan)); if (e < 0) { scan = Math.Max(0, n - 1); break; } end = e + 2; }
                    var j = new byte[end - soi]; Buffer.BlockCopy(b, soi, j, 0, j.Length); Shift(end); scan = 0; img(j);
                }
            }
        }
        int Find(byte m, int from) { for (int i = from; i + 1 < n; i++) if (b[i] == 0xFF && b[i + 1] == m) return i; return -1; }
        void Shift(int k) { if (k <= 0) return; Buffer.BlockCopy(b, k, b, 0, n - k); n -= k; }
    }

    static class Streams
    {
        static readonly Dictionary<string, CamStream> all = new Dictionary<string, CamStream>(); static Timer reap;
        public static CamStream Get(string id, string q, Subscriber s = null)
        {
            lock (all)
            {
                if (reap == null) reap = new Timer(_ => Reap(), null, 1000, 1000);
                string k = id + "|" + q; CamStream c; if (!all.TryGetValue(k, out c) || c.Dead) { all[k] = c = new CamStream(id, q); c.Start(); }
                if (s != null) c.Add(s); return c;
            }
        }
        static void Reap() { double now = Clock.NowMs(); lock (all) foreach (var k in new List<string>(all.Keys)) if (all[k].Dead || all[k].Idle(now)) { all[k].Stop(); all.Remove(k); } }
        public static CamStream Rec(string id) { lock (all) foreach (var c in all.Values) if (c.CamId == id && c.Recording) return c; return null; }
        public static void Kick(string id) { lock (all) foreach (var c in all.Values) if (c.CamId == id) c.Kick(); }
        public static bool AnyRec { get { lock (all) foreach (var c in all.Values) if (c.Recording) return true; return false; } }
        /// Verbindung neu aufbauen (Einstellungen geaendert)
        public static void Kill(string id) { lock (all) foreach (var k in new List<string>(all.Keys)) if (id == null || all[k].CamId == id) { all[k].StopRec(); all[k].Stop(); all.Remove(k); } }
    }
}
