using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using Windows.Data.Json;
using Windows.Storage;

namespace MonoBeamW10M.Services
{
    public class TimelineEntryItem
    {
        public string Id { get; set; }
        public long StartMs { get; set; }
        public long EndMs { get; set; }
        public string PlaceName { get; set; }
        public string CityName { get; set; }
        public double Lat { get; set; }
        public double Lon { get; set; }
        public double DistanceKm { get; set; }
        public int DurationMin { get; set; }
        public string Mode { get; set; }
        public int AvgSpeedKmh { get; set; }
        public int OledMinutes { get; set; }
        public string Summary { get; set; }
        public string Note { get; set; }
    }

    public class FuelFillUpItem
    {
        public string Id { get; set; }
        public long TimestampMs { get; set; }
        public double OdometerKm { get; set; }
        public double Liters { get; set; }
        public double TotalCostInr { get; set; }
    }

    public class TimelineService
    {
        private static readonly DateTime UnixEpochUtc = new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc);
        public static long NowUnixMs() { return (long)(DateTime.UtcNow - UnixEpochUtc).TotalMilliseconds; }
        public static DateTime LocalFromUnixMs(long ms) { return UnixEpochUtc.AddMilliseconds(ms).ToLocalTime(); }
        public static DateTime UtcFromUnixMs(long ms) { return UnixEpochUtc.AddMilliseconds(ms); }

        private readonly string _entriesPath;
        private readonly string _fuelPath;
        public List<TimelineEntryItem> Entries { get; private set; }
        public List<FuelFillUpItem> FuelLogs { get; private set; }

        public bool Enabled
        {
            get
            {
                var v = ApplicationData.Current.LocalSettings.Values;
                if (v.ContainsKey("timeline_enabled") && v["timeline_enabled"] is bool)
                    return (bool)v["timeline_enabled"];
                return true;
            }
            set
            {
                ApplicationData.Current.LocalSettings.Values["timeline_enabled"] = value;
            }
        }

        public TimelineService()
        {
            string folder = ApplicationData.Current.LocalFolder.Path;
            _entriesPath = Path.Combine(folder, "monobeam_timeline.json");
            _fuelPath = Path.Combine(folder, "monobeam_fuel.json");
            Entries = LoadEntries();
            FuelLogs = LoadFuelLogs();
        }

        public void RecordTrip(string placeName, string subtitle, double lat, double lon, double distanceKm, int durationMin, string mode, long startMs, long endMs, int oledMinutes)
        {
            if (!Enabled) return;
            string cleanName = string.IsNullOrWhiteSpace(placeName) ? "Destination" : placeName.Trim();
            string city = ExtractCity(subtitle, cleanName);
            int safeDur = Math.Max(1, durationMin);
            double safeDist = Math.Max(0.1, distanceKm);
            int avgSpd = (int)Math.Round(safeDist / (safeDur / 60.0));
            if (avgSpd < 1) avgSpd = 1;
            if (avgSpd > 160) avgSpd = 160;
            string verb = (mode == "Walk") ? "Walked" : ((mode == "Bike" || mode == "Motorcycle") ? "Rode" : "Drove");
            string summary = string.Format(CultureInfo.InvariantCulture, "{0} {1:0.0} km to {2} in {3} min \u00B7 avg {4} km/h", verb, safeDist, cleanName, safeDur, avgSpd);

            var item = new TimelineEntryItem
            {
                Id = Guid.NewGuid().ToString("N"),
                StartMs = startMs,
                EndMs = endMs,
                PlaceName = cleanName,
                CityName = city,
                Lat = lat,
                Lon = lon,
                DistanceKm = safeDist,
                DurationMin = safeDur,
                Mode = string.IsNullOrWhiteSpace(mode) ? "Drive" : mode,
                AvgSpeedKmh = avgSpd,
                OledMinutes = Math.Max(0, oledMinutes),
                Summary = summary,
                Note = ""
            };
            Entries.Insert(0, item);
            if (Entries.Count > 2000) Entries.RemoveRange(2000, Entries.Count - 2000);
            SaveEntries();
        }

        public void UpdateNote(string id, string note)
        {
            var e = Entries.FirstOrDefault(x => x.Id == id);
            if (e != null)
            {
                e.Note = (note ?? "").Trim();
                SaveEntries();
            }
        }

        public void DeleteEntry(string id)
        {
            Entries.RemoveAll(x => x.Id == id);
            SaveEntries();
        }

        public int DeleteDay(string dayKey)
        {
            int before = Entries.Count;
            Entries.RemoveAll(x => DateKeyFromMs(x.StartMs) == dayKey);
            SaveEntries();
            return before - Entries.Count;
        }

        public int ManualDeleteOlderThan(int months)
        {
            long cutoff = NowUnixMs() - ((long)months * 30L * 24L * 3600L * 1000L);
            int before = Entries.Count;
            Entries.RemoveAll(x => x.EndMs < cutoff);
            SaveEntries();
            return before - Entries.Count;
        }

