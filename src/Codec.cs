using System;
using System.Collections.Generic;
using System.IO;
using System.Runtime.InteropServices;

namespace HomeCenter
{
    static class Clock
    {
        [DllImport("kernel32.dll")] static extern void GetSystemTimePreciseAsFileTime(out long t);
        static bool native = Path.DirectorySeparatorChar == '\\';
        /// Millisekunden seit 1970 (UTC), hochaufloesend
        public static double NowMs()
        {
            if (native)
            {
                try { long t; GetSystemTimePreciseAsFileTime(out t); return t / 10000.0 - 11644473600000.0; }
                catch { native = false; }
            }
            return (DateTime.UtcNow.Ticks - 621355968000000000L) / 10000.0;
        }
    }

    class BitReader
    {
        readonly byte[] d; public int Pos;
        public BitReader(byte[] data) { d = data; }
        public int Len { get { return d.Length * 8; } }
        public int Bit()
        {
            if (Pos >= Len) throw new EndOfStreamException();
            int b = (d[Pos >> 3] >> (7 - (Pos & 7))) & 1; Pos++; return b;
        }
        public uint Bits(int n) { uint v = 0; while (n-- > 0) v = (v << 1) | (uint)Bit(); return v; }
        public uint Ue()
        {
            int z = 0; while (Bit() == 0) { if (++z > 31) throw new InvalidDataException(); }
            return (uint)((1UL << z) - 1 + (z > 0 ? Bits(z) : 0));
        }
        public int Se() { uint u = Ue(); return (u & 1) == 1 ? (int)((u + 1) / 2) : -(int)(u / 2); }
    }

    class BitWriter
    {
        readonly List<byte> o = new List<byte>(); int n;
        public void Bit(int b) { if ((n & 7) == 0) o.Add(0); if (b != 0) o[n >> 3] |= (byte)(1 << (7 - (n & 7))); n++; }
        public void Bits(uint v, int c) { for (int i = c - 1; i >= 0; i--) Bit((int)((v >> i) & 1)); }
        public void Ue(uint v) { uint x = v + 1; int l = 0; while ((x >> l) > 1) l++; Bits(0, l); Bits(x, l + 1); }
        public byte[] Done() { Bit(1); while ((n & 7) != 0) Bit(0); return o.ToArray(); }
    }

    class VideoInfo
    {
        public string Codec;       // "h264", "h265", "jpeg"
        public string CodecString; // fuer WebCodecs
        public int Width, Height;
        public byte[] Vps, Sps, Pps;
        public byte[] SpsLive;     // SPS mit "keine Umsortierung" -> Decoder gibt Bilder sofort aus
    }

    static class Nal
    {
        public static byte[] Unescape(byte[] n)
        {
            var o = new List<byte>(n.Length); int z = 0;
            foreach (byte b in n)
            {
                if (z >= 2 && b == 3) { z = 0; continue; }
                o.Add(b); z = b == 0 ? z + 1 : 0;
            }
            return o.ToArray();
        }
        public static byte[] Escape(byte[] n)
        {
            var o = new List<byte>(n.Length + 8); int z = 0;
            foreach (byte b in n)
            {
                if (z >= 2 && b <= 3) { o.Add(3); z = 0; }
                o.Add(b); z = b == 0 ? z + 1 : 0;
            }
            return o.ToArray();
        }

        static void ScalingList(BitReader r, int size)
        {
            int last = 8, next = 8;
            for (int i = 0; i < size; i++)
            {
                if (next != 0) next = (last + r.Se() + 256) % 256;
                last = next == 0 ? last : next;
            }
        }

        static void Hrd(BitReader r)
        {
            uint c = r.Ue() + 1; r.Bits(8);
            for (uint i = 0; i < c; i++) { r.Ue(); r.Ue(); r.Bit(); }
            r.Bits(20);
        }

