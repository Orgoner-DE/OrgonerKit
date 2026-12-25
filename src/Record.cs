using System;
using System.Collections.Generic;
using System.IO;
using System.Text;

namespace HomeCenter
{
    interface IRecorder : IDisposable { void Add(Frame f); string Path { get; } }

    /// Schreibt den Originalstream 1:1 in eine MP4 (kein Umrechnen, kaum CPU). Fragmentiert = auch nach Absturz abspielbar.
    class Mp4Recorder : IRecorder
    {
        readonly Stream fs; readonly VideoInfo v; readonly double maxUs = 1e6; readonly bool h265; uint seq; ulong dts; double lastTs = -1;
        readonly List<Frame> frag = new List<Frame>(); bool started;
        public string Path { get; private set; }

        public Mp4Recorder(string path, VideoInfo vi) { Path = path; v = vi; h265 = vi.Codec == "h265"; fs = new FileStream(path, FileMode.CreateNew, FileAccess.Write, FileShare.Read, 1 << 16); }

        /// Live-Ausgabe (Fernseher): kurze Haeppchen statt Datei
        public Mp4Recorder(Stream s, VideoInfo vi, double fragUs) { v = vi; h265 = vi.Codec == "h265"; fs = s; maxUs = fragUs; }

        static byte[] Box(string t, params byte[][] c)
        {
            int n = 8; foreach (var x in c) n += x.Length; var r = new byte[n]; Put(r, 0, (uint)n); Encoding.ASCII.GetBytes(t, 0, 4, r, 4);
            int o = 8; foreach (var x in c) { Buffer.BlockCopy(x, 0, r, o, x.Length); o += x.Length; } return r;
        }
        static void Put(byte[] b, int o, uint v) { b[o] = (byte)(v >> 24); b[o + 1] = (byte)(v >> 16); b[o + 2] = (byte)(v >> 8); b[o + 3] = (byte)v; }
        static byte[] U32(params uint[] v) { var r = new byte[v.Length * 4]; for (int i = 0; i < v.Length; i++) Put(r, i * 4, v[i]); return r; }
        static byte[] U16(params int[] v) { var r = new byte[v.Length * 2]; for (int i = 0; i < v.Length; i++) { r[i * 2] = (byte)(v[i] >> 8); r[i * 2 + 1] = (byte)v[i]; } return r; }
        static byte[] Cat(params byte[][] c) { var m = new MemoryStream(); foreach (var x in c) m.Write(x, 0, x.Length); return m.ToArray(); }

        byte[] Config()
        {
            if (!h265) return Box("avcC", new byte[] { 1, v.Sps[1], v.Sps[2], v.Sps[3], 0xFF, 0xE1 }, U16(v.Sps.Length), v.Sps, new byte[] { 1 }, U16(v.Pps.Length), v.Pps);
            var s = Nal.Unescape(v.Sps); var ptl = new byte[12]; Buffer.BlockCopy(s, 3, ptl, 0, 12);
            int bd = (ptl[0] & 31) == 2 ? 2 : 0;
            var m = new List<byte[]> { new byte[] { 1 }, ptl, new byte[] { 0xF0, 0, 0xFC, 0xFD, (byte)(0xF8 | bd), (byte)(0xF8 | bd), 0, 0, 0x0F, 3 } };
            var sets = new[] { v.Vps, v.Sps, v.Pps };
            for (int i = 0; i < 3; i++) { m.Add(new byte[] { (byte)(0x80 | (32 + i)) }); m.Add(U16(1, sets[i].Length)); m.Add(sets[i]); }
            return Box("hvcC", m.ToArray());
        }

        void Header()
        {
            var matrix = U32(0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000);
            var entry = Box(h265 ? "hvc1" : "avc1", new byte[6], U16(1), new byte[16], U16(v.Width, v.Height), U32(0x480000, 0x480000, 0), U16(1), new byte[32], U16(24, 0xFFFF), Config());
            var stbl = Box("stbl", Box("stsd", U32(0, 1), entry), Box("stts", U32(0, 0)), Box("stsc", U32(0, 0)), Box("stsz", U32(0, 0, 0)), Box("stco", U32(0, 0)));
            var minf = Box("minf", Box("vmhd", U32(1, 0, 0)), Box("dinf", Box("dref", U32(0, 1), Box("url ", U32(1)))), stbl);
            var mdia = Box("mdia", Box("mdhd", U32(0, 0, 0, 90000, 0, 0x55C40000)), Box("hdlr", U32(0, 0), Encoding.ASCII.GetBytes("vide"), new byte[12], Encoding.ASCII.GetBytes("Video\0")), minf);
            var trak = Box("trak", Box("tkhd", U32(3, 0, 0, 1, 0, 0, 0, 0, 0, 0), matrix, U32((uint)v.Width << 16, (uint)v.Height << 16)), mdia);
            var moov = Box("moov", Box("mvhd", U32(0, 0, 0, 1000, 0, 0x10000, 0x01000000, 0, 0), matrix, new byte[24], U32(2)), trak, Box("mvex", Box("trex", U32(0, 1, 1, 0, 0, 0))));
            Write(Box("ftyp", Encoding.ASCII.GetBytes("iso5"), U32(512), Encoding.ASCII.GetBytes("iso5iso6mp41"))); Write(moov);
        }
        void Write(byte[] b) { fs.Write(b, 0, b.Length); }

        public void Add(Frame f)
        {
            if (f.Kind != 1) return;
            if (!started) { if (!f.Key) return; Header(); started = true; }
            if (frag.Count > 0 && (f.Key || f.TsUs - frag[0].TsUs > maxUs)) Flush(f.TsUs);
            frag.Add(f);
        }

