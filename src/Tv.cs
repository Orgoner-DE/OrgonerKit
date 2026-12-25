using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;

namespace HomeCenter
{
    /// H.264/H.265 -> MPEG-TS, das Format, das praktisch jeder Fernseher live versteht
    class TsMuxer
    {
        readonly Stream o; readonly VideoInfo v; int ccV, ccT, n; static readonly uint[] Crc = Enumerable.Range(0, 256).Select(i => { uint c = (uint)i << 24; for (int k = 0; k < 8; k++) c = (c & 0x80000000) != 0 ? (c << 1) ^ 0x04C11DB7 : c << 1; return c; }).ToArray();
        public TsMuxer(Stream s, VideoInfo vi) { o = s; v = vi; }
        void Table(MemoryStream m, int pid, byte[] sec)
        {
            uint c = 0xFFFFFFFF; foreach (byte b in sec) c = (c << 8) ^ Crc[(c >> 24) ^ b]; var p = Enumerable.Repeat((byte)0xFF, 188).ToArray();
            p[0] = 0x47; p[1] = (byte)(0x40 | pid >> 8); p[2] = (byte)pid; p[3] = (byte)(0x10 | (ccT & 15)); p[4] = 0; Buffer.BlockCopy(sec, 0, p, 5, sec.Length); int e = 5 + sec.Length; p[e] = (byte)(c >> 24); p[e + 1] = (byte)(c >> 16); p[e + 2] = (byte)(c >> 8); p[e + 3] = (byte)c; m.Write(p, 0, 188);
        }
        public void Write(Frame f, double tsUs)
        {
            var m = new MemoryStream(); if (f.Key || n % 20 == 0) { Table(m, 0, new byte[] { 0, 0xB0, 13, 0, 1, 0xC1, 0, 0, 0, 1, 0xF0, 0 }); Table(m, 0x1000, new byte[] { 2, 0xB0, 18, 0, 1, 0xC1, 0, 0, 0xE1, 0, 0xF0, 0, (byte)(v.Codec == "h265" ? 0x24 : 0x1B), 0xE1, 0, 0xF0, 0 }); ccT++; } n++;
            var es = new MemoryStream(); Action<byte[]> nal = x => { es.Write(new byte[] { 0, 0, 0, 1 }, 0, 4); es.Write(x, 0, x.Length); };
            nal(v.Codec == "h265" ? new byte[] { 0x46, 1, 0x50 } : new byte[] { 9, 0xF0 }); if (f.Key) { if (v.Vps != null) nal(v.Vps); nal(v.Sps); nal(v.Pps); } foreach (var x in f.Nals) nal(x);
            long pcr = (long)(tsUs * 0.09) + 9000, pts = pcr + 18000; var h = new byte[] { 0, 0, 1, 0xE0, 0, 0, 0x84, 0x80, 5, (byte)(0x21 | (pts >> 29 & 14)), (byte)(pts >> 22), (byte)(1 | (pts >> 14 & 254)), (byte)(pts >> 7), (byte)(1 | (pts << 1 & 254)) };
            var d = new byte[h.Length + es.Length]; h.CopyTo(d, 0); es.ToArray().CopyTo(d, h.Length); int pos = 0; bool first = true;
            while (pos < d.Length)
            {
                var p = new byte[188]; p[0] = 0x47; p[1] = (byte)((first ? 0x40 : 0) | 1); p[2] = 0; int head = 4, rest = d.Length - pos, af = first ? 8 : 0; int room = 184 - af;
                if (rest < room) af = 184 - rest; p[3] = (byte)((af > 0 ? 0x30 : 0x10) | (ccV++ & 15));
                if (af > 0) { p[4] = (byte)(af - 1); if (af > 1) { p[5] = (byte)(first ? 0x10 | (f.Key ? 0x40 : 0) : 0); int q = 6; if (first) { p[6] = (byte)(pcr >> 25); p[7] = (byte)(pcr >> 17); p[8] = (byte)(pcr >> 9); p[9] = (byte)(pcr >> 1); p[10] = (byte)((pcr & 1) << 7 | 0x7E); p[11] = 0; q = 12; } for (; q < 4 + af; q++) p[q] = 0xFF; } head += af; }
                int k = Math.Min(rest, 188 - head); Buffer.BlockCopy(d, pos, p, head, k); pos += k; m.Write(p, 0, 188); first = false;
            }
            m.WriteTo(o); o.Flush();
        }
    }

