using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using System.Threading;

namespace HomeCenter
{
    /// Spielt Ton ueber den Lautsprecher der Kamera (ONVIF-Rueckkanal, G.711)
    class Talk
    {
        static readonly Dictionary<string, Talk> all = new Dictionary<string, Talk>(); [DllImport("winmm.dll")] static extern uint timeBeginPeriod(uint ms); [DllImport("winmm.dll")] static extern uint timeEndPeriod(uint ms);
        readonly string id; readonly RtspClient c; readonly SdpMedia m; readonly object l = new object(); short[] cur; int pos; volatile bool dead; double used = Clock.NowMs(); readonly AutoResetEvent wake = new AutoResetEvent(false);

        Talk(string id, RtspClient c, SdpMedia m)
        {
            this.id = id; this.c = c; this.m = m;
            new Thread(() => { try { c.TalkLoop(); } catch { } Close(); }) { IsBackground = true }.Start();
            new Thread(Send) { IsBackground = true, Priority = ThreadPriority.Highest }.Start();
        }
        static readonly Dictionary<string, object> locks = new Dictionary<string, object>();

        /// Oeffnet den Kanal vorab, damit der erste Pad-Druck ohne Wartezeit kommt
        public static Talk Open(string id)
        {
            object k; lock (locks) if (!locks.TryGetValue(id, out k)) locks[id] = k = new object();
            lock (k)
            {
                Talk t; lock (all) if (all.TryGetValue(id, out t) && !t.dead) { t.used = Clock.NowMs(); return t; }
                var cam = Config.Cam(id); if (cam == null) throw new CamException("Kamera nicht gefunden"); if (!cam.Url.StartsWith("rtsp", StringComparison.OrdinalIgnoreCase)) throw new CamException("Diese ältere Kamera nimmt über WLAN keinen Ton an", 551);
                CamException last = null;
                foreach (bool video in new[] { false, true }) // manche Kameras wollen das Bild mit angemeldet haben
                {
                    var c = new RtspClient(cam.Url, cam.User, cam.Pass) { Back = true };
                    try { c.Open(); c.Options(); c.Describe(); t = new Talk(id, c, c.OpenTalk(video)); lock (all) all[id] = t; return t; }
                    catch (CamException e) { c.Dispose(); last = e; if (e.Code == 401 || e.Code == 551) break; }
                    catch (Exception e) when (e is IOException || e is System.Net.Sockets.SocketException) { c.Dispose(); last = new CamException("Der Kameralautsprecher antwortet nicht"); }
                }
                throw last;
            }
        }
        public static void Stop(string id) { Talk t; lock (all) all.TryGetValue(id, out t); if (t != null) lock (t.l) t.cur = null; }
        public static void Kill(string id) { Talk t; lock (all) all.TryGetValue(id, out t); if (t != null) t.Close(); }
        void Close() { dead = true; c.Dispose(); wake.Set(); lock (all) { Talk t; if (all.TryGetValue(id, out t) && t == this) all.Remove(id); } }

        /// PCM 16 Bit, 8 kHz, mono. Ein neuer Druck ersetzt den laufenden Spruch.
        public void Play(byte[] pcm) { var s = new short[pcm.Length / 2]; Buffer.BlockCopy(pcm, 0, s, 0, s.Length * 2); lock (l) { cur = s; pos = 0; used = Clock.NowMs(); } wake.Set(); }

        // Sprechtaste: laufender Ton vom Mikrofon. Mehr als 240 ms Vorrat wird verworfen, damit nichts hinterherhinkt.
        readonly Queue<short> live = new Queue<short>(); bool liveOn;
        public void LiveStart() { lock (l) { cur = null; live.Clear(); liveOn = true; used = Clock.NowMs(); } wake.Set(); }
        public void LivePush(byte[] b, int n) { lock (l) { if (!liveOn) return; for (int i = 0; i + 1 < n; i += 2) live.Enqueue((short)(b[i] | b[i + 1] << 8)); while (live.Count > 1920) live.Dequeue(); used = Clock.NowMs(); } }
        public void LiveEnd() { lock (l) { liveOn = false; used = Clock.NowMs(); } }
        public bool Dead { get { return dead; } }
        bool Active { get { return cur != null || liveOn || live.Count > 0; } }

