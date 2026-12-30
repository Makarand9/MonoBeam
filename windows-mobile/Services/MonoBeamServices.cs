using System.Reflection;
using System;
using System.Globalization;
using System.Collections.Generic;
using System.Linq;
using System.IO;
using System.IO.Compression;
using System.Net.Http;
using System.Threading.Tasks;
using Windows.Data.Json;
using Windows.Devices.Geolocation;
using Windows.Media.SpeechSynthesis;
using Windows.Storage;
using Windows.UI.Xaml.Controls;

namespace MonoBeamW10M.Services
{
    public class PlaceItem
    {
        public string Name { get; set; }
        public string Subtitle { get; set; }
        public double Lat { get; set; }
        public double Lon { get; set; }
        public override string ToString() { return Name + "  (" + Subtitle + ")"; }
    }

    public class RouteStepItem
    {
        public string Instruction { get; set; }
        public string Road { get; set; }
        public string Modifier { get; set; }
        public double DistanceMeters { get; set; }
        public double Lat { get; set; }
        public double Lon { get; set; }
        public string Lanes { get; set; }
    }

    public class NavRouteResult
    {
        public List<BasicGeoposition> Points { get; set; }
        public List<RouteStepItem> Steps { get; set; }
        public double TotalDistanceMeters { get; set; }
        public double TotalDurationSeconds { get; set; }
        public string SourceLabel { get; set; }
        public string RouteTag { get; set; }
        public string BadgeNote { get; set; }
    }

    public class OfflineRegionItem
    {
        public string Slug { get; set; }
        public string DisplayName { get; set; }
        public string DownloadUrl { get; set; }
        public string GraphUrl { get; set; }
        public string PlacesUrl { get; set; }
        public long SizeBytes { get; set; }
        public string UpdatedAt { get; set; }
        public bool IsDownloaded { get; set; }
        public bool IsFolder { get; set; }
        public Windows.UI.Xaml.Visibility DeleteButtonVisibility { get { return (!IsFolder && IsDownloaded) ? Windows.UI.Xaml.Visibility.Visible : Windows.UI.Xaml.Visibility.Collapsed; } }
        public string FolderSubtitle { get; set; }

        public string StatusLine
        {
            get
            {
                if (IsFolder) return FolderSubtitle ?? "";
                double mb = SizeBytes / (1024.0 * 1024.0);
                string tag = IsDownloaded ? "Ready offline" : "Tap to download";
                return string.Format("{0:0.0} MB · {1} · {2}", mb, UpdatedAt, tag);
            }
        }
    }

    public class MonoBeamAudioService
    {
        private readonly SpeechSynthesizer _synth = new SpeechSynthesizer();
        private readonly MediaElement _voicePlayer;
        private readonly MediaElement _chimePlayer;

        public bool Muted { get; set; }
        public bool ChimesOnly { get; set; }

        public MonoBeamAudioService(MediaElement voicePlayer, MediaElement chimePlayer)
        {
            _voicePlayer = voicePlayer;
            _chimePlayer = chimePlayer;
            ApplySelectedLanguageVoice();
        }

        public void ApplySelectedLanguageVoice()
        {
            try
            {
                string code = (DrivingDynamicsService.SelectedLanguageCode ?? "en").ToLowerInvariant();
                var defVoice = SpeechSynthesizer.DefaultVoice;
                if (defVoice != null && !string.IsNullOrEmpty(defVoice.Language) && defVoice.Language.ToLowerInvariant().StartsWith(code))
                {
                    _synth.Voice = defVoice;
                    return;
                }
                Windows.Media.SpeechSynthesis.VoiceInformation fallbackMatch = null;
                foreach (var v in SpeechSynthesizer.AllVoices)
                {
                    if (!string.IsNullOrEmpty(v.Language) && v.Language.ToLowerInvariant().StartsWith(code))
                    {
                        if (v.Gender == Windows.Media.SpeechSynthesis.VoiceGender.Female)
                        {
                            _synth.Voice = v;
                            return;
                        }
                        if (fallbackMatch == null) fallbackMatch = v;
                    }
                }
                _synth.Voice = fallbackMatch ?? defVoice;
            }
            catch { }
        }

        private static object _vibrationDevice;
        private static System.Reflection.MethodInfo _vibrateMethod;
        private static bool _vibrationResolved;

        public void PulseHaptic(int durationMs = 70)
        {
            try
            {
                if (!_vibrationResolved)
                {
                    _vibrationResolved = true;
                    var vibType = Type.GetType("Windows.Phone.Devices.Notification.VibrationDevice, Windows.Phone.PhoneContract, ContentType=WindowsRuntime");
                    if (vibType != null)
                    {
                        var ti = vibType.GetTypeInfo();
                        var getDefault = ti.GetDeclaredMethod("GetDefault");
                        if (getDefault != null) _vibrationDevice = getDefault.Invoke(null, null);
                        foreach (var m in ti.GetDeclaredMethods("Vibrate"))
                        {
                            var ps = m.GetParameters();
                            if (ps != null && ps.Length == 1 && ps[0].ParameterType == typeof(TimeSpan))
                            {
                                _vibrateMethod = m;
                                break;
                            }
                        }
                    }
                }
                if (_vibrationDevice != null && _vibrateMethod != null)
                {
                    _vibrateMethod.Invoke(_vibrationDevice, new object[] { TimeSpan.FromMilliseconds(Math.Max(20, Math.Min(400, durationMs))) });
                }
            }
            catch { }
        }

        public void PlayChime(string wavName)
        {
            if (Muted) return;
            try
            {
                if (wavName == "mb_arrive.wav") PulseHaptic(220);
                else if (wavName == "mb_reroute.wav") PulseHaptic(160);
                else if (wavName == "mb_turn_prompt.wav") PulseHaptic(85);
                else if (wavName == "mb_oled_toggle.wav") PulseHaptic(45);
                else PulseHaptic(60);

                _voicePlayer.Stop();
                _chimePlayer.Stop();
                _chimePlayer.Source = new Uri("ms-appx:///Assets/Audio/" + wavName);
                _chimePlayer.Play();
            }
            catch { }
        }

        public async Task SpeakAsync(string message, string chimeFirst = null)
        {
            if (Muted) return;
            if (!string.IsNullOrEmpty(chimeFirst))
            {
                PlayChime(chimeFirst);
                // Wait cleanly for the chime to ring out before speech starts so W10M audio never crackles
                await Task.Delay(1350);
            }
            if (ChimesOnly || string.IsNullOrWhiteSpace(message)) return;
            try
            {
                _chimePlayer.Stop();
                SpeechSynthesisStream stream = await _synth.SynthesizeTextToStreamAsync(message);
                _voicePlayer.SetSource(stream, stream.ContentType);
                _voicePlayer.Play();
            }
            catch { }
        }
    }

    public class MonoBeamNetworkService
    {
        private readonly HttpClient _http = new HttpClient();

        private async Task<string> FetchStringSmartAsync(string url)
        {
            if (BluetoothBridgeClient.Instance.IsConnected)
            {
                string bt = await BluetoothBridgeClient.Instance.GetStringAsync(url);
                if (bt != null) return bt;
            }
            return await _http.GetStringAsync(url);
        }

        private async Task<bool> DownloadToFileSmartAsync(string url, string destPath, Action<long, long> onProgress = null)
        {
            if (BluetoothBridgeClient.Instance.IsConnected)
            {
                return await BluetoothBridgeClient.Instance.DownloadToFileAsync(url, destPath, onProgress);
            }
            using (HttpResponseMessage resp = await _http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead))
            {
                if (!resp.IsSuccessStatusCode) return false;
                long total = resp.Content.Headers.ContentLength ?? -1L;
                string tmp = destPath + ".tmp";
                using (var src = await resp.Content.ReadAsStreamAsync())
                using (var dst = new FileStream(tmp, FileMode.Create, FileAccess.Write, FileShare.None, 32768))
                {
                    byte[] buf = new byte[32768];
                    long copied = 0;
                    int n;
                    while ((n = await src.ReadAsync(buf, 0, buf.Length)) > 0)
                    {
                        await dst.WriteAsync(buf, 0, n);
                        copied += n;
                        onProgress?.Invoke(copied, total);
                    }
                    await dst.FlushAsync();
                }
                if (File.Exists(destPath)) File.Delete(destPath);
                File.Move(tmp, destPath);
                return true;
            }
        }

        public MonoBeamNetworkService()
        {
            _http.Timeout = TimeSpan.FromSeconds(20);
            _http.DefaultRequestHeaders.UserAgent.ParseAdd("MonoBeam-W10M/1.2");
        }

        public async Task<byte[]> FetchTileBytesAsync(string url)
        {
            try
            {
                if (BluetoothBridgeClient.Instance.IsConnected)
                {
                    return await BluetoothBridgeClient.Instance.GetBytesAsync(url);
                }
                using (HttpResponseMessage resp = await _http.GetAsync(url))
                {
                    if (!resp.IsSuccessStatusCode) return null;
                    return await resp.Content.ReadAsByteArrayAsync();
                }
            }
            catch { return null; }
        }