    class TvDevice { public string Id = "", Name = "", Type = "", Ip = "", Ctl = "", Svc = ""; public int Port = 8009; }

    /// Kamerabild auf den Fernseher. Der Zugang ist nur offen, solange ein TV laeuft, und nur fuer genau dieses Geraet.
    static class Tv
    {
        static readonly object l = new object(); static List<TvDevice> found = new List<TvDevice>(); static Session cur;
        class Session { public TvDevice D; public string Cam, Path, Code = ""; public TcpListener L; public volatile bool Stop; public IPAddress Me; public int Port, Bad, Clients; public CastLink Cast; public double Start = Clock.NowMs(); public string Err = ""; }

        public static object State() { var s = cur; return s == null ? null : new { name = s.D.Name, type = s.D.Type, cam = s.Cam, playing = s.Clients > 0, err = s.Err, url = s.Code != "" ? "http://" + s.Me + ":" + s.Port + "/" + s.Code : "" }; }

        public static List<object> Find()
        {
            var res = new List<TvDevice>(); var ts = new List<Thread>();
            foreach (var ip in Discovery.Local()) { var i = ip; ts.Add(new Thread(() => Ssdp(i, res))); ts.Add(new Thread(() => Mdns(i, res))); }
            foreach (var t in ts) { t.IsBackground = true; t.Start(); } foreach (var t in ts) t.Join(9000);
            lock (res) found = res.GroupBy(d => d.Id).Select(g => g.First()).ToList(); return found.Select(d => (object)new { d.Id, d.Name, d.Type, d.Ip }).ToList();
        }

