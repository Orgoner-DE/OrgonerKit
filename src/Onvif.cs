using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Xml;

namespace HomeCenter
{
    class OnvifClient
    {
        readonly string dev, user, pass; string media, ptz, img; TimeSpan off = TimeSpan.Zero; readonly string host;
        public OnvifClient(string url, string user, string pass) { dev = url; host = new Uri(url).Host; this.user = user; this.pass = pass; }
        static string X(string s) { return SecurityElement.Escape(s ?? ""); }

        string Head()
        {
            if (string.IsNullOrEmpty(user)) return "";
            var n = new byte[16]; using (var r = RandomNumberGenerator.Create()) r.GetBytes(n);
            string t = (DateTime.UtcNow + off).ToString("yyyy-MM-ddTHH:mm:ssZ", CultureInfo.InvariantCulture); var data = n.Concat(Encoding.UTF8.GetBytes(t + pass)).ToArray();
            string d; using (var s = SHA1.Create()) d = Convert.ToBase64String(s.ComputeHash(data));
            return "<s:Header><Security s:mustUnderstand=\"1\" xmlns=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd\"><UsernameToken><Username>" + X(user) + "</Username><Password Type=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest\">" + d + "</Password><Nonce EncodingType=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary\">" + Convert.ToBase64String(n) + "</Nonce><Created xmlns=\"http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd\">" + t + "</Created></UsernameToken></Security></s:Header>";
        }

        XmlDocument Call(string url, string body, bool auth = true, int timeout = 4000)
        {
            var b = Encoding.UTF8.GetBytes("<?xml version=\"1.0\" encoding=\"utf-8\"?><s:Envelope xmlns:s=\"http://www.w3.org/2003/05/soap-envelope\">" + (auth ? Head() : "") + "<s:Body>" + body + "</s:Body></s:Envelope>");
            var r = CamStream.MakeReq(url, user, pass); r.Method = "POST"; r.ContentType = "application/soap+xml; charset=utf-8"; r.Timeout = timeout; r.ReadWriteTimeout = timeout; r.ServicePoint.Expect100Continue = false;
            using (var s = r.GetRequestStream()) s.Write(b, 0, b.Length);
            HttpWebResponse resp; bool err = false;
            try { resp = (HttpWebResponse)r.GetResponse(); }
            catch (WebException e) { resp = e.Response as HttpWebResponse; err = true; if (resp == null) throw new CamException("ONVIF antwortet nicht"); }
            using (resp) using (var sr = new StreamReader(resp.GetResponseStream()))
            {
                string t = sr.ReadToEnd(); var d = Parse(t);
                if (err || d == null || One(d, "//*[local-name()='Fault']") != null)
                {
                    if (resp.StatusCode == HttpStatusCode.Unauthorized || t.IndexOf("NotAuthorized", StringComparison.OrdinalIgnoreCase) >= 0 || t.IndexOf("FailedAuthentication", StringComparison.OrdinalIgnoreCase) >= 0) throw new CamException("Benutzername oder Passwort falsch", 401);
                    throw new CamException("ONVIF-Fehler (" + (int)resp.StatusCode + ")", d == null ? 404 : 0);
                }
                return d;
            }
        }
        public static XmlDocument Parse(string t)
        {
            try { var d = new XmlDocument { XmlResolver = null }; using (var r = XmlReader.Create(new StringReader(t.Trim()), new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null })) d.Load(r); return d; } catch (XmlException) { return null; }
        }
        static XmlNode One(XmlNode n, string x) { return n.SelectSingleNode(x); }
        static string T(XmlNode n, string x) { var r = n.SelectSingleNode(x); return r == null ? "" : r.InnerText.Trim(); }
        static string L(string n) { return "//*[local-name()='" + n + "']"; }
        /// Manche Kameras melden eine falsche/alte IP - immer die erreichbare einsetzen
        string Fix(string u) { return string.IsNullOrEmpty(u) ? "" : Regex.Replace(u, @"^(\w+://)(?:[^@/]*@)?[^:/]+", "${1}" + host); }

