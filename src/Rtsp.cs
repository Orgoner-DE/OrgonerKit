using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace HomeCenter
{
    class CamException : Exception { public readonly int Code; public CamException(string m, int code = 0) : base(m) { Code = code; } }

    static class Net
    {
        public static Socket Connect(string host, int port, int timeoutMs)
        {
            IPAddress ip;
            if (!IPAddress.TryParse(host, out ip))
            {
                try { ip = Array.Find(Dns.GetHostAddresses(host), a => a.AddressFamily == AddressFamily.InterNetwork); } catch { ip = null; }
                if (ip == null) throw new CamException("Adresse „" + host + "“ nicht gefunden");
            }
            var s = new Socket(ip.AddressFamily, SocketType.Stream, ProtocolType.Tcp);
            try
            {
                var r = s.BeginConnect(ip, port, null, null);
                if (!r.AsyncWaitHandle.WaitOne(timeoutMs)) throw new CamException("Keine Antwort von " + host + ":" + port);
                s.EndConnect(r);
            }
            catch (SocketException) { s.Close(); throw new CamException(host + ":" + port + " lehnt die Verbindung ab"); }
            catch { s.Close(); throw; }
            s.NoDelay = true;
            return s;
        }
        public static string Md5(string s) { using (var m = MD5.Create()) return Hex(m.ComputeHash(Encoding.UTF8.GetBytes(s))); }
        public static string Hex(byte[] b) { var sb = new StringBuilder(); foreach (var x in b) sb.Append(x.ToString("x2")); return sb.ToString(); }
    }

    class RtspResponse { public int Code; public Dictionary<string, List<string>> H = new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase); public string Body = ""; public string Get(string k) { List<string> v; return H.TryGetValue(k, out v) ? v[0] : null; } }

    class SdpMedia { public string Kind, Control, Encoding, Fmtp = "", Dir = ""; public List<int> Pts = new List<int>(); public int Pt, Clock = 90000, Channels = 1; }

    class RtspClient : IDisposable
    {
        readonly string user, pass, url; string baseUrl; readonly string host; readonly int port;
        Socket sock; BufferedStream inp; NetworkStream net; int cseq; string session; int sessTimeout = 60;
        string realm, nonce, qop, opaque; bool basic; bool authSet; readonly object wl = new object();
        UdpClient vRtp, vRtcp, aRtp, aRtcp; bool udp; volatile bool closed;
        public string Server = ""; string pub = null; public bool Back; const string Req = "Require: www.onvif.org/ver20/backchannel\r\n"; int vCh = 0, aCh = 2;
        public List<SdpMedia> Media = new List<SdpMedia>();
        public int Lost; public long Bytes;

        public RtspClient(string url, string user, string pass)
        {
            url = url.Replace("[USERNAME]", Uri.EscapeDataString(user ?? "")).Replace("[PASSWORD]", Uri.EscapeDataString(pass ?? ""));
            var m = Regex.Match(url, @"^rtsp://(?:([^:@/]*)(?::([^@/]*))?@)?([^:/]+)(?::(\d+))?(/.*)?$", RegexOptions.IgnoreCase);
            if (!m.Success) throw new CamException("Ungültige RTSP-Adresse");
            host = m.Groups[3].Value; port = m.Groups[4].Success ? int.Parse(m.Groups[4].Value) : 554;
            this.user = m.Groups[1].Success && m.Groups[1].Value != "" ? Uri.UnescapeDataString(m.Groups[1].Value) : user;
            this.pass = m.Groups[2].Success ? Uri.UnescapeDataString(m.Groups[2].Value) : pass;
            this.url = "rtsp://" + host + (port == 554 ? "" : ":" + port) + (m.Groups[5].Success ? m.Groups[5].Value : "/");
            baseUrl = this.url;
        }

        public void Open(int timeout = 4000)
        {
            sock = Net.Connect(host, port, timeout);
            sock.ReceiveTimeout = 6000; sock.SendTimeout = 5000; sock.ReceiveBufferSize = 1 << 20;
            net = new NetworkStream(sock, true); inp = new BufferedStream(net, 65536);
        }

        string AuthHeader(string method, string uri)
        {
            if (!authSet) return "";
            if (basic) return "Authorization: Basic " + Convert.ToBase64String(Encoding.UTF8.GetBytes(user + ":" + pass)) + "\r\n";
            string a1 = Net.Md5(user + ":" + realm + ":" + pass), a2 = Net.Md5(method + ":" + uri);
            string s = "Authorization: Digest username=\"" + user + "\", realm=\"" + realm + "\", nonce=\"" + nonce + "\", uri=\"" + uri + "\", ";
            if (qop != null) { string nc = "00000001", cn = "2h4y777"; s += "qop=auth, nc=" + nc + ", cnonce=\"" + cn + "\", response=\"" + Net.Md5(a1 + ":" + nonce + ":" + nc + ":" + cn + ":auth:" + a2) + "\""; }
            else s += "response=\"" + Net.Md5(a1 + ":" + nonce + ":" + a2) + "\"";
            if (opaque != null) s += ", opaque=\"" + opaque + "\"";
            return s + "\r\n";
        }

        void Send(string method, string uri, string extra)
        {
            string s = method + " " + uri + " RTSP/1.0\r\nCSeq: " + (++cseq) + "\r\nUser-Agent: 2H4Y-HomeCenter\r\n" + (session != null ? "Session: " + session + "\r\n" : "") + AuthHeader(method, uri) + extra + "\r\n";
            var b = Encoding.UTF8.GetBytes(s); lock (wl) net.Write(b, 0, b.Length);
        }

        RtspResponse Request(string method, string uri, string extra = "")
        {
            for (int attempt = 0; ; attempt++)
            {
                Send(method, uri, extra);
                RtspResponse r = ReadResponse();
                if (r.Code != 401) return r;
                if (attempt > 0) throw new CamException("Benutzername oder Passwort falsch", 401);
                if (string.IsNullOrEmpty(user)) throw new CamException("Kamera verlangt Benutzername und Passwort", 401);
                List<string> al; if (!r.H.TryGetValue("WWW-Authenticate", out al)) throw new CamException("Anmeldung abgelehnt", 401);
                string d = al.Find(x => x.TrimStart().StartsWith("Digest", StringComparison.OrdinalIgnoreCase) && x.IndexOf("SHA-256", StringComparison.OrdinalIgnoreCase) < 0);
                if (d != null)
                {
                    basic = false; realm = P(d, "realm") ?? ""; nonce = P(d, "nonce") ?? ""; opaque = P(d, "opaque");
                    string q = P(d, "qop"); qop = q != null && Regex.IsMatch(q, @"\bauth\b") ? "auth" : null;
                }
                else basic = true;
                authSet = true;
            }
        }
        static string P(string h, string k) { var m = Regex.Match(h, @"\b" + k + "=(?:\"([^\"]*)\"|([^,\\s]+))", RegexOptions.IgnoreCase); return m.Success ? (m.Groups[1].Success ? m.Groups[1].Value : m.Groups[2].Value) : null; }

        string Line()
        {
            var sb = new StringBuilder();
            for (; ; ) { int c = inp.ReadByte(); if (c < 0) throw new CamException("Kamera hat die Verbindung beendet"); if (c == '\n') return sb.ToString().TrimEnd('\r'); sb.Append((char)c); if (sb.Length > 8192) throw new CamException("Unlesbare Antwort"); }
        }
        void Fill(byte[] b, int n) { int o = 0; while (o < n) { int r = inp.Read(b, o, n - o); if (r <= 0) throw new CamException("Kamera hat die Verbindung beendet"); o += r; } }

        RtspResponse ReadResponse()
        {
            for (int guard = 0; guard < 4000; guard++)
            {
                int c = inp.ReadByte(); if (c < 0) throw new CamException("Kamera hat die Verbindung beendet");
                if (c == '$') { var h = new byte[3]; Fill(h, 3); int n = h[1] << 8 | h[2]; Fill(new byte[n], n); continue; }
                if (c == '\r' || c == '\n') continue;
                return ReadResponse((char)c + Line());
            }
            throw new CamException("Unlesbare Antwort");
        }
        RtspResponse ReadResponse(string first)
        {
            var r = new RtspResponse(); var m = Regex.Match(first, @"^RTSP/\d\.\d (\d+)");
            if (m.Success) r.Code = int.Parse(m.Groups[1].Value);
            string l; while ((l = Line()) != "") { int i = l.IndexOf(':'); if (i > 0) { string k = l.Substring(0, i).Trim(); if (!r.H.ContainsKey(k)) r.H[k] = new List<string>(); r.H[k].Add(l.Substring(i + 1).Trim()); } }
            int cl; if (int.TryParse(r.Get("Content-Length") ?? "0", out cl) && cl > 0 && cl < 1 << 20) { var b = new byte[cl]; Fill(b, cl); r.Body = Encoding.UTF8.GetString(b); }
            return r;
        }

        public void Options() { try { var r = Request("OPTIONS", url); pub = r.Get("Public") ?? ""; } catch (CamException e) { if (e.Code == 401) throw; if (sock == null || !sock.Connected) throw; } }

        public void Describe()
        {
            var r = Request("DESCRIBE", url, "Accept: application/sdp\r\n" + (Back ? Req : ""));
            Server = r.Get("Server") ?? "";
            if (r.Code == 404 || r.Code == 454 || r.Code == 400 || r.Code == 451) throw new CamException("Diesen Stream-Pfad kennt die Kamera nicht (" + r.Code + ")", 404);
            if (r.Code == 551 || (Back && r.Code != 200)) throw new CamException("Diese Kamera nimmt über WLAN keinen Ton an", 551);
            if (r.Code != 200) throw new CamException("Kamera antwortet mit Fehler " + r.Code, r.Code);
            baseUrl = r.Get("Content-Base") ?? r.Get("Content-Location") ?? url;
            string sessCtl = null; SdpMedia cur = null;
            foreach (var raw in r.Body.Split('\n'))
            {
                string l = raw.Trim(); Match m;
                if (l.StartsWith("m=")) { var p = l.Substring(2).Split(' '); cur = new SdpMedia { Kind = p[0] }; if (p.Length > 3) int.TryParse(p[3], out cur.Pt); for (int i = 3; i < p.Length; i++) { int x; if (int.TryParse(p[i], out x)) cur.Pts.Add(x); } if (cur.Pt == 0) { cur.Encoding = "PCMU"; cur.Clock = 8000; } if (cur.Pt == 8) { cur.Encoding = "PCMA"; cur.Clock = 8000; } if (cur.Pt == 26) cur.Encoding = "JPEG"; Media.Add(cur); }
                else if (l.StartsWith("a=control:")) { string c = l.Substring(10).Trim(); if (cur == null) sessCtl = c; else cur.Control = c; }
                else if (cur != null && (l == "a=sendonly" || l == "a=recvonly")) cur.Dir = l.Substring(2);
                else if (cur != null && (m = Regex.Match(l, @"^a=rtpmap:(\d+) ([^/]+)/(\d+)(?:/(\d+))?")).Success && int.Parse(m.Groups[1].Value) == cur.Pt) { cur.Encoding = m.Groups[2].Value.ToUpperInvariant(); cur.Clock = int.Parse(m.Groups[3].Value); if (m.Groups[4].Success) cur.Channels = int.Parse(m.Groups[4].Value); }
                else if (cur != null && (m = Regex.Match(l, @"^a=fmtp:(\d+) (.*)$")).Success && int.Parse(m.Groups[1].Value) == cur.Pt) cur.Fmtp = m.Groups[2].Value;
            }
            if (sessCtl != null && sessCtl.StartsWith("rtsp://", StringComparison.OrdinalIgnoreCase)) baseUrl = sessCtl;
        }

        public SdpMedia Video { get { return Media.Find(m => m.Kind == "video" && (m.Encoding == "H264" || m.Encoding == "H265" || m.Encoding == "HEVC")); } }
        public SdpMedia Audio { get { return Media.Find(m => m.Kind == "audio" && (m.Dir != "sendonly" || Media.FindAll(x => x.Kind == "audio").Count == 1) && (m.Encoding == "PCMU" || m.Encoding == "PCMA" || (m.Encoding == "MPEG4-GENERIC" && m.Fmtp.IndexOf("config=", StringComparison.OrdinalIgnoreCase) >= 0))); } }
        public static string FmtpGet(string f, string k) { var m = Regex.Match(f, @"(?:^|;)\s*" + k + @"=([^;\s]+)", RegexOptions.IgnoreCase); return m.Success ? m.Groups[1].Value : null; }

        string Ctl(SdpMedia m)
        {
            if (string.IsNullOrEmpty(m.Control) || m.Control == "*") return baseUrl;
            if (m.Control.StartsWith("rtsp://", StringComparison.OrdinalIgnoreCase)) return m.Control;
            return baseUrl.TrimEnd('/') + "/" + m.Control.TrimStart('/');
        }

        static void Pair(out UdpClient a, out UdpClient b)
        {
            var rnd = new Random();
            for (int i = 0; i < 60; i++)
            {
                int p = 40000 + rnd.Next(10000) * 2; UdpClient x = null;
                try { x = new UdpClient(p); b = new UdpClient(p + 1); a = x; a.Client.ReceiveBufferSize = 4 << 20; return; } catch (SocketException) { if (x != null) x.Close(); }
            }
            throw new CamException("Keine freien UDP-Ports");
        }
        static int LocalPort(UdpClient u) { return ((IPEndPoint)u.Client.LocalEndPoint).Port; }

        void Setup(SdpMedia m, int ch, bool useUdp, ref UdpClient rtp, ref UdpClient rtcp)
        {
            string tr;
            if (useUdp) { Pair(out rtp, out rtcp); tr = "RTP/AVP;unicast;client_port=" + LocalPort(rtp) + "-" + LocalPort(rtcp); }
            else tr = "RTP/AVP/TCP;unicast;interleaved=" + ch + "-" + (ch + 1);
            var r = Request("SETUP", Ctl(m), "Transport: " + tr + "\r\n" + (Back ? Req : ""));
            if (r.Code != 200) throw new CamException(useUdp ? "Kamera unterstützt kein UDP" : "Kamera lehnt die Übertragung ab (" + r.Code + ")", useUdp ? 461 : r.Code);
            string s = r.Get("Session"); if (s != null) { var p = s.Split(';'); session = p[0].Trim(); var tm = Regex.Match(s, @"timeout=(\d+)"); if (tm.Success) sessTimeout = Math.Max(10, int.Parse(tm.Groups[1].Value)); }
            var il = Regex.Match(r.Get("Transport") ?? "", @"interleaved=(\d+)"); if (il.Success) { if (ch == 0) vCh = int.Parse(il.Groups[1].Value); else aCh = int.Parse(il.Groups[1].Value); } // manche Kameras vergeben eigene Kanaele
            if (useUdp)
            {
                var sp = Regex.Match(r.Get("Transport") ?? "", @"server_port=(\d+)-(\d+)"); if (sp.Success)
                {   // Loch in die Firewall stanzen: erst senden, dann empfangen
                    var ip = ((IPEndPoint)sock.RemoteEndPoint).Address; var junk = new byte[] { 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
                    try { for (int i = 0; i < 2; i++) { rtp.Send(junk, 12, new IPEndPoint(ip, int.Parse(sp.Groups[1].Value))); rtcp.Send(new byte[] { 0x80, 201, 0, 1, 0, 0, 0, 7 }, 8, new IPEndPoint(ip, int.Parse(sp.Groups[2].Value))); } } catch (SocketException) { }
                }
            }
        }

        /// Laeuft bis Fehler/Abbruch. onRtp(istAudio, puffer, offset, laenge)
        public void Play(bool useUdp, bool audio, Action<bool, byte[], int, int> onRtp)
        {
            udp = useUdp; var v = Video; var a = audio ? Audio : null;
            Setup(v, 0, useUdp, ref vRtp, ref vRtcp);
            if (a != null) try { Setup(a, 2, useUdp, ref aRtp, ref aRtcp); } catch (CamException) { a = null; }
            var r = Request("PLAY", baseUrl, "Range: npt=0.000-\r\n");
            if (r.Code != 200) throw new CamException("Kamera startet den Stream nicht (" + r.Code + ")", r.Code);
            using (var keep = new Timer(_ => { try { Send(!string.IsNullOrEmpty(pub) && pub.IndexOf("GET_PARAMETER", StringComparison.OrdinalIgnoreCase) < 0 ? "OPTIONS" : "GET_PARAMETER", baseUrl, ""); } catch { } }, null, sessTimeout * 400, sessTimeout * 400))
            {
                if (useUdp) LoopUdp(onRtp); else LoopTcp(onRtp);
            }
        }

        /// Rueckkanal zur Kamera (Lautsprecher). Liefert die Sendefunktion fuer RTP-Pakete.
        public SdpMedia OpenTalk(bool withVideo)
        {
            var au = Media.FindAll(m => m.Kind == "audio"); var t = au.FindLast(m => m.Dir == "sendonly") ?? (au.Count > 1 ? au[au.Count - 1] : null);
            if (t == null) throw new CamException("Diese Kamera nimmt über WLAN keinen Ton an", 551);
            if (t.Pts.Contains(8)) { t.Pt = 8; t.Encoding = "PCMA"; t.Clock = 8000; } else if (t.Pts.Contains(0)) { t.Pt = 0; t.Encoding = "PCMU"; t.Clock = 8000; }
            if (t.Encoding != "PCMA" && t.Encoding != "PCMU") throw new CamException("Der Kameralautsprecher nutzt ein Tonformat (" + t.Encoding + "), das noch nicht unterstützt wird", 551);
            if (withVideo) Setup(Video, 0, false, ref vRtp, ref vRtcp); Setup(t, 2, false, ref aRtp, ref aRtcp);
            var r = Request("PLAY", baseUrl, "Range: npt=0.000-\r\n" + Req); if (r.Code != 200) throw new CamException("Kameralautsprecher startet nicht (" + r.Code + ")", 550); return t;
        }
        public void SendRtp(byte[] p) { var b = new byte[p.Length + 4]; b[0] = (byte)'$'; b[1] = (byte)aCh; b[2] = (byte)(p.Length >> 8); b[3] = (byte)p.Length; Buffer.BlockCopy(p, 0, b, 4, p.Length); lock (wl) net.Write(b, 0, b.Length); }
        public void TalkLoop() { sock.ReceiveTimeout = 0; using (new Timer(_ => { try { Send(!string.IsNullOrEmpty(pub) && pub.IndexOf("GET_PARAMETER", StringComparison.OrdinalIgnoreCase) < 0 ? "OPTIONS" : "GET_PARAMETER", baseUrl, ""); } catch { } }, null, sessTimeout * 400, sessTimeout * 400)) LoopTcp((a, b, o, n) => { }); }

        void LoopTcp(Action<bool, byte[], int, int> onRtp)
        {
            var h = new byte[3]; var buf = new byte[65536];
            while (!closed)
            {
                int c = inp.ReadByte(); if (c < 0) throw new CamException("Kamera hat die Verbindung beendet");
                if (c == '$')
                {
                    Fill(h, 3); int n = h[1] << 8 | h[2]; Fill(buf, n); Bytes += n + 4;
                    if (h[0] == vCh) onRtp(false, buf, 0, n); else if (h[0] == aCh) onRtp(true, buf, 0, n);
                }
                else if (c == 'R') { string l = "R" + Line(); if (l.StartsWith("RTSP/")) ReadResponse(l); }
            }
        }

        void LoopUdp(Action<bool, byte[], int, int> onRtp)
        {
            // Audio und RTSP-Antworten nebenher
            new Thread(() => { try { var b = new byte[4096]; sock.ReceiveTimeout = 0; while (!closed && net.Read(b, 0, b.Length) > 0) { } } catch { } if (!closed) try { vRtp.Close(); } catch { } }) { IsBackground = true }.Start();
            if (aRtp != null) new Thread(() => { try { var e = new IPEndPoint(IPAddress.Any, 0); while (!closed) { var p = aRtp.Receive(ref e); lock (this) onRtp(true, p, 0, p.Length); } } catch { } }) { IsBackground = true }.Start();
            vRtp.Client.ReceiveTimeout = 4000; var cam = ((IPEndPoint)sock.RemoteEndPoint).Address;
            var hold = new SortedDictionary<int, byte[]>(); int next = -1; bool any = false;
            while (!closed)
            {
                var ep = new IPEndPoint(IPAddress.Any, 0); byte[] p;
                try { p = vRtp.Receive(ref ep); }
                catch (SocketException) { throw new CamException(any ? "Keine Bilddaten mehr" : "Per UDP kommen keine Bilder an", any ? 0 : 461); }
                catch (ObjectDisposedException) { throw new CamException("Kamera hat die Verbindung beendet"); }
                if (!ep.Address.Equals(cam) || p.Length < 13) continue;
                any = true; Bytes += p.Length; int seq = p[2] << 8 | p[3];
                if (next < 0) next = seq;
                int d = (short)(seq - next); if (d < 0) continue;
                lock (this)
                {
                    if (hold.Count == 0 && d > 400) next = seq; d = (short)(seq - next);
                    if (d == 0) { onRtp(false, p, 0, p.Length); next = (next + 1) & 0xFFFF; }
                    else hold[d + (next | 0)] = p;           // kleiner Umsortier-Puffer
                    // Schluessel = laufende Nummer ohne Ueberlauf innerhalb des Puffers
                    if (hold.Count > 0)
                    {
                        if (hold.Count > 24) { int best = -1, bd = int.MaxValue; foreach (int k0 in new List<int>(hold.Keys)) { int dd = (short)((k0 & 0xFFFF) - next); if (dd < 0) { hold.Remove(k0); continue; } if (dd < bd) { bd = dd; best = k0; } } if (best >= 0) next = best & 0xFFFF; }
                        byte[] q; int k;
                        while ((k = Find(hold, next)) >= 0) { q = hold[k]; hold.Remove(k); onRtp(false, q, 0, q.Length); next = (next + 1) & 0xFFFF; }
                    }
                }
            }
        }
        static int Find(SortedDictionary<int, byte[]> h, int seq) { if (h.ContainsKey(seq)) return seq; return h.ContainsKey(seq + 65536) ? seq + 65536 : -1; }

        public void Dispose()
        {
            closed = true;
            try { if (session != null && net != null) Send("TEARDOWN", baseUrl, ""); } catch { }
            foreach (var u in new[] { vRtp, vRtcp, aRtp, aRtcp }) try { if (u != null) u.Close(); } catch { }
            try { if (sock != null) sock.Close(); } catch { }
        }
    }
}