        /// Liest Groesse/Profil und liefert eine SPS, die dem Decoder sagt: keine B-Bilder, nichts zurueckhalten.
        public static void ParseH264(VideoInfo v)
        {
            byte[] sps = v.Sps;
            v.CodecString = string.Format("avc1.{0:x2}{1:x2}{2:x2}", sps[1], sps[2], sps[3]);
            v.SpsLive = sps;
            byte[] raw = Unescape(sps);
            var r = new BitReader(raw);
            r.Bits(8); uint profile = r.Bits(8); r.Bits(16); r.Ue();
            uint chroma = 1;
            if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83 || profile == 86 || profile == 118 || profile == 128)
            {
                chroma = r.Ue(); if (chroma == 3) r.Bit();
                r.Ue(); r.Ue(); r.Bit();
                if (r.Bit() == 1) for (int i = 0; i < (chroma != 3 ? 8 : 12); i++) if (r.Bit() == 1) ScalingList(r, i < 6 ? 16 : 64);
            }
            r.Ue();
            uint poc = r.Ue();
            if (poc == 0) r.Ue();
            else if (poc == 1) { r.Bit(); r.Se(); r.Se(); uint c = r.Ue(); for (uint i = 0; i < c; i++) r.Se(); }
            uint refs = r.Ue(); r.Bit();
            uint w = r.Ue() + 1, h = r.Ue() + 1; int frameOnly = r.Bit(); if (frameOnly == 0) r.Bit();
            r.Bit();
            uint cl = 0, cr = 0, ct = 0, cb = 0;
            if (r.Bit() == 1) { cl = r.Ue(); cr = r.Ue(); ct = r.Ue(); cb = r.Ue(); }
            int cx = chroma == 1 || chroma == 2 ? 2 : 1, cy = (chroma == 1 ? 2 : 1) * (2 - frameOnly);
            v.Width = (int)(w * 16 - (cl + cr) * cx);
            v.Height = (int)(h * 16 * (2 - frameOnly) - (ct + cb) * cy);

            var o = new BitWriter();
            int keep = r.Pos;
            if (r.Bit() == 0)
            {
                Copy(raw, keep, o); o.Bit(1);
                for (int i = 0; i < 8; i++) o.Bit(0); // aspect, overscan, signal, chroma_loc, timing, nal, vcl, pic_struct
            }
            else
            {
                if (r.Bit() == 1 && r.Bits(8) == 255) r.Bits(32);
                if (r.Bit() == 1) r.Bit();
                if (r.Bit() == 1) { r.Bits(4); if (r.Bit() == 1) r.Bits(24); }
                if (r.Bit() == 1) { r.Ue(); r.Ue(); }
                if (r.Bit() == 1) { r.Bits(32); r.Bits(32); r.Bit(); }
                int nal = r.Bit(); if (nal == 1) Hrd(r);
                int vcl = r.Bit(); if (vcl == 1) Hrd(r);
                if (nal == 1 || vcl == 1) r.Bit();
                r.Bit();
                Copy(raw, r.Pos, o);
            }
            o.Bit(1); o.Bit(1); o.Ue(2); o.Ue(1); o.Ue(15); o.Ue(15); o.Ue(0); o.Ue(Math.Max(1, refs));
            v.SpsLive = Escape(o.Done());
        }

        static void Copy(byte[] raw, int bits, BitWriter o) { var q = new BitReader(raw); for (int i = 0; i < bits; i++) o.Bit(q.Bit()); }