        public async Task<List<PlaceItem>> SearchAsync(string query, double lat, double lon, string tomTomKey)
        {
            var results = new List<PlaceItem>();
            if (string.IsNullOrWhiteSpace(query)) return results;

            if (!string.IsNullOrWhiteSpace(tomTomKey))
            {
                try
                {
                    string url = string.Format(
                        "https://api.tomtom.com/search/2/search/{0}.json?limit=8&lat={1}&lon={2}&key={3}",
                        Uri.EscapeDataString(query), lat.ToString(CultureInfo.InvariantCulture), lon.ToString(CultureInfo.InvariantCulture), Uri.EscapeDataString(tomTomKey));
                    string raw = await GetStringWithRetryAsync(url);
                    JsonObject root = JsonObject.Parse(raw);
                    JsonArray arr = root.GetNamedArray("results");
                    for (uint i = 0; i < arr.Count; i++)
                    {
                        JsonObject r = arr.GetObjectAt(i);
                        JsonObject pos = r.GetNamedObject("position");
                        string name = query;
                        if (r.ContainsKey("poi") && r.GetNamedObject("poi").ContainsKey("name"))
                            name = r.GetNamedObject("poi").GetNamedString("name");
                        string sub = "TomTom Places";
                        if (r.ContainsKey("address") && r.GetNamedObject("address").ContainsKey("freeformAddress"))
                            sub = r.GetNamedObject("address").GetNamedString("freeformAddress");
                        results.Add(new PlaceItem
                        {
                            Name = name,
                            Subtitle = sub,
                            Lat = pos.GetNamedNumber("lat"),
                            Lon = pos.GetNamedNumber("lon")
                        });
                    }
                    if (results.Count > 0) return results;
                }
                catch { }
            }

            try
            {
                string url = string.Format(
                    "https://photon.komoot.io/api/?q={0}&limit=8&lat={1}&lon={2}",
                    Uri.EscapeDataString(query), lat.ToString(CultureInfo.InvariantCulture), lon.ToString(CultureInfo.InvariantCulture));
                string raw = await FetchStringSmartAsync(url);
                JsonObject root = JsonObject.Parse(raw);
                JsonArray feats = root.GetNamedArray("features");
                for (uint i = 0; i < feats.Count; i++)
                {
                    JsonObject f = feats.GetObjectAt(i);
                    JsonObject props = f.GetNamedObject("properties");
                    JsonArray coords = f.GetNamedObject("geometry").GetNamedArray("coordinates");
                    string name = props.ContainsKey("name") ? props.GetNamedString("name") : query;
                    string city = props.ContainsKey("city") ? props.GetNamedString("city") : "";
                    string state = props.ContainsKey("state") ? props.GetNamedString("state") : "";
                    string sub = (city + " " + state).Trim();
                    results.Add(new PlaceItem
                    {
                        Name = name,
                        Subtitle = string.IsNullOrEmpty(sub) ? "OpenStreetMap" : sub,
                        Lat = coords.GetNumberAt(1),
                        Lon = coords.GetNumberAt(0)
                    });
                }
            }
            catch { }

            if (results.Count == 0 && !string.IsNullOrWhiteSpace(query) && query.Trim().Length >= 2)
            {
                string qLow = query.Trim().ToLowerInvariant();
                // 0. Offline 6-digit Indian PIN code matching
                if (qLow.Length == 6 && qLow.All(char.IsDigit))
                {
                    var pinMap = new List<Tuple<string, string, double, double>>
                    {
                        Tuple.Create("425302", "Sakli · Jalgaon, Maharashtra", 21.1585, 75.5682),
                        Tuple.Create("425001", "Jalgaon, Maharashtra", 21.0077, 75.5626),
                        Tuple.Create("425201", "Bhusawal · Jalgaon, Maharashtra", 21.0455, 75.7873),
                        Tuple.Create("425405", "Chopda · Jalgaon, Maharashtra", 21.2494, 75.2952),
                        Tuple.Create("431001", "Chhatrapati Sambhajinagar, Maharashtra", 19.8762, 75.3433),
                        Tuple.Create("411001", "Pune, Maharashtra", 18.5204, 73.8567),
                        Tuple.Create("400001", "Mumbai, Maharashtra", 19.0760, 72.8777),
                        Tuple.Create("440001", "Nagpur, Maharashtra", 21.1458, 79.0882),
                        Tuple.Create("422001", "Nashik, Maharashtra", 19.9975, 73.7898),
                        Tuple.Create("110001", "New Delhi, Delhi", 28.6139, 77.2090),
                        Tuple.Create("560001", "Bengaluru, Karnataka", 12.9716, 77.5946),
                        Tuple.Create("500001", "Hyderabad, Telangana", 17.3850, 78.4867),
                        Tuple.Create("600001", "Chennai, Tamil Nadu", 13.0827, 80.2707),
                        Tuple.Create("700001", "Kolkata, West Bengal", 22.5726, 88.3639)
                    };
                    foreach (var pm in pinMap)
                    {
                        if (pm.Item1 == qLow || pm.Item1.StartsWith(qLow.Substring(0, 4)))
                            results.Add(new PlaceItem { Name = pm.Item1 + " · " + pm.Item2, Subtitle = "Offline · PIN Code", Lat = pm.Item3, Lon = pm.Item4 });
                    }
                }
                var majorCities = new List<PlaceItem>
                {
                    new PlaceItem { Name = "Mumbai", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 19.0760, Lon = 72.8777 },
                    new PlaceItem { Name = "Pune", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 18.5204, Lon = 73.8567 },
                    new PlaceItem { Name = "Nagpur", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 21.1458, Lon = 79.0882 },
                    new PlaceItem { Name = "Nashik", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 19.9975, Lon = 73.7898 },
                    new PlaceItem { Name = "Chhatrapati Sambhajinagar", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 19.8762, Lon = 75.3433 },
                    new PlaceItem { Name = "Aurangabad", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 19.8762, Lon = 75.3433 },
                    new PlaceItem { Name = "Jalgaon", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 21.0077, Lon = 75.5626 },
                    new PlaceItem { Name = "Solapur", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 17.6599, Lon = 75.9064 },
                    new PlaceItem { Name = "Kolhapur", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 16.7050, Lon = 74.2433 },
                    new PlaceItem { Name = "Amravati", Subtitle = "Offline \u00B7 Maharashtra, India", Lat = 20.9320, Lon = 77.7523 },
                    new PlaceItem { Name = "Bengaluru", Subtitle = "Offline \u00B7 Karnataka, India", Lat = 12.9716, Lon = 77.5946 },
                    new PlaceItem { Name = "Hyderabad", Subtitle = "Offline \u00B7 Telangana, India", Lat = 17.3850, Lon = 78.4867 },
                    new PlaceItem { Name = "Chennai", Subtitle = "Offline \u00B7 Tamil Nadu, India", Lat = 13.0827, Lon = 80.2707 },
                    new PlaceItem { Name = "Kolkata", Subtitle = "Offline \u00B7 West Bengal, India", Lat = 22.5726, Lon = 88.3639 },
                    new PlaceItem { Name = "New Delhi", Subtitle = "Offline \u00B7 Delhi, India", Lat = 28.6139, Lon = 77.2090 },
                    new PlaceItem { Name = "Ahmedabad", Subtitle = "Offline \u00B7 Gujarat, India", Lat = 23.0225, Lon = 72.5714 },
                    new PlaceItem { Name = "Surat", Subtitle = "Offline \u00B7 Gujarat, India", Lat = 21.1702, Lon = 72.8311 },
                    new PlaceItem { Name = "Jaipur", Subtitle = "Offline \u00B7 Rajasthan, India", Lat = 26.9124, Lon = 75.7873 },
                    new PlaceItem { Name = "Indore", Subtitle = "Offline \u00B7 Madhya Pradesh, India", Lat = 22.7196, Lon = 75.8577 },
                    new PlaceItem { Name = "London", Subtitle = "Offline \u00B7 United Kingdom", Lat = 51.5074, Lon = -0.1278 },
                    new PlaceItem { Name = "New York", Subtitle = "Offline \u00B7 United States", Lat = 40.7128, Lon = -74.0060 },
                    new PlaceItem { Name = "Tokyo", Subtitle = "Offline \u00B7 Japan", Lat = 35.6762, Lon = 139.6503 },
                    new PlaceItem { Name = "Paris", Subtitle = "Offline \u00B7 France", Lat = 48.8566, Lon = 2.3522 },
                    new PlaceItem { Name = "Dubai", Subtitle = "Offline \u00B7 United Arab Emirates", Lat = 25.2048, Lon = 55.2708 },
                    new PlaceItem { Name = "Singapore", Subtitle = "Offline \u00B7 Singapore", Lat = 1.3521, Lon = 103.8198 },
                    new PlaceItem { Name = "Sydney", Subtitle = "Offline \u00B7 Australia", Lat = -33.8688, Lon = 151.2093 },
                    new PlaceItem { Name = "Berlin", Subtitle = "Offline \u00B7 Germany", Lat = 52.5200, Lon = 13.4050 }
                };
                foreach (var mc in majorCities.Where(c => c.Name.ToLowerInvariant().Contains(qLow) || (qLow.Length >= 4 && EditDistanceWithin2(qLow, c.Name.ToLowerInvariant().Split(' ')[0]))).OrderBy(c => c.Name.ToLowerInvariant().StartsWith(qLow) ? 0 : 1))
                {
                    if (results.Count < 8) results.Add(mc);
                }
                try
                {
                    // 1. Stream EVERY downloaded full-OSM <slug>-places.gz (every town, village, taluka, POI, road!)
                    try
                    {
                        string pDir = Path.Combine(Windows.Storage.ApplicationData.Current.LocalFolder.Path, "offline_places");
                        if (Directory.Exists(pDir))
                        {
                            foreach (string gzFile in Directory.GetFiles(pDir, "*-places.gz"))
                            {
                                if (results.Count >= 10) break;
                                using (FileStream fs = File.OpenRead(gzFile))
                                using (GZipStream gz = new GZipStream(fs, CompressionMode.Decompress))
                                using (StreamReader sr = new StreamReader(gz))
                                {
                                    string line;
                                    while ((line = sr.ReadLine()) != null)
                                    {
                                        if (results.Count >= 10) break;
                                        int b1 = line.IndexOf('|');
                                        if (b1 <= 0) continue;
                                        string nm = line.Substring(0, b1);
                                        bool matched = nm.IndexOf(qLow, StringComparison.OrdinalIgnoreCase) >= 0;
                                        if (!matched && qLow.Length >= 4 && results.Count < 5)
                                        {
                                            string firstTok = nm.Split(' ')[0].ToLowerInvariant();
                                            matched = EditDistanceWithin2(qLow, firstTok);
                                        }
                                        if (!matched) continue;
                                        string[] p = line.Split('|');
                                        if (p.Length < 4) continue;
                                        double plat, plon;
                                        if (double.TryParse(p[2], NumberStyles.Any, CultureInfo.InvariantCulture, out plat) &&
                                            double.TryParse(p[3], NumberStyles.Any, CultureInfo.InvariantCulture, out plon))
                                        {
                                            if (!results.Any(x => string.Equals(x.Name, nm, StringComparison.OrdinalIgnoreCase)))
                                                results.Add(new PlaceItem { Name = nm, Subtitle = "Offline · " + p[1], Lat = plat, Lon = plon });
                                        }
                                    }
                                }
                            }
                        }
                    }
                    catch { }
                    string assetsDir = Path.Combine(Windows.ApplicationModel.Package.Current.InstalledLocation.Path, "Assets");
                    string indPath = Path.Combine(assetsDir, "india_districts.csv");
                    if (File.Exists(indPath))
                    {
                        foreach (string line in File.ReadLines(indPath))
                        {
                            if (results.Count >= 8) break;
                            if (line.IndexOf(qLow, StringComparison.OrdinalIgnoreCase) < 0) continue;
                            string[] p = line.Split('|');
                            if (p.Length >= 7)
                            {
                                double a, b, c, d;
                                if (double.TryParse(p[3], NumberStyles.Any, CultureInfo.InvariantCulture, out a) &&
                                    double.TryParse(p[4], NumberStyles.Any, CultureInfo.InvariantCulture, out b) &&
                                    double.TryParse(p[5], NumberStyles.Any, CultureInfo.InvariantCulture, out c) &&
                                    double.TryParse(p[6], NumberStyles.Any, CultureInfo.InvariantCulture, out d))
                                {
                                    string nm = p[1].Trim();
                                    if (!results.Any(x => string.Equals(x.Name, nm, StringComparison.OrdinalIgnoreCase)))
                                        results.Add(new PlaceItem { Name = nm, Subtitle = "Offline \u00B7 " + p[2].Trim() + ", India", Lat = (a + c) * 0.5, Lon = (b + d) * 0.5 });
                                }
                            }
                        }
                    }
                    string worldPath = Path.Combine(assetsDir, "world_countries.csv");
                    if (results.Count < 8 && File.Exists(worldPath))
                    {
                        foreach (string line in File.ReadLines(worldPath))
                        {
                            if (results.Count >= 8) break;
                            if (line.IndexOf(qLow, StringComparison.OrdinalIgnoreCase) < 0) continue;
                            string[] p = line.Split('|');
                            if (p.Length >= 9)
                            {
                                double a, b, c, d;
                                if (double.TryParse(p[5], NumberStyles.Any, CultureInfo.InvariantCulture, out a) &&
                                    double.TryParse(p[6], NumberStyles.Any, CultureInfo.InvariantCulture, out b) &&
                                    double.TryParse(p[7], NumberStyles.Any, CultureInfo.InvariantCulture, out c) &&
                                    double.TryParse(p[8], NumberStyles.Any, CultureInfo.InvariantCulture, out d))
                                {
                                    string nm = string.IsNullOrWhiteSpace(p[4]) ? p[3].Trim() : p[4].Trim();
                                    if (!results.Any(x => string.Equals(x.Name, nm, StringComparison.OrdinalIgnoreCase)))
                                        results.Add(new PlaceItem { Name = nm, Subtitle = "Offline \u00B7 " + p[3].Trim() + " (" + p[2].Trim() + ")", Lat = (a + c) * 0.5, Lon = (b + d) * 0.5 });
                                }
                            }
                        }
                    }
                }
                catch { }
            }
            return results;
        }