        void Flush(double nextTs)
        {
            int n = frag.Count; if (n == 0) return;
            var trun = new uint[n * 3]; var data = new MemoryStream(); ulong start = dts;
            for (int i = 0; i < n; i++)
            {
                double end = i + 1 < n ? frag[i + 1].TsUs : nextTs;
                double d = (end - frag[i].TsUs) * 0.09; if (d < 1 || d > 900000) d = 3600;
                uint dur = (uint)Math.Round(d); dts += dur; long p0 = data.Length;
                foreach (var nal in frag[i].Nals) { data.Write(U32((uint)nal.Length), 0, 4); data.Write(nal, 0, nal.Length); }
                trun[i * 3] = dur; trun[i * 3 + 1] = (uint)(data.Length - p0); trun[i * 3 + 2] = frag[i].Key ? 0x02000000u : 0x01010000u;
            }
            uint moofLen = (uint)(8 + 16 + 8 + 16 + 20 + 20 + n * 12);
            var moof = Box("moof", Box("mfhd", U32(0, ++seq)), Box("traf", Box("tfhd", U32(0x020000, 1)), Box("tfdt", U32(0x01000000, (uint)(start >> 32), (uint)start)), Box("trun", U32(0x000701, (uint)n, moofLen + 8), U32(trun))));
            Write(moof); Write(U32((uint)data.Length + 8)); Write(Encoding.ASCII.GetBytes("mdat")); data.WriteTo(fs); fs.Flush();
            frag.Clear();
        }

        public void Dispose()
        {
            try { if (frag.Count > 0) Flush(frag[frag.Count - 1].TsUs + 40000); } catch { }
            fs.Close(); if (!started && Path != null) try { File.Delete(Path); } catch { }
        }
    }

    /// MJPEG-Kameras (aeltere Hama-Modelle) -> AVI, ebenfalls ohne Umrechnen
    class AviRecorder : IRecorder
    {
        readonly FileStream fs; readonly BinaryWriter w; readonly List<uint[]> idx = new List<uint[]>(); double t0, t1; uint movi, max; int width, height; bool started;
        public string Path { get; private set; }
        public AviRecorder(string p) { Path = p; fs = new FileStream(p, FileMode.CreateNew, FileAccess.ReadWrite, FileShare.Read, 1 << 16); w = new BinaryWriter(fs); }
        void T(string s) { w.Write(Encoding.ASCII.GetBytes(s)); }
        void Header(uint n, double fps)
        {
            uint us = (uint)(1e6 / fps); T("RIFF"); w.Write((uint)Math.Max(0, fs.Length - 8)); T("AVI "); T("LIST"); w.Write(192); T("hdrl"); T("avih"); w.Write(56);
            foreach (uint x in new uint[] { us, 0, 0, 0x10, n, 0, 1, max, (uint)width, (uint)height, 0, 0, 0, 0 }) w.Write(x);
            T("LIST"); w.Write(116); T("strl"); T("strh"); w.Write(56); T("vids"); T("MJPG");
            foreach (uint x in new uint[] { 0, 0, 0, us, 1000000, 0, n, max, 0xFFFFFFFF, 0 }) w.Write(x); w.Write((short)0); w.Write((short)0); w.Write((short)width); w.Write((short)height);
            T("strf"); w.Write(40); w.Write(40); w.Write(width); w.Write(height); w.Write((short)1); w.Write((short)24); T("MJPG"); w.Write(width * height * 3); w.Write(0L); w.Write(0L);
        }
        public static bool Size(byte[] j, out int w, out int h)
        {
            w = h = 0; int p = 2;
            while (p + 9 < j.Length) { if (j[p] != 0xFF) { p++; continue; } int m = j[p + 1]; if (m == 0xFF) { p++; continue; } if (m >= 0xC0 && m <= 0xC3) { h = j[p + 5] << 8 | j[p + 6]; w = j[p + 7] << 8 | j[p + 8]; return true; } p += 2 + (j[p + 2] << 8 | j[p + 3]); }
            return false;
        }
        public void Add(Frame f)
        {
            if (f.Kind != 3) return;
            if (!started) { if (!Size(f.Data, out width, out height)) return; Header(0, 10); T("LIST"); w.Write(0); movi = (uint)fs.Position; T("movi"); t0 = f.RecvMs; started = true; }
            if (fs.Position > 1900000000L) return; // AVI-Grenze
            idx.Add(new[] { (uint)fs.Position - movi, (uint)f.Data.Length }); max = Math.Max(max, (uint)f.Data.Length); t1 = f.RecvMs;
            T("00dc"); w.Write(f.Data.Length); w.Write(f.Data); if ((f.Data.Length & 1) == 1) w.Write((byte)0);
        }
        public void Dispose()
        {
            if (started)
            {
                uint end = (uint)fs.Position; T("idx1"); w.Write(idx.Count * 16); foreach (var i in idx) { T("00dc"); w.Write(0x10); w.Write(i[0]); w.Write(i[1]); }
                w.Flush(); fs.Position = 0; Header((uint)idx.Count, idx.Count > 1 && t1 > t0 ? Math.Max(0.1, (idx.Count - 1) * 1000.0 / (t1 - t0)) : 10); w.Flush(); fs.Position = movi - 4; w.Write(end - movi);
            }
            w.Flush(); fs.Close(); if (!started && Path != null) try { File.Delete(Path); } catch { }
        }
    }
}