        static void Ssdp(IPAddress ip, List<TvDevice> res)
        {
            try
            {
                using (var u = new UdpClient(new IPEndPoint(ip, 0)))
                {
                    var q = Encoding.ASCII.GetBytes("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"); var to = new IPEndPoint(IPAddress.Parse("239.255.255.250"), 1900); u.Client.ReceiveTimeout = 400; double t0 = Clock.NowMs(); int sent = 0; var seen = new HashSet<string>();
                    while (Clock.NowMs() - t0 < 4000)
                    {
                        if (sent < 3 && Clock.NowMs() - t0 > sent * 700) { u.Send(q, q.Length, to); sent++; }
                        try { var ep = new IPEndPoint(IPAddress.Any, 0); var m = Regex.Match(Encoding.ASCII.GetString(u.Receive(ref ep)), @"^LOCATION:\s*(\S+)", RegexOptions.IgnoreCase | RegexOptions.Multiline); Uri loc; if (m.Success && Uri.TryCreate(m.Groups[1].Value, UriKind.Absolute, out loc) && loc.Host == ep.Address.ToString() && Discovery.Private(ep.Address) && seen.Add(loc.ToString())) try { Describe(loc, res); } catch (WebException) { } catch (IOException) { } } catch (SocketException) { }
                    }
                }
            }
            catch (SocketException) { }
        }
        static void Describe(Uri loc, List<TvDevice> res)
        {
            string x; using (var r = CamStream.MakeReq(loc.ToString(), null, null).GetResponse()) using (var sr = new StreamReader(r.GetResponseStream())) x = sr.ReadToEnd(); var d = OnvifClient.Parse(x); if (d == null) return;
            var s = d.SelectSingleNode("//*[local-name()='service'][contains(*[local-name()='serviceType'],':AVTransport:')]"); var n = d.SelectSingleNode("//*[local-name()='friendlyName']"); if (s == null) return; Uri ctl; if (!Uri.TryCreate(loc, s.SelectSingleNode("*[local-name()='controlURL']").InnerText.Trim(), out ctl) || ctl.Host != loc.Host) return;
            lock (res) res.Add(new TvDevice { Id = "dlna-" + loc.Host + "-" + loc.Port, Name = n == null ? "Fernseher" : n.InnerText.Trim(), Type = "dlna", Ip = loc.Host, Ctl = ctl.ToString(), Svc = s.SelectSingleNode("*[local-name()='serviceType']").InnerText.Trim() });
        }
        static void Mdns(IPAddress ip, List<TvDevice> res)
        {
            try
            {
                using (var u = new UdpClient(new IPEndPoint(ip, 0)))
                {
                    var q = new List<byte> { 0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0 }; foreach (var p in new[] { "_googlecast", "_tcp", "local" }) { q.Add((byte)p.Length); q.AddRange(Encoding.ASCII.GetBytes(p)); } q.AddRange(new byte[] { 0, 0, 12, 0, 1 }); var b = q.ToArray(); u.Client.ReceiveTimeout = 400; double t0 = Clock.NowMs(); int sent = 0;
                    while (Clock.NowMs() - t0 < 4000)
                    {
                        if (sent < 3 && Clock.NowMs() - t0 > sent * 800) { u.Send(b, b.Length, new IPEndPoint(IPAddress.Parse("224.0.0.251"), 5353)); sent++; }
                        try
                        {
                            var ep = new IPEndPoint(IPAddress.Any, 0); string t = Encoding.UTF8.GetString(u.Receive(ref ep)); if (t.IndexOf("_googlecast", StringComparison.Ordinal) < 0 || !Discovery.Private(ep.Address)) continue; string name = ""; int i = t.IndexOf("fn=", StringComparison.Ordinal);
                            if (i > 0) { int n = t[i - 1]; name = Encoding.UTF8.GetString(Encoding.UTF8.GetBytes(t.Substring(i)).Take(Math.Min(n, 200)).ToArray()).Substring(3); } if (name == "") name = "Chromecast"; lock (res) res.Add(new TvDevice { Id = "cast-" + ep.Address, Name = name, Type = "cast", Ip = ep.Address.ToString() });
                        }
                        catch (SocketException) { }
                    }
                }
            }
            catch (SocketException) { }
        }

        static IPAddress LocalFor(string ip) { using (var s = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, ProtocolType.Udp)) { s.Connect(ip, 9); return ((IPEndPoint)s.LocalEndPoint).Address; } }
        static string Rnd(int n) { var b = new byte[n]; using (var r = RandomNumberGenerator.Create()) r.GetBytes(b); return Net.Hex(b); }