        private async Task<string> GetStringWithRetryAsync(string url, int maxAttempts = 2)
        {
            for (int attempt = 1; attempt <= maxAttempts; attempt++)
            {
                try
                {
                    return await FetchStringSmartAsync(url);
                }
                catch
                {
                    if (attempt == maxAttempts) throw;
                    await Task.Delay(350);
                }
            }
            return "";
        }


        private static bool EditDistanceWithin2(string a, string b)
        {
            if (string.IsNullOrEmpty(a) || string.IsNullOrEmpty(b)) return false;
            int m = a.Length, n = b.Length;
            if (m < 4 || n < 4 || Math.Abs(m - n) > 2) return false;
            int[] prev = new int[n + 1];
            int[] curr = new int[n + 1];
            for (int j = 0; j <= n; j++) prev[j] = j;
            for (int i = 1; i <= m; i++)
            {
                curr[0] = i;
                int rowMin = i;
                for (int j = 1; j <= n; j++)
                {
                    int cost = (a[i - 1] == b[j - 1]) ? 0 : 1;
                    int v = Math.Min(Math.Min(prev[j] + 1, curr[j - 1] + 1), prev[j - 1] + cost);
                    curr[j] = v;
                    if (v < rowMin) rowMin = v;
                }
                if (rowMin > 2) return false;
                var tmp = prev; prev = curr; curr = tmp;
            }
            return prev[n] <= 2;
        }

        private static string ParseOsrmLanes(JsonObject stepObj)
        {
            try
            {
                if (!stepObj.ContainsKey("intersections") || stepObj["intersections"].ValueType != JsonValueType.Array) return "";
                JsonArray inters = stepObj.GetNamedArray("intersections");
                if (inters.Count == 0) return "";
                JsonObject i0 = inters.GetObjectAt(0);
                if (!i0.ContainsKey("lanes") || i0["lanes"].ValueType != JsonValueType.Array) return "";
                JsonArray lanes = i0.GetNamedArray("lanes");
                var parts = new List<string>();
                uint maxL = lanes.Count > 6 ? 6u : (uint)lanes.Count;
                for (uint i = 0; i < maxL; i++)
                {
                    JsonObject l = lanes.GetObjectAt(i);
                    bool valid = l.ContainsKey("valid") && l["valid"].ValueType == JsonValueType.Boolean && l.GetNamedBoolean("valid");
                    string ind = "straight";
                    if (l.ContainsKey("indications") && l["indications"].ValueType == JsonValueType.Array)
                    {
                        JsonArray inds = l.GetNamedArray("indications");
                        if (inds.Count > 0 && inds[0].ValueType == JsonValueType.String) ind = inds.GetStringAt(0);
                    }
                    string sym = "\u2191";
                    if (ind.Contains("uturn")) sym = "\u21B6";
                    else if (ind.Contains("sharp left")) sym = "\u21B0";
                    else if (ind.Contains("slight left")) sym = "\u2196";
                    else if (ind.Contains("left")) sym = "\u2190";
                    else if (ind.Contains("sharp right")) sym = "\u21B1";
                    else if (ind.Contains("slight right")) sym = "\u2197";
                    else if (ind.Contains("right")) sym = "\u2192";
                    parts.Add(valid ? ("[" + sym + "]") : sym);
                }
                return string.Join(" ", parts);
            }
            catch { return ""; }
        }

        private static string InferLanesFromModifier(string mod)
        {
            if (string.IsNullOrEmpty(mod)) return "";
            if (mod.Contains("uturn")) return "[\u21B6] \u2191";
            if (mod.Contains("left")) return "[\u2190] \u2191 \u2192";
            if (mod.Contains("right")) return "\u2190 \u2191 [\u2192]";
            return "";
        }

        public static bool IsNightHours()
        {
            int hr = DateTime.Now.Hour;
            return hr >= 19 || hr < 6;
        }