        public void Init(int timeout = 4000)
        {
            var d = Call(dev, "<GetSystemDateAndTime xmlns=\"http://www.onvif.org/ver10/device/wsdl\"/>", false, timeout);
            var u = One(d, L("UTCDateTime"));
            if (u != null) try
                {
                    Func<string, int> g = k => int.Parse(T(u, ".//*[local-name()='" + k + "']"));
                    off = new DateTime(g("Year"), g("Month"), g("Day"), g("Hour"), g("Minute"), g("Second"), DateTimeKind.Utc) - DateTime.UtcNow; if (Math.Abs(off.TotalSeconds) < 3) off = TimeSpan.Zero;
                }
                catch { }
        }
        void Caps()
        {
            if (media != null) return;
            var d = Call(dev, "<GetCapabilities xmlns=\"http://www.onvif.org/ver10/device/wsdl\"><Category>All</Category></GetCapabilities>");
            media = Fix(T(d, L("Media") + "/*[local-name()='XAddr']")); ptz = Fix(T(d, L("PTZ") + "/*[local-name()='XAddr']")); img = Fix(T(d, L("Imaging") + "/*[local-name()='XAddr']")); if (media == "") media = dev;
        }
        const string TT = "xmlns=\"http://www.onvif.org/ver10/schema\"", IM = "http://www.onvif.org/ver20/imaging/wsdl";
        string Source(string profile)
        {
            var d = Call(media, "<GetProfiles xmlns=\"http://www.onvif.org/ver10/media/wsdl\"/>"); string first = "";
            foreach (XmlNode p in d.SelectNodes(L("Profiles"))) { string s = T(p, "./*[local-name()='VideoSourceConfiguration']/*[local-name()='SourceToken']"); if (s == "") continue; if (first == "") first = s; if (p.Attributes["token"] != null && p.Attributes["token"].Value == profile) return s; }
            return first;
        }
        static double Num(string s) { double v; return double.TryParse(s, NumberStyles.Float, CultureInfo.InvariantCulture, out v) ? v : 0; }
        List<string> Aux(out bool viaPtz)
        {
            viaPtz = false; var r = new List<string>();
            try { var m = One(Call(dev, "<GetServiceCapabilities xmlns=\"http://www.onvif.org/ver10/device/wsdl\"/>"), L("Misc")); if (m != null && m.Attributes["AuxiliaryCommands"] != null) r.AddRange(m.Attributes["AuxiliaryCommands"].Value.Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries)); } catch (CamException) { }
            if (r.Count == 0 && !string.IsNullOrEmpty(ptz)) try { foreach (XmlNode n in Call(ptz, "<GetNodes xmlns=\"http://www.onvif.org/ver20/ptz/wsdl\"/>").SelectNodes(L("AuxiliaryCommands"))) r.Add(n.InnerText.Trim()); viaPtz = true; } catch (CamException) { }
            return r.Where(x => Regex.IsMatch(x, @"^[\w:|.\-]{2,60}$")).Distinct().Take(24).ToList();
        }
        public List<Dictionary<string, object>> Imaging(string profile)
        {
            Caps(); var res = new List<Dictionary<string, object>>();
            if (!string.IsNullOrEmpty(img))
            {
                string src = Source(profile), q = "<VideoSourceToken>" + X(src) + "</VideoSourceToken>"; var s = One(Call(img, "<GetImagingSettings xmlns=\"" + IM + "\">" + q + "</GetImagingSettings>"), L("ImagingSettings")); XmlNode o = null; try { o = One(Call(img, "<GetOptions xmlns=\"" + IM + "\">" + q + "</GetOptions>"), L("ImagingOptions")); } catch (CamException e) { if (e.Code == 401) throw; }
                if (s != null) foreach (var k in new[] { "IrCutFilter", "Brightness", "Contrast", "ColorSaturation", "Sharpness", "WideDynamicRange", "BacklightCompensation" })
                    {
                        bool mode = k == "WideDynamicRange" || k == "BacklightCompensation"; string v = T(s, "./*[local-name()='" + k + "']" + (mode ? "/*[local-name()='Mode']" : "")); if (v == "") continue; var d = new Dictionary<string, object> { { "key", k }, { "value", v } };
                        if (k == "IrCutFilter" || mode) { string[] op = null; if (o != null) op = o.SelectNodes(mode ? "./*[local-name()='" + k + "']/*[local-name()='Mode']" : "./*[local-name()='IrCutFilterModes']").Cast<XmlNode>().Select(n => n.InnerText.Trim()).Distinct().ToArray(); if (op == null || op.Length == 0) op = mode ? new[] { "OFF", "ON" } : new[] { "AUTO", "ON", "OFF" }; if (op.Length < 2) continue; d["type"] = "choice"; d["opts"] = op; }
                        else { double a = o == null ? 0 : Num(T(o, "./*[local-name()='" + k + "']/*[local-name()='Min']")), b = o == null ? 100 : Num(T(o, "./*[local-name()='" + k + "']/*[local-name()='Max']")); if (b <= a) continue; d["type"] = "range"; d["min"] = a; d["max"] = b; }
                        res.Add(d);
                    }
            }
            bool vp; foreach (var g in Aux(out vp).GroupBy(x => x.Split('|')[0])) res.Add(new Dictionary<string, object> { { "key", "aux:" + g.Key }, { "type", "button" }, { "value", "" }, { "opts", g.ToArray() } }); return res;
        }
        public void SetImaging(string profile, string key, string val)
        {
            Caps(); if (key.StartsWith("aux:")) { bool vp; Aux(out vp); if (vp) Call(ptz, "<SendAuxiliaryCommand xmlns=\"http://www.onvif.org/ver20/ptz/wsdl\"><ProfileToken>" + X(profile) + "</ProfileToken><AuxiliaryData>" + X(val) + "</AuxiliaryData></SendAuxiliaryCommand>"); else Call(dev, "<SendAuxiliaryCommand xmlns=\"http://www.onvif.org/ver10/device/wsdl\"><AuxiliaryCommand>" + X(val) + "</AuxiliaryCommand></SendAuxiliaryCommand>"); return; }
            string src = Source(profile), inner = X(val);
            if (key == "WideDynamicRange" || key == "BacklightCompensation") { string lv = T(Call(img, "<GetImagingSettings xmlns=\"" + IM + "\"><VideoSourceToken>" + X(src) + "</VideoSourceToken></GetImagingSettings>"), L("ImagingSettings") + "/*[local-name()='" + key + "']/*[local-name()='Level']"); inner = "<Mode>" + X(val) + "</Mode>" + (lv != "" ? "<Level>" + X(lv) + "</Level>" : ""); }
            Call(img, "<SetImagingSettings xmlns=\"" + IM + "\"><VideoSourceToken>" + X(src) + "</VideoSourceToken><ImagingSettings><" + key + " " + TT + ">" + inner + "</" + key + "></ImagingSettings><ForcePersistence>true</ForcePersistence></SetImagingSettings>");
        }
        public string Info() { try { var d = Call(dev, "<GetDeviceInformation xmlns=\"http://www.onvif.org/ver10/device/wsdl\"/>"); return (T(d, L("Manufacturer")) + " " + T(d, L("Model"))).Trim(); } catch (CamException) { return ""; } }

        public List<Dictionary<string, object>> Profiles()
        {
            Caps(); const string ns = "http://www.onvif.org/ver10/media/wsdl"; var res = new List<Dictionary<string, object>>();
            var d = Call(media, "<GetProfiles xmlns=\"" + ns + "\"/>");
            foreach (XmlNode p in d.SelectNodes(L("Profiles")))
            {
                string tok = p.Attributes["token"] != null ? p.Attributes["token"].Value : ""; var e = One(p, "./*[local-name()='VideoEncoderConfiguration']"); if (e == null || tok == "") continue;
                string uri = "";
                try { uri = Fix(T(Call(media, "<GetStreamUri xmlns=\"" + ns + "\"><StreamSetup><Stream xmlns=\"http://www.onvif.org/ver10/schema\">RTP-Unicast</Stream><Transport xmlns=\"http://www.onvif.org/ver10/schema\"><Protocol>RTSP</Protocol></Transport></StreamSetup><ProfileToken>" + X(tok) + "</ProfileToken></GetStreamUri>"), L("Uri"))); } catch (CamException x) { if (x.Code == 401) throw; }
                if (uri == "") continue; int w, h; int.TryParse(T(e, ".//*[local-name()='Width']"), out w); int.TryParse(T(e, ".//*[local-name()='Height']"), out h);
                res.Add(new Dictionary<string, object> { { "token", tok }, { "url", uri }, { "w", w }, { "h", h }, { "enc", T(e, "./*[local-name()='Encoding']") }, { "ptz", !string.IsNullOrEmpty(ptz) && One(p, "./*[local-name()='PTZConfiguration']") != null } });
            }
            return res;
        }
        static string F(double v) { return Math.Max(-1, Math.Min(1, v)).ToString("0.00", CultureInfo.InvariantCulture); }
        public void Move(string token, double x, double y, double z)
        {
            Caps(); if (string.IsNullOrEmpty(ptz)) throw new CamException("Diese Kamera kann nicht schwenken");
            const string s = "xmlns=\"http://www.onvif.org/ver10/schema\"";
            if (x == 0 && y == 0 && z == 0) { Call(ptz, "<Stop xmlns=\"http://www.onvif.org/ver20/ptz/wsdl\"><ProfileToken>" + X(token) + "</ProfileToken><PanTilt>true</PanTilt><Zoom>true</Zoom></Stop>"); return; }
            Call(ptz, "<ContinuousMove xmlns=\"http://www.onvif.org/ver20/ptz/wsdl\"><ProfileToken>" + X(token) + "</ProfileToken><Velocity>" + (x != 0 || y != 0 ? "<PanTilt x=\"" + F(x) + "\" y=\"" + F(y) + "\" " + s + "/>" : "") + (z != 0 ? "<Zoom x=\"" + F(z) + "\" " + s + "/>" : "") + "</Velocity></ContinuousMove>");
        }
    }

    static class Discovery
    {
        public static bool Private(IPAddress a) { var b = a.GetAddressBytes(); return b.Length == 4 && (b[0] == 10 || (b[0] == 172 && b[1] >= 16 && b[1] < 32) || (b[0] == 192 && b[1] == 168) || (b[0] == 169 && b[1] == 254)); }
        public static List<IPAddress> Local()
        {
            var r = new List<IPAddress>();
            foreach (var n in NetworkInterface.GetAllNetworkInterfaces()) if (n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                    foreach (var u in n.GetIPProperties().UnicastAddresses) if (u.Address.AddressFamily == AddressFamily.InterNetwork && Private(u.Address)) r.Add(u.Address);
            return r;
        }

        static readonly int[] Ports = { 554, 8554, 6554, 10554, 5543, 80, 8080, 8000, 8899, 2020, 6668 }; static readonly int[] RtspPorts = { 554, 8554, 6554, 10554, 5543, 7070 };

        /// Durchsucht nur das eigene Heimnetz (/24 der eigenen Adressen)
        public static List<Dictionary<string, object>> Scan(string extraHost = null)
        {
            var locals = Local(); var open = new Dictionary<string, HashSet<int>>(); var onvif = new Dictionary<string, string>(); var tuya = new Dictionary<string, Dictionary<string, object>>(); var names = new Dictionary<string, string>();
            var ts = new List<Thread>();
            foreach (var ip in locals) { var i = ip; ts.Add(new Thread(() => WsProbe(i, onvif, names))); }
            foreach (int p in new[] { 6666, 6667 }) { int q = p; ts.Add(new Thread(() => Tuya.Listen(q, 5500, tuya))); }
            var hosts = new HashSet<string>(); if (extraHost != null) hosts.Add(extraHost);
            foreach (var n in SecondRouter(locals)) for (int i = 1; i < 255; i++) hosts.Add(n + i);
            foreach (var ip in locals) { var b = ip.GetAddressBytes(); for (int i = 1; i < 255; i++) hosts.Add(b[0] + "." + b[1] + "." + b[2] + "." + i); }
            foreach (var ip in locals) hosts.Remove(ip.ToString()); if (extraHost != null) hosts.Add(extraHost);
            ts.Add(new Thread(() => PortScan(hosts, open)));
            foreach (var t in ts) { t.IsBackground = true; t.Start(); }
            foreach (var t in ts) t.Join(20000);
            var res = new List<Dictionary<string, object>>(); var all = new HashSet<string>(); lock (open) foreach (var k in open.Keys) all.Add(k); lock (onvif) foreach (var k in onvif.Keys) all.Add(k); lock (tuya) foreach (var k in tuya.Keys) all.Add(k);
            foreach (var h in all.OrderBy(x => { IPAddress a; if (!IPAddress.TryParse(x, out a)) return 0L; var b = a.GetAddressBytes(); return (long)b[0] << 24 | (long)b[1] << 16 | (long)b[2] << 8 | b[3]; }))
            {
                HashSet<int> ps; if (!open.TryGetValue(h, out ps)) ps = new HashSet<int>(); string ox; onvif.TryGetValue(h, out ox); Dictionary<string, object> ty; tuya.TryGetValue(h, out ty);
                bool rtsp = ps.Any(x => RtspPorts.Contains(x)); bool smart = ty != null || ps.Contains(6668);
                if (!rtsp && ox == null && !smart) continue;
                string nm; names.TryGetValue(h, out nm);
                res.Add(new Dictionary<string, object> { { "ip", h }, { "ports", ps.OrderBy(x => x).ToArray() }, { "kind", rtsp || ox != null ? "cam" : "smart" }, { "smart", smart }, { "onvif", ox ?? "" }, { "name", nm ?? "" }, { "devId", ty.S("gwId") }, { "ver", ty.S("version") } });
            }
            return res;
        }

        /// Zwei Router hintereinander (z. B. FRITZ!Box hinter Vodafone Station): das vordere Heimnetz ist vom PC aus erreichbar, also mit durchsuchen
        public static List<string> SecondRouter(List<IPAddress> locals)
        {
            var res = new List<string>(); var ts = new List<Thread>();
            foreach (var n in new[] { "192.168.0.", "192.168.1.", "192.168.2.", "192.168.178." })
            {
                string net = n; if (locals.Exists(l => l.ToString().StartsWith(net))) continue;
                var t = new Thread(() => { foreach (int p in new[] { 80, 443, 53 }) try { Net.Connect(net + "1", p, 700).Close(); lock (res) res.Add(net); return; } catch (CamException) { } }) { IsBackground = true }; t.Start(); ts.Add(t);
            }
            foreach (var t in ts) t.Join(3000); lock (res) return new List<string>(res);
        }

        static void PortScan(HashSet<string> hosts, Dictionary<string, HashSet<int>> open)
        {
            var jobs = new Queue<KeyValuePair<string, int>>(); foreach (int p in Ports) foreach (var h in hosts) jobs.Enqueue(new KeyValuePair<string, int>(h, p));
            var pend = new List<object[]>(); // {Socket, IAsyncResult, Start, host, port}
            while (jobs.Count > 0 || pend.Count > 0)
            {
                while (jobs.Count > 0 && pend.Count < 200)
                {
                    var j = jobs.Dequeue(); var s = new Socket(AddressFamily.InterNetwork, SocketType.Stream, ProtocolType.Tcp);
                    try { pend.Add(new object[] { s, s.BeginConnect(j.Key, j.Value, null, null), Clock.NowMs(), j.Key, j.Value }); } catch { s.Close(); }
                }
                Thread.Sleep(10); double now = Clock.NowMs();
                for (int i = pend.Count - 1; i >= 0; i--)
                {
                    var o = pend[i]; var s = (Socket)o[0]; var r = (IAsyncResult)o[1];
                    if (r.IsCompleted) { try { s.EndConnect(r); lock (open) { HashSet<int> hs; if (!open.TryGetValue((string)o[3], out hs)) open[(string)o[3]] = hs = new HashSet<int>(); hs.Add((int)o[4]); } } catch { } s.Close(); pend.RemoveAt(i); }
                    else if (now - (double)o[2] > 1100) { s.Close(); pend.RemoveAt(i); }
                }
            }
        }

        static void WsProbe(IPAddress ip, Dictionary<string, string> res, Dictionary<string, string> names)
        {
            try
            {
                using (var u = new UdpClient(new IPEndPoint(ip, 0)))
                {
                    var b = Encoding.UTF8.GetBytes("<?xml version=\"1.0\" encoding=\"utf-8\"?><e:Envelope xmlns:e=\"http://www.w3.org/2003/05/soap-envelope\" xmlns:w=\"http://schemas.xmlsoap.org/ws/2004/08/addressing\" xmlns:d=\"http://schemas.xmlsoap.org/ws/2005/04/discovery\" xmlns:dn=\"http://www.onvif.org/ver10/network/wsdl\"><e:Header><w:MessageID>uuid:" + Guid.NewGuid() + "</w:MessageID><w:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To><w:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action></e:Header><e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body></e:Envelope>");
                    var to = new IPEndPoint(IPAddress.Parse("239.255.255.250"), 3702); u.Client.ReceiveTimeout = 400; double t0 = Clock.NowMs(); int sent = 0;
                    while (Clock.NowMs() - t0 < 4500)
                    {
                        if (sent < 3 && Clock.NowMs() - t0 > sent * 900) { u.Send(b, b.Length, to); sent++; }
                        try
                        {
                            var ep = new IPEndPoint(IPAddress.Any, 0); var r = u.Receive(ref ep); var d = OnvifClient.Parse(Encoding.UTF8.GetString(r)); if (d == null || !Private(ep.Address)) continue;
                            var x = d.SelectSingleNode("//*[local-name()='XAddrs']"); if (x == null) continue; string h = ep.Address.ToString();
                            string a = x.InnerText.Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries).FirstOrDefault(y => y.StartsWith("http://") && y.Contains(h)) ?? ""; if (a == "") a = Regex.Replace(x.InnerText.Trim().Split(' ')[0], @"^(https?://)[^:/]+", "${1}" + h);
                            var sc = d.SelectSingleNode("//*[local-name()='Scopes']"); var m = sc == null ? null : Regex.Match(sc.InnerText, @"onvif://www\.onvif\.org/name/(\S+)");
                            lock (res) { res[h] = a; if (m != null && m.Success) names[h] = Uri.UnescapeDataString(m.Groups[1].Value); }
                        }
                        catch (SocketException) { }
                    }
                }
            }
            catch (SocketException) { }
        }

        // Pfade bekannter (Hama-)Modelle, die ueblichsten zuerst
        static readonly string[][] RtspPaths = { new[] { "/11", "/12" }, new[] { "/live/ch00_0", "/live/ch00_1" }, new[] { "/live/ch0", "/live/ch1" }, new[] { "/main", "/sub" }, new[] { "/stream_0", "/stream_1" }, new[] { "/stream1", "/stream2" }, new[] { "/stream0", "/stream1" }, new[] { "/h264_stream", "" }, new[] { "/onvif1", "/onvif2" }, new[] { "/videoMain", "/videoSub" }, new[] { "/live", "" }, new[] { "/ch0_0.h264", "/ch0_1.h264" }, new[] { "/0/av0", "/0/av1" }, new[] { "/cam/realmonitor?channel=1&subtype=0", "/cam/realmonitor?channel=1&subtype=1" }, new[] { "/Streaming/Channels/101", "/Streaming/Channels/102" }, new[] { "/", "" }, new[] { "/profile0", "/profile1" }, new[] { "/live/main", "/live/sub" }, new[] { "/live.sdp", "" }, new[] { "/cam1/mpeg4", "" }, new[] { "/user=[USERNAME]_password=[PASSWORD]_channel=1_stream=0.sdp", "/user=[USERNAME]_password=[PASSWORD]_channel=1_stream=1.sdp" } };
        static readonly string[] HttpPaths = { "/mjpg/video.mjpg", "/mjpg/1/video.mjpg", "/videostream.cgi", "/videostream.cgi?user=[USERNAME]&pwd=[PASSWORD]", "/video.cgi?resolution=VGA", "/videofeed", "/video.mjpg", "/snapshot.jpg?user=[USERNAME]&pwd=[PASSWORD]", "/snapshot.jpg?account=[USERNAME]&password=[PASSWORD]", "/snapshot.jpg", "/snapshot.cgi" };

        static bool PortOpen(string h, int p) { try { Net.Connect(h, p, 1500).Close(); return true; } catch (CamException) { try { Net.Connect(h, p, 2500).Close(); return true; } catch (CamException) { return false; } } }

        /// Findet zu IP + Login die richtigen Adressen
        public static Dictionary<string, object> Probe(string host, string user, string pass, string onvifUrl)
        {
            var res = new Dictionary<string, object> { { "ok", false }, { "main", "" }, { "sub", "" }, { "onvif", "" }, { "profile", "" }, { "ptz", "" }, { "name", "" }, { "info", "" } }; string auth = null;
            var pm = Regex.Match(host, @"^([^:]+):(\d+)$"); int only = 0; if (pm.Success) { host = pm.Groups[1].Value; only = int.Parse(pm.Groups[2].Value); }
            var openP = new List<int>(); var pl = new List<Thread>(); foreach (int p in Ports.Concat(RtspPorts).Concat(new[] { 5000, only }).Distinct().Where(x => x > 0)) { int q = p; var t = new Thread(() => { if (PortOpen(host, q)) lock (openP) openP.Add(q); }) { IsBackground = true }; t.Start(); pl.Add(t); }
            foreach (var t in pl) t.Join(); openP.Sort();
            res["ports"] = openP.ToArray();
            if (openP.Count == 0) { res["info"] = "Unter dieser Adresse antwortet nichts. Ist die Kamera an und im selben WLAN?"; return res; }

            var cand = new List<string>(); if (!string.IsNullOrEmpty(onvifUrl)) cand.Add(onvifUrl); foreach (int p in new[] { 80, 8899, 8080, 2020, 8000, 5000, only }) if (openP.Contains(p)) cand.Add("http://" + host + (p == 80 ? "" : ":" + p) + "/onvif/device_service");
            foreach (var c in cand.Distinct())
                try
                {
                    var o = new OnvifClient(c, user, pass); o.Init(2500); var ps = o.Profiles().Where(x => x.S("enc") != "JPEG").OrderByDescending(x => x.N("w") * x.N("h")).ToList(); if (ps.Count == 0) continue;
                    var m = ps[0]; var s = ps.Count > 1 ? ps.Last(x => true) : null; res["ok"] = true; res["main"] = m.S("url"); if (s != null && s.S("url") != m.S("url")) res["sub"] = s.S("url");
                    res["onvif"] = c; res["profile"] = m.S("token"); if (m.B("ptz")) res["ptz"] = "onvif"; res["name"] = o.Info(); res["info"] = "Über ONVIF erkannt: " + m.N("w") + "×" + m.N("h"); return res;
                }
                catch (CamException e) { if (e.Code == 401) auth = e.Message; }
                catch (Exception e) when (e is WebException || e is IOException || e is UriFormatException || e is SocketException) { }

            foreach (int p in openP.Where(x => RtspPorts.Contains(x) || (x == only && x != 80 && x != 8080)))
            {
                string b = "rtsp://" + host + (p == 554 ? "" : ":" + p); int dead = 0;
                foreach (var pa in RtspPaths)
                {
                    try
                    {
                        if (!Try(b + pa[0], user, pass)) continue;
                        res["ok"] = true; res["main"] = b + pa[0]; try { if (pa[1] != "") { int big = pix; if (Try(b + pa[1], user, pass)) { res["sub"] = b + pa[1]; if (big > 0 && pix > big) { res["main"] = b + pa[1]; res["sub"] = b + pa[0]; } } } } catch (Exception) { }
                        if (pa[0] == "/11" && openP.Contains(80)) res["ptz"] = "hi3510"; res["info"] = "RTSP-Stream gefunden: " + pa[0]; return res;
                    }
                    catch (CamException e) { if (e.Code == 401) { auth = e.Message; break; } if (e.Code == 0 && ++dead > 6) break; }   // falsches Passwort: nicht weiter probieren. Auflegen bei falschem Pfad ist normal.
                    catch (Exception e) when (e is IOException || e is SocketException) { if (++dead > 6) break; }
                }
                if (auth != null) break;
            }
            if (auth == null) foreach (int p in openP.Where(x => x == 80 || x == 8080 || x == only))
                    foreach (var pa in HttpPaths)
                    {
                        string u = "http://" + host + (p == 80 ? "" : ":" + p) + pa;
                        try
                        {
                            var r = CamStream.MakeReq(u, user, pass); r.Timeout = 2500; using (var x = r.GetResponse()) { string ct = (x.ContentType ?? "").ToLowerInvariant(); r.Abort(); if (ct.StartsWith("multipart/") || ct.StartsWith("image/jp")) { res["ok"] = true; res["main"] = u; res["info"] = "Älteres Modell: MJPEG-Bild gefunden"; return res; } }
                        }
                        catch (WebException e) { var x = e.Response as HttpWebResponse; if (x != null && x.StatusCode == HttpStatusCode.Unauthorized) { auth = string.IsNullOrEmpty(user) ? "Kamera verlangt Benutzername und Passwort" : "Benutzername oder Passwort falsch"; break; } }
                        catch (Exception e) when (e is IOException || e is ProtocolViolationException) { }
                    }
            res["info"] = auth ?? (openP.Contains(6668) ? Tuya.Hint : "Gerät antwortet (Ports " + string.Join(", ", openP) + "), aber kein bekannter Videostream. Steht in der Anleitung eine RTSP-Adresse, trag sie unten von Hand ein.");
            return res;
        }
        [ThreadStatic] static int pix;
        static int Pixels(SdpMedia v)
        {
            if (v == null) return 0;
            try { var i = new VideoInfo(); string s = RtspClient.FmtpGet(v.Fmtp, v.Encoding == "H264" ? "sprop-parameter-sets" : "sprop-sps"); if (s == null) return 0; i.Sps = Convert.FromBase64String(s.Split(',')[0]); if (v.Encoding == "H264") Nal.ParseH264(i); else Nal.ParseH265(i); return i.Width * i.Height; } catch { return 0; }
        }
        static bool Try(string u, string user, string pass) { u = u.Replace("[USERNAME]", Uri.EscapeDataString(user ?? "")).Replace("[PASSWORD]", Uri.EscapeDataString(pass ?? "")); using (var c = new RtspClient(u, user, pass)) { c.Open(2500); try { c.Describe(); } catch (CamException e) { if (e.Code == 404 || e.Code >= 500) return false; throw; } pix = Pixels(c.Video); return c.Video != null; } }

        public static void PtzMove(Camera c, double x, double y, double z)
        {
            if (c.Ptz == "onvif") { var o = new OnvifClient(c.Onvif, c.User, c.Pass); o.Init(); o.Move(c.Profile, x, y, z); }
            else if (c.Ptz == "hi3510")
            {
                string a = x < 0 ? "left" : x > 0 ? "right" : y > 0 ? "up" : y < 0 ? "down" : z > 0 ? "zoomin" : z < 0 ? "zoomout" : "stop";
                var r = CamStream.MakeReq("http://" + c.Host + "/web/cgi-bin/hi3510/ptzctrl.cgi?-step=0&-act=" + a + "&-speed=45", c.User, c.Pass); using (r.GetResponse()) { }
            }
            else throw new CamException("Diese Kamera kann nicht schwenken");
        }

        /// Funk-Check: Laufzeit, Schwankung, Verlust zwischen PC und Kamera
        public static Dictionary<string, object> Radio(string host)
        {
            var rt = new List<double>(); int n = 25, lost = 0;
            using (var p = new Ping()) for (int i = 0; i < n; i++) { try { double t = Clock.NowMs(); var r = p.Send(host, 1000, new byte[1000]); if (r.Status == IPStatus.Success) rt.Add(Math.Max(r.RoundtripTime, 0)); else lost++; } catch (PingException) { lost++; } Thread.Sleep(40); }
            double avg = rt.Count > 0 ? rt.Average() : 0, jit = 0; for (int i = 1; i < rt.Count; i++) jit += Math.Abs(rt[i] - rt[i - 1]); if (rt.Count > 1) jit /= rt.Count - 1;
            double loss = lost * 100.0 / n; string g = rt.Count == 0 ? "aus" : loss > 8 || avg > 60 || jit > 40 ? "schwach" : loss > 0 || avg > 15 || jit > 10 ? "mittel" : "stark";
            return new Dictionary<string, object> { { "avg", Math.Round(avg, 1) }, { "max", rt.Count > 0 ? rt.Max() : 0 }, { "jitter", Math.Round(jit, 1) }, { "loss", Math.Round(loss) }, { "grade", g } };
        }
    }
}
