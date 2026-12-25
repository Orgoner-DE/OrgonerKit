using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Web.Script.Serialization;

namespace HomeCenter
{
    static class Json
    {
        public static string Str(object o) { return new JavaScriptSerializer { MaxJsonLength = 1 << 28 }.Serialize(o); }
        public static T Parse<T>(string s) { return new JavaScriptSerializer { MaxJsonLength = 1 << 28 }.Deserialize<T>(s); }
        public static Dictionary<string, object> Obj(string s) { return Parse<Dictionary<string, object>>(s) ?? new Dictionary<string, object>(); }
        public static string S(this Dictionary<string, object> d, string k, string def = "") { object o; return d != null && d.TryGetValue(k, out o) && o != null ? Convert.ToString(o, System.Globalization.CultureInfo.InvariantCulture) : def; }
        public static bool B(this Dictionary<string, object> d, string k, bool def = false) { object o; return d.TryGetValue(k, out o) && o is bool ? (bool)o : def; }
        public static double N(this Dictionary<string, object> d, string k, double def = 0) { object o; if (!d.TryGetValue(k, out o) || o == null) return def; try { return Convert.ToDouble(o, System.Globalization.CultureInfo.InvariantCulture); } catch { return def; } }
    }

    class Camera
    {
        public string Id = "", Name = "", Url = "", Sub = "", User = "", PassEnc = "", Mode = "auto", Onvif = "", Profile = "", Ptz = "", Mac = "", Fix = ""; public bool Audio = true;
        [ScriptIgnore] public string Pass { get { return Secret.Open(PassEnc); } set { PassEnc = Secret.Seal(value); } }
        [ScriptIgnore] public string Host { get { Uri u; return Uri.TryCreate(Url, UriKind.Absolute, out u) ? u.Host : ""; } }
    }
    class Device { public string Id = "", Name = "", Ip = "", KeyEnc = "", Ver = "3.3"; [ScriptIgnore] public string Key { get { return Secret.Open(KeyEnc); } set { KeyEnc = Secret.Seal(value); } } }

    class Settings { public List<Camera> Cams = new List<Camera>(); public List<Device> Devices = new List<Device>(); public bool AutoUpdate = true, Hd = true, Tray = false, Autostart = false; public string RecDir = "", SnapDir = ""; public int Columns = 0; }

    /// Passwoerter liegen mit Windows (DPAPI) verschluesselt, nur dieses Benutzerkonto kann sie lesen
    static class Secret
    {
        public static string Seal(string s) { if (string.IsNullOrEmpty(s)) return ""; return Convert.ToBase64String(ProtectedData.Protect(Encoding.UTF8.GetBytes(s), null, DataProtectionScope.CurrentUser)); }
        public static string Open(string s) { if (string.IsNullOrEmpty(s)) return ""; try { return Encoding.UTF8.GetString(ProtectedData.Unprotect(Convert.FromBase64String(s), null, DataProtectionScope.CurrentUser)); } catch { return ""; } }
    }

    static class Config
    {
        public static Settings S = new Settings(); static readonly object l = new object();
        public static string Dir = Environment.GetEnvironmentVariable("HC_DATA") ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "2H4Y HomeCenter");
        static string F { get { return Path.Combine(Dir, "config.json"); } }
        public static void Load()
        {
            Directory.CreateDirectory(Dir);
            foreach (var f in new[] { F, F + ".bak" }) try { if (File.Exists(f)) { S = Json.Parse<Settings>(File.ReadAllText(f)) ?? new Settings(); break; } } catch { }
        }
        public static void Edit(Action<Settings> a)
        {
            lock (l)
            {
                a(S); string t = F + ".tmp"; File.WriteAllText(t, Json.Str(S));
                if (File.Exists(F)) File.Replace(t, F, F + ".bak"); else File.Move(t, F);
            }
        }
        public static Camera Cam(string id) { lock (l) return S.Cams.Find(c => c.Id == id); }
        public static Device Dev(string id) { lock (l) return S.Devices.Find(c => c.Id == id); }
        public static string RecDir { get { return S.RecDir != "" ? S.RecDir : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyVideos), "2H4Y HomeCenter"); } }
        public static string SnapDir { get { return S.SnapDir != "" ? S.SnapDir : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyPictures), "2H4Y HomeCenter"); } }
        public static string Safe(string n) { var sb = new StringBuilder(); foreach (char c in n) sb.Append(char.IsLetterOrDigit(c) || c == '-' || c == '_' ? c : '_'); return sb.Length == 0 ? "Kamera" : sb.ToString(); }
    }
}