        private static double HaversineMetersLocal(double lat1, double lon1, double lat2, double lon2)
        {
            double dLat = (lat2 - lat1) * Math.PI / 180.0;
            double dLon = (lon2 - lon1) * Math.PI / 180.0;
            double a = Math.Sin(dLat / 2) * Math.Sin(dLat / 2) +
                Math.Cos(lat1 * Math.PI / 180.0) * Math.Cos(lat2 * Math.PI / 180.0) *
                Math.Sin(dLon / 2) * Math.Sin(dLon / 2);
            return 2.0 * 6371000.0 * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1.0 - a));
        }

        private static bool IsDistinctRoute(NavRouteResult a, NavRouteResult b)
        {
            double dRatio = Math.Abs(a.TotalDistanceMeters - b.TotalDistanceMeters) / Math.Max(100.0, a.TotalDistanceMeters);
            if (dRatio > 0.04) return true;
            if (a.Points == null || b.Points == null || a.Points.Count < 3 || b.Points.Count < 3) return false;
            var ma = a.Points[a.Points.Count / 2];
            var mb = b.Points[b.Points.Count / 2];
            return HaversineMetersLocal(ma.Latitude, ma.Longitude, mb.Latitude, mb.Longitude) > 250.0;
        }

        public async Task<List<NavRouteResult>> CalculateRouteOptionsAsync(
            double fLat, double fLon, double tLat, double tLon,
            string mode, string tomTomKey, List<PlaceItem> waypoints = null)
        {
            var results = new List<NavRouteResult>();
            if (waypoints != null && waypoints.Count > 0)
            {
                var stops = new List<Tuple<double, double>>();
                stops.Add(Tuple.Create(fLat, fLon));
                foreach (var wp in waypoints) stops.Add(Tuple.Create(wp.Lat, wp.Lon));
                stops.Add(Tuple.Create(tLat, tLon));
                var allPts = new List<BasicGeoposition>();
                var allSteps = new List<RouteStepItem>();
                double totDist = 0.0, totSec = 0.0;
                string srcLbl = "Multi-stop";
                for (int i = 0; i < stops.Count - 1; i++)
                {
                    var leg = await CalculateRouteAsync(stops[i].Item1, stops[i].Item2, stops[i + 1].Item1, stops[i + 1].Item2, mode, tomTomKey);
                    if (leg == null) return results;
                    if (allPts.Count > 0 && leg.Points.Count > 1) allPts.AddRange(leg.Points.Skip(1));
                    else allPts.AddRange(leg.Points);
                    if (leg.Steps != null) allSteps.AddRange(leg.Steps);
                    totDist += leg.TotalDistanceMeters;
                    totSec += leg.TotalDurationSeconds;
                    srcLbl = leg.SourceLabel;
                }
                results.Add(new NavRouteResult
                {
                    Points = allPts,
                    Steps = allSteps,
                    TotalDistanceMeters = totDist,
                    TotalDurationSeconds = totSec,
                    SourceLabel = srcLbl,
                    RouteTag = IsNightHours() ? "Night-Safe" : "Fastest",
                    BadgeNote = waypoints.Count.ToString(CultureInfo.InvariantCulture) + (waypoints.Count > 1 ? " stops" : " stop")
                });
                return results;
            }

            // Try online OSRM multi-alternative routes first (up to 3 distinct paths)
            string fLatS = fLat.ToString(CultureInfo.InvariantCulture);
            string fLonS = fLon.ToString(CultureInfo.InvariantCulture);
            string tLatS = tLat.ToString(CultureInfo.InvariantCulture);
            string tLonS = tLon.ToString(CultureInfo.InvariantCulture);
            string prof = mode == "Walk" ? "foot" : (mode == "Bike" ? "cycling" : "driving");
            string deProf = mode == "Walk" ? "routed-foot" : (mode == "Bike" ? "routed-bike" : "routed-car");
            string[] altUrls = new string[]
            {
                string.Format(CultureInfo.InvariantCulture, "http://routing.openstreetmap.de/{0}/route/v1/driving/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=3", deProf, fLonS, fLatS, tLonS, tLatS),
                string.Format(CultureInfo.InvariantCulture, "http://router.project-osrm.org/route/v1/{0}/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=3", prof, fLonS, fLatS, tLonS, tLatS),
                string.Format(CultureInfo.InvariantCulture, "https://routing.openstreetmap.de/{0}/route/v1/driving/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=3", deProf, fLonS, fLatS, tLonS, tLatS)
            };
            var rawList = new List<NavRouteResult>();
            foreach (string u in altUrls)
            {
                try
                {
                    string raw = await GetStringWithRetryAsync(u, 1);
                    JsonObject root = JsonObject.Parse(raw);
                    if (!root.ContainsKey("routes") || root["routes"].ValueType != JsonValueType.Array) continue;
                    JsonArray routes = root.GetNamedArray("routes");
                    uint maxR = routes.Count > 3 ? 3u : (uint)routes.Count;
                    for (uint ri = 0; ri < maxR; ri++)
                    {
                        JsonObject rObj = routes.GetObjectAt(ri);
                        JsonArray coords = rObj.GetNamedObject("geometry").GetNamedArray("coordinates");
                        var pts = new List<BasicGeoposition>();
                        for (uint ci = 0; ci < coords.Count; ci++)
                        {
                            JsonArray c = coords.GetArrayAt(ci);
                            pts.Add(new BasicGeoposition { Latitude = c.GetNumberAt(1), Longitude = c.GetNumberAt(0) });
                        }
                        var steps = new List<RouteStepItem>();
                        if (rObj.ContainsKey("legs") && rObj["legs"].ValueType == JsonValueType.Array)
                        {
                            JsonArray legs = rObj.GetNamedArray("legs");
                            if (legs.Count > 0 && legs.GetObjectAt(0).ContainsKey("steps"))
                            {
                                JsonArray sArr = legs.GetObjectAt(0).GetNamedArray("steps");
                                for (uint si = 0; si < sArr.Count; si++)
                                {
                                    JsonObject s = sArr.GetObjectAt(si);
                                    JsonObject m = s.GetNamedObject("maneuver");
                                    JsonArray loc = m.GetNamedArray("location");
                                    string mod = (m.ContainsKey("modifier") && m["modifier"].ValueType == JsonValueType.String) ? m.GetNamedString("modifier") : "straight";
                                    string mtype = (m.ContainsKey("type") && m["type"].ValueType == JsonValueType.String) ? m.GetNamedString("type") : "";
                                    string road = (s.ContainsKey("name") && s["name"].ValueType == JsonValueType.String) ? s.GetNamedString("name") : "";
                                    if (string.IsNullOrEmpty(road) && s.ContainsKey("ref") && s["ref"].ValueType == JsonValueType.String) road = s.GetNamedString("ref");
                                    int exitNum = (m.ContainsKey("exit") && m["exit"].ValueType == JsonValueType.Number) ? (int)m.GetNamedNumber("exit") : 0;
                                    string txt = ((mtype == "roundabout" || mtype == "rotary") && exitNum > 0)
                                        ? ("Take exit " + exitNum.ToString(CultureInfo.InvariantCulture) + " at roundabout" + (string.IsNullOrEmpty(road) ? "" : (" onto " + road)))
                                        : LocalizationService.FormatManeuver(string.IsNullOrEmpty(mtype) ? "turn" : mtype, mod, road);
                                    double sDist = (s.ContainsKey("distance") && s["distance"].ValueType == JsonValueType.Number) ? s.GetNamedNumber("distance") : 0.0;
                                    string lStr = ParseOsrmLanes(s);
                                    if (string.IsNullOrEmpty(lStr)) lStr = InferLanesFromModifier(mod);
                                    steps.Add(new RouteStepItem { Instruction = txt, Road = road, Modifier = mod, DistanceMeters = sDist, Lat = loc.GetNumberAt(1), Lon = loc.GetNumberAt(0), Lanes = lStr });
                                }
                            }
                        }
                        double dM = rObj.GetNamedNumber("distance");
                        double rS = rObj.GetNamedNumber("duration");
                        double cS = DrivingDynamicsService.CalibrateRouteDurationSeconds(dM, rS, mode, steps.Count, false);
                        rawList.Add(new NavRouteResult { Points = pts, Steps = steps, TotalDistanceMeters = dM, TotalDurationSeconds = cS, SourceLabel = "OpenStreetMap" });
                    }
                    if (rawList.Count > 0)
                    {
                        OfflineRoadRouter.SaveRouteToCache(fLat, fLon, tLat, tLon, mode, rawList[0]);
                        break;
                    }
                }
                catch { }
            }

            if (rawList.Count == 0)
            {
                var single = await CalculateRouteAsync(fLat, fLon, tLat, tLon, mode, tomTomKey);
                if (single != null) rawList.Add(single);
            }
            if (rawList.Count == 0) return results;

            var distinct = new List<NavRouteResult>();
            foreach (var c in rawList)
            {
                bool dup = false;
                foreach (var ex in distinct) { if (!IsDistinctRoute(ex, c)) { dup = true; break; } }
                if (!dup) distinct.Add(c);
                if (distinct.Count >= 3) break;
            }

            bool night = IsNightHours();
            if (distinct.Count == 1)
            {
                distinct[0].RouteTag = night ? "Night-Safe" : "Fastest";
                distinct[0].BadgeNote = night ? "Main roads" : "Best route";
                return distinct;
            }

            var fastest = distinct.OrderBy(r => r.TotalDurationSeconds).First();
            var eco = distinct.OrderBy(r => r.TotalDistanceMeters + (r.Steps != null ? r.Steps.Count : 0) * 180.0).First();
            var nightSafe = distinct.OrderByDescending(r => (r.TotalDistanceMeters / Math.Max(1.0, r.TotalDurationSeconds)) - (r.Steps != null ? r.Steps.Count : 0) * 0.25).First();
            var used = new HashSet<NavRouteResult>();

            if (night && used.Add(nightSafe)) { nightSafe.RouteTag = "Night-Safe"; nightSafe.BadgeNote = "Main lit highways"; results.Add(nightSafe); }
            if (used.Add(fastest)) { fastest.RouteTag = "Fastest"; fastest.BadgeNote = "Best ETA"; results.Add(fastest); }
            if (used.Add(eco)) { eco.RouteTag = "Fuel-Efficient"; eco.BadgeNote = "Less stop-and-go"; results.Add(eco); }
            if (!night && used.Add(nightSafe)) { nightSafe.RouteTag = "Night-Safe"; nightSafe.BadgeNote = "Main highways"; results.Add(nightSafe); }
            foreach (var r in distinct)
            {
                if (results.Count >= 3) break;
                if (used.Add(r)) { r.RouteTag = "Alternate"; r.BadgeNote = "Less turns"; results.Add(r); }
            }
            return results;
        }

        public async Task<List<PlaceItem>> SearchAlongRouteAsync(string category, List<BasicGeoposition> routePoints, string tomTomKey)
        {
            var outList = new List<PlaceItem>();
            if (routePoints == null || routePoints.Count < 2) return outList;
            var anchor = routePoints[routePoints.Count / 3];
            var raw = await SearchAsync(category, anchor.Latitude, anchor.Longitude, tomTomKey);
            int step = Math.Max(1, routePoints.Count / 60);
            var sampled = new List<BasicGeoposition>();
            for (int i = 0; i < routePoints.Count; i += step) sampled.Add(routePoints[i]);
            sampled.Add(routePoints[routePoints.Count - 1]);

            var ranked = new List<Tuple<double, PlaceItem>>();
            foreach (var item in raw)
            {
                double bestM = double.PositiveInfinity;
                foreach (var pt in sampled)
                {
                    double d = HaversineMetersLocal(item.Lat, item.Lon, pt.Latitude, pt.Longitude);
                    if (d < bestM) bestM = d;
                }
                if (bestM <= 1800.0)
                {
                    int detourMin = Math.Max(1, (int)Math.Round((bestM * 2.0) / 550.0));
                    item.Subtitle = "+" + detourMin.ToString(CultureInfo.InvariantCulture) + " min detour · " + (item.Subtitle ?? "");
                    ranked.Add(Tuple.Create(bestM, item));
                }
            }
            foreach (var t in ranked.OrderBy(x => x.Item1).Take(5)) outList.Add(t.Item2);
            return outList;
        }

        public async Task<NavRouteResult> CalculateRouteAsync(double fLat, double fLon, double tLat, double tLon, string mode, string tomTomKey)
        {
            string fLatS = fLat.ToString(CultureInfo.InvariantCulture);
            string fLonS = fLon.ToString(CultureInfo.InvariantCulture);
            string tLatS = tLat.ToString(CultureInfo.InvariantCulture);
            string tLonS = tLon.ToString(CultureInfo.InvariantCulture);

            // 1. TomTom Live Traffic Routing (when personal key provided)
            if (!string.IsNullOrWhiteSpace(tomTomKey))
            {
                try
                {
                    string ttMode = mode == "Walk" ? "pedestrian" : ((mode == "Motorcycle" || mode == "Bike") ? "motorcycle" : "car");
                    string trafficParam = (ttMode == "car" || ttMode == "motorcycle") ? "&traffic=true" : "";
                    string ttLang = DrivingDynamicsService.ToTomTomLanguage(DrivingDynamicsService.SelectedLanguageCode);
                    string url = string.Format(
                        CultureInfo.InvariantCulture,
                        "https://api.tomtom.com/routing/1/calculateRoute/{0},{1}:{2},{3}/json?travelMode={4}{5}&routeType=fastest&maxAlternatives=2&instructionsType=text&language={6}&key={7}",
                        fLatS, fLonS, tLatS, tLonS, ttMode, trafficParam, ttLang, Uri.EscapeDataString(tomTomKey));
                    string raw = await GetStringWithRetryAsync(url);
                    JsonObject root = JsonObject.Parse(raw);
                    JsonArray ttRoutes = root.GetNamedArray("routes");
                    JsonObject r0 = ttRoutes.GetObjectAt(0);
                    double bestTtScore = double.PositiveInfinity;
                    for (uint ri = 0; ri < ttRoutes.Count; ri++)
                    {
                        JsonObject cand = ttRoutes.GetObjectAt(ri);
                        double cDur = cand.GetNamedObject("summary").GetNamedNumber("travelTimeInSeconds");
                        int cTurns = (cand.ContainsKey("guidance") && cand.GetNamedObject("guidance").ContainsKey("instructions"))
                            ? cand.GetNamedObject("guidance").GetNamedArray("instructions").Count : 0;
                        double cScore = cDur + cTurns * 6.0;
                        if (cScore < bestTtScore) { bestTtScore = cScore; r0 = cand; }
                    }
                    JsonObject summary = r0.GetNamedObject("summary");
                    JsonArray ptsArr = r0.GetNamedArray("legs").GetObjectAt(0).GetNamedArray("points");
                    var pts = new List<BasicGeoposition>();
                    for (uint i = 0; i < ptsArr.Count; i++)
                    {
                        JsonObject p = ptsArr.GetObjectAt(i);
                        pts.Add(new BasicGeoposition { Latitude = p.GetNamedNumber("latitude"), Longitude = p.GetNamedNumber("longitude") });
                    }
                    var steps = new List<RouteStepItem>();
                    if (r0.ContainsKey("guidance") && r0.GetNamedObject("guidance").ContainsKey("instructions"))
                    {
                        JsonArray ins = r0.GetNamedObject("guidance").GetNamedArray("instructions");
                        for (uint i = 0; i < ins.Count; i++)
                        {
                            JsonObject s = ins.GetObjectAt(i);
                            JsonObject p = s.GetNamedObject("point");
                            double dOff = s.ContainsKey("routeOffsetInMeters") ? s.GetNamedNumber("routeOffsetInMeters") : 0;
                            steps.Add(new RouteStepItem
                            {
                                Instruction = s.ContainsKey("message") ? s.GetNamedString("message") : "Continue",
                                Road = s.ContainsKey("street") ? s.GetNamedString("street") : "",
                                Modifier = s.ContainsKey("maneuver") ? s.GetNamedString("maneuver").ToLowerInvariant() : "straight",
                                DistanceMeters = dOff,
                                Lat = p.GetNamedNumber("latitude"),
                                Lon = p.GetNamedNumber("longitude")
                            });
                        }
                    }
                    double ttDist = summary.GetNamedNumber("lengthInMeters");
                    double ttRawSec = summary.GetNamedNumber("travelTimeInSeconds");
                    double ttCalSec = DrivingDynamicsService.CalibrateRouteDurationSeconds(
                        ttDist, ttRawSec, mode, steps.Count, !string.IsNullOrEmpty(trafficParam));
                    var ttRes = new NavRouteResult
                    {
                        Points = pts,
                        Steps = steps,
                        TotalDistanceMeters = ttDist,
                        TotalDurationSeconds = ttCalSec,
                        SourceLabel = string.IsNullOrEmpty(trafficParam) ? "TomTom" : "Live traffic"
                    };
                    OfflineRoadRouter.SaveRouteToCache(fLat, fLon, tLat, tLon, mode, ttRes);
                    return ttRes;
                }
                catch { }
            }

            // 2. Free OpenStreetMap OSRM Routing (HTTP + HTTPS mirrors for W10M 1511/1607 TLS compatibility)
            string prof = mode == "Walk" ? "foot" : (mode == "Bike" ? "cycling" : "driving");
            string deProf = mode == "Walk" ? "routed-foot" : (mode == "Bike" ? "routed-bike" : "routed-car");
            string[] osrmUrls = new string[]
            {
                string.Format(CultureInfo.InvariantCulture, "http://routing.openstreetmap.de/{0}/route/v1/driving/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=true", deProf, fLonS, fLatS, tLonS, tLatS),
                string.Format(CultureInfo.InvariantCulture, "http://router.project-osrm.org/route/v1/{0}/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=true", prof, fLonS, fLatS, tLonS, tLatS),
                string.Format(CultureInfo.InvariantCulture, "https://routing.openstreetmap.de/{0}/route/v1/driving/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=true", deProf, fLonS, fLatS, tLonS, tLatS),
                string.Format(CultureInfo.InvariantCulture, "https://router.project-osrm.org/route/v1/{0}/{1},{2};{3},{4}?overview=full&geometries=geojson&steps=true&alternatives=true", prof, fLonS, fLatS, tLonS, tLatS)
            };

            foreach (string url in osrmUrls)
            {
                try
                {
                    string raw = await GetStringWithRetryAsync(url);
                    JsonObject root = JsonObject.Parse(raw);
                    if (!root.ContainsKey("routes") || root["routes"].ValueType != JsonValueType.Array) continue;
                    JsonArray routes = root.GetNamedArray("routes");
                    if (routes.Count == 0) continue;
                    JsonObject r0 = routes.GetObjectAt(0);
                    double bestScore = double.PositiveInfinity;
                    for (uint ri = 0; ri < routes.Count; ri++)
                    {
                        JsonObject cand = routes.GetObjectAt(ri);
                        double dur = cand.ContainsKey("duration") ? cand.GetNamedNumber("duration") : 1e9;
                        double turnPen = 0.0;
                        if (cand.ContainsKey("legs") && cand["legs"].ValueType == JsonValueType.Array)
                        {
                            JsonArray cLegs = cand.GetNamedArray("legs");
                            if (cLegs.Count > 0 && cLegs.GetObjectAt(0).ContainsKey("steps"))
                            {
                                JsonArray cSteps = cLegs.GetObjectAt(0).GetNamedArray("steps");
                                for (uint si = 0; si < cSteps.Count; si++)
                                {
                                    JsonObject cs = cSteps.GetObjectAt(si);
                                    JsonObject cm = cs.GetNamedObject("maneuver");
                                    string ct = (cm.ContainsKey("type") && cm["type"].ValueType == JsonValueType.String) ? cm.GetNamedString("type") : "";
                                    string cmod = (cm.ContainsKey("modifier") && cm["modifier"].ValueType == JsonValueType.String) ? cm.GetNamedString("modifier") : "";
                                    double cd = (cs.ContainsKey("distance") && cs["distance"].ValueType == JsonValueType.Number) ? cs.GetNamedNumber("distance") : 0.0;
                                    if (ct == "turn" || ct == "end of road" || ct == "fork")
                                    {
                                        if (cmod.Contains("uturn")) turnPen += 20.0;
                                        else if (cmod.Contains("sharp")) turnPen += 14.0;
                                        else if (cmod.Contains("left") || cmod.Contains("right")) turnPen += 9.0;
                                        else turnPen += 3.0;
                                        if (cd > 1.0 && cd < 120.0) turnPen += 6.0;
                                    }
                                }
                            }
                        }
                        double score = dur + turnPen;
                        if (score < bestScore) { bestScore = score; r0 = cand; }
                    }
                    JsonArray coords = r0.GetNamedObject("geometry").GetNamedArray("coordinates");
                    var pts = new List<BasicGeoposition>();
                    for (uint i = 0; i < coords.Count; i++)
                    {
                        JsonArray c = coords.GetArrayAt(i);
                        pts.Add(new BasicGeoposition { Latitude = c.GetNumberAt(1), Longitude = c.GetNumberAt(0) });
                    }
                    var steps = new List<RouteStepItem>();
                    if (r0.ContainsKey("legs") && r0["legs"].ValueType == JsonValueType.Array)
                    {
                        JsonArray legs = r0.GetNamedArray("legs");
                        if (legs.Count > 0 && legs.GetObjectAt(0).ContainsKey("steps"))
                        {
                            JsonArray sArr = legs.GetObjectAt(0).GetNamedArray("steps");
                            for (uint i = 0; i < sArr.Count; i++)
                            {
                                JsonObject s = sArr.GetObjectAt(i);
                                JsonObject m = s.GetNamedObject("maneuver");
                                JsonArray loc = m.GetNamedArray("location");
                                string mod = (m.ContainsKey("modifier") && m["modifier"].ValueType == JsonValueType.String) ? m.GetNamedString("modifier") : "straight";
                                string mtype = (m.ContainsKey("type") && m["type"].ValueType == JsonValueType.String) ? m.GetNamedString("type") : "";
                                string road = (s.ContainsKey("name") && s["name"].ValueType == JsonValueType.String) ? s.GetNamedString("name") : "";
                                if (string.IsNullOrEmpty(road) && s.ContainsKey("ref") && s["ref"].ValueType == JsonValueType.String)
                                    road = s.GetNamedString("ref");
                                int exitNum = (m.ContainsKey("exit") && m["exit"].ValueType == JsonValueType.Number) ? (int)m.GetNamedNumber("exit") : 0;
                                string txt;
                                if ((mtype == "roundabout" || mtype == "rotary") && exitNum > 0)
                                {
                                    txt = "Take exit " + exitNum.ToString(CultureInfo.InvariantCulture) + " at roundabout";
                                    if (!string.IsNullOrEmpty(road)) txt += " onto " + road;
                                }
                                else
                                {
                                    txt = LocalizationService.FormatManeuver(string.IsNullOrEmpty(mtype) ? "turn" : mtype, mod, road);
                                }
                                double sDist = (s.ContainsKey("distance") && s["distance"].ValueType == JsonValueType.Number) ? s.GetNamedNumber("distance") : 0.0;
                                if (steps.Count > 0 && mtype != "arrive" && mtype != "roundabout" && mod == "straight" && sDist < 35.0 &&
                                    string.Equals(steps[steps.Count - 1].Road, road, StringComparison.OrdinalIgnoreCase))
                                {
                                    steps[steps.Count - 1].DistanceMeters += sDist;
                                    continue;
                                }
                                string lanesStr = ParseOsrmLanes(s);
                                if (string.IsNullOrEmpty(lanesStr)) lanesStr = InferLanesFromModifier(mod);
                                steps.Add(new RouteStepItem
                                {
                                    Instruction = txt,
                                    Road = road,
                                    Modifier = mod,
                                    DistanceMeters = sDist,
                                    Lat = loc.GetNumberAt(1),
                                    Lon = loc.GetNumberAt(0),
                                    Lanes = lanesStr
                                });
                            }
                        }
                    }
                    double osrmDist = r0.GetNamedNumber("distance");
                    double osrmRaw = r0.GetNamedNumber("duration");
                    double osrmCal = DrivingDynamicsService.CalibrateRouteDurationSeconds(
                        osrmDist, osrmRaw, mode, steps.Count, false);
                    var osrmRes = new NavRouteResult
                    {
                        Points = pts,
                        Steps = steps,
                        TotalDistanceMeters = osrmDist,
                        TotalDurationSeconds = osrmCal,
                        SourceLabel = "OpenStreetMap"
                    };
                    OfflineRoadRouter.SaveRouteToCache(fLat, fLon, tLat, tLon, mode, osrmRes);
                    return osrmRes;
                }
                catch { }
            }

            // 3. On-device Offline A* Road Routing (downloaded district road graphs + cached routes, W10M 1511+)
            var offlineRoad = OfflineRoadRouter.TryRouteOffline(fLat, fLon, tLat, tLon, mode);
            if (offlineRoad != null) return offlineRoad;

            // 4. Offline Direct Fallback (only if offline AND outside downloaded district road packs)
            double dLat = (tLat - fLat) * Math.PI / 180.0;
            double dLon = (tLon - fLon) * Math.PI / 180.0;
            double a = Math.Sin(dLat / 2) * Math.Sin(dLat / 2) +
                Math.Cos(fLat * Math.PI / 180.0) * Math.Cos(tLat * Math.PI / 180.0) *
                Math.Sin(dLon / 2) * Math.Sin(dLon / 2);
            double distM = 2.0 * 6371000.0 * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1.0 - a));
            double speedMps = mode == "Walk" ? 1.35 : (mode == "Motorcycle" ? 13.5 : 12.5);
            return new NavRouteResult
            {
                Points = new List<BasicGeoposition>
                {
                    new BasicGeoposition { Latitude = fLat, Longitude = fLon },
                    new BasicGeoposition { Latitude = tLat, Longitude = tLon }
                },
                Steps = new List<RouteStepItem>
                {
                    new RouteStepItem { Instruction = "Head toward destination", Road = "", Modifier = "straight", DistanceMeters = distM, Lat = tLat, Lon = tLon }
                },
                TotalDistanceMeters = distM,
                TotalDurationSeconds = Math.Max(60.0, distM / speedMps),
                SourceLabel = "Offline direct"
            };
        }

        public async Task<List<OfflineRegionItem>> FetchOfflineCatalogueAsync()
        {
            var list = new List<OfflineRegionItem>();
            // 1. Fetch static world-catalog.json FIRST (zero api.github.com rate limit, all continents & subdivisions!)
            try
            {
                string catRaw = await FetchStringSmartAsync("https://github.com/Makarand9/MonoBeam/releases/download/map-packs/world-catalog.json");
                JsonObject catObj;
                if (JsonObject.TryParse(catRaw, out catObj) && catObj.ContainsKey("packs"))
                {
                    JsonArray arr = catObj.GetNamedArray("packs");
                    for (uint i = 0; i < arr.Count; i++)
                    {
                        JsonObject o = arr.GetObjectAt(i);
                        string slug = (o.ContainsKey("slug") && o["slug"].ValueType == JsonValueType.String) ? o.GetNamedString("slug") : "";
                        if (string.IsNullOrWhiteSpace(slug)) continue;
                        string gUrl = (o.ContainsKey("w10mUrl") && o["w10mUrl"].ValueType == JsonValueType.String) ? o.GetNamedString("w10mUrl") : "";
                        string tUrl = (o.ContainsKey("tilesUrl") && o["tilesUrl"].ValueType == JsonValueType.String) ? o.GetNamedString("tilesUrl") : "";
                        string pUrl = (o.ContainsKey("placesUrl") && o["placesUrl"].ValueType == JsonValueType.String) ? o.GetNamedString("placesUrl") : "";
                        if (string.IsNullOrWhiteSpace(gUrl) && string.IsNullOrWhiteSpace(tUrl)) continue;
                        string nm = (o.ContainsKey("name") && o["name"].ValueType == JsonValueType.String) ? o.GetNamedString("name") : slug;
                        string country = (o.ContainsKey("country") && o["country"].ValueType == JsonValueType.String) ? o.GetNamedString("country") : "";
                        string disp = (!string.IsNullOrWhiteSpace(country) && !string.Equals(country, nm, StringComparison.OrdinalIgnoreCase)) ? (country + " — " + nm) : nm;
                        long tSz = (o.ContainsKey("tilesSize") && o["tilesSize"].ValueType == JsonValueType.Number) ? (long)o.GetNamedNumber("tilesSize") : 0L;
                        long gSz = (o.ContainsKey("w10mSize") && o["w10mSize"].ValueType == JsonValueType.Number) ? (long)o.GetNamedNumber("w10mSize") : 0L;
                        long pSz = (o.ContainsKey("placesSize") && o["placesSize"].ValueType == JsonValueType.Number) ? (long)o.GetNamedNumber("placesSize") : 0L;
                        long sz = (tSz > 0 ? tSz : 0L) + (gSz > 0 ? gSz : 0L) + (pSz > 0 ? pSz : 0L);
                        string upd = (o.ContainsKey("updatedAt") && o["updatedAt"].ValueType == JsonValueType.String) ? o.GetNamedString("updatedAt") : "";
                        bool dl = File.Exists(OfflineRoadRouter.GetGraphPath(slug));
                        list.Add(new OfflineRegionItem
                        {
                            Slug = slug,
                            DisplayName = disp,
                            DownloadUrl = !string.IsNullOrWhiteSpace(tUrl) ? tUrl : gUrl,
                            GraphUrl = gUrl,
                            PlacesUrl = pUrl,
                            SizeBytes = sz,
                            UpdatedAt = upd,
                            IsDownloaded = dl
                        });
                    }
                }
            }
            catch { }
            if (list.Count > 0) return list;
            StorageFolder folder = await ApplicationData.Current.LocalFolder.CreateFolderAsync("OfflineMaps", CreationCollisionOption.OpenIfExists);
            try
            {
                string raw = null;
                try { raw = await FetchStringSmartAsync("https://api.github.com/repos/Makarand9/MonoBeam/releases/tags/map-packs"); } catch { }
                if (string.IsNullOrWhiteSpace(raw))
                    raw = await FetchStringSmartAsync("https://api.github.com/repos/Makarand9/QuestMap/releases/tags/map-packs");
                JsonObject root = JsonObject.Parse(raw);
                JsonArray assets = root.GetNamedArray("assets");
                for (uint i = 0; i < assets.Count; i++)
                {
                    JsonObject a = assets.GetObjectAt(i);
                    string name = a.GetNamedString("name");
                    if (!name.EndsWith("-tiles.pmtiles") && !name.EndsWith(".mbtiles")) continue;
                    string slug = name.Replace("-tiles.pmtiles", "").Replace(".mbtiles", "");
                    string nice = slug.Replace("-", " ");
                    nice = char.ToUpper(nice[0]) + nice.Substring(1);
                    IStorageItem existing = await folder.TryGetItemAsync(name);
                    list.Add(new OfflineRegionItem
                    {
                        Slug = slug,
                        DisplayName = nice,
                        DownloadUrl = a.GetNamedString("browser_download_url"),
                        SizeBytes = (long)a.GetNamedNumber("size"),
                        UpdatedAt = a.GetNamedString("updated_at").Substring(0, 10),
                        IsDownloaded = existing != null,
                        IsFolder = false
                    });
                }
            }
            catch { }
            return list;
        }

        public async Task<bool> DeleteOfflinePackAsync(OfflineRegionItem item)
        {
            try
            {
                StorageFolder folder = await ApplicationData.Current.LocalFolder.CreateFolderAsync("OfflineMaps", CreationCollisionOption.OpenIfExists);
                IStorageItem f = await folder.TryGetItemAsync(item.Slug + "-tiles.pmtiles");
                if (f != null) await f.DeleteAsync();
                item.IsDownloaded = false;
                return true;
            }
            catch { return false; }
        }

        // Streams directly to disk in 64 KB chunks (never runs out of RAM on Lumia!) with live progress callback
        public async Task<bool> DownloadOfflinePackAsync(OfflineRegionItem item, Action<double, long, long> onProgress)
        {
            try
            {
                StorageFolder folder = await ApplicationData.Current.LocalFolder.CreateFolderAsync("OfflineMaps", CreationCollisionOption.OpenIfExists);
                string fileName = item.Slug + "-tiles.pmtiles";
                StorageFile file = await folder.CreateFileAsync(fileName, CreationCollisionOption.ReplaceExisting);

                if (BluetoothBridgeClient.Instance.IsConnected)
                {
                    long totalEst = item.SizeBytes > 0 ? item.SizeBytes : 1;
                    using (Stream fileStream = await file.OpenStreamForWriteAsync())
                    {
                        bool btOk = await BluetoothBridgeClient.Instance.DownloadToStreamAsync(
                            item.DownloadUrl,
                            fileStream,
                            (rec, tot) =>
                            {
                                long denom = tot > 0 ? tot : totalEst;
                                double pct = Math.Min(100.0, (rec * 100.0) / Math.Max(1, denom));
                                onProgress?.Invoke(pct, rec, denom);
                            });
                        if (!btOk) return false;
                    }
                }
                else
                using (HttpResponseMessage resp = await _http.GetAsync(item.DownloadUrl, HttpCompletionOption.ResponseHeadersRead))
                {
                    if (!resp.IsSuccessStatusCode) return false;
                    long total = resp.Content.Headers.ContentLength ?? item.SizeBytes;
                    if (total <= 0) total = 1;

                    using (Stream netStream = await resp.Content.ReadAsStreamAsync())
                    using (Stream fileStream = await file.OpenStreamForWriteAsync())
                    {
                        byte[] buf = new byte[64 * 1024];
                        long received = 0;
                        int read;
                        long lastReport = 0;
                        while ((read = await netStream.ReadAsync(buf, 0, buf.Length)) > 0)
                        {
                            await fileStream.WriteAsync(buf, 0, read);
                            received += read;
                            if (received - lastReport >= 256 * 1024 || received >= total)
                            {
                                lastReport = received;
                                double pct = Math.Min(100.0, (received * 100.0) / total);
                                if (onProgress != null) onProgress(pct, received, total);
                            }
                        }
                    }
                }
                // Also grab pre-built offline A* road graph from MonoBeam map-packs (zero Overpass timeouts!)
                try
                {
                    string gUrl = !string.IsNullOrWhiteSpace(item.GraphUrl) ? item.GraphUrl : ("https://github.com/Makarand9/MonoBeam/releases/download/map-packs/" + item.Slug + "-w10m-graph.txt");
                    string gPathBt = OfflineRoadRouter.GetGraphPath(item.Slug);
                    if (BluetoothBridgeClient.Instance.IsConnected)
                    {
                        await BluetoothBridgeClient.Instance.DownloadToFileAsync(gUrl, gPathBt);
                    }
                    else
                    using (HttpResponseMessage gResp = await _http.GetAsync(gUrl, HttpCompletionOption.ResponseHeadersRead))
                    {
                        if (gResp.IsSuccessStatusCode)
                        {
                            string gPath = OfflineRoadRouter.GetGraphPath(item.Slug);
                            using (Stream gs = await gResp.Content.ReadAsStreamAsync())
                            using (FileStream fs = File.Create(gPath))
                            {
                                await gs.CopyToAsync(fs);
                            }
                        }
                    }
                }
                catch { }
                // Also grab full-OSM <slug>-places.gz offline search index (~2-4 MB)
                try
                {
                    string pUrl = !string.IsNullOrWhiteSpace(item.PlacesUrl) ? item.PlacesUrl : ("https://github.com/Makarand9/MonoBeam/releases/download/map-packs/" + item.Slug + "-places.gz");
                    if (BluetoothBridgeClient.Instance.IsConnected)
                    {
                        string pDirBt = Path.Combine(Windows.Storage.ApplicationData.Current.LocalFolder.Path, "offline_places");
                        Directory.CreateDirectory(pDirBt);
                        await BluetoothBridgeClient.Instance.DownloadToFileAsync(pUrl, Path.Combine(pDirBt, item.Slug + "-places.gz"));
                    }
                    else
                    using (HttpResponseMessage pResp = await _http.GetAsync(pUrl, HttpCompletionOption.ResponseHeadersRead))
                    {
                        if (pResp.IsSuccessStatusCode)
                        {
                            string pDir = Path.Combine(Windows.Storage.ApplicationData.Current.LocalFolder.Path, "offline_places");
                            Directory.CreateDirectory(pDir);
                            string pPath = Path.Combine(pDir, item.Slug + "-places.gz");
                            using (Stream ps = await pResp.Content.ReadAsStreamAsync())
                            using (FileStream fs = File.Create(pPath))
                            {
                                await ps.CopyToAsync(fs);
                            }
                        }
                    }
                }
                catch { }
                item.IsDownloaded = true;
                return true;
            }
            catch { return false; }
        }

        public async Task<List<PlaceItem>> SearchNearbyTomTomAsync(string category, double lat, double lon, string tomTomKey)
        {
            var results = new List<PlaceItem>();
            if (!string.IsNullOrWhiteSpace(tomTomKey))
            try
            {
                string cat = (category ?? "restaurants").Trim().ToLowerInvariant();
                string q = cat;
                if (cat == "restaurants" || cat == "restaurant") q = "restaurant";
                else if (cat == "petrol" || cat == "fuel" || cat == "gas") q = "petrol pump";
                else if (cat == "hotels" || cat == "hotel") q = "hotel";
                else if (cat == "groceries" || cat == "grocery") q = "supermarket";
                else if (cat == "coffee" || cat == "cafe") q = "cafe";
                else if (cat == "restrooms" || cat == "toilets") q = "public toilet";
                else if (cat == "transit") q = "bus station";

                string url = string.Format(
                    CultureInfo.InvariantCulture,
                    (cat == "atm" ? "https://api.tomtom.com/search/2/categorySearch/cash%20dispenser.json?lat={1}&lon={2}&radius=15000&limit=12&categorySet=7397,7328&key={3}" : "https://api.tomtom.com/search/2/search/{0}.json?lat={1}&lon={2}&radius=15000&limit=10&key={3}"),
                    Uri.EscapeDataString(q),
                    lat.ToString(CultureInfo.InvariantCulture),
                    lon.ToString(CultureInfo.InvariantCulture),
                    Uri.EscapeDataString(tomTomKey.Trim()));
                string body = await FetchStringSmartAsync(url);
                JsonObject root;
                if (!JsonObject.TryParse(body, out root) || !root.ContainsKey("results")) return results;
                JsonArray arr = root.GetNamedArray("results");
                for (uint i = 0; i < arr.Count; i++)
                {
                    JsonObject r = arr.GetObjectAt(i);
                    if (!r.ContainsKey("position")) continue;
                    JsonObject pos = r.GetNamedObject("position");
                    double plat = pos.GetNamedNumber("lat");
                    double plon = pos.GetNamedNumber("lon");
                    string name = category;
                    if (r.ContainsKey("poi") && r.GetNamedObject("poi").ContainsKey("name"))
                        name = r.GetNamedObject("poi").GetNamedString("name");
                    else if (r.ContainsKey("address") && r.GetNamedObject("address").ContainsKey("freeformAddress"))
                        name = r.GetNamedObject("address").GetNamedString("freeformAddress");
                    double distM = 0;
                    if (r.ContainsKey("dist")) distM = r.GetNamedNumber("dist");
                    string distText = distM < 1000 ? string.Format("{0:0} m away", distM) : string.Format(CultureInfo.InvariantCulture, "{0:0.0} km away", distM / 1000.0);
                    if (!results.Any(x => string.Equals(x.Name, name, StringComparison.OrdinalIgnoreCase)))
                        results.Add(new PlaceItem { Name = name, Subtitle = category + " \u00B7 " + distText, Lat = plat, Lon = plon });
                }
            }
            catch { }
            if (results.Count == 0)
            {
                try
                {
                    string catLow = (category ?? "restaurants").Trim().ToLowerInvariant();
                    string[] wants;
                    if (catLow == "restaurants" || catLow == "restaurant") wants = new[] { "restaurant" };
                    else if (catLow == "petrol" || catLow == "fuel" || catLow == "gas") wants = new[] { "petrol" };
                    else if (catLow == "hotels" || catLow == "hotel") wants = new[] { "hotel" };
                    else if (catLow == "groceries" || catLow == "grocery") wants = new[] { "groceries", "mall" };
                    else if (catLow == "coffee" || catLow == "cafe") wants = new[] { "coffee" };
                    else if (catLow == "restrooms" || catLow == "toilets") wants = new[] { "restroom" };
                    else if (catLow == "parking") wants = new[] { "parking" };
                    else if (catLow == "parks" || catLow == "park") wants = new[] { "park" };
                    else if (catLow == "atm") wants = new[] { "atm" };
                    else if (catLow == "transit") wants = new[] { "transit", "airport" };
                    else wants = new[] { catLow };

                    string pDir = Path.Combine(Windows.Storage.ApplicationData.Current.LocalFolder.Path, "offline_places");
                    if (Directory.Exists(pDir))
                    {
                        var found = new List<Tuple<double, PlaceItem>>();
                        foreach (string gzFile in Directory.GetFiles(pDir, "*-places.gz"))
                        {
                            using (FileStream fs = File.OpenRead(gzFile))
                            using (GZipStream gz = new GZipStream(fs, CompressionMode.Decompress))
                            using (StreamReader sr = new StreamReader(gz))
                            {
                                string line;
                                while ((line = sr.ReadLine()) != null)
                                {
                                    string[] p = line.Split('|');
                                    if (p.Length < 4) continue;
                                    string c = p[1].ToLowerInvariant();
                                    bool ok = false;
                                    for (int wi = 0; wi < wants.Length; wi++) { if (c.IndexOf(wants[wi], StringComparison.OrdinalIgnoreCase) >= 0) { ok = true; break; } }
                                    if (!ok) continue;
                                    double plat, plon;
                                    if (!double.TryParse(p[2], NumberStyles.Any, CultureInfo.InvariantCulture, out plat)) continue;
                                    if (!double.TryParse(p[3], NumberStyles.Any, CultureInfo.InvariantCulture, out plon)) continue;
                                    if (Math.Abs(plat - lat) > 0.16 || Math.Abs(plon - lon) > 0.16) continue;
                                    double dM = HaversineMeters(lat, lon, plat, plon);
                                    if (dM > 15000.0) continue;
                                    string dTxt = dM < 1000.0 ? ((int)dM + " m away") : ((dM / 1000.0).ToString("0.0", CultureInfo.InvariantCulture) + " km away");
                                    found.Add(Tuple.Create(dM, new PlaceItem { Name = p[0], Subtitle = "Offline " + p[1] + " · " + dTxt, Lat = plat, Lon = plon }));
                                }
                            }
                        }
                        foreach (var item in found.OrderBy(t => t.Item1).Take(8))
                        {
                            if (!results.Any(x => string.Equals(x.Name, item.Item2.Name, StringComparison.OrdinalIgnoreCase)))
                                results.Add(item.Item2);
                        }
                    }
                }
                catch { }
            }
            return results;
        }

        public async Task<int> FetchPostedSpeedLimitKmhAsync(double lat, double lon, string tomTomKey)
        {
            if (string.IsNullOrWhiteSpace(tomTomKey)) return 0;
            try
            {
                string fields = Uri.EscapeDataString("{route{properties{speedLimits{value,unit}}}}");
                string url = string.Format(
                    CultureInfo.InvariantCulture,
                    "https://api.tomtom.com/snap-to-roads/1/snap-to-roads?points={0},{1}&fields={2}&key={3}",
                    lon.ToString(CultureInfo.InvariantCulture),
                    lat.ToString(CultureInfo.InvariantCulture),
                    fields,
                    Uri.EscapeDataString(tomTomKey.Trim()));
                string body = await FetchStringSmartAsync(url);
                JsonObject root;
                if (!JsonObject.TryParse(body, out root) || !root.ContainsKey("route")) return 0;
                JsonArray routeArr = root.GetNamedArray("route");
                if (routeArr.Count == 0) return 0;
                JsonObject r0 = routeArr.GetObjectAt(0);
                if (!r0.ContainsKey("properties")) return 0;
                JsonObject props = r0.GetNamedObject("properties");
                if (!props.ContainsKey("speedLimits")) return 0;
                JsonObject sl = props.GetNamedObject("speedLimits");
                if (!sl.ContainsKey("value")) return 0;
                double v = sl.GetNamedNumber("value");
                string unit = sl.ContainsKey("unit") ? sl.GetNamedString("unit").ToUpperInvariant() : "KMPH";
                int kmh = (unit.Contains("MPH") && !unit.Contains("KMPH")) ? (int)Math.Round(v * 1.60934) : (int)Math.Round(v);
                if (kmh >= 20 && kmh <= 140) return kmh;
            }
            catch { }
            return 0;
        }
    
        private static double HaversineMeters(double lat1, double lon1, double lat2, double lon2)
        {
            double dLat = (lat2 - lat1) * Math.PI / 180.0;
            double dLon = (lon2 - lon1) * Math.PI / 180.0;
            double a = Math.Sin(dLat / 2.0) * Math.Sin(dLat / 2.0) +
                       Math.Cos(lat1 * Math.PI / 180.0) * Math.Cos(lat2 * Math.PI / 180.0) *
                       Math.Sin(dLon / 2.0) * Math.Sin(dLon / 2.0);
            return 2.0 * 6371000.0 * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1.0 - a));
        }
}
}
