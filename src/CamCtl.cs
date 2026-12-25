using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Net;
using System.Text.RegularExpressions;
using System.Xml;

namespace HomeCenter
{
    /// Regler, die in der Kamera selbst sitzen (Infrarot, Bild). Zeigt nur an, was die Kamera wirklich meldet.
    /// Vor der ersten Aenderung werden die Originalwerte gesichert.
    static class CamCtl
    {
        class Ctl { public string Key = "", Type = "", Value = ""; public double Min, Max; public string[] Opts = new string[0]; }
        static string F(string n) { return Path.Combine(Config.Dir, n); } static readonly object l = new object();
        static Dictionary<string, Dictionary<string, object>> Load(string n) { try { if (File.Exists(F(n))) return Json.Parse<Dictionary<string, Dictionary<string, object>>>(File.ReadAllText(F(n))); } catch { } return new Dictionary<string, Dictionary<string, object>>(); }
        static void Save(string n, object o) { Directory.CreateDirectory(Config.Dir); File.WriteAllText(F(n) + ".tmp", Json.Str(o)); if (File.Exists(F(n))) File.Replace(F(n) + ".tmp", F(n), null); else File.Move(F(n) + ".tmp", F(n)); }

        // Filter der Anzeige, je Kamera, eigene Datei
        public static object FxGet() { lock (l) return Load("filter.json"); }
        public static void FxSet(string id, Dictionary<string, object> f) { lock (l) { var a = Load("filter.json"); a[id] = f; Save("filter.json", a); } }

        static string Http(Camera c, string path)
        {
            try { using (var r = CamStream.MakeReq("http://" + c.Host + path, c.User, c.Pass).GetResponse()) using (var s = new StreamReader(r.GetResponseStream())) { var b = new char[16384]; int n = s.ReadBlock(b, 0, b.Length); return new string(b, 0, n); } }
            catch (WebException e) { var h = e.Response as HttpWebResponse; if (h != null && h.StatusCode == HttpStatusCode.Unauthorized) throw new CamException("Benutzername oder Passwort falsch", 401); return ""; }
        }
        static string V(string t, string k) { var m = Regex.Match(t, @"\b" + k + @"\s*=\s*""?([\w.\-]+)"); return m.Success ? m.Groups[1].Value : null; }
        static readonly string[] Hi = { "/web/cgi-bin/hi3510/param.cgi", "/cgi-bin/hi3510/param.cgi" };

        static List<Ctl> Read(Camera c, out string way)
        {
            var res = new List<Ctl>(); way = "";
            if (c.Onvif != "") try { var o = new OnvifClient(c.Onvif, c.User, c.Pass); o.Init(); foreach (var d in o.Imaging(c.Profile)) res.Add(new Ctl { Key = d.S("key"), Type = d.S("type"), Value = d.S("value"), Min = d.N("min"), Max = d.N("max"), Opts = d.ContainsKey("opts") ? (string[])d["opts"] : new string[0] }); way = "onvif"; } catch (CamException e) { if (e.Code == 401) throw; }
            if (res.Count > 0 || c.Host == "") return res;
            foreach (var p in Hi)
            {
                string t = Http(c, p + "?cmd=getimageattr"); foreach (var k in new[] { "brightness", "contrast", "saturation", "sharpness" }) { string v = V(t, k); if (v != null) res.Add(new Ctl { Key = k, Type = "range", Value = v, Min = 0, Max = k == "sharpness" ? 100 : 255 }); }
                string ir = Http(c, p + "?cmd=getinfrared"), s = V(ir, "infraredstat"); if (s != null) res.Add(new Ctl { Key = "infrared", Type = "choice", Value = s, Opts = Regex.IsMatch(s, @"^\d$") ? new[] { "2", "1", "0" } : new[] { "auto", "open", "close" } });
                if (res.Count > 0) { way = "hi:" + p; return res; }
            }
            if (c.Url.StartsWith("http", StringComparison.OrdinalIgnoreCase)) { string t = Http(c, "/get_camera_params.cgi"), b = V(t, "brightness"), k = V(t, "contrast"); if (b != null) res.Add(new Ctl { Key = "brightness", Type = "range", Value = b, Min = 0, Max = 255 }); if (k != null) res.Add(new Ctl { Key = "contrast", Type = "range", Value = k, Min = 0, Max = 6 }); if (res.Count > 0) way = "mjpeg"; }
            return res;
        }

        public static object Get(Camera c)
        {
            string w; var r = Read(c, out w); bool saved; lock (l) saved = Load("kamera-original.json").ContainsKey(c.Id);
            return new { controls = r, saved, note = r.Count > 0 ? "" : c.Onvif == "" ? "Diese Kamera gibt ihre Regler nicht frei. Klick auf „Reparieren“: Findet HomeCenter dabei ONVIF, erscheinen sie hier." : "Diese Kamera meldet über ONVIF keine Bildregler." };
        }

        static void Apply(Camera c, string way, string key, string val)
        {
            if (way == "onvif") { var o = new OnvifClient(c.Onvif, c.User, c.Pass); o.Init(); o.SetImaging(c.Profile, key, val); return; }
            string u; if (way.StartsWith("hi:")) u = way.Substring(3) + (key == "infrared" ? "?cmd=setinfrared&-infraredstat=" + val : "?cmd=setimageattr&-" + key + "=" + val); else u = "/camera_control.cgi?param=" + (key == "brightness" ? 1 : 2) + "&value=" + val;
            if (Http(c, u) == "") throw new CamException("Die Kamera hat die Änderung nicht angenommen");
        }
        public static void Set(Camera c, string key, string val)
        {
            string w; var all = Read(c, out w); var k = all.Find(x => x.Key == key); if (k == null) throw new CamException("Diesen Regler hat die Kamera nicht");
            if (k.Type == "range") { double d; if (!double.TryParse(val, NumberStyles.Float, CultureInfo.InvariantCulture, out d)) throw new CamException("Ungültiger Wert"); d = Math.Max(k.Min, Math.Min(k.Max, d)); val = (k.Max - k.Min > 10 ? Math.Round(d) : Math.Round(d, 2)).ToString(CultureInfo.InvariantCulture); }
            else if (!k.Opts.Contains(val)) throw new CamException("Diesen Wert kennt die Kamera nicht");
            if (k.Type != "button") lock (l) { var o = Load("kamera-original.json"); if (!o.ContainsKey(c.Id)) { o[c.Id] = all.Where(x => x.Type != "button").ToDictionary(x => x.Key, x => (object)x.Value); Save("kamera-original.json", o); } }
            Apply(c, w, key, val);
        }
        public static int Restore(Camera c)
        {
            Dictionary<string, object> o; lock (l) if (!Load("kamera-original.json").TryGetValue(c.Id, out o)) throw new CamException("Es wurde noch nichts verändert"); string w; var all = Read(c, out w); int n = 0; string err = null;
            foreach (var k in all.Where(x => x.Type != "button" && o.ContainsKey(x.Key) && o.S(x.Key) != x.Value)) try { Apply(c, w, k.Key, o.S(k.Key)); n++; } catch (CamException e) { err = e.Message; }
            if (err != null) throw new CamException(err); lock (l) { var a = Load("kamera-original.json"); a.Remove(c.Id); Save("kamera-original.json", a); } return n;
        }
    }
}
