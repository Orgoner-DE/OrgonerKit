using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.InteropServices.WindowsRuntime;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Advertisement;
using Windows.Devices.Enumeration;
using Windows.Devices.Radios;
using Windows.Foundation.Metadata;

namespace Blauzahn
{
    /// Bluetooth LE und klassisch ueber die Windows-Schnittstellen. Meldet gesammelt alle 250 ms.
    sealed class Radio
    {
        const string BrProtocol = "System.Devices.Aep.ProtocolId:=\"{e0cbf06c-cd8b-4647-bb8a-263b43f0f974}\"";
        static readonly string[] Full = { "System.Devices.Aep.DeviceAddress", "System.Devices.Aep.IsPaired", "System.Devices.Aep.IsPresent", "System.Devices.Aep.SignalStrength", "System.Devices.Aep.Bluetooth.Cod.Major", "System.Devices.Aep.Bluetooth.Cod.Minor" };
        readonly Action<object> send; readonly object lk = new object(); readonly Dictionary<string, Dictionary<string, object>> batch = new Dictionary<string, Dictionary<string, object>>();
        readonly Dictionary<ulong, string[]> parts = new Dictionary<ulong, string[]>(); readonly Dictionary<string, DeviceInformation> infos = new Dictionary<string, DeviceInformation>();
        readonly bool ext = ApiInformation.IsPropertyPresent("Windows.Devices.Bluetooth.Advertisement.BluetoothLEAdvertisementReceivedEventArgs", "BluetoothAddressType");
        BluetoothLEAdvertisementWatcher lw; DeviceWatcher dw; Timer flush, again; BluetoothAdapter ad; Windows.Devices.Radios.Radio hw; bool looked;
        public Action Changed = () => { }; public bool Running { get; private set; } public bool On { get; private set; }
        public Radio(Action<object> s) { send = s; }

        public async Task<object> State()
        {
            try
            {
                if (ad == null) { ad = await BluetoothAdapter.GetDefaultAsync(); hw = null; }
                if (ad != null && hw == null) { hw = await ad.GetRadioAsync(); if (hw != null) hw.StateChanged += (r, x) => { bool on = r.State == RadioState.On; if (on == On) return; On = on; if (!on) Stop(); Changed(); }; }
            }
            catch (Exception) { ad = null; hw = null; } // Dienst aus oder kein Treiber
            if (!looked) { looked = true; try { var w = DeviceInformation.CreateWatcher(BluetoothAdapter.GetDeviceSelector()); int n = 0; bool done = false; w.Added += (a, b) => { n++; if (done && ad == null) Changed(); }; w.Removed += (a, b) => { if (--n <= 0) { ad = null; hw = null; On = false; Stop(); Changed(); } }; w.Updated += (a, b) => { }; w.EnumerationCompleted += (a, b) => done = true; w.Start(); keep = w; } catch (Exception) { } } // Stick ein- oder ausgesteckt
            On = ad != null && (hw == null || hw.State == RadioState.On); return new { has = ad != null, on = On };
        }
        object keep;
        public async Task<bool> TurnOn() { try { if (hw == null) return false; if (await Windows.Devices.Radios.Radio.RequestAccessAsync() != RadioAccessStatus.Allowed) return false; return await hw.SetStateAsync(RadioState.On) == RadioAccessStatus.Allowed; } catch (Exception) { return false; } }

        public void Start(bool le, bool br)
        {
            Halt(); string err = null; Running = true;
            if (le) try
                {
                    lw = new BluetoothLEAdvertisementWatcher { ScanningMode = BluetoothLEScanningMode.Active }; if (ext && ad != null && ad.IsExtendedAdvertisingSupported) lw.AllowExtendedAdvertisements = true;
                    lw.Received += Le; lw.Stopped += (s, e) => { if (Running && s == lw && e.Error != BluetoothError.Success) { Stop(); send(new { ev = "state", on = false, err = "Windows hat die LE-Suche beendet (" + e.Error + ")." }); } }; lw.Start();
                }
                catch (Exception e) { lw = null; err = "Die LE-Suche startete nicht: " + e.Message; }
            if (br) Classic(); flush = new Timer(_ => Flush(), null, 250, 250); if (lw == null && dw == null) Halt(); send(err == null ? (object)new { ev = "state", on = Running } : new { ev = "state", on = Running, err });
        }
        public void Stop() { bool was = Running; Halt(); if (was) send(new { ev = "state", on = false }); }
        void Halt()
        {
            Running = false; if (flush != null) flush.Dispose(); if (again != null) again.Dispose(); flush = again = null; var l = lw; lw = null; if (l != null) { l.Received -= Le; try { l.Stop(); } catch (Exception) { } }
            var d = dw; dw = null; if (d != null) try { if (d.Status == DeviceWatcherStatus.Started || d.Status == DeviceWatcherStatus.EnumerationCompleted) d.Stop(); } catch (Exception) { } lock (lk) { batch.Clear(); parts.Clear(); infos.Clear(); }
        }