        void Send()
        {
            var sw = Stopwatch.StartNew(); ushort seq = (ushort)new Random().Next(65536); uint ts = 1000, ssrc = (uint)Environment.TickCount; const int N = 160; bool win = Path.DirectorySeparatorChar == '\\';
            try
            {
                while (!dead)
                {
                    lock (l) if (!Active && Clock.NowMs() - used > 90000) { Close(); return; }
                    bool go; lock (l) go = Active; if (!go) { wake.WaitOne(1000); continue; }
                    if (win) try { timeBeginPeriod(1); } catch { }
                    long t0 = sw.ElapsedMilliseconds; int sent = 0; bool first = true; int tail = 8;   // 160 ms Stille danach, damit nichts abgeschnitten wird
                    ts += (uint)(8 * Math.Min(100000, t0 % 100000 + 160)); int lead = 2;                    // 40 ms Stille davor, damit der Verstaerker wach ist
                    while (!dead)
                    {
                        var p = new byte[12 + N]; p[0] = 0x80; p[1] = (byte)(m.Pt | (first ? 128 : 0)); first = false; seq++; p[2] = (byte)(seq >> 8); p[3] = (byte)seq; p[4] = (byte)(ts >> 24); p[5] = (byte)(ts >> 16); p[6] = (byte)(ts >> 8); p[7] = (byte)ts; p[8] = (byte)(ssrc >> 24); p[9] = (byte)(ssrc >> 16); p[10] = (byte)(ssrc >> 8); p[11] = (byte)ssrc; bool end = false;
                        lock (l)
                        {
                            for (int i = 0; i < N; i++) { short v = lead <= 0 && cur != null && pos < cur.Length ? cur[pos++] : lead <= 0 && cur == null && live.Count > 0 ? live.Dequeue() : (short)0; p[12 + i] = m.Pt == 8 || m.Encoding == "PCMA" ? ALaw(v) : ULaw(v); }
                            if (lead > 0) lead--; else if (cur != null && pos >= cur.Length) cur = null; if (Active) tail = 8; else if (--tail <= 0) end = true;
                        }
                        c.SendRtp(p); ts += N; sent++; if (end) break;
                        long due = t0 + sent * 20 - 40; long w = due - sw.ElapsedMilliseconds; if (w > 0) Thread.Sleep((int)w); // 40 ms Vorsprung gegen Aussetzer
                    }
                    if (win) try { timeEndPeriod(1); } catch { }
                }
            }
            catch { Close(); }
        }
        public static byte ULaw(short s) { int v = s, sign = 0; if (v < 0) { v = -v; sign = 0x80; } if (v > 32635) v = 32635; v += 132; int e = 7; for (int k = 0x4000; (v & k) == 0 && e > 0; k >>= 1) e--; return (byte)~(sign | e << 4 | ((v >> (e + 3)) & 15)); }
        public static byte ALaw(short s) { int v = s, sign = 0x80; if (v < 0) { v = -v - 1; sign = 0; } if (v > 32635) v = 32635; int r; if (v < 256) r = v >> 4; else { int e = 7; for (int k = 0x4000; (v & k) == 0 && e > 1; k >>= 1) e--; r = e << 4 | ((v >> (e + 3)) & 15); } return (byte)((r | sign) ^ 0x55); }
    }

    class Pad { public int N; public string Name = "", Built = ""; public double Db; }
    class PadBank { public List<Pad> Pads = new List<Pad>(); public double Boost = 6; public string Target = ""; public bool Open; }

    /// Eigene Datei, die Kamera-Einstellungen (config.json) bleiben davon unberuehrt
    static class Pads
    {
        static string Dir { get { return Path.Combine(Config.Dir, "pads"); } } static string F { get { return Path.Combine(Dir, "pads.json"); } } static PadBank b; static readonly object l = new object();
        public static PadBank Get() { lock (l) { if (b == null) { try { if (File.Exists(F)) b = Json.Parse<PadBank>(File.ReadAllText(F)); } catch { } if (b == null) { b = new PadBank(); string[] n = { "Klingel", "Gong", "Alarm", "Tröte" }, k = { "klingel", "gong", "alarm", "troete" }; for (int i = 0; i < 4; i++) b.Pads.Add(new Pad { N = i + 1, Name = n[i], Built = k[i] }); } } return b; } }
        public static void Edit(Action<PadBank> a) { lock (l) { a(Get()); Directory.CreateDirectory(Dir); File.WriteAllText(F + ".tmp", Json.Str(b)); if (File.Exists(F)) File.Replace(F + ".tmp", F, null); else File.Move(F + ".tmp", F); } }
        public static string Audio(int n) { return Path.Combine(Dir, n.ToString("00") + ".audio"); }
        public static void Load(int n, string name, byte[] raw) { if (n < 1 || n > 16) throw new CamException("Pad gibt es nicht"); if (raw.Length < 40) throw new CamException("Die Datei ist leer"); Directory.CreateDirectory(Dir); File.WriteAllBytes(Audio(n), raw); Edit(x => { x.Pads.RemoveAll(p => p.N == n); x.Pads.Add(new Pad { N = n, Name = name }); }); }
        public static void Clear(int n) { Edit(x => x.Pads.RemoveAll(p => p.N == n)); try { File.Delete(Audio(n)); } catch (IOException) { } }
    }
}
