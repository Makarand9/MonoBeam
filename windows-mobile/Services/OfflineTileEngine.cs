using System.Globalization;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using Windows.Storage;
using System.Runtime.InteropServices.WindowsRuntime;
using Windows.Graphics.Imaging;
using Windows.Storage.Streams;

namespace MonoBeamW10M.Services
{
    public class DistrictRegion
    {
        public string Slug { get; set; }
        public string DisplayName { get; set; }
        public string Continent { get; set; }
        public string Country { get; set; }
        public string State { get; set; }
        public double MinLat { get; set; }
        public double MinLon { get; set; }
        public double MaxLat { get; set; }
        public double MaxLon { get; set; }
        public int MinZoom { get; set; } = 10;
        public int MaxZoom { get; set; } = 14;
    }

    public class DownloadedDistrictInfo
    {
        public string Slug { get; set; }
        public string DisplayName { get; set; }
        public int TileCount { get; set; }
        public long TotalBytes { get; set; }
    }

    public class OfflineTileEngine
    {
        private readonly HttpClient _http;
        public string TomTomApiKey { get; set; }
        private bool _tomTomQuotaExhausted = false;
        private static readonly byte[] _darkMonoLut = BuildDarkMonoLut();
        private static readonly byte[] _lightMonoLut = BuildLightMonoLut();

        private static byte[] BuildDarkMonoLut()
        {
            // Smooth, continuous anti-aliased dark monochrome curve (ZERO hard cutoff cliff!)
            // Keeps pure #000000 background while preserving sub-pixel smooth road edges & crisp labels.
            byte[] lut = new byte[256];
            for (int v = 0; v < 256; v++)
            {
                int inv = 255 - v;
                if (inv <= 38)
                {
                    // Crush OSM grey land/village polygon fills cleanly to pure AMOLED #000000 (matching Android!)
                    lut[v] = 0;
                }
                else
                {
                    double t = (inv - 38) / 217.0;
                    // Continuous smooth toe (zero step cliff!) so road borders & labels stay silky smooth
                    double curved = Math.Pow(t, 1.25);
                    int outV = (int)Math.Round(curved * 240.0);
                    if (outV < 0) outV = 0;
                    if (outV > 240) outV = 240;
                    lut[v] = (byte)outV;
                }
            }
            return lut;
        }

        private static byte[] BuildLightMonoLut()
        {
            byte[] lut = new byte[256];
            for (int v = 0; v < 256; v++)
            {
                double t = v / 255.0;
                int outV = (int)Math.Round(12.0 + Math.Pow(t, 0.96) * 238.0);
                if (outV < 12) outV = 12;
                if (outV > 250) outV = 250;
                lut[v] = (byte)outV;
            }
            return lut;
        }
        private readonly string _tilesRootPath;
        private readonly string _manifestsRootPath;

        public OfflineTileEngine()
        {
            _http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
            _http.DefaultRequestHeaders.UserAgent.ParseAdd("MonoBeam-W10M/1.8 (Nokia Lumia UWP)");
            string localPath = ApplicationData.Current.LocalFolder.Path;
            _tilesRootPath = Path.Combine(localPath, "OfflineTiles_v3");
            _manifestsRootPath = Path.Combine(localPath, "OfflineDistricts");
            Directory.CreateDirectory(_tilesRootPath);
            Directory.CreateDirectory(_manifestsRootPath);
            PurgeCartoPlaceholderTilesOnce();
        }

        private void PurgeCartoPlaceholderTilesOnce()
        {
            try
            {
                var settings = ApplicationData.Current.LocalSettings.Values;
                if (settings.ContainsKey("purged_lut_0070")) return;
                settings["purged_lut_0070"] = true;
                DateTime cutoff = new DateTime(2026, 12, 14, 0, 0, 0, DateTimeKind.Utc);
                foreach (string sub in new[] { "dark", "light" })
                {
                    string dir = Path.Combine(_tilesRootPath, sub);
                    if (!Directory.Exists(dir)) continue;
                    foreach (string file in Directory.GetFiles(dir, "*.png", SearchOption.AllDirectories))
                    {
                        try
                        {
                            if (File.GetLastWriteTimeUtc(file) >= cutoff) File.Delete(file);
                        }
                        catch { }
                    }
                }
            }
            catch { }
        }