        public static object Play(string devId, string camId)
        {
            var cam = Config.Cam(camId); if (cam == null) throw new CamException("Kamera nicht gefunden"); if (!cam.Url.StartsWith("rtsp", StringComparison.OrdinalIgnoreCase)) throw new CamException("Das Bild dieser älteren Kamera versteht der Fernseher nicht direkt. Nimm „Bildschirm spiegeln“.");
            TvDevice d; if (devId == "browser") { var me = Discovery.Local(); if (me.Count == 0) throw new CamException("Der PC ist in keinem Heimnetz"); d = new TvDevice { Id = devId, Name = "TV-Browser", Type = "browser", Ip = me[0].ToString() }; try { var w = LocalFor("1.1.1.1"); if (me.Contains(w)) d.Ip = w.ToString(); } catch (SocketException) { } } else d = found.Find(x => x.Id == devId); if (d == null) throw new CamException("Fernseher nicht mehr gefunden, bitte neu suchen");
            Stop(); var s = new Session { D = d, Cam = camId, Me = LocalFor(d.Ip), Path = "/" + Rnd(12) }; if (d.Type == "browser") { int c; var b = new byte[4]; using (var r = RandomNumberGenerator.Create()) r.GetBytes(b); c = (int)(BitConverter.ToUInt32(b, 0) % 900000) + 100000; s.Code = c.ToString(); s.Path = "/" + s.Code + ".mp4"; }
            s.L = new TcpListener(s.Me, 0); if (d.Type == "browser") try { s.L = new TcpListener(s.Me, 8777); s.L.Start(8); } catch (SocketException) { s.L = new TcpListener(s.Me, 0); s.L.Start(8); } else s.L.Start(8);
            s.Port = ((IPEndPoint)s.L.LocalEndpoint).Port; cur = s; new Thread(() => { while (!s.Stop) try { var c = s.L.AcceptTcpClient(); new Thread(() => { try { Serve(s, c); } catch { } finally { c.Close(); } }) { IsBackground = true }.Start(); } catch { if (s.Stop) return; Thread.Sleep(50); } }) { IsBackground = true }.Start();
            string url = "http://" + s.Me + ":" + s.Port + s.Path;
            try
            {
                if (d.Type == "dlna")
                {
                    url += ".ts"; string meta = "<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"><item id=\"0\" parentID=\"-1\" restricted=\"1\"><dc:title>" + SecurityElement.Escape(cam.Name) + "</dc:title><upnp:class>object.item.videoItem.videoBroadcast</upnp:class><res protocolInfo=\"http-get:*:video/mpeg:" + Flags + "\">" + url + "</res></item></DIDL-Lite>";
                    try { Soap(d, "Stop", ""); } catch (CamException) { }
                    Soap(d, "SetAVTransportURI", "<CurrentURI>" + url + "</CurrentURI><CurrentURIMetaData>" + SecurityElement.Escape(meta) + "</CurrentURIMetaData>"); Soap(d, "Play", "<Speed>1</Speed>");
                }
                else if (d.Type == "cast") { s.Cast = new CastLink(d.Ip, d.Port); s.Cast.Lost = e => s.Err = e; s.Cast.Load(url + ".mp4", cam.Name); }
            }
            catch { Stop(); throw; }
            return State();
        }
        public static void Stop()
        {
            Session s; lock (l) { s = cur; cur = null; } if (s == null) return; s.Stop = true; try { s.L.Stop(); } catch { }
            new Thread(() => { try { if (s.D.Type == "dlna") Soap(s.D, "Stop", ""); if (s.Cast != null) s.Cast.Close(); } catch { } }) { IsBackground = false }.Start();
        }

        const string Flags = "DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000";
        static void Soap(TvDevice d, string act, string arg)
        {
            var b = Encoding.UTF8.GetBytes("<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:" + act + " xmlns:u=\"" + d.Svc + "\"><InstanceID>0</InstanceID>" + arg + "</u:" + act + "></s:Body></s:Envelope>");
            var r = CamStream.MakeReq(d.Ctl, null, null); r.Method = "POST"; r.Timeout = 12000; r.ContentType = "text/xml; charset=\"utf-8\""; r.Headers["SOAPACTION"] = "\"" + d.Svc + "#" + act + "\"";
            try { using (var s = r.GetRequestStream()) s.Write(b, 0, b.Length); using (r.GetResponse()) { } }
            catch (WebException e) { if (e.Response == null) throw new CamException("Der Fernseher antwortet nicht"); string t; using (var sr = new StreamReader(e.Response.GetResponseStream())) t = sr.ReadToEnd(); var m = Regex.Match(t, @"<errorCode>(\d+)"); throw new CamException("Der Fernseher lehnt das Kamerabild ab" + (m.Success ? " (" + m.Groups[1].Value + ")" : "") + ". Erlaube die Verbindung am TV, falls er fragt, oder nimm „Bildschirm spiegeln“."); }
        }

