using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;

namespace HomeCenter
{
    class MotionCfg { public List<string> Cams = new List<string>(); public int Sens = 2; public bool Always = true; public string From = "22:00", To = "06:00"; public bool Notify = true, Snap = true, Rec = false, Sound = false; public List<MotionEvent> Events = new List<MotionEvent>(); }
    class MotionEvent { public double T; public string Cam = "", Name = "", File = ""; }

    /// Bewegungswaechter: eigene Datei motion.json, die uebrigen Einstellungen bleiben unberuehrt. Ab Werk aus.
    static class Motion
    {
        static string F { get { return Path.Combine(Config.Dir, "motion.json"); } } static readonly object l = new object(); static MotionCfg c;
        static readonly Dictionary<string, double> last = new Dictionary<string, double>(); static readonly Dictionary<string, double> recUntil = new Dictionary<string, double>(); static Timer tm;
        public static Action<string, string, string> Toast = (a, b, d) => { }; public static Action Changed = () => { };
        public static MotionCfg Get() { lock (l) { if (c == null) { try { if (File.Exists(F)) c = Json.Parse<MotionCfg>(File.ReadAllText(F)); } catch { } if (c == null) c = new MotionCfg(); } return c; } }
        public static bool Any { get { lock (l) return Get().Cams.Any(x => Config.Cam(x) != null); } }
        public static void Edit(Action<MotionCfg> a) { lock (l) { a(Get()); Directory.CreateDirectory(Config.Dir); File.WriteAllText(F + ".tmp", Json.Str(c)); if (File.Exists(F)) File.Replace(F + ".tmp", F, null); else File.Move(F + ".tmp", F); } Changed(); }

        /// Meldung aus der Bildanalyse. Hoechstens eine Benachrichtigung pro Minute und Kamera.
        public static bool Event(Camera cam, byte[] jpg)
        {
            var m = Get(); double now = Clock.NowMs(); lock (l) { if (!m.Cams.Contains(cam.Id)) return false; if (m.Rec) StartRec(cam, now); double t; if (last.TryGetValue(cam.Id, out t) && now - t < 60000) return false; last[cam.Id] = now; }
            string file = ""; if (m.Snap && jpg.Length > 100 && jpg[0] == 0xFF && jpg[1] == 0xD8) { Directory.CreateDirectory(Config.SnapDir); file = "Bewegung_" + Config.Safe(cam.Name) + "_" + DateTime.Now.ToString("yyyy-MM-dd_HH-mm-ss") + ".jpg"; File.WriteAllBytes(Path.Combine(Config.SnapDir, file), jpg); }
            Edit(x => { x.Events.Insert(0, new MotionEvent { T = now, Cam = cam.Id, Name = cam.Name, File = file }); if (x.Events.Count > 100) x.Events.RemoveRange(100, x.Events.Count - 100); });
            if (m.Notify) Toast("Bewegung: " + cam.Name, DateTime.Now.ToString("HH:mm") + " Uhr. Klicken, um die Kamera zu öffnen.", cam.Id); return true;
        }
        static void StartRec(Camera cam, double now)
        {
            bool mine = recUntil.ContainsKey(cam.Id); if (!mine) { if (Streams.Rec(cam.Id) != null) return; Streams.Get(cam.Id, "main").StartRec(Config.RecDir, "Bewegung_" + Config.Safe(cam.Name)); }
            recUntil[cam.Id] = now + 20000; if (tm == null) tm = new Timer(_ => { lock (l) foreach (var k in recUntil.Where(x => x.Value < Clock.NowMs()).Select(x => x.Key).ToList()) { recUntil.Remove(k); var r = Streams.Rec(k); if (r != null) r.StopRec(); } }, null, 1000, 1000);
        }
        /// Von Hand gestoppt: nicht mehr automatisch anfassen
        public static void Forget(string id) { lock (l) recUntil.Remove(id); }
    }
}