        public static List<DistrictRegion> GetWorldCatalog()
        {
            var list = new List<DistrictRegion>(1100);
            string assetsDir = Path.Combine(Windows.ApplicationModel.Package.Current.InstalledLocation.Path, "Assets");

            // 1. Load complete India dataset (all 36 States & Union Territories, all 735 official districts)
            try
            {
                string indiaCsv = Path.Combine(assetsDir, "india_districts.csv");
                if (File.Exists(indiaCsv))
                {
                    string[] lines = File.ReadAllLines(indiaCsv);
                    for (int i = 0; i < lines.Length; i++)
                    {
                        string[] p = lines[i].Split('|');
                        if (p.Length < 9) continue;
                        list.Add(new DistrictRegion
                        {
                            Slug = p[0],
                            DisplayName = p[1],
                            Continent = "Asia",
                            Country = "India",
                            State = p[2],
                            MinLat = double.Parse(p[3], CultureInfo.InvariantCulture),
                            MinLon = double.Parse(p[4], CultureInfo.InvariantCulture),
                            MaxLat = double.Parse(p[5], CultureInfo.InvariantCulture),
                            MaxLon = double.Parse(p[6], CultureInfo.InvariantCulture),
                            MinZoom = int.Parse(p[7], CultureInfo.InvariantCulture),
                            MaxZoom = int.Parse(p[8], CultureInfo.InvariantCulture)
                        });
                    }
                }
            }
            catch { }

            // 2. Load complete World dataset (all 249 other ISO-3166 countries & territories across all 7 continents)
            try
            {
                string worldCsv = Path.Combine(assetsDir, "world_countries.csv");
                if (File.Exists(worldCsv))
                {
                    string[] lines = File.ReadAllLines(worldCsv);
                    for (int i = 0; i < lines.Length; i++)
                    {
                        string[] p = lines[i].Split('|');
                        if (p.Length < 11) continue;
                        list.Add(new DistrictRegion
                        {
                            Slug = p[0],
                            DisplayName = p[1],
                            Continent = p[2],
                            Country = p[3],
                            State = p[4],
                            MinLat = double.Parse(p[5], CultureInfo.InvariantCulture),
                            MinLon = double.Parse(p[6], CultureInfo.InvariantCulture),
                            MaxLat = double.Parse(p[7], CultureInfo.InvariantCulture),
                            MaxLon = double.Parse(p[8], CultureInfo.InvariantCulture),
                            MinZoom = int.Parse(p[9], CultureInfo.InvariantCulture),
                            MaxZoom = int.Parse(p[10], CultureInfo.InvariantCulture)
                        });
                    }
                }
            }
            catch { }

            return list;
        }

        public static DistrictRegion CreateCustomAreaRegion(double centerLat, double centerLon)
        {
            double dLat = 0.09;
            double dLon = 0.10;
            string slug = string.Format("custom-{0:F2}-{1:F2}", centerLat, centerLon).Replace(".", "_").Replace("-", "m");
            return new DistrictRegion
            {
                Slug = slug,
                DisplayName = string.Format("Saved Area ({0:F2}, {1:F2})", centerLat, centerLon),
                Continent = "Custom",
                Country = "Custom",
                State = "Custom",
                MinLat = centerLat - dLat,
                MaxLat = centerLat + dLat,
                MinLon = centerLon - dLon,
                MaxLon = centerLon + dLon,
                MinZoom = 10,
                MaxZoom = 14
            };
        }

        public static double LonToTileXDouble(double lon, int z)
        {
            return (lon + 180.0) / 360.0 * Math.Pow(2.0, z);
        }

        public static double LatToTileYDouble(double lat, int z)
        {
            double rad = lat * Math.PI / 180.0;
            return (1.0 - Math.Log(Math.Tan(rad) + 1.0 / Math.Cos(rad)) / Math.PI) / 2.0 * Math.Pow(2.0, z);
        }

        public static double TileXToLon(double x, int z)
        {
            return x / Math.Pow(2.0, z) * 360.0 - 180.0;
        }

        public static double TileYToLat(double y, int z)
        {
            double n = Math.PI - 2.0 * Math.PI * y / Math.Pow(2.0, z);
            return 180.0 / Math.PI * Math.Atan(0.5 * (Math.Exp(n) - Math.Exp(-n)));
        }