        static void Serve(Session s, TcpClient c)
        {
            var from = ((IPEndPoint)c.Client.RemoteEndPoint).Address; if (s.D.Type != "browser" && from.ToString() != s.D.Ip) return; if (!Discovery.Private(from) && !IPAddress.IsLoopback(from)) return;
            c.NoDelay = true; c.ReceiveTimeout = 5000; c.SendTimeout = 10000; c.SendBufferSize = 1 << 19; var st = c.GetStream(); var sb = new StringBuilder(); int ch; while (sb.Length < 8192 && (ch = st.ReadByte()) >= 0) { sb.Append((char)ch); if (sb.Length > 3 && sb.ToString(sb.Length - 4, 4) == "\r\n\r\n") break; }
            var m = Regex.Match(sb.ToString(), @"^(GET|HEAD) (/[\w.]*)"); if (!m.Success) return; string p = m.Groups[2].Value; bool ts = p == s.Path + ".ts", mp4 = p == s.Path + ".mp4" || (s.Code != "" && p == s.Path);
            Action<string, string, string> rep = (code, ct, body) => { var x = Encoding.UTF8.GetBytes(body); var h = Encoding.ASCII.GetBytes("HTTP/1.1 " + code + "\r\nContent-Type: " + ct + "\r\nContent-Length: " + x.Length + "\r\nConnection: close\r\n\r\n"); st.Write(h, 0, h.Length); st.Write(x, 0, x.Length); };
            if (s.Code != "" && p == "/" + s.Code) { rep("200 OK", "text/html; charset=utf-8", "<!doctype html><meta charset=utf-8><title>HomeCenter</title><style>html,body{margin:0;height:100%;background:#000;overflow:hidden}video{width:100%;height:100%;object-fit:contain}</style><video id=v autoplay muted playsinline></video><script>var v=document.getElementById('v'),t=0,l=0;function go(){v.src='/" + s.Code + ".mp4?'+Date.now();v.play&&v.play();t=Date.now()}go();v.onerror=function(){setTimeout(go,1500)};v.onended=go;setInterval(function(){if(v.currentTime===l&&Date.now()-t>8000)go();l=v.currentTime;try{var e=v.buffered.length?v.buffered.end(v.buffered.length-1):0;if(e-v.currentTime>1.5)v.currentTime=e-.3}catch(x){}},2000)</script>"); return; }
            if (!ts && !mp4) { if (s.Code != "" && ++s.Bad > 30) { s.Err = "Zu viele falsche Codes, Zugang geschlossen"; Stop(); } rep("404 Not Found", "text/plain", ""); return; }
            var hd = Encoding.ASCII.GetBytes("HTTP/1.1 200 OK\r\nContent-Type: " + (ts ? "video/mpeg" : "video/mp4") + "\r\nConnection: close\r\nCache-Control: no-cache\r\nAccept-Ranges: none\r\nAccess-Control-Allow-Origin: *\r\ntransferMode.dlna.org: Streaming\r\n" + (ts ? "contentFeatures.dlna.org: " + Flags + "\r\n" : "") + "\r\n"); st.Write(hd, 0, hd.Length); if (m.Groups[1].Value == "HEAD") return;
            var sub = new RawSub(); var cs = Streams.Get(s.Cam, "main"); cs.Raw(sub, true); Interlocked.Increment(ref s.Clients);
            try
            {
                TsMuxer tm = null; Mp4Recorder mr = null; VideoInfo vi = null; double off = double.NaN, last = 0;
                while (!s.Stop)
                {
                    if (cs.Dead) { cs = Streams.Get(s.Cam, "main"); sub = new RawSub(); cs.Raw(sub, true); }
                    var f = sub.Take(2000); if (f == null) continue; var info = cs.Info; if (info == null) continue;
                    if (vi == null) { if (!f.Key) continue; vi = info; if (ts) tm = new TsMuxer(st, vi); else mr = new Mp4Recorder(st, vi, 180000); } else if (info != vi) { if (!f.Key) continue; if (info.CodecString != vi.CodecString || info.Width != vi.Width) return; vi.Sps = info.Sps; vi.Pps = info.Pps; vi.Vps = info.Vps; info = vi; }
                    // Zeit bleibt fortlaufend, auch wenn die Kamera neu verbindet
                    if (double.IsNaN(off)) off = -f.TsUs; double t = f.TsUs + off; if (last > 0 && (t <= last || t - last > 1.5e6)) { off += last + 40000 - t; t = last + 40000; } last = t;
                    if (ts) tm.Write(f, t); else mr.Add(new Frame { Kind = 1, Key = f.Key, Nals = f.Nals, TsUs = t });
                }
            }
            finally { Interlocked.Decrement(ref s.Clients); cs.Raw(sub, false); }
        }
    }

    /// Unverpackte Bilder fuer den Fernseher. Haengt er, wird bis zum naechsten vollen Bild gesprungen.
    class RawSub
    {
        readonly Queue<Frame> q = new Queue<Frame>(); readonly AutoResetEvent e = new AutoResetEvent(false); bool need = true;
        public void Push(Frame f) { if (f.Kind != 1) return; lock (q) { if (need) { if (!f.Key) return; need = false; } if (q.Count > 750) { q.Clear(); if (!f.Key) { need = true; return; } } q.Enqueue(f); } e.Set(); }
        public Frame Take(int ms) { double end = Clock.NowMs() + ms; for (; ; ) { lock (q) if (q.Count > 0) return q.Dequeue(); int w = (int)(end - Clock.NowMs()); if (w <= 0) return null; e.WaitOne(w); } }
    }

    /// Google Cast (Chromecast, Google TV, Android TV)
    class CastLink
    {
        const string C = "urn:x-cast:com.google.cast.tp.connection", H = "urn:x-cast:com.google.cast.tp.heartbeat", R = "urn:x-cast:com.google.cast.receiver", M = "urn:x-cast:com.google.cast.media";
        readonly Socket sock; readonly SslStream s; int id; readonly object l = new object(); string transport, session; volatile bool closed; readonly ManualResetEvent up = new ManualResetEvent(false), play = new ManualResetEvent(false); string fail; public Action<string> Lost = _ => { };
        public CastLink(string ip, int port)
        {
            sock = Net.Connect(ip, port, 4000); s = new SslStream(new NetworkStream(sock, true), false, (a, b, c, d) => true); // Cast-Geraete haben nur selbst ausgestellte Zertifikate
            s.AuthenticateAsClient(ip, null, SslProtocols.Tls12, false); Send("receiver-0", C, new Dictionary<string, object> { { "type", "CONNECT" } });
            new Thread(Read) { IsBackground = true }.Start(); new Thread(() => { while (!closed) { try { Send("receiver-0", H, new Dictionary<string, object> { { "type", "PING" } }); } catch { return; } Thread.Sleep(5000); } }) { IsBackground = true }.Start();
        }
        static void Var(List<byte> o, uint v) { while (v > 127) { o.Add((byte)(v | 128)); v >>= 7; } o.Add((byte)v); }
        void Send(string to, string ns, Dictionary<string, object> j)
        {
            var o = new List<byte> { 8, 0 }; Action<int, string> f = (n, t) => { var b = Encoding.UTF8.GetBytes(t); o.Add((byte)(n << 3 | 2)); Var(o, (uint)b.Length); o.AddRange(b); }; f(2, "sender-0"); f(3, to); f(4, ns); o.Add(40); o.Add(0); f(6, Json.Str(j)); int L = o.Count; var all = new byte[L + 4]; all[0] = (byte)(L >> 24); all[1] = (byte)(L >> 16); all[2] = (byte)(L >> 8); all[3] = (byte)L; o.CopyTo(all, 4); lock (l) { s.Write(all); s.Flush(); }
        }
        void Fill(byte[] b) { int o = 0; while (o < b.Length) { int r = s.Read(b, o, b.Length - o); if (r <= 0) throw new IOException(); o += r; } }
        void Read()
        {
            try
            {
                while (!closed)
                {
                    var h = new byte[4]; Fill(h); int n = h[0] << 24 | h[1] << 16 | h[2] << 8 | h[3]; if (n < 0 || n > 1 << 20) return; var b = new byte[n]; Fill(b); string ns = "", src = "", pl = ""; int p = 0;
                    Func<uint> rv = () => { uint v = 0; int k = 0; byte x; do { x = b[p++]; v |= (uint)(x & 127) << k; k += 7; } while (x > 127); return v; };
                    while (p < n) { uint t = rv(); if ((t & 7) == 0) { rv(); continue; } if ((t & 7) != 2) break; int L = (int)rv(); if (L < 0 || p + L > n) break; string v = Encoding.UTF8.GetString(b, p, L); p += L; if (t >> 3 == 2) src = v; if (t >> 3 == 4) ns = v; if (t >> 3 == 6) pl = v; }
                    if (pl == "") continue; var j = Json.Obj(pl); string ty = j.S("type");
                    if (ns == H && ty == "PING") Send(src, H, new Dictionary<string, object> { { "type", "PONG" } });
                    else if (ty == "RECEIVER_STATUS") { var a = Regex.Match(pl, "\"applications\""); var tr = Regex.Match(pl, "\"transportId\"\\s*:\\s*\"([^\"]+)\""); var se = Regex.Match(pl, "\"sessionId\"\\s*:\\s*\"([^\"]+)\""); if (pl.Contains("CC1AD845") && tr.Success) { transport = tr.Groups[1].Value; session = se.Success ? se.Groups[1].Value : null; up.Set(); } else if (transport != null) { Lost("Am Fernseher wurde etwas anderes gestartet"); transport = null; } }
                    else if (ty == "LAUNCH_ERROR") { fail = "Der Fernseher startet die Wiedergabe nicht"; up.Set(); } else if (ty == "LOAD_FAILED" || ty == "LOAD_CANCELLED") { fail = "Der Fernseher kann dieses Videoformat nicht abspielen. Bei H.265 hilft es, die Kamera auf H.264 zu stellen."; Lost(fail); play.Set(); } else if (ty == "MEDIA_STATUS" && Regex.IsMatch(pl, "PLAYING|BUFFERING")) play.Set();
                }
            }
            catch { }
            if (!closed) Lost("Verbindung zum Fernseher unterbrochen"); up.Set(); play.Set();
        }
        public void Load(string url, string title)
        {
            Send("receiver-0", R, new Dictionary<string, object> { { "type", "LAUNCH" }, { "appId", "CC1AD845" }, { "requestId", ++id } }); if (!up.WaitOne(15000) || transport == null) { Close(); throw new CamException(fail ?? "Der Fernseher antwortet nicht"); }
            Send(transport, C, new Dictionary<string, object> { { "type", "CONNECT" } }); Send(transport, M, new Dictionary<string, object> { { "type", "LOAD" }, { "requestId", ++id }, { "autoplay", true }, { "media", new Dictionary<string, object> { { "contentId", url }, { "contentType", "video/mp4" }, { "streamType", "LIVE" }, { "metadata", new Dictionary<string, object> { { "metadataType", 0 }, { "title", title } } } } } });
            play.WaitOne(12000); if (fail != null) { Close(); throw new CamException(fail); }
        }
        public void Close() { if (closed) return; try { if (session != null) Send("receiver-0", R, new Dictionary<string, object> { { "type", "STOP" }, { "sessionId", session }, { "requestId", ++id } }); Thread.Sleep(200); } catch { } closed = true; try { s.Close(); } catch { } }
    }
}