        public void AddFuelFillUp(double odometerKm, double liters, double totalCostInr)
        {
            if (odometerKm <= 0 || liters <= 0 || totalCostInr <= 0) return;
            FuelLogs.Add(new FuelFillUpItem
            {
                Id = Guid.NewGuid().ToString("N"),
                TimestampMs = NowUnixMs(),
                OdometerKm = odometerKm,
                Liters = liters,
                TotalCostInr = totalCostInr
            });
            FuelLogs = FuelLogs.OrderByDescending(f => f.OdometerKm).Take(500).ToList();
            SaveFuelLogs();
        }

        public void DeleteFuelFillUp(string id)
        {
            FuelLogs.RemoveAll(x => x.Id == id);
            SaveFuelLogs();
        }

        public async Task<string> ExportLocalAsync(string format)
        {
            try
            {
                string stamp = DateTime.Now.ToString("yyyyMMdd_HHmm", CultureInfo.InvariantCulture);
                bool isGpx = string.Equals(format, "gpx", StringComparison.OrdinalIgnoreCase);
                string fileName = isGpx ? ("MonoBeam_Timeline_" + stamp + ".gpx") : ("MonoBeam_Timeline_" + stamp + ".json");
                string content = isGpx ? BuildGpx() : BuildEntriesJson();
                StorageFile file = await ApplicationData.Current.LocalFolder.CreateFileAsync(fileName, CreationCollisionOption.ReplaceExisting);
                await FileIO.WriteTextAsync(file, content);
                return "Saved " + fileName;
            }
            catch
            {
                return "Export failed";
            }
        }

        public static string DateKeyFromMs(long ms)
        {
            return LocalFromUnixMs(ms).ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
        }

        public static string TimeFromMs(long ms)
        {
            return LocalFromUnixMs(ms).ToString("HH:mm", CultureInfo.InvariantCulture);
        }

        public static string DateTimeShortFromMs(long ms)
        {
            return LocalFromUnixMs(ms).ToString("d MMM \u00B7 HH:mm", CultureInfo.InvariantCulture);
        }

        private string ExtractCity(string subtitle, string fallback)
        {
            if (string.IsNullOrWhiteSpace(subtitle)) return fallback.Length > 32 ? fallback.Substring(0, 32) : fallback;
            var parts = subtitle.Split(',').Select(s => s.Trim()).Where(s => !string.IsNullOrEmpty(s) && !s.StartsWith("Synced") && !s.Contains("away")).ToList();
            string res = parts.Count >= 2 ? parts[parts.Count - 2] : (parts.Count == 1 ? parts[0] : fallback);
            return res.Length > 32 ? res.Substring(0, 32) : res;
        }

        private string BuildGpx()
        {
            var sb = new StringBuilder();
            sb.AppendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
            sb.AppendLine("<gpx version=\"1.1\" creator=\"MonoBeam-W10M\">");
            foreach (var e in Entries)
            {
                string safeName = (e.PlaceName ?? "").Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;");
                string descRaw = (e.Summary ?? "") + (string.IsNullOrWhiteSpace(e.Note) ? "" : (" - " + e.Note));
                string safeDesc = descRaw.Replace("&", "&amp;").Replace("<", "&lt;").Replace(">", "&gt;");
                string iso = UtcFromUnixMs(e.StartMs).ToString("yyyy-MM-ddTHH:mm:ssZ", CultureInfo.InvariantCulture);
                sb.AppendFormat(CultureInfo.InvariantCulture, "  <wpt lat=\"{0}\" lon=\"{1}\"><time>{2}</time><name>{3}</name><desc>{4}</desc></wpt>\n", e.Lat, e.Lon, iso, safeName, safeDesc);
            }
            sb.AppendLine("</gpx>");
            return sb.ToString();
        }

        private string BuildEntriesJson()
        {
            var arr = new JsonArray();
            foreach (var e in Entries)
            {
                var o = new JsonObject();
                o.SetNamedValue("id", JsonValue.CreateStringValue(e.Id ?? ""));
                o.SetNamedValue("startMs", JsonValue.CreateNumberValue(e.StartMs));
                o.SetNamedValue("endMs", JsonValue.CreateNumberValue(e.EndMs));
                o.SetNamedValue("placeName", JsonValue.CreateStringValue(e.PlaceName ?? ""));
                o.SetNamedValue("cityName", JsonValue.CreateStringValue(e.CityName ?? ""));
                o.SetNamedValue("lat", JsonValue.CreateNumberValue(e.Lat));
                o.SetNamedValue("lon", JsonValue.CreateNumberValue(e.Lon));
                o.SetNamedValue("distanceKm", JsonValue.CreateNumberValue(e.DistanceKm));
                o.SetNamedValue("durationMin", JsonValue.CreateNumberValue(e.DurationMin));
                o.SetNamedValue("mode", JsonValue.CreateStringValue(e.Mode ?? "Drive"));
                o.SetNamedValue("avgSpeedKmh", JsonValue.CreateNumberValue(e.AvgSpeedKmh));
                o.SetNamedValue("oledMinutes", JsonValue.CreateNumberValue(e.OledMinutes));
                o.SetNamedValue("summary", JsonValue.CreateStringValue(e.Summary ?? ""));
                o.SetNamedValue("note", JsonValue.CreateStringValue(e.Note ?? ""));
                arr.Add(o);
            }
            return arr.Stringify();
        }