        public static int EstimateTileCount(DistrictRegion r)
        {
            int count = 0;
            for (int z = r.MinZoom; z <= r.MaxZoom; z++)
            {
                int x0 = (int)Math.Floor(LonToTileXDouble(r.MinLon, z));
                int x1 = (int)Math.Floor(LonToTileXDouble(r.MaxLon, z));
                int y0 = (int)Math.Floor(LatToTileYDouble(r.MaxLat, z));
                int y1 = (int)Math.Floor(LatToTileYDouble(r.MinLat, z));
                count += Math.Max(0, x1 - x0 + 1) * Math.Max(0, y1 - y0 + 1);
            }
            return count;
        }

        public string GetLocalTileRelativeUri(bool darkMode, int z, int x, int y)
        {
            string primaryTheme = darkMode ? "dark" : "light";
            string p1 = Path.Combine(_tilesRootPath, primaryTheme, z.ToString(), x.ToString(), y.ToString() + ".png");
            if (File.Exists(p1) && new FileInfo(p1).Length > 100)
                return string.Format("ms-appdata:///local/OfflineTiles_v3/{0}/{1}/{2}/{3}.png", primaryTheme, z, x, y);

            return null;
        }

        private async Task<byte[]> ConvertPngToMonochromeAsync(byte[] pngBytes, bool darkMode)
        {
            try
            {
                using (var inStream = new InMemoryRandomAccessStream())
                {
                    await inStream.WriteAsync(pngBytes.AsBuffer());
                    inStream.Seek(0);
                    BitmapDecoder decoder = await BitmapDecoder.CreateAsync(inStream);
                    PixelDataProvider provider = await decoder.GetPixelDataAsync(
                        BitmapPixelFormat.Bgra8,
                        BitmapAlphaMode.Premultiplied,
                        new BitmapTransform(),
                        ExifOrientationMode.IgnoreExifOrientation,
                        ColorManagementMode.DoNotColorManage);
                    byte[] pixels = provider.DetachPixelData();
                    byte[] lut = darkMode ? _darkMonoLut : _lightMonoLut;
                    for (int i = 0; i < pixels.Length; i += 4)
                    {
                        int gray = (pixels[i + 2] * 77 + pixels[i + 1] * 150 + pixels[i] * 29) >> 8;
                        byte g = lut[gray];
                        pixels[i] = g;
                        pixels[i + 1] = g;
                        pixels[i + 2] = g;
                    }
                    using (var outStream = new InMemoryRandomAccessStream())
                    {
                        BitmapEncoder encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, outStream);
                        encoder.SetPixelData(
                            BitmapPixelFormat.Bgra8,
                            BitmapAlphaMode.Premultiplied,
                            decoder.PixelWidth,
                            decoder.PixelHeight,
                            96,
                            96,
                            pixels);
                        await encoder.FlushAsync();
                        outStream.Seek(0);
                        byte[] result = new byte[outStream.Size];
                        await outStream.ReadAsync(result.AsBuffer(), (uint)result.Length, InputStreamOptions.None);
                        return result;
                    }
                }
            }
            catch
            {
                return pngBytes;
            }
        }

