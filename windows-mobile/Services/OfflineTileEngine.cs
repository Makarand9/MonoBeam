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
        }

        public static List<DistrictRegion> GetWorldCatalog()
        {
            var list = new List<DistrictRegion>(800);

            // 1. Load complete India dataset (all 36 States & Union Territories, all 735 official districts)
            try
            {
                string csvPath = Path.Combine(Windows.ApplicationModel.Package.Current.InstalledLocation.Path, "Assets", "india_districts.csv");
                if (File.Exists(csvPath))
                {
                    string[] lines = File.ReadAllLines(csvPath);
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

            // 2. Worldwide major regions across all 6 inhabited continents (plus "Save map area" for any spot on Earth)
            list.AddRange(new List<DistrictRegion>
            {
                // Asia (International)
                new DistrictRegion { Slug = "ae-dubai", DisplayName = "Dubai", Continent = "Asia", Country = "United Arab Emirates", State = "Dubai", MinLat = 25.04, MinLon = 55.10, MaxLat = 25.34, MaxLon = 55.44 },
                new DistrictRegion { Slug = "sg-singapore", DisplayName = "Singapore", Continent = "Asia", Country = "Singapore", State = "Singapore", MinLat = 1.22, MinLon = 103.62, MaxLat = 1.47, MaxLon = 104.04 },
                new DistrictRegion { Slug = "th-bangkok", DisplayName = "Bangkok Metro", Continent = "Asia", Country = "Thailand", State = "Bangkok", MinLat = 13.62, MinLon = 100.38, MaxLat = 13.90, MaxLon = 100.72 },
                new DistrictRegion { Slug = "jp-tokyo", DisplayName = "Tokyo 23 Wards", Continent = "Asia", Country = "Japan", State = "Kanto", MinLat = 35.58, MinLon = 139.60, MaxLat = 35.78, MaxLon = 139.88 },
                new DistrictRegion { Slug = "jp-osaka", DisplayName = "Osaka", Continent = "Asia", Country = "Japan", State = "Kansai", MinLat = 34.58, MinLon = 135.38, MaxLat = 34.78, MaxLon = 135.60 },
                new DistrictRegion { Slug = "kr-seoul", DisplayName = "Seoul", Continent = "Asia", Country = "South Korea", State = "Seoul", MinLat = 37.44, MinLon = 126.82, MaxLat = 37.68, MaxLon = 127.16 },
                // Europe
                new DistrictRegion { Slug = "uk-london", DisplayName = "Greater London", Continent = "Europe", Country = "United Kingdom", State = "England", MinLat = 51.40, MinLon = -0.28, MaxLat = 51.62, MaxLon = 0.08 },
                new DistrictRegion { Slug = "uk-manchester", DisplayName = "Greater Manchester", Continent = "Europe", Country = "United Kingdom", State = "England", MinLat = 53.40, MinLon = -2.36, MaxLat = 53.54, MaxLon = -2.14 },
                new DistrictRegion { Slug = "de-berlin", DisplayName = "Berlin", Continent = "Europe", Country = "Germany", State = "Berlin", MinLat = 52.42, MinLon = 13.24, MaxLat = 52.60, MaxLon = 13.56 },
                new DistrictRegion { Slug = "de-munich", DisplayName = "Munich", Continent = "Europe", Country = "Germany", State = "Bavaria", MinLat = 48.06, MinLon = 11.44, MaxLat = 48.22, MaxLon = 11.68 },
                new DistrictRegion { Slug = "fr-paris", DisplayName = "Paris Metro", Continent = "Europe", Country = "France", State = "Ile-de-France", MinLat = 48.80, MinLon = 2.22, MaxLat = 48.92, MaxLon = 2.44 },
                new DistrictRegion { Slug = "it-rome", DisplayName = "Rome", Continent = "Europe", Country = "Italy", State = "Lazio", MinLat = 41.80, MinLon = 12.38, MaxLat = 41.98, MaxLon = 12.60 },
                new DistrictRegion { Slug = "es-madrid", DisplayName = "Madrid", Continent = "Europe", Country = "Spain", State = "Madrid", MinLat = 40.34, MinLon = -3.80, MaxLat = 40.52, MaxLon = -3.58 },
                // North America
                new DistrictRegion { Slug = "us-ca-sf", DisplayName = "San Francisco Bay", Continent = "North America", Country = "United States", State = "California", MinLat = 37.68, MinLon = -122.52, MaxLat = 37.84, MaxLon = -122.34 },
                new DistrictRegion { Slug = "us-ca-la", DisplayName = "Los Angeles", Continent = "North America", Country = "United States", State = "California", MinLat = 33.90, MinLon = -118.48, MaxLat = 34.16, MaxLon = -118.14 },
                new DistrictRegion { Slug = "us-ny-nyc", DisplayName = "New York City", Continent = "North America", Country = "United States", State = "New York", MinLat = 40.66, MinLon = -74.06, MaxLat = 40.86, MaxLon = -73.86 },
                new DistrictRegion { Slug = "ca-on-toronto", DisplayName = "Toronto", Continent = "North America", Country = "Canada", State = "Ontario", MinLat = 43.58, MinLon = -79.56, MaxLat = 43.80, MaxLon = -79.22 },
                // South America
                new DistrictRegion { Slug = "br-sp-saopaulo", DisplayName = "Sao Paulo", Continent = "South America", Country = "Brazil", State = "Sao Paulo", MinLat = -23.68, MinLon = -46.78, MaxLat = -23.46, MaxLon = -46.48 },
                new DistrictRegion { Slug = "ar-ba-buenosaires", DisplayName = "Buenos Aires", Continent = "South America", Country = "Argentina", State = "Buenos Aires", MinLat = -34.70, MinLon = -58.54, MaxLat = -34.52, MaxLon = -58.34 },
                // Africa
                new DistrictRegion { Slug = "za-wc-capetown", DisplayName = "Cape Town", Continent = "Africa", Country = "South Africa", State = "Western Cape", MinLat = -34.04, MinLon = 18.36, MaxLat = -33.84, MaxLon = 18.60 },
                new DistrictRegion { Slug = "eg-c-cairo", DisplayName = "Cairo", Continent = "Africa", Country = "Egypt", State = "Cairo", MinLat = 29.96, MinLon = 31.14, MaxLat = 30.16, MaxLon = 31.38 },
                // Oceania
                new DistrictRegion { Slug = "au-nsw-sydney", DisplayName = "Sydney", Continent = "Oceania", Country = "Australia", State = "New South Wales", MinLat = -33.98, MinLon = 151.06, MaxLat = -33.76, MaxLon = 151.32 },
                new DistrictRegion { Slug = "au-vic-melbourne", DisplayName = "Melbourne", Continent = "Oceania", Country = "Australia", State = "Victoria", MinLat = -37.92, MinLon = 144.84, MaxLat = -37.70, MaxLon = 145.12 }
            });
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
                    for (int i = 0; i < pixels.Length; i += 4)
                    {
                        int gray = (int)(pixels[i + 2] * 0.299 + pixels[i + 1] * 0.587 + pixels[i] * 0.114);
                        if (darkMode)
                        {
                            // True #000000 black background + crisp roads for clean OLED rendering!
                            gray = 255 - gray;
                            if (gray < 46)
                            {
                                gray = 0;
                            }
                            else
                            {
                                gray = (int)((gray - 46) * 1.18 + 30);
                                if (gray > 240) gray = 240;
                            }
                        }
                        else
                        {
                            if (gray < 10) gray = 10;
                            if (gray > 248) gray = 248;
                        }
                        byte g = (byte)gray;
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

            string url = string.Format("https://tile.openstreetmap.org/{0}/{1}/{2}.png", z, x, y);

            try
            {
                byte[] rawBytes = await _http.GetByteArrayAsync(url);
                if (rawBytes != null && rawBytes.Length > 100)
                {
                    byte[] monoBytes = await ConvertPngToMonochromeAsync(rawBytes, darkMode);
                    string dir = Path.Combine(_tilesRootPath, theme, z.ToString(), x.ToString());
                    Directory.CreateDirectory(dir);
                    string dest = Path.Combine(dir, y.ToString() + ".png");
                    string tmp = dest + ".tmp";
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
            var savedPaths = new List<string>();

            foreach (var c in coords)
            {
                if (ct.IsCancellationRequested) return false;
                int z = c.Item1, x = c.Item2, y = c.Item3;
                string diskPath = Path.Combine(_tilesRootPath, theme, z.ToString(), x.ToString(), y.ToString() + ".png");
                if (!File.Exists(diskPath) || new FileInfo(diskPath).Length <= 100)
                {
                    await FetchAndCacheTileAsync(darkMode, z, x, y, ct);
                }
                if (File.Exists(diskPath))
                {
                    totalBytes += new FileInfo(diskPath).Length;
                    savedPaths.Add(diskPath);
                }
                done++;
                if (done % 5 == 0 || done == total)
                {
                    onProgress?.Invoke(done, total, totalBytes);
                }
            }

            if (savedPaths.Count == 0) return false;

            string manifestPath = Path.Combine(_manifestsRootPath, region.Slug + ".txt");
            var lines = new List<string>
            {
                region.DisplayName,
                savedPaths.Count.ToString(),
                totalBytes.ToString()
            };
            lines.AddRange(savedPaths);
            File.WriteAllLines(manifestPath, lines);

            // Also download the compact offline road network for turn-by-turn offline routing (W10M 1511+)
            try
            {
                await OfflineRoadRouter.DownloadRoadGraphAsync(
                    region.Slug, region.MinLat, region.MinLon, region.MaxLat, region.MaxLon, ct);
            }
            catch { }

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

        public async Task<string> FetchAmberTrafficTileAsync(string tomTomKey, int z, int x, int y)
        {
            if (string.IsNullOrWhiteSpace(tomTomKey)) return null;
            string url = string.Format(
                "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{0}/{1}/{2}.png?key={3}",
                z, x, y, Uri.EscapeDataString(tomTomKey));
            try
            {
                byte[] raw = await _http.GetByteArrayAsync(url);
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
