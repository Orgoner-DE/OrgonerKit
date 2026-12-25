using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace HomeCenter
{
    /// Hama Smart Home = Tuya-Technik. Steuert Geraete direkt im WLAN (Protokoll 3.3 und 3.4), ohne Umweg ueber die Cloud.
    static class Tuya
    {
        public const string Hint = "Das WLAN ist in Ordnung, aber die Kamera gibt ihr Bild lokal nicht frei. So schaltest du es ein: Hama-App öffnen, Kamera antippen, oben rechts Einstellungen, „ONVIF“ einschalten und ein Passwort vergeben. Dann hier Benutzername „admin“ und genau dieses Passwort eintragen. Gibt es den Punkt „ONVIF“ in der App nicht, zeigt diese Kamera ihr Bild nur in der Hama-App.";
        static readonly uint[] Crc = Enumerable.Range(0, 256).Select(i => { uint c = (uint)i; for (int k = 0; k < 8; k++) c = (c & 1) != 0 ? 0xEDB88320 ^ (c >> 1) : c >> 1; return c; }).ToArray();
        static uint Crc32(byte[] b, int n) { uint c = 0xFFFFFFFF; for (int i = 0; i < n; i++) c = Crc[(c ^ b[i]) & 255] ^ (c >> 8); return ~c; }
        static byte[] Ecb(byte[] key, byte[] d, bool enc, bool pad = true)
        {
            using (var a = Aes.Create()) { a.Mode = CipherMode.ECB; a.Padding = pad ? PaddingMode.PKCS7 : PaddingMode.None; a.Key = key; using (var t = enc ? a.CreateEncryptor() : a.CreateDecryptor()) return t.TransformFinalBlock(d, 0, d.Length); }
        }
        static byte[] Hmac(byte[] k, byte[] d, int n) { using (var h = new HMACSHA256(k)) return h.ComputeHash(d, 0, n); }
        static void Put(byte[] b, int o, uint v) { b[o] = (byte)(v >> 24); b[o + 1] = (byte)(v >> 16); b[o + 2] = (byte)(v >> 8); b[o + 3] = (byte)v; }
        static uint U(byte[] b, int o) { return (uint)(b[o] << 24 | b[o + 1] << 16 | b[o + 2] << 8 | b[o + 3]); }

        public static void Listen(int port, int ms, Dictionary<string, Dictionary<string, object>> res)
        {
            try
            {
                using (var u = new UdpClient())
                {
                    u.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.ReuseAddress, true); u.Client.Bind(new IPEndPoint(IPAddress.Any, port)); u.Client.ReceiveTimeout = 500; double t0 = Clock.NowMs();
                    byte[] key; using (var m = MD5.Create()) key = m.ComputeHash(Encoding.ASCII.GetBytes("yGAdlopoPVldABfn")); // oeffentlich bekannter Broadcast-Schluessel
                    while (Clock.NowMs() - t0 < ms)
                        try
                        {
                            var ep = new IPEndPoint(IPAddress.Any, 0); var p = u.Receive(ref ep); if (p.Length < 28 || U(p, 0) != 0x55AA || !Discovery.Private(ep.Address)) continue;
                            var d = p.Skip(20).Take(p.Length - 28).ToArray(); string j = d.Length > 0 && d[0] == '{' ? Encoding.UTF8.GetString(d) : Encoding.UTF8.GetString(Ecb(key, d, false)); lock (res) res[ep.Address.ToString()] = Json.Obj(j);
                        }
                        catch (SocketException) { }
                        catch (CryptographicException) { }
                        catch (ArgumentException) { }
                }
            }
            catch (SocketException) { }
        }

        class Conn : IDisposable
        {
            readonly Socket s; readonly NetworkStream n; readonly bool v34; byte[] key; readonly byte[] local; uint seq = 1; readonly string ver;
            public Conn(Device d)
            {
                local = key = Encoding.UTF8.GetBytes(d.Key); if (key.Length != 16) throw new CamException("Der lokale Schlüssel muss 16 Zeichen haben"); ver = d.Ver; v34 = ver == "3.4";
                s = Net.Connect(d.Ip, 6668, 3000); s.ReceiveTimeout = 4000; s.SendTimeout = 3000; n = new NetworkStream(s, true);
                try { if (v34) Nego(); } catch { n.Close(); throw; }
            }
            void Nego()
            {
                var a = new byte[16]; using (var r = RandomNumberGenerator.Create()) r.GetBytes(a); Raw(3, Ecb(key, a, true)); uint c; byte[] p;
                do p = Read(out c); while (c != 4);
                if (p.Length < 48 || !p.Skip(16).Take(32).SequenceEqual(Hmac(local, a, 16))) throw new CamException("Lokaler Schlüssel passt nicht zum Gerät", 401);
                var b = p.Take(16).ToArray(); Raw(5, Ecb(key, Hmac(local, b, 16), true)); var x = new byte[16]; for (int i = 0; i < 16; i++) x[i] = (byte)(a[i] ^ b[i]); key = Ecb(local, x, true, false);
            }
            void Raw(uint cmd, byte[] pl)
            {
                int tail = v34 ? 36 : 8; var b = new byte[16 + pl.Length + tail]; Put(b, 0, 0x55AA); Put(b, 4, seq++); Put(b, 8, cmd); Put(b, 12, (uint)(pl.Length + tail)); Buffer.BlockCopy(pl, 0, b, 16, pl.Length);
                int e = 16 + pl.Length; if (v34) Buffer.BlockCopy(Hmac(key, b, e), 0, b, e, 32); else Put(b, e, Crc32(b, e)); Put(b, b.Length - 4, 0xAA55); n.Write(b, 0, b.Length);
            }
            public void Send(uint cmd, string json, bool header)
            {
                var j = Encoding.UTF8.GetBytes(json); var h = new byte[15]; Encoding.ASCII.GetBytes(ver, 0, 3, h, 0);
                if (v34) Raw(cmd, Ecb(key, header ? h.Concat(j).ToArray() : j, true)); else { var e = Ecb(key, j, true); Raw(cmd, header ? h.Concat(e).ToArray() : e); }
            }
            void Fill(byte[] b) { int o = 0; while (o < b.Length) { int r = n.Read(b, o, b.Length - o); if (r <= 0) throw new CamException("Gerät hat die Verbindung beendet"); o += r; } }
            public byte[] Read(out uint cmd)
            {
                var h = new byte[16]; Fill(h); if (U(h, 0) != 0x55AA) throw new CamException("Unbekannte Antwort – andere Protokollversion wählen (3.3/3.4)"); cmd = U(h, 8); uint len = U(h, 12); if (len < 8 || len > 65536) throw new CamException("Unlesbare Antwort"); var b = new byte[len]; Fill(b);
                int tail = v34 ? 36 : 8; if (b.Length < tail) return new byte[0]; var p = b.Take(b.Length - tail).ToArray();
                if (v34) { var all = h.Concat(p).ToArray(); if (!Hmac(key, all, all.Length).SequenceEqual(b.Skip(p.Length).Take(32))) throw new CamException("Lokaler Schlüssel passt nicht zum Gerät", 401); }
                if (p.Length >= 4 && p[0] == 0 && p[1] == 0 && p[2] == 0 && p[3] <= 1 && p.Length % 16 != 0) p = p.Skip(4).ToArray(); // Rueckgabecode
                if (p.Length == 0) return p;
                bool hd = p.Length > 15 && p[0] == '3' && p[1] == '.'; if (hd && !v34) p = p.Skip(15).ToArray();
                if (p.Length % 16 != 0) return p;
                try { p = Ecb(key, p, false); } catch (CryptographicException) { throw new CamException("Lokaler Schlüssel oder Protokollversion passt nicht", 401); }
                if (p.Length > 15 && p[0] == '3' && p[1] == '.') p = p.Skip(15).ToArray();
                return p;
            }
            public void Dispose() { n.Close(); }
        }

        static Dictionary<string, object> Dps(Conn c)
        {
            for (int i = 0; i < 4; i++)
            {
                uint cmd; var p = c.Read(out cmd); string t = Encoding.UTF8.GetString(p); if (t.Length == 0 || t[0] != '{') { if (t.IndexOf("unvalid", StringComparison.Ordinal) >= 0) throw new CamException("Gerät braucht eine andere Protokollversion"); continue; }
                var o = Json.Obj(t); object d; if (!o.TryGetValue("dps", out d)) { object x; if (o.TryGetValue("data", out x) && x is Dictionary<string, object>) ((Dictionary<string, object>)x).TryGetValue("dps", out d); }
                if (d is Dictionary<string, object>) return (Dictionary<string, object>)d;
            }
            return new Dictionary<string, object>();
        }
        static long Now { get { return (long)(Clock.NowMs() / 1000); } }
        static string Wrap(Exception e) { return e is IOException || e is SocketException ? "Gerät antwortet nicht" : e.Message; }

        public static Dictionary<string, object> Status(Device d)
        {
            try { using (var c = new Conn(d)) { if (d.Ver == "3.4") c.Send(16, "{}", false); else c.Send(10, Json.Str(new Dictionary<string, object> { { "gwId", d.Id }, { "devId", d.Id }, { "uid", d.Id }, { "t", Now.ToString() } }), false); return Dps(c); } }
            catch (Exception e) when (!(e is CamException)) { throw new CamException(Wrap(e)); }
        }
        public static void Set(Device d, string dp, object val)
        {
            var dps = new Dictionary<string, object> { { dp, val } };
            try
            {
                using (var c = new Conn(d))
                {
                    if (d.Ver == "3.4") c.Send(13, Json.Str(new Dictionary<string, object> { { "protocol", 5 }, { "t", Now }, { "data", new Dictionary<string, object> { { "dps", dps } } } }), true);
                    else c.Send(7, Json.Str(new Dictionary<string, object> { { "devId", d.Id }, { "uid", d.Id }, { "t", Now.ToString() }, { "dps", dps } }), true);
                    uint cmd; c.Read(out cmd);
                }
            }
            catch (Exception e) when (!(e is CamException)) { throw new CamException(Wrap(e)); }
        }
    }
}