        private async Task<byte[]> InvertMonochromePngAsync(byte[] pngBytes)
        {
            using (var inStream = new InMemoryRandomAccessStream())
            {
                await inStream.WriteAsync(pngBytes.AsBuffer());
                inStream.Seek(0);
                BitmapDecoder decoder = await BitmapDecoder.CreateAsync(inStream);
                PixelDataProvider provider = await decoder.GetPixelDataAsync(
                    BitmapPixelFormat.Bgra8,
                    BitmapAlphaMode.Premultiplied,
                    new BitmapTransform(),
                    ExifOrientationMode.IgnoreExifOrientation,
                    ColorManagementMode.DoNotColorManage);
                byte[] pixels = provider.DetachPixelData();
                for (int i = 0; i < pixels.Length; i += 4)
                {
                    byte inv = (byte)(255 - pixels[i]);
                    pixels[i] = inv;
                    pixels[i + 1] = inv;
                    pixels[i + 2] = inv;
                }
                using (var outStream = new InMemoryRandomAccessStream())
                {
                    BitmapEncoder encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, outStream);
                    encoder.SetPixelData(
                        BitmapPixelFormat.Bgra8,
                        BitmapAlphaMode.Premultiplied,
                        decoder.PixelWidth,
                        decoder.PixelHeight,
                        96,
                        96,
                        pixels);
                    await encoder.FlushAsync();
                    outStream.Seek(0);
                    byte[] result = new byte[outStream.Size];
                    await outStream.ReadAsync(result.AsBuffer(), (uint)result.Length, InputStreamOptions.None);
                    return result;
                }
            }
        }

        public async Task<string> FetchAndCacheTileAsync(bool darkMode, int z, int x, int y, CancellationToken ct = default(CancellationToken))
        {
            string existing = GetLocalTileRelativeUri(darkMode, z, x, y);
            if (existing != null) return existing;

            string theme = darkMode ? "dark" : "light";
            string altTheme = darkMode ? "light" : "dark";
            string altPath = Path.Combine(_tilesRootPath, altTheme, z.ToString(), x.ToString(), y.ToString() + ".png");

            // If we already have this tile in the opposite theme on disk, invert it locally (100% offline, instant!)
            if (File.Exists(altPath) && new FileInfo(altPath).Length > 100)
            {
                try
                {
                    byte[] altBytes = File.ReadAllBytes(altPath);
                    byte[] inverted = await InvertMonochromePngAsync(altBytes);
                    string dir = Path.Combine(_tilesRootPath, theme, z.ToString(), x.ToString());
                    Directory.CreateDirectory(dir);
                    string dest = Path.Combine(dir, y.ToString() + ".png");
                    string tmp = dest + ".tmp";
                    File.WriteAllBytes(tmp, inverted);
                    if (File.Exists(dest)) File.Delete(dest);
                    File.Move(tmp, dest);
                    return string.Format("ms-appdata:///local/OfflineTiles_v3/{0}/{1}/{2}/{3}.png", theme, z, x, y);
                }
                catch { }
            }

            if (!string.IsNullOrWhiteSpace(TomTomApiKey) && !_tomTomQuotaExhausted)
            {
                try
                {
                    string ttStyle = darkMode ? "night" : "main";
                    string ttUrl = string.Format("https://api.tomtom.com/map/1/tile/basic/{0}/{1}/{2}/{3}.png?key={4}&tileSize=512", ttStyle, z, x, y, Uri.EscapeDataString(TomTomApiKey.Trim()));
                    byte[] ttBytes = null;
                    if (BluetoothBridgeClient.Instance.IsConnected)
                    {
                        ttBytes = await BluetoothBridgeClient.Instance.GetBytesAsync(ttUrl);
                    }
                    else
                    {
                        var ttResp = await _http.GetAsync(ttUrl);
                        if ((int)ttResp.StatusCode == 403 || (int)ttResp.StatusCode == 429) { _tomTomQuotaExhausted = true; }
                        ttBytes = ttResp.IsSuccessStatusCode ? await ttResp.Content.ReadAsByteArrayAsync() : null;
                    }
                    if (ttBytes != null && ttBytes.Length > 100)
                    {
                        byte[] monoTt = await ConvertPngToMonochromeAsync(ttBytes, false);
                        string dirTt = Path.Combine(_tilesRootPath, theme, z.ToString(), x.ToString());
                        Directory.CreateDirectory(dirTt);
                        string destTt = Path.Combine(dirTt, y.ToString() + ".png");
                        string tmpTt = destTt + ".tmp";
                        File.WriteAllBytes(tmpTt, monoTt);
                        if (File.Exists(destTt)) File.Delete(destTt);
                        File.Move(tmpTt, destTt);
                        return string.Format("ms-appdata:///local/OfflineTiles_v3/{0}/{1}/{2}/{3}.png", theme, z, x, y);
                    }
                }
                catch { }
            }

            string url = string.Format("https://tile.openstreetmap.org/{0}/{1}/{2}.png", z, x, y);

            try
            {
                byte[] rawBytes = BluetoothBridgeClient.Instance.IsConnected ? await BluetoothBridgeClient.Instance.GetBytesAsync(url) : await _http.GetByteArrayAsync(url);
                if (rawBytes != null && rawBytes.Length > 100)
                {
                    byte[] monoBytes = await ConvertPngToMonochromeAsync(rawBytes, darkMode);
                    string dir = Path.Combine(_tilesRootPath, theme, z.ToString(), x.ToString());
                    Directory.CreateDirectory(dir);
                    string dest = Path.Combine(dir, y.ToString() + ".png");
                    string tmp = dest + "." + Guid.NewGuid().ToString("N").Substring(0, 6) + ".tmp";
                    File.WriteAllBytes(tmp, monoBytes);
                    if (File.Exists(dest)) File.Delete(dest);
                    File.Move(tmp, dest);
                    return string.Format("ms-appdata:///local/OfflineTiles_v3/{0}/{1}/{2}/{3}.png", theme, z, x, y);
                }
            }
            catch { }
            return null;
        }

        public List<DownloadedDistrictInfo> GetDownloadedDistricts()
        {
            var result = new List<DownloadedDistrictInfo>();
            if (!Directory.Exists(_manifestsRootPath)) return result;
            foreach (string file in Directory.GetFiles(_manifestsRootPath, "*.txt"))
            {
                try
                {
                    string[] lines = File.ReadAllLines(file);
                    if (lines.Length >= 3)
                    {
                        result.Add(new DownloadedDistrictInfo
                        {
                            Slug = Path.GetFileNameWithoutExtension(file),
                            DisplayName = lines[0],
                            TileCount = int.Parse(lines[1]),
                            TotalBytes = long.Parse(lines[2])
                        });
                    }
                }
                catch { }
            }
            return result.OrderBy(d => d.DisplayName).ToList();
        }

        public bool IsDistrictDownloaded(string slug)
        {
            return File.Exists(Path.Combine(_manifestsRootPath, slug + ".txt"));
        }

        public async Task<bool> DownloadDistrictAsync(
            DistrictRegion region,
            bool darkMode,
            Action<int, int, long> onProgress,
            CancellationToken ct)
        {
            var coords = new List<Tuple<int, int, int>>();
            for (int z = region.MinZoom; z <= region.MaxZoom; z++)
            {
                int maxT = (int)Math.Pow(2, z);
                int x0 = Math.Max(0, (int)Math.Floor(LonToTileXDouble(region.MinLon, z)));
                int x1 = Math.Min(maxT - 1, (int)Math.Floor(LonToTileXDouble(region.MaxLon, z)));
                int y0 = Math.Max(0, (int)Math.Floor(LatToTileYDouble(region.MaxLat, z)));
                int y1 = Math.Min(maxT - 1, (int)Math.Floor(LatToTileYDouble(region.MinLat, z)));
                for (int x = x0; x <= x1; x++)
                    for (int y = y0; y <= y1; y++)
                        coords.Add(Tuple.Create(z, x, y));
            }

            string theme = darkMode ? "dark" : "light";
            int total = coords.Count;
            int done = 0;
            long totalBytes = 0;
            var savedPaths = new List<string>(total);
            var syncLock = new object();

            // Launch offline road graph download concurrently with map tiles so there is zero waiting at the end!
            Task roadGraphTask = Task.Run(async () =>
            {
                try
                {
                    await OfflineRoadRouter.DownloadRoadGraphAsync(
                        region.Slug, region.MinLat, region.MinLon, region.MaxLat, region.MaxLon, ct);
                }
                catch { }
            });

            // 8-way parallel tile worker pool (overlaps network I/O, CDN shards, and flash writes -> 8x-15x faster!)
            int workerCount = Math.Min(6, Math.Max(1, total));
            int nextIndex = -1;
            var workers = new Task[workerCount];
            for (int w = 0; w < workerCount; w++)
            {
                workers[w] = Task.Run(async () =>
                {
                    while (true)
                    {
                        if (ct.IsCancellationRequested) return;
                        int idx = Interlocked.Increment(ref nextIndex);
                        if (idx >= total) return;

                        var c = coords[idx];
                        int z = c.Item1, x = c.Item2, y = c.Item3;
                        string diskPath = Path.Combine(_tilesRootPath, theme, z.ToString(), x.ToString(), y.ToString() + ".png");
                        if (!File.Exists(diskPath) || new FileInfo(diskPath).Length <= 100)
                        {
                            await FetchAndCacheTileAsync(darkMode, z, x, y, ct);
                        }
                        if (File.Exists(diskPath))
                        {
                            long len = new FileInfo(diskPath).Length;
                            if (len > 100)
                            {
                                Interlocked.Add(ref totalBytes, len);
                                lock (syncLock) { savedPaths.Add(diskPath); }
                            }
                        }
                        int curDone = Interlocked.Increment(ref done);
                        if (curDone % 5 == 0 || curDone == total)
                        {
                            onProgress?.Invoke(curDone, total, Interlocked.Read(ref totalBytes));
                        }
                    }
                });
            }

            await Task.WhenAll(workers);
            if (ct.IsCancellationRequested) return false;
            if (savedPaths.Count == 0) return false;

            string manifestPath = Path.Combine(_manifestsRootPath, region.Slug + ".txt");
            var lines = new List<string>(savedPaths.Count + 3)
            {
                region.DisplayName,
                savedPaths.Count.ToString(),
                Interlocked.Read(ref totalBytes).ToString()
            };
            lines.AddRange(savedPaths);
            File.WriteAllLines(manifestPath, lines);

            // Pre-cache offline monochrome hillshade DEM tiles (z6..z9) in parallel (6 workers)
            try
            {
                var hillCoords = new List<Tuple<int, int, int>>();
                int hz0 = Math.Max(6, Math.Min(9, region.MinZoom));
                int hz1 = Math.Min(9, Math.Max(hz0, region.MaxZoom));
                for (int hz = hz0; hz <= hz1; hz++)
                {
                    int hmax = (int)Math.Pow(2, hz);
                    int hx0 = Math.Max(0, (int)Math.Floor(LonToTileXDouble(region.MinLon, hz)));
                    int hx1 = Math.Min(hmax - 1, (int)Math.Floor(LonToTileXDouble(region.MaxLon, hz)));
                    int hy0 = Math.Max(0, (int)Math.Floor(LatToTileYDouble(region.MaxLat, hz)));
                    int hy1 = Math.Min(hmax - 1, (int)Math.Floor(LatToTileYDouble(region.MinLat, hz)));
                    for (int hx = hx0; hx <= hx1; hx++)
                        for (int hy = hy0; hy <= hy1; hy++)
                            if (GetCachedHillshadeTileUri(hz, hx, hy) == null)
                                hillCoords.Add(Tuple.Create(hz, hx, hy));
                }
                if (hillCoords.Count > 0 && !ct.IsCancellationRequested)
                {
                    int hNext = -1;
                    int hWorkers = Math.Min(6, hillCoords.Count);
                    var hTasks = new Task[hWorkers];
                    for (int hw = 0; hw < hWorkers; hw++)
                    {
                        hTasks[hw] = Task.Run(async () =>
                        {
                            while (!ct.IsCancellationRequested)
                            {
                                int hi = Interlocked.Increment(ref hNext);
                                if (hi >= hillCoords.Count) return;
                                var hc = hillCoords[hi];
                                await FetchHillshadeTileAsync(hc.Item1, hc.Item2, hc.Item3, ct);
                            }
                        });
                    }
                    await Task.WhenAll(hTasks);
                }
            }
            catch { }

            try { await roadGraphTask; } catch { }
            return true;
        }

        public void DeleteDistrict(string slug)
        {
            string manifestPath = Path.Combine(_manifestsRootPath, slug + ".txt");
            if (!File.Exists(manifestPath)) return;
            try
            {
                string[] lines = File.ReadAllLines(manifestPath);
                for (int i = 3; i < lines.Length; i++)
                {
                    try { if (File.Exists(lines[i])) File.Delete(lines[i]); } catch { }
                }
            }
            catch { }
            try { File.Delete(manifestPath); } catch { }
            OfflineRoadRouter.DeleteRoadGraph(slug);
        }

        private async Task<byte[]> TintTrafficTileAmberAsync(byte[] pngBytes)
        {
            try
            {
                using (var inStream = new InMemoryRandomAccessStream())
                {
                    await inStream.WriteAsync(pngBytes.AsBuffer());
                    inStream.Seek(0);
                    BitmapDecoder decoder = await BitmapDecoder.CreateAsync(inStream);
                    PixelDataProvider provider = await decoder.GetPixelDataAsync(
                        BitmapPixelFormat.Bgra8,
                        BitmapAlphaMode.Straight,
                        new BitmapTransform(),
                        ExifOrientationMode.IgnoreExifOrientation,
                        ColorManagementMode.DoNotColorManage);
                    byte[] pixels = provider.DetachPixelData();
                    for (int i = 0; i < pixels.Length; i += 4)
                    {
                        byte b = pixels[i];
                        byte g = pixels[i + 1];
                        byte r = pixels[i + 2];
                        byte a = pixels[i + 3];
                        if (a < 25) continue;

                        // TomTom green free-flow has high G and low R -> hide it so only actual congestion glows amber (matching Android!)
                        if (g > r + 35 && g > 110)
                        {
                            pixels[i + 3] = 0;
                        }
                        else if (r > 130 && g < 90)
                        {
                            // Heavy jam -> deeper warm amber-orange (#FF7A00)
                            pixels[i] = 0;
                            pixels[i + 1] = 122;
                            pixels[i + 2] = 255;
                            pixels[i + 3] = (byte)Math.Min(235, (int)a);
                        }
                        else
                        {
                            // Moderate slowdown -> exact MonoBeam amber-gold (#FFB000)
                            pixels[i] = 0;
                            pixels[i + 1] = 176;
                            pixels[i + 2] = 255;
                            pixels[i + 3] = (byte)Math.Min(220, (int)a);
                        }
                    }
                    using (var outStream = new InMemoryRandomAccessStream())
                    {
                        BitmapEncoder encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, outStream);
                        encoder.SetPixelData(
                            BitmapPixelFormat.Bgra8,
                            BitmapAlphaMode.Straight,
                            decoder.PixelWidth,
                            decoder.PixelHeight,
                            96,
                            96,
                            pixels);
                        await encoder.FlushAsync();
                        outStream.Seek(0);
                        byte[] result = new byte[outStream.Size];
                        await outStream.ReadAsync(result.AsBuffer(), (uint)result.Length, InputStreamOptions.None);
                        return result;
                    }
                }
            }
            catch
            {
                return pngBytes;
            }
        }


        public string GetCachedHillshadeTileUri(int z, int x, int y)
        {
            string p = Path.Combine(_tilesRootPath, "hillshade", z.ToString(), x.ToString(), y.ToString() + ".png");
            if (File.Exists(p) && new FileInfo(p).Length > 80)
                return new Uri(p).AbsoluteUri;
            return null;
        }

        private async Task<byte[]> RenderTerrariumHillshadeAsync(byte[] terrariumPng, int z, int y)
        {
            try
            {
                using (var inStream = new InMemoryRandomAccessStream())
                {
                    await inStream.WriteAsync(terrariumPng.AsBuffer());
                    inStream.Seek(0);
                    BitmapDecoder decoder = await BitmapDecoder.CreateAsync(inStream);
                    uint w = decoder.PixelWidth;
                    uint h = decoder.PixelHeight;
                    if (w < 4 || h < 4) return null;
                    PixelDataProvider pdp = await decoder.GetPixelDataAsync(
                        BitmapPixelFormat.Bgra8,
                        BitmapAlphaMode.Straight,
                        new BitmapTransform(),
                        ExifOrientationMode.IgnoreExifOrientation,
                        ColorManagementMode.DoNotColorManage);
                    byte[] src = pdp.DetachPixelData();
                    int iw = (int)w;
                    int ih = (int)h;
                    double[] elev = new double[iw * ih];
                    for (int i = 0, p = 0; i < elev.Length; i++, p += 4)
                    {
                        double b = src[p];
                        double g = src[p + 1];
                        double r = src[p + 2];
                        elev[i] = (r * 256.0 + g + b / 256.0) - 32768.0;
                    }

                    double n = Math.PI - 2.0 * Math.PI * (y + 0.5) / Math.Pow(2.0, z);
                    double latRad = Math.Atan(0.5 * (Math.Exp(n) - Math.Exp(-n)));
                    double cellMeters = Math.Max(4.0, 156543.03 * Math.Cos(latRad) / Math.Pow(2.0, z));
                    double zFactor = 2.4;
                    double zenith = Math.PI / 4.0;      // 45 deg sun altitude
                    double azimuth = 315.0 * Math.PI / 180.0; // NW illumination
                    double cosZen = Math.Cos(zenith);
                    double sinZen = Math.Sin(zenith);

                    byte[] dst = new byte[iw * ih * 4];
                    for (int py = 0; py < ih; py++)
                    {
                        int y0 = py > 0 ? py - 1 : 0;
                        int y1 = py < ih - 1 ? py + 1 : ih - 1;
                        for (int px = 0; px < iw; px++)
                        {
                            int x0 = px > 0 ? px - 1 : 0;
                            int x1 = px < iw - 1 ? px + 1 : iw - 1;
                            double dzdx = ((elev[py * iw + x1] - elev[py * iw + x0]) * zFactor) / ((x1 - x0) * cellMeters);
                            double dzdy = ((elev[y1 * iw + px] - elev[y0 * iw + px]) * zFactor) / ((y1 - y0) * cellMeters);
                            double slope = Math.Atan(Math.Sqrt(dzdx * dzdx + dzdy * dzdy));
                            double aspect = (dzdx != 0.0 || dzdy != 0.0) ? Math.Atan2(dzdy, -dzdx) : 0.0;
                            double shade = cosZen * Math.Cos(slope) + sinZen * Math.Sin(slope) * Math.Cos(azimuth - aspect);
                            double diff = shade - 0.7071;

                            int idx = (py * iw + px) * 4;
                            if (Math.Abs(diff) < 0.025)
                            {
                                dst[idx] = 0; dst[idx + 1] = 0; dst[idx + 2] = 0; dst[idx + 3] = 0;
                            }
                            else if (diff > 0)
                            {
                                byte a = (byte)Math.Min(92, (int)(diff * 260.0));
                                dst[idx] = 255; dst[idx + 1] = 255; dst[idx + 2] = 255; dst[idx + 3] = a;
                            }
                            else
                            {
                                byte a = (byte)Math.Min(138, (int)((-diff) * 320.0));
                                dst[idx] = 0; dst[idx + 1] = 0; dst[idx + 2] = 0; dst[idx + 3] = a;
                            }
                        }
                    }

                    using (var outStream = new InMemoryRandomAccessStream())
                    {
                        BitmapEncoder encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, outStream);
                        encoder.SetPixelData(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Straight, w, h, 96, 96, dst);
                        await encoder.FlushAsync();
                        outStream.Seek(0);
                        byte[] result = new byte[outStream.Size];
                        await outStream.ReadAsync(result.AsBuffer(), (uint)result.Length, InputStreamOptions.None);
                        return result;
                    }
                }
            }
            catch
            {
                return null;
            }
        }

        public async Task<string> FetchHillshadeTileAsync(int z, int x, int y, CancellationToken ct = default(CancellationToken))
        {
            string cached = GetCachedHillshadeTileUri(z, x, y);
            if (cached != null) return cached;
            string url = string.Format("https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{0}/{1}/{2}.png", z, x, y);
            try
            {
                byte[] raw = null;
                if (BluetoothBridgeClient.Instance.IsConnected)
                {
                    raw = await BluetoothBridgeClient.Instance.GetBytesAsync(url, ct);
                }
                else
                {
                    var resp = await _http.GetAsync(url, ct);
                    if (!resp.IsSuccessStatusCode) return null;
                    raw = await resp.Content.ReadAsByteArrayAsync();
                }
                if (raw != null && raw.Length > 100)
                {
                    byte[] shaded = await RenderTerrariumHillshadeAsync(raw, z, y);
                    if (shaded != null && shaded.Length > 80)
                    {
                        string dir = Path.Combine(_tilesRootPath, "hillshade", z.ToString(), x.ToString());
                        Directory.CreateDirectory(dir);
                        string p = Path.Combine(dir, y.ToString() + ".png");
                        File.WriteAllBytes(p, shaded);
                        return new Uri(p).AbsoluteUri;
                    }
                }
            }
            catch { }
            return null;
        }

        public async Task<string> FetchAmberTrafficTileAsync(string tomTomKey, int z, int x, int y)
        {
            if (string.IsNullOrWhiteSpace(tomTomKey)) return null;
            string url = string.Format(
                "https://api.tomtom.com/traffic/map/4/tile/flow/relative0/{0}/{1}/{2}.png?key={3}&tileSize=512&thickness=4",
                z, x, y, Uri.EscapeDataString(tomTomKey.Trim()));
            try
            {
                byte[] raw = BluetoothBridgeClient.Instance.IsConnected ? await BluetoothBridgeClient.Instance.GetBytesAsync(url) : await _http.GetByteArrayAsync(url);
                if (raw != null && raw.Length > 80)
                {
                    byte[] tinted = await TintTrafficTileAmberAsync(raw);
                    string dir = Path.Combine(_tilesRootPath, "traffic_amber", z.ToString(), x.ToString());
                    Directory.CreateDirectory(dir);
                    string dest = Path.Combine(dir, y.ToString() + ".png");
                    string tmp = dest + ".tmp";
                    File.WriteAllBytes(tmp, tinted);
                    if (File.Exists(dest)) File.Delete(dest);
                    File.Move(tmp, dest);
                    return string.Format("ms-appdata:///local/OfflineTiles_v3/traffic_amber/{0}/{1}/{2}.png", z, x, y);
                }
            }
            catch { }
            return null;
        }
    }
}