        private void SaveEntries()
        {
            try { File.WriteAllText(_entriesPath, BuildEntriesJson(), Encoding.UTF8); } catch { }
        }

        private List<TimelineEntryItem> LoadEntries()
        {
            var list = new List<TimelineEntryItem>();
            try
            {
                if (!File.Exists(_entriesPath)) return list;
                string txt = File.ReadAllText(_entriesPath, Encoding.UTF8);
                JsonArray arr;
                if (!JsonArray.TryParse(txt, out arr)) return list;
                for (uint i = 0; i < arr.Count; i++)
                {
                    JsonObject o = arr.GetObjectAt(i);
                    list.Add(new TimelineEntryItem
                    {
                        Id = o.ContainsKey("id") ? o.GetNamedString("id") : Guid.NewGuid().ToString("N"),
                        StartMs = o.ContainsKey("startMs") ? (long)o.GetNamedNumber("startMs") : 0,
                        EndMs = o.ContainsKey("endMs") ? (long)o.GetNamedNumber("endMs") : 0,
                        PlaceName = o.ContainsKey("placeName") ? o.GetNamedString("placeName") : "Place",
                        CityName = o.ContainsKey("cityName") ? o.GetNamedString("cityName") : "",
                        Lat = o.ContainsKey("lat") ? o.GetNamedNumber("lat") : 0,
                        Lon = o.ContainsKey("lon") ? o.GetNamedNumber("lon") : 0,
                        DistanceKm = o.ContainsKey("distanceKm") ? o.GetNamedNumber("distanceKm") : 0,
                        DurationMin = o.ContainsKey("durationMin") ? (int)o.GetNamedNumber("durationMin") : 1,
                        Mode = o.ContainsKey("mode") ? o.GetNamedString("mode") : "Drive",
                        AvgSpeedKmh = o.ContainsKey("avgSpeedKmh") ? (int)o.GetNamedNumber("avgSpeedKmh") : 0,
                        OledMinutes = o.ContainsKey("oledMinutes") ? (int)o.GetNamedNumber("oledMinutes") : 0,
                        Summary = o.ContainsKey("summary") ? o.GetNamedString("summary") : "",
                        Note = o.ContainsKey("note") ? o.GetNamedString("note") : ""
                    });
                }
            }
            catch { }
            return list;
        }

        private void SaveFuelLogs()
        {
            try
            {
                var arr = new JsonArray();
                foreach (var f in FuelLogs)
                {
                    var o = new JsonObject();
                    o.SetNamedValue("id", JsonValue.CreateStringValue(f.Id ?? ""));
                    o.SetNamedValue("timestampMs", JsonValue.CreateNumberValue(f.TimestampMs));
                    o.SetNamedValue("odometerKm", JsonValue.CreateNumberValue(f.OdometerKm));
                    o.SetNamedValue("liters", JsonValue.CreateNumberValue(f.Liters));
                    o.SetNamedValue("totalCostInr", JsonValue.CreateNumberValue(f.TotalCostInr));
                    arr.Add(o);
                }
                File.WriteAllText(_fuelPath, arr.Stringify(), Encoding.UTF8);
            }
            catch { }
        }

        private List<FuelFillUpItem> LoadFuelLogs()
        {
            var list = new List<FuelFillUpItem>();
            try
            {
                if (!File.Exists(_fuelPath)) return list;
                string txt = File.ReadAllText(_fuelPath, Encoding.UTF8);
                JsonArray arr;
                if (!JsonArray.TryParse(txt, out arr)) return list;
                for (uint i = 0; i < arr.Count; i++)
                {
                    JsonObject o = arr.GetObjectAt(i);
                    list.Add(new FuelFillUpItem
                    {
                        Id = o.ContainsKey("id") ? o.GetNamedString("id") : Guid.NewGuid().ToString("N"),
                        TimestampMs = o.ContainsKey("timestampMs") ? (long)o.GetNamedNumber("timestampMs") : 0,
                        OdometerKm = o.ContainsKey("odometerKm") ? o.GetNamedNumber("odometerKm") : 0,
                        Liters = o.ContainsKey("liters") ? o.GetNamedNumber("liters") : 0,
                        TotalCostInr = o.ContainsKey("totalCostInr") ? o.GetNamedNumber("totalCostInr") : 0
                    });
                }
            }
            catch { }
            return list;
        }
    }
}
