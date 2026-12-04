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
            return new List<DistrictRegion>
            {
                // Asia -> India -> Maharashtra (Districts)
                new DistrictRegion { Slug = "in-mh-sambhajinagar", DisplayName = "Chhatrapati Sambhajinagar", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 19.76, MinLon = 75.20, MaxLat = 19.99, MaxLon = 75.46 },
                new DistrictRegion { Slug = "in-mh-pune", DisplayName = "Pune District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 18.40, MinLon = 73.72, MaxLat = 18.66, MaxLon = 74.00 },
                new DistrictRegion { Slug = "in-mh-mumbai", DisplayName = "Mumbai & Suburban", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 18.89, MinLon = 72.77, MaxLat = 19.27, MaxLon = 72.99 },
                new DistrictRegion { Slug = "in-mh-nashik", DisplayName = "Nashik District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 19.90, MinLon = 73.68, MaxLat = 20.10, MaxLon = 73.88 },
                new DistrictRegion { Slug = "in-mh-nagpur", DisplayName = "Nagpur District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 21.05, MinLon = 78.98, MaxLat = 21.23, MaxLon = 79.18 },
                new DistrictRegion { Slug = "in-mh-jalna", DisplayName = "Jalna District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 19.78, MinLon = 75.82, MaxLat = 19.92, MaxLon = 75.96 },
                new DistrictRegion { Slug = "in-mh-kolhapur", DisplayName = "Kolhapur District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 16.64, MinLon = 74.16, MaxLat = 16.76, MaxLon = 74.30 },
                new DistrictRegion { Slug = "in-mh-solapur", DisplayName = "Solapur District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 17.60, MinLon = 75.84, MaxLat = 17.74, MaxLon = 75.98 },
                new DistrictRegion { Slug = "in-mh-ahmednagar", DisplayName = "Ahmednagar District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 19.04, MinLon = 74.68, MaxLat = 19.16, MaxLon = 74.80 },
                new DistrictRegion { Slug = "in-mh-jalgaon", DisplayName = "Jalgaon District", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 20.95, MinLon = 75.50, MaxLat = 21.06, MaxLon = 75.64 },
                new DistrictRegion { Slug = "in-mh-thane", DisplayName = "Thane & Navi Mumbai", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 19.00, MinLon = 72.94, MaxLat = 19.28, MaxLon = 73.18 },
                new DistrictRegion { Slug = "in-mh-shirdi", DisplayName = "Shirdi & Rahata", Continent = "Asia", Country = "India", State = "Maharashtra", MinLat = 19.71, MinLon = 74.41, MaxLat = 19.82, MaxLon = 74.54 },

                // Asia -> India -> Other States (Subdivisions)
                new DistrictRegion { Slug = "in-ga-north", DisplayName = "North Goa", Continent = "Asia", Country = "India", State = "Goa", MinLat = 15.44, MinLon = 73.70, MaxLat = 15.72, MaxLon = 74.02 },
                new DistrictRegion { Slug = "in-ga-south", DisplayName = "South Goa", Continent = "Asia", Country = "India", State = "Goa", MinLat = 15.10, MinLon = 73.85, MaxLat = 15.44, MaxLon = 74.18 },
                new DistrictRegion { Slug = "in-dl-central", DisplayName = "New Delhi & Central", Continent = "Asia", Country = "India", State = "Delhi NCR", MinLat = 28.50, MinLon = 77.08, MaxLat = 28.74, MaxLon = 77.32 },
                new DistrictRegion { Slug = "in-dl-gurugram", DisplayName = "Gurugram District", Continent = "Asia", Country = "India", State = "Delhi NCR", MinLat = 28.38, MinLon = 76.96, MaxLat = 28.54, MaxLon = 77.14 },
                new DistrictRegion { Slug = "in-dl-noida", DisplayName = "Noida & Gautam Buddha Nagar", Continent = "Asia", Country = "India", State = "Delhi NCR", MinLat = 28.48, MinLon = 77.28, MaxLat = 28.66, MaxLon = 77.46 },
                new DistrictRegion { Slug = "in-ka-bengaluru", DisplayName = "Bengaluru Urban", Continent = "Asia", Country = "India", State = "Karnataka", MinLat = 12.84, MinLon = 77.46, MaxLat = 13.12, MaxLon = 77.74 },
                new DistrictRegion { Slug = "in-ka-mysuru", DisplayName = "Mysuru District", Continent = "Asia", Country = "India", State = "Karnataka", MinLat = 12.24, MinLon = 76.58, MaxLat = 12.38, MaxLon = 76.72 },
                new DistrictRegion { Slug = "in-gj-ahmedabad", DisplayName = "Ahmedabad District", Continent = "Asia", Country = "India", State = "Gujarat", MinLat = 22.92, MinLon = 72.46, MaxLat = 23.14, MaxLon = 72.70 },
                new DistrictRegion { Slug = "in-gj-surat", DisplayName = "Surat District", Continent = "Asia", Country = "India", State = "Gujarat", MinLat = 21.10, MinLon = 72.74, MaxLat = 21.28, MaxLon = 72.92 },
                new DistrictRegion { Slug = "in-tn-chennai", DisplayName = "Chennai Metro", Continent = "Asia", Country = "India", State = "Tamil Nadu", MinLat = 12.92, MinLon = 80.14, MaxLat = 13.18, MaxLon = 80.32 },
                new DistrictRegion { Slug = "in-ts-hyderabad", DisplayName = "Hyderabad Metro", Continent = "Asia", Country = "India", State = "Telangana", MinLat = 17.30, MinLon = 78.34, MaxLat = 17.54, MaxLon = 78.60 },

                // Asia -> Japan
                new DistrictRegion { Slug = "jp-tokyo", DisplayName = "Tokyo 23 Wards", Continent = "Asia", Country = "Japan", State = "Kanto", MinLat = 35.58, MinLon = 139.60, MaxLat = 35.78, MaxLon = 139.88 },
                new DistrictRegion { Slug = "jp-yokohama", DisplayName = "Yokohama", Continent = "Asia", Country = "Japan", State = "Kanto", MinLat = 35.36, MinLon = 139.54, MaxLat = 35.54, MaxLon = 139.72 },

                // Europe
                new DistrictRegion { Slug = "uk-london", DisplayName = "Greater London", Continent = "Europe", Country = "United Kingdom", State = "England", MinLat = 51.40, MinLon = -0.28, MaxLat = 51.62, MaxLon = 0.08 },
                new DistrictRegion { Slug = "uk-manchester", DisplayName = "Greater Manchester", Continent = "Europe", Country = "United Kingdom", State = "England", MinLat = 53.40, MinLon = -2.36, MaxLat = 53.54, MaxLon = -2.14 },
                new DistrictRegion { Slug = "de-berlin", DisplayName = "Berlin", Continent = "Europe", Country = "Germany", State = "Berlin", MinLat = 52.42, MinLon = 13.24, MaxLat = 52.60, MaxLon = 13.56 },
                new DistrictRegion { Slug = "de-munich", DisplayName = "Munich", Continent = "Europe", Country = "Germany", State = "Bavaria", MinLat = 48.06, MinLon = 11.44, MaxLat = 48.22, MaxLon = 11.68 },
                new DistrictRegion { Slug = "fr-paris", DisplayName = "Paris Metro", Continent = "Europe", Country = "France", State = "Ile-de-France", MinLat = 48.80, MinLon = 2.22, MaxLat = 48.92, MaxLon = 2.44 },

                // North America
                new DistrictRegion { Slug = "us-ca-sf", DisplayName = "San Francisco Bay", Continent = "North America", Country = "United States", State = "California", MinLat = 37.68, MinLon = -122.52, MaxLat = 37.84, MaxLon = -122.34 },
                new DistrictRegion { Slug = "us-ny-nyc", DisplayName = "New York City", Continent = "North America", Country = "United States", State = "New York", MinLat = 40.66, MinLon = -74.06, MaxLat = 40.86, MaxLon = -73.86 }
            };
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