        public static void ParseH265(VideoInfo v)
        {
            byte[] raw = Unescape(v.Sps); v.SpsLive = v.Sps;
            var r = new BitReader(raw);
            r.Bits(16); r.Bits(4); int sub = (int)r.Bits(3); r.Bit();
            uint space = r.Bits(2); uint tier = r.Bits(1); uint prof = r.Bits(5); uint compat = r.Bits(32);
            var cons = new byte[6]; for (int i = 0; i < 6; i++) cons[i] = (byte)r.Bits(8);
            uint level = r.Bits(8);
            var pp = new bool[8]; var lp = new bool[8];
            for (int i = 0; i < sub; i++) { pp[i] = r.Bit() == 1; lp[i] = r.Bit() == 1; }
            if (sub > 0) for (int i = sub; i < 8; i++) r.Bits(2);
            for (int i = 0; i < sub; i++) { if (pp[i]) r.Pos += 88; if (lp[i]) r.Pos += 8; }
            r.Ue(); uint chroma = r.Ue(); if (chroma == 3) r.Bit();
            uint w = r.Ue(), h = r.Ue(); uint l = 0, rr = 0, t = 0, b = 0;
            if (r.Bit() == 1) { l = r.Ue(); rr = r.Ue(); t = r.Ue(); b = r.Ue(); }
            int cx = chroma == 1 || chroma == 2 ? 2 : 1, cy = chroma == 1 ? 2 : 1;
            v.Width = (int)(w - (l + rr) * cx); v.Height = (int)(h - (t + b) * cy);
            uint rev = 0; for (int i = 0; i < 32; i++) if ((compat & (1u << i)) != 0) rev |= 1u << (31 - i);
            string s = "hev1." + (space > 0 ? ((char)('A' + space - 1)).ToString() : "") + prof + "." + rev.ToString("x") + "." + (tier == 1 ? "H" : "L") + level;
            int n = 6; while (n > 0 && cons[n - 1] == 0) n--;
            for (int i = 0; i < n; i++) s += "." + cons[i].ToString("x");
            v.CodecString = s;
        }
    }

    /// Ein komplettes Bild (Access Unit)
    class Frame
    {
        public byte Kind;        // 1 = Video, 2 = Audio, 3 = JPEG
        public bool Key;
        public double TsUs;      // Medienzeit in Mikrosekunden
        public double RecvMs;    // Ankunft am PC
        public List<byte[]> Nals;
        public byte[] Data;      // JPEG / Audio
        byte[] packed;

        /// Paket fuer die Oberflaeche: [kind][key][0][0][ts f64][recv f64][daten]
        public byte[] Pack(VideoInfo v)
        {
            if (packed != null) return packed;
            var ms = new MemoryStream();
            var w = new BinaryWriter(ms);
            w.Write(Kind); w.Write((byte)(Key ? 1 : 0)); w.Write((short)0); w.Write(0); w.Write(TsUs); w.Write(RecvMs);
            if (Kind == 1)
            {
                if (Key)
                {
                    if (v.Vps != null) Annex(w, v.Vps);
                    if (v.SpsLive != null) Annex(w, v.SpsLive);
                    if (v.Pps != null) Annex(w, v.Pps);
                }
                foreach (var n in Nals) Annex(w, n);
            }
            else w.Write(Data);
            return packed = ms.ToArray();
        }
        static void Annex(BinaryWriter w, byte[] n) { w.Write((byte)0); w.Write((byte)0); w.Write((byte)0); w.Write((byte)1); w.Write(n); }
    }

    /// RTP -> komplette Bilder. Gibt ein Bild sofort mit dem letzten Paket aus (Marker), nicht erst mit dem naechsten Bild.
    class Depacketizer
    {
        public readonly VideoInfo Info; readonly bool h265; readonly Action<Frame> emit; readonly Action infoChanged;
        List<byte[]> cur = new List<byte[]>(); bool vcl, key, broken; uint ts; bool have; MemoryStream fu;
        long tsBase; uint tsLast; bool tsInit; readonly double clock; long lastExt = long.MinValue; bool live = true;
        public Depacketizer(VideoInfo info, int clockRate, Action<Frame> emit, Action infoChanged)
        { Info = info; h265 = info.Codec == "h265"; clock = clockRate; this.emit = emit; this.infoChanged = infoChanged; }

        public void Lost() { broken = true; fu = null; }

        public void Packet(byte[] b, int off, int len, uint rtpTs, bool marker)
        {
            if (have && rtpTs != ts && cur.Count > 0) { if (vcl) Flush(); }
            if (!have || rtpTs != ts) { if (vcl) Reset(); ts = rtpTs; have = true; }
            if (len > 2) { if (h265) P265(b, off, len); else P264(b, off, len); }
            if (marker && vcl && fu == null) Flush();
        }

        void Reset() { cur = new List<byte[]>(); vcl = key = false; broken = false; }

        void P264(byte[] b, int o, int l)
        {
            int t = b[o] & 31;
            if (t >= 1 && t <= 23) Add(Sub(b, o, l));
            else if (t == 24)
            {
                int p = o + 1, e = o + l;
                while (p + 2 <= e) { int n = b[p] << 8 | b[p + 1]; p += 2; if (n == 0 || p + n > e) break; Add(Sub(b, p, n)); p += n; }
            }
            else if (t == 28)
            {
                byte h = b[o + 1];
                if ((h & 0x80) != 0) { fu = new MemoryStream(l * 8); fu.WriteByte((byte)((b[o] & 0xE0) | (h & 31))); }
                if (fu == null) return;
                fu.Write(b, o + 2, l - 2);
                if ((h & 0x40) != 0) { var n = fu.ToArray(); fu = null; Add(n); }
            }
        }

        void P265(byte[] b, int o, int l)
        {
            int t = (b[o] >> 1) & 63;
            if (t == 48)
            {
                int p = o + 2, e = o + l;
                while (p + 2 <= e) { int n = b[p] << 8 | b[p + 1]; p += 2; if (n == 0 || p + n > e) break; Add(Sub(b, p, n)); p += n; }
            }
            else if (t == 49)
            {
                if (l < 4) return;
                byte h = b[o + 2];
                if ((h & 0x80) != 0) { fu = new MemoryStream(l * 8); fu.WriteByte((byte)((b[o] & 0x81) | ((h & 63) << 1))); fu.WriteByte(b[o + 1]); }
                if (fu == null) return;
                fu.Write(b, o + 3, l - 3);
                if ((h & 0x40) != 0) { var n = fu.ToArray(); fu = null; Add(n); }
            }
            else if (t < 48) Add(Sub(b, o, l));
        }

        static byte[] Sub(byte[] b, int o, int l) { var r = new byte[l]; Buffer.BlockCopy(b, o, r, 0, l); return r; }
        static bool Same(byte[] a, byte[] b) { if (a == null || a.Length != b.Length) return false; for (int i = 0; i < a.Length; i++) if (a[i] != b[i]) return false; return true; }

        public void SetParam(byte[] n) { Add(n); }

        void Add(byte[] n)
        {
            if (n.Length < 3) return;
            if (h265)
            {
                int t = (n[0] >> 1) & 63;
                if (t == 32) { if (!Same(Info.Vps, n)) { Info.Vps = n; } return; }
                if (t == 33) { if (!Same(Info.Sps, n)) { Info.Sps = n; try { Nal.ParseH265(Info); } catch { } Changed(); } return; }
                if (t == 34) { if (!Same(Info.Pps, n)) { Info.Pps = n; Changed(); } return; }
                if (t == 35 || t == 39 || t == 40) return;
                if (t < 32) { vcl = true; if (t >= 16 && t <= 21) key = true; }
            }
            else
            {
                int t = n[0] & 31;
                if (t == 7) { if (!Same(Info.Sps, n)) { Info.Sps = n; try { Nal.ParseH264(Info); } catch { } if (!live) Info.SpsLive = n; Changed(); } return; }
                if (t == 8) { if (!Same(Info.Pps, n)) { Info.Pps = n; Changed(); } return; }
                if (t == 9 || t == 6) return;
                if (t >= 1 && t <= 5) { vcl = true; if (t == 5) key = true; }
            }
            cur.Add(n);
        }
        void Changed() { if (Info.Sps != null && Info.Pps != null && Info.CodecString != null) infoChanged(); }

        void Flush()
        {
            if (!tsInit) { tsInit = true; tsLast = ts; }
            tsBase += (int)(ts - tsLast); tsLast = ts;
            if (!h265 && live && lastExt != long.MinValue && tsBase < lastExt && lastExt - tsBase < clock)
            {   // Zeitstempel laeuft rueckwaerts = Kamera nutzt B-Bilder: Original-SPS verwenden
                live = false; Info.SpsLive = Info.Sps; Changed();
            }
            lastExt = tsBase;
            bool drop = broken && !key;
            if (!drop && Info.Sps != null && Info.Pps != null)
                emit(new Frame { Kind = 1, Key = key, Nals = cur, TsUs = tsBase * 1e6 / clock, RecvMs = Clock.NowMs() });
            Reset();
        }
    }
}