        void Le(BluetoothLEAdvertisementWatcher s, BluetoothLEAdvertisementReceivedEventArgs e)
        {
            var sb = new StringBuilder(80); foreach (var x in e.Advertisement.DataSections) { int n = (int)x.Data.Length; if (n > 254) continue; sb.Append((n + 1).ToString("x2")).Append(x.DataType.ToString("x2")); if (n > 0) foreach (var b in x.Data.ToArray()) sb.Append(b.ToString("x2")); }
            string a = e.BluetoothAddress.ToString("x12"); var o = new Dictionary<string, object> { { "k", "le" }, { "a", a }, { "r", (int)e.RawSignalStrengthInDBm } }; bool rsp = e.AdvertisementType == BluetoothLEAdvertisementType.ScanResponse;
            if (ext) { o["at"] = e.BluetoothAddressType == BluetoothAddressType.Public ? 0 : 1; if (!rsp) o["cn"] = e.IsConnectable; }
            lock (lk)
            {
                string[] p; if (!parts.TryGetValue(e.BluetoothAddress, out p)) { if (parts.Count > 3000) parts.Clear(); parts[e.BluetoothAddress] = p = new[] { "", "" }; } p[rsp ? 1 : 0] = sb.ToString(); o["p"] = p[0] + p[1]; // Anzeige und Antwort zusammenfuehren
                Dictionary<string, object> old; if (rsp && batch.TryGetValue("l" + a, out old) && old.ContainsKey("cn")) o["cn"] = old["cn"]; batch["l" + a] = o;
            }
        }

        void Classic()
        {
            DeviceWatcher w = null; foreach (var props in new[] { Full, Full.Take(4).ToArray() }) try { w = DeviceInformation.CreateWatcher(BrProtocol, props, DeviceInformationKind.AssociationEndpoint); break; } catch (Exception) { }
            if (w == null) return; dw = w;
            w.Added += (s, i) => { lock (lk) infos[i.Id] = i; Emit(i); }; w.Updated += (s, u) => { DeviceInformation i; lock (lk) if (!infos.TryGetValue(u.Id, out i)) return; i.Update(u); Emit(i); }; w.Removed += (s, u) => { lock (lk) infos.Remove(u.Id); };
            w.EnumerationCompleted += (s, x) => { if (Running && dw == w) again = new Timer(_ => { try { if (Running && dw == w) w.Stop(); } catch (Exception) { } }, null, 8000, Timeout.Infinite); }; // neue Runde nach kurzer Pause
            w.Stopped += (s, x) => { if (Running && dw == w) Classic(); }; try { w.Start(); } catch (Exception) { dw = null; }
        }
        static int? Num(DeviceInformation i, string k) { object v; if (!i.Properties.TryGetValue(k, out v) || v == null) return null; try { return Convert.ToInt32(v); } catch (Exception) { return null; } }
        void Emit(DeviceInformation i)
        {
            if (!Running) return; object v; string a = i.Properties.TryGetValue(Full[0], out v) ? v as string : null; if (a == null) return; bool paired = i.Properties.TryGetValue(Full[1], out v) && v is bool && (bool)v, known = i.Properties.TryGetValue(Full[2], out v) && v is bool, here = known ? (bool)v : !paired; if (!here && !paired) return;
            var o = new Dictionary<string, object> { { "k", "br" }, { "a", a }, { "b", paired } }; if (!string.IsNullOrEmpty(i.Name) && !i.Name.StartsWith("Bluetooth ", StringComparison.Ordinal)) o["n"] = i.Name; int? r = Num(i, Full[3]), M = Num(i, Full[4]), m = Num(i, Full[5]); if (here) o["r"] = r.HasValue && r < 0 ? r.Value : 127; // 127: gefunden, aber Windows nennt keine Signalstaerke
            if (M > 0) o["c"] = M.Value << 8 | (m ?? 0) << 2;
            lock (lk) batch["c" + a] = o;
        }
        /// Nur fuer den Selbsttest: nimmt Windows die Abfragen an? Antwort je Suchart, auch ohne Bluetooth-Adapter
        public static async Task<string> Probe()
        {
            var r = new List<string>(); foreach (var p in new[] { Full, Full.Take(4).ToArray() }) try { var w = DeviceInformation.CreateWatcher(BrProtocol, p, DeviceInformationKind.AssociationEndpoint); bool done = false; w.Added += (a, b) => { }; w.EnumerationCompleted += (a, b) => done = true; w.Start(); await Task.Delay(2500); r.Add("klassisch/" + p.Length + " " + w.Status + (done ? " fertig" : "")); w.Stop(); } catch (Exception e) { r.Add("klassisch/" + p.Length + " FEHLER " + e.Message); }
            try { var w = new BluetoothLEAdvertisementWatcher { ScanningMode = BluetoothLEScanningMode.Active }; string er = ""; w.Stopped += (a, b) => er = " " + b.Error; try { w.Start(); await Task.Delay(1500); } catch (Exception e) { er += " Start: " + e.Message; } r.Add("LE " + w.Status + er); try { w.Stop(); } catch (Exception) { } } catch (Exception e) { r.Add("LE FEHLER " + e.Message); } // ohne Adapter bricht Windows die LE-Suche ab, das ist hier kein Fehler
            return string.Join("; ", r);
        }
        void Flush() { object[] d; lock (lk) { if (batch.Count == 0) return; d = batch.Values.ToArray(); batch.Clear(); } send(new { ev = "seen", d }); }
    }
}
