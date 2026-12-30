using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using Windows.Data.Json;
using Windows.Devices.Geolocation;
using Windows.Storage;

namespace MonoBeamW10M.Services
{
    /// <summary>
    /// Pure C# 7.3 / UWP 10.0.10586 (Windows 10 Mobile 1511+) on-device offline road router.
    /// Downloads compact OpenStreetMap road graphs alongside offline map tiles and runs
    /// on-device A* turn-by-turn routing in 100% Airplane Mode (zero API keys required).
    /// Also caches online routes so recent trips work offline even outside downloaded districts.
    /// </summary>
    public static class OfflineRoadRouter
    {
        private static readonly HttpClient _http = CreateHttp();

        private static HttpClient CreateHttp()
        {
            var c = new HttpClient();
            c.Timeout = TimeSpan.FromSeconds(25);
            c.DefaultRequestHeaders.TryAddWithoutValidation("User-Agent", "MonoBeamW10M/1.1");
            return c;
        }

        private static string GetRoutingFolder()
        {
            string dir = Path.Combine(ApplicationData.Current.LocalFolder.Path, "OfflineRouting");
            Directory.CreateDirectory(dir);
            return dir;
        }

        public static string GetGraphPath(string slug)
        {
            return Path.Combine(GetRoutingFolder(), "graph_" + slug + ".txt");
        }

        public static bool HasOfflineRoadGraph(string slug)
        {
            string p = GetGraphPath(slug);
            return File.Exists(p) && new FileInfo(p).Length > 64;
        }

        public static void DeleteRoadGraph(string slug)
        {
            try
            {
                string p = GetGraphPath(slug);
                if (File.Exists(p)) File.Delete(p);
            }
            catch { }
        }

        /// <summary>
        /// Downloads drivable & walkable roads for a district bounding box from free Overpass mirrors
        /// (HTTP first for Windows 10 Mobile 1511/1607 TLS compatibility, then HTTPS fallbacks)
        /// and stores a compact road-segment file on disk.
        /// </summary>
        public static async Task<bool> DownloadRoadGraphAsync(
            string slug,
            double minLat,
            double minLon,
            double maxLat,
            double maxLon,
            CancellationToken ct)
        {
            try
            {
                double span = Math.Max(maxLat - minLat, maxLon - minLon);
                double rMinLat = minLat, rMinLon = minLon, rMaxLat = maxLat, rMaxLon = maxLon;
                string hwFilter;
                if (span <= 1.5)
                {
                    hwFilter = "^(motorway|trunk|primary|secondary|tertiary|unclassified|motorway_link|trunk_link|primary_link|secondary_link)$";
                }
                else if (span <= 4.5)
                {
                    hwFilter = "^(motorway|trunk|primary|secondary)$";
                }
                else
                {
                    // For large countries, clamp road-graph download to +/-2.2 deg around center for fast reliable offline highway routing
                    double cLat = (minLat + maxLat) * 0.5;
                    double cLon = (minLon + maxLon) * 0.5;
                    rMinLat = Math.Max(minLat, cLat - 2.2);
                    rMaxLat = Math.Min(maxLat, cLat + 2.2);
                    rMinLon = Math.Max(minLon, cLon - 2.2);
                    rMaxLon = Math.Min(maxLon, cLon + 2.2);
                    hwFilter = "^(motorway|trunk|primary)$";
                }

                string bbox = string.Format(
                    CultureInfo.InvariantCulture,
                    "{0:F4},{1:F4},{2:F4},{3:F4}",
                    rMinLat, rMinLon, rMaxLat, rMaxLon);

                string query = "[out:json][timeout:20];way[\"highway\"~\"" + hwFilter + "\"](" + bbox + ");out geom;";
                string enc = Uri.EscapeDataString(query);

                string[] endpoints = new string[]
                {
                    "http://overpass-api.de/api/interpreter?data=" + enc,
                    "https://maps.mail.ru/osm/tools/overpass/api/interpreter?data=" + enc,
                    "https://overpass-api.de/api/interpreter?data=" + enc
                };

                string raw = null;
                foreach (string url in endpoints)
                {
                    if (ct.IsCancellationRequested) return false;
                    try
                    {
                        raw = BluetoothBridgeClient.Instance.IsConnected ? await BluetoothBridgeClient.Instance.GetStringAsync(url) : await _http.GetStringAsync(url);
                        if (!string.IsNullOrEmpty(raw) && raw.Contains("\"elements\"")) break;
                        raw = null;
                    }
                    catch
                    {
                        raw = null;
                    }
                }

                if (string.IsNullOrEmpty(raw)) return false;

                JsonObject root = JsonObject.Parse(raw);
                if (!root.ContainsKey("elements") || root["elements"].ValueType != JsonValueType.Array)
                    return false;

                JsonArray elements = root.GetNamedArray("elements");
                var lines = new List<string>(elements.Count + 2);
                lines.Add(string.Format(CultureInfo.InvariantCulture, "BBOX|{0:F5}|{1:F5}|{2:F5}|{3:F5}", minLat, minLon, maxLat, maxLon));

                int wayCount = 0;
                for (uint i = 0; i < elements.Count; i++)
                {
                    JsonObject el = elements.GetObjectAt(i);
                    if (!el.ContainsKey("geometry") || el["geometry"].ValueType != JsonValueType.Array) continue;
                    JsonArray geom = el.GetNamedArray("geometry");
                    if (geom.Count < 2) continue;

                    string roadName = "";
                    string hwType = "road";
                    string onewayRaw = "";
                    string junctionRaw = "";
                    string surfaceRaw = "";
                    if (el.ContainsKey("tags") && el["tags"].ValueType == JsonValueType.Object)
                    {
                        JsonObject tags = el.GetNamedObject("tags");
                        if (tags.ContainsKey("name") && tags["name"].ValueType == JsonValueType.String)
                            roadName = tags.GetNamedString("name").Replace("|", " ").Replace("\r", "").Replace("\n", "");
                        else if (tags.ContainsKey("ref") && tags["ref"].ValueType == JsonValueType.String)
                            roadName = tags.GetNamedString("ref").Replace("|", " ").Replace("\r", "").Replace("\n", "");
                        if (tags.ContainsKey("highway") && tags["highway"].ValueType == JsonValueType.String)
                            hwType = tags.GetNamedString("highway").Replace("|", "");
                        if (tags.ContainsKey("oneway") && tags["oneway"].ValueType == JsonValueType.String)
                            onewayRaw = tags.GetNamedString("oneway").ToLowerInvariant();
                        if (tags.ContainsKey("junction") && tags["junction"].ValueType == JsonValueType.String)
                            junctionRaw = tags.GetNamedString("junction").ToLowerInvariant();
                        if (tags.ContainsKey("surface") && tags["surface"].ValueType == JsonValueType.String)
                            surfaceRaw = tags.GetNamedString("surface").ToLowerInvariant();
                    }
                    bool isRoundabout = (junctionRaw == "roundabout" || junctionRaw == "circular");
                    string onewayFlag = "0";
                    if (onewayRaw == "-1" || onewayRaw == "reverse") onewayFlag = "B";
                    else if (onewayRaw == "yes" || onewayRaw == "1" || onewayRaw == "true" || isRoundabout || hwType == "motorway" || hwType.EndsWith("_link")) onewayFlag = "F";
                    bool isUnpaved = (surfaceRaw == "unpaved" || surfaceRaw == "dirt" || surfaceRaw == "mud" || surfaceRaw == "sand" || surfaceRaw == "grass" || surfaceRaw == "ground" || surfaceRaw == "gravel" || surfaceRaw == "earth");
                    string flags = onewayFlag + (isRoundabout ? "R" : "") + (isUnpaved ? "U" : "");

                    var sb = new System.Text.StringBuilder();
                    sb.Append("W|").Append(roadName).Append("|").Append(hwType).Append("|").Append(flags).Append("|");
                    for (uint k = 0; k < geom.Count; k++)
                    {
                        JsonObject pt = geom.GetObjectAt(k);
                        double lat = pt.GetNamedNumber("lat");
                        double lon = pt.GetNamedNumber("lon");
                        if (k > 0) sb.Append(';');
                        sb.Append(lat.ToString("F5", CultureInfo.InvariantCulture));
                        sb.Append(',');
                        sb.Append(lon.ToString("F5", CultureInfo.InvariantCulture));
                    }
                    lines.Add(sb.ToString());
                    wayCount++;
                }

                if (wayCount == 0) return false;
                File.WriteAllLines(GetGraphPath(slug), lines);
                return true;
            }
            catch
            {
                return false;
            }
        }

        /// <summary>
        /// Saves a successfully fetched online route (TomTom or OSRM) into the local offline route cache
        /// so repeated trips work even in Airplane Mode or when API quota is exhausted.
        /// </summary>
        public static void SaveRouteToCache(
            double fLat, double fLon,
            double tLat, double tLon,
            string mode,
            NavRouteResult route)
        {
            try
            {
                if (route == null || route.Points == null || route.Points.Count < 3) return;
                string cachePath = Path.Combine(GetRoutingFolder(), "cached_routes.txt");
                var existing = File.Exists(cachePath) ? new List<string>(File.ReadAllLines(cachePath)) : new List<string>();

                var sbPts = new System.Text.StringBuilder();
                int step = Math.Max(1, route.Points.Count / 220);
                for (int i = 0; i < route.Points.Count; i += step)
                {
                    if (sbPts.Length > 0) sbPts.Append(';');
                    sbPts.Append(route.Points[i].Latitude.ToString("F5", CultureInfo.InvariantCulture))
                         .Append(',')
                         .Append(route.Points[i].Longitude.ToString("F5", CultureInfo.InvariantCulture));
                }
                var last = route.Points[route.Points.Count - 1];
                sbPts.Append(';').Append(last.Latitude.ToString("F5", CultureInfo.InvariantCulture))
                     .Append(',').Append(last.Longitude.ToString("F5", CultureInfo.InvariantCulture));

                string entry = string.Format(
                    CultureInfo.InvariantCulture,
                    "{0:F4}|{1:F4}|{2:F4}|{3:F4}|{4}|{5:F1}|{6:F1}|{7}",
                    fLat, fLon, tLat, tLon,
                    (mode ?? "Car").Replace("|", ""),
                    route.TotalDistanceMeters,
                    route.TotalDurationSeconds,
                    sbPts.ToString());

                existing.Insert(0, entry);
                if (existing.Count > 25) existing.RemoveRange(25, existing.Count - 25);
                File.WriteAllLines(cachePath, existing);
            }
            catch { }
        }

        private static NavRouteResult TryLoadCachedRoute(double fLat, double fLon, double tLat, double tLon, string mode)
        {
            try
            {
                string cachePath = Path.Combine(GetRoutingFolder(), "cached_routes.txt");
                if (!File.Exists(cachePath)) return null;
                string[] lines = File.ReadAllLines(cachePath);
                foreach (string line in lines)
                {
                    string[] parts = line.Split('|');
                    if (parts.Length < 8) continue;
                    double cfLat = double.Parse(parts[0], CultureInfo.InvariantCulture);
                    double cfLon = double.Parse(parts[1], CultureInfo.InvariantCulture);
                    double ctLat = double.Parse(parts[2], CultureInfo.InvariantCulture);
                    double ctLon = double.Parse(parts[3], CultureInfo.InvariantCulture);

                    if (HaversineMeters(fLat, fLon, cfLat, cfLon) <= 2500.0 &&
                        HaversineMeters(tLat, tLon, ctLat, ctLon) <= 2500.0)
                    {
                        var pts = new List<BasicGeoposition>();
                        foreach (string pair in parts[7].Split(';'))
                        {
                            string[] ll = pair.Split(',');
                            if (ll.Length == 2)
                            {
                                pts.Add(new BasicGeoposition
                                {
                                    Latitude = double.Parse(ll[0], CultureInfo.InvariantCulture),
                                    Longitude = double.Parse(ll[1], CultureInfo.InvariantCulture)
                                });
                            }
                        }
                        if (pts.Count >= 3)
                        {
                            double distM = double.Parse(parts[5], CultureInfo.InvariantCulture);
                            double durS = double.Parse(parts[6], CultureInfo.InvariantCulture);
                            return new NavRouteResult
                            {
                                Points = pts,
                                Steps = BuildStepsFromPolyline(pts, null),
                                TotalDistanceMeters = distM,
                                TotalDurationSeconds = durS,
                                SourceLabel = "Offline cached route"
                            };
                        }
                    }
                }
            }
            catch { }
            return null;
        }

        private struct Edge
        {
            public int To;
            public double Cost;
            public double Dist;
            public string Road;
            public bool IsRoundabout;
        }

        /// <summary>
        /// Runs on-device A* road routing across all downloaded offline district road graphs,
        /// then checks the offline cached routes store. Works 100% offline on W10M 1511+.
        /// </summary>
        public static NavRouteResult TryRouteOffline(double fLat, double fLon, double tLat, double tLon, string mode)
        {
            var cached = TryLoadCachedRoute(fLat, fLon, tLat, tLon, mode);
            if (cached != null) return cached;

            try
            {
                string folder = GetRoutingFolder();
                string[] files = Directory.GetFiles(folder, "graph_*.txt");
                if (files == null || files.Length == 0) return null;

                double tripKm = HaversineMeters(fLat, fLon, tLat, tLon) / 1000.0;
                double pad = tripKm < 100.0 ? 0.25 : 0.45;
                double minQlat = Math.Min(fLat, tLat) - pad;
                double maxQlat = Math.Max(fLat, tLat) + pad;
                double minQlon = Math.Min(fLon, tLon) - pad;
                double maxQlon = Math.Max(fLon, tLon) + pad;

                var nodeKeyToId = new Dictionary<long, int>(4096);
                var nodeLat = new List<double>(4096);
                var nodeLon = new List<double>(4096);
                var adj = new List<List<Edge>>(4096);

                foreach (string file in files)
                {
                    bool firstLine = true;
                    bool skipFile = false;
                    foreach (string line in File.ReadLines(file))
                    {
                        if (firstLine)
                        {
                            firstLine = false;
                            if (line.StartsWith("BBOX|"))
                            {
                                string[] b = line.Split('|');
                                if (b.Length >= 5)
                                {
                                    double bMinLat = double.Parse(b[1], CultureInfo.InvariantCulture);
                                    double bMinLon = double.Parse(b[2], CultureInfo.InvariantCulture);
                                    double bMaxLat = double.Parse(b[3], CultureInfo.InvariantCulture);
                                    double bMaxLon = double.Parse(b[4], CultureInfo.InvariantCulture);
                                    if (bMaxLat < minQlat || bMinLat > maxQlat || bMaxLon < minQlon || bMinLon > maxQlon)
                                    {
                                        skipFile = true;
                                        break;
                                    }
                                }
                                continue;
                            }
                        }
                        if (skipFile) break;
                        if (!line.StartsWith("W|")) continue;
                        string[] parts = line.Split('|');
                        if (parts.Length < 4) continue;
                        string roadName = parts[1];
                        string hw = parts[2];
                        bool hasFlags = parts.Length >= 5;
                        string flags = hasFlags ? parts[3] : "";
                        string coordsRaw = hasFlags ? parts[4] : parts[3];
                        bool isRoundabout = flags.IndexOf('R') >= 0;
                        bool isUnpaved = flags.IndexOf('U') >= 0;
                        bool forwardOnly = (mode != "Walk") && flags.StartsWith("F");
                        bool reverseOnly = (mode != "Walk") && flags.StartsWith("B");
                        string[] coordPairs = coordsRaw.Split(';');
                        if (coordPairs.Length < 2) continue;
                        string[] firstPair = coordPairs[0].Split(',');
                        if (firstPair.Length != 2) continue;
                        double lat0 = double.Parse(firstPair[0], CultureInfo.InvariantCulture);
                        double lon0 = double.Parse(firstPair[1], CultureInfo.InvariantCulture);
                        if (lat0 < minQlat || lat0 > maxQlat || lon0 < minQlon || lon0 > maxQlon) continue;
                        if (tripKm > 25.0 && hw == "tertiary")
                        {
                            bool nearStart = Math.Abs(lat0 - fLat) < 0.14 && Math.Abs(lon0 - fLon) < 0.14;
                            bool nearEnd = Math.Abs(lat0 - tLat) < 0.14 && Math.Abs(lon0 - tLon) < 0.14;
                            if (!nearStart && !nearEnd) continue;
                        }
                        double speedWeight = GetSpeedWeight(hw, mode);
                        if (isUnpaved && mode != "Walk") speedWeight *= 0.55;

                        int prevId = -1;
                        for (int ci = 0; ci < coordPairs.Length; ci++)
                        {
                            string[] ll = coordPairs[ci].Split(',');
                            if (ll.Length != 2) continue;
                            double lat = double.Parse(ll[0], CultureInfo.InvariantCulture);
                            double lon = double.Parse(ll[1], CultureInfo.InvariantCulture);

                            long qLat = (long)Math.Round(lat * 2000.0);
                            long qLon = (long)Math.Round(lon * 2000.0);
                            long key = (qLat << 24) ^ (qLon & 0xFFFFFFL);

                            int nid;
                            if (!nodeKeyToId.TryGetValue(key, out nid))
                            {
                                if (nodeLat.Count >= 55000) break;
                                nid = nodeLat.Count;
                                nodeKeyToId[key] = nid;
                                nodeLat.Add(lat);
                                nodeLon.Add(lon);
                                adj.Add(new List<Edge>(3));
                            }

                            if (prevId >= 0 && prevId != nid)
                            {
                                double dist = HaversineMeters(nodeLat[prevId], nodeLon[prevId], lat, lon);
                                double cost = dist / speedWeight;
                                if (!reverseOnly) adj[prevId].Add(new Edge { To = nid, Cost = cost, Dist = dist, Road = roadName, IsRoundabout = isRoundabout });
                                if (!forwardOnly) adj[nid].Add(new Edge { To = prevId, Cost = cost, Dist = dist, Road = roadName, IsRoundabout = isRoundabout });
                            }
                            prevId = nid;
                        }
                    }
                }

                int n = nodeLat.Count;
                if (n < 10) return null;

                int startNode = -1, goalNode = -1;
                double bestStart = 12000.0, bestGoal = 12000.0;
                for (int i = 0; i < n; i++)
                {
                    if (adj[i].Count == 0) continue;
                    double ds = HaversineMeters(fLat, fLon, nodeLat[i], nodeLon[i]);
                    if (ds < bestStart) { bestStart = ds; startNode = i; }
                    double dg = HaversineMeters(tLat, tLon, nodeLat[i], nodeLon[i]);
                    if (dg < bestGoal) { bestGoal = dg; goalNode = i; }
                }

                if (startNode < 0 || goalNode < 0 || startNode == goalNode) return null;

                double[] gScore = new double[n];
                int[] cameFrom = new int[n];
                string[] cameRoad = new string[n];
                bool[] cameRoundabout = new bool[n];
                bool[] closed = new bool[n];
                for (int i = 0; i < n; i++) { gScore[i] = double.PositiveInfinity; cameFrom[i] = -1; }

                double maxSpeed = mode == "Walk" ? 1.5 : 22.0;
                gScore[startNode] = 0.0;
                var heap = new MinHeap();
                heap.Push(startNode, HaversineMeters(nodeLat[startNode], nodeLon[startNode], nodeLat[goalNode], nodeLon[goalNode]) / maxSpeed);

                int expanded = 0;
                bool found = false;
                while (heap.Count > 0 && expanded < 40000)
                {
                    int cur = heap.Pop();
                    if (closed[cur]) continue;
                    closed[cur] = true;
                    expanded++;

                    if (cur == goalNode) { found = true; break; }

                    int prevNode = cameFrom[cur];
                    string prevRoadName = cameRoad[cur] ?? "";
                    var edges = adj[cur];
                    for (int ei = 0; ei < edges.Count; ei++)
                    {
                        Edge e = edges[ei];
                        if (closed[e.To]) continue;
                        double turnPen = 0.0;
                        if (prevNode >= 0 && mode != "Walk")
                        {
                            double b1 = BearingDegrees(nodeLat[prevNode], nodeLon[prevNode], nodeLat[cur], nodeLon[cur]);
                            double b2 = BearingDegrees(nodeLat[cur], nodeLon[cur], nodeLat[e.To], nodeLon[e.To]);
                            double ang = Math.Abs(((b2 - b1 + 540.0) % 360.0) - 180.0);
                            if (ang >= 125.0) turnPen += 18.0;
                            else if (ang >= 55.0) turnPen += 10.0;
                            else if (ang >= 32.0) turnPen += 5.0;
                            if (!string.IsNullOrEmpty(prevRoadName) && !string.IsNullOrEmpty(e.Road) &&
                                !string.Equals(prevRoadName, e.Road, StringComparison.OrdinalIgnoreCase))
                            {
                                turnPen += 3.5;
                            }
                        }
                        double tentativeG = gScore[cur] + e.Cost + turnPen;
                        if (tentativeG < gScore[e.To])
                        {
                            gScore[e.To] = tentativeG;
                            cameFrom[e.To] = cur;
                            cameRoad[e.To] = e.Road;
                            cameRoundabout[e.To] = e.IsRoundabout;
                            double h = HaversineMeters(nodeLat[e.To], nodeLon[e.To], nodeLat[goalNode], nodeLon[goalNode]) / maxSpeed;
                            heap.Push(e.To, tentativeG + h);
                        }
                    }
                }

                if (!found) return null;

                var pathNodes = new List<int>();
                var pathRoads = new List<string>();
                int curr = goalNode;
                while (curr >= 0)
                {
                    pathNodes.Add(curr);
                    pathRoads.Add(cameRoad[curr] ?? "");
                    curr = cameFrom[curr];
                }
                pathNodes.Reverse();
                pathRoads.Reverse();

                var pts = new List<BasicGeoposition>(pathNodes.Count + 2);
                pts.Add(new BasicGeoposition { Latitude = fLat, Longitude = fLon });
                double totalDist = bestStart + bestGoal;
                for (int i = 0; i < pathNodes.Count; i++)
                {
                    int idx = pathNodes[i];
                    pts.Add(new BasicGeoposition { Latitude = nodeLat[idx], Longitude = nodeLon[idx] });
                    if (i > 0)
                        totalDist += HaversineMeters(nodeLat[pathNodes[i - 1]], nodeLon[pathNodes[i - 1]], nodeLat[idx], nodeLon[idx]);
                }
                pts.Add(new BasicGeoposition { Latitude = tLat, Longitude = tLon });

                double avgSpeed = mode == "Walk" ? 1.35 : (mode == "Motorcycle" ? 11.5 : 10.5);
                var routeSteps = BuildStepsFromPolyline(pts, pathRoads);
                return new NavRouteResult
                {
                    Points = pts,
                    Steps = routeSteps,
                    TotalDistanceMeters = totalDist,
                    TotalDurationSeconds = DrivingDynamicsService.CalibrateRouteDurationSeconds(totalDist, Math.Max(60.0, totalDist / avgSpeed), mode, routeSteps.Count, false),
                    SourceLabel = "Offline road map"
                };
            }
            catch
            {
                return null;
            }
        }

        private static double GetSpeedWeight(string hw, string mode)
        {
            if (mode == "Walk") return 1.4;
            if (hw.StartsWith("motorway")) return 22.0;
            if (hw.StartsWith("trunk")) return 18.0;
            if (hw.StartsWith("primary")) return 15.0;
            if (hw.StartsWith("secondary")) return 12.0;
            if (hw.StartsWith("tertiary")) return 9.5;
            return 7.0;
        }

        private static List<RouteStepItem> BuildStepsFromPolyline(List<BasicGeoposition> pts, List<string> roadNames)
        {
            var steps = new List<RouteStepItem>();
            if (pts == null || pts.Count < 2) return steps;

            double accumDist = 0.0;
            double prevBearing = BearingDegrees(pts[0].Latitude, pts[0].Longitude, pts[1].Latitude, pts[1].Longitude);
            string prevRoad = (roadNames != null && roadNames.Count > 1) ? roadNames[1] : "";

            for (int i = 1; i < pts.Count - 1; i++)
            {
                accumDist += HaversineMeters(pts[i - 1].Latitude, pts[i - 1].Longitude, pts[i].Latitude, pts[i].Longitude);
                double nextBearing = BearingDegrees(pts[i].Latitude, pts[i].Longitude, pts[i + 1].Latitude, pts[i + 1].Longitude);
                double delta = ((nextBearing - prevBearing + 540.0) % 360.0) - 180.0;
                string curRoad = (roadNames != null && i < roadNames.Count) ? roadNames[i] : "";
                bool roadChanged = !string.IsNullOrEmpty(curRoad) && curRoad != prevRoad;

                double absD = Math.Abs(delta);
                if ((absD >= 36.0 && accumDist >= 35.0) || (roadChanged && accumDist >= 180.0))
                {
                    string mod;
                    if (absD >= 145.0) mod = "uturn";
                    else if (delta <= -115.0) mod = "sharp left";
                    else if (delta <= -42.0) mod = "left";
                    else if (delta <= -25.0) mod = "slight left";
                    else if (delta >= 115.0) mod = "sharp right";
                    else if (delta >= 42.0) mod = "right";
                    else if (delta >= 25.0) mod = "slight right";
                    else mod = "straight";

                    string txt = LocalizationService.FormatManeuver("turn", mod, curRoad);
                    steps.Add(new RouteStepItem
                    {
                        Instruction = txt,
                        Road = curRoad,
                        Modifier = mod,
                        DistanceMeters = Math.Max(30.0, accumDist),
                        Lat = pts[i].Latitude,
                        Lon = pts[i].Longitude
                    });
                    accumDist = 0.0;
                    prevRoad = curRoad;
                }
                prevBearing = nextBearing;
            }

            var endPt = pts[pts.Count - 1];
            steps.Add(new RouteStepItem
            {
                Instruction = LocalizationService.T("arrived"),
                Road = "",
                Modifier = "straight",
                DistanceMeters = Math.Max(30.0, accumDist),
                Lat = endPt.Latitude,
                Lon = endPt.Longitude
            });
            return steps;
        }

        private static double BearingDegrees(double lat1, double lon1, double lat2, double lon2)
        {
            double r1 = lat1 * Math.PI / 180.0;
            double r2 = lat2 * Math.PI / 180.0;
            double dLon = (lon2 - lon1) * Math.PI / 180.0;
            double y = Math.Sin(dLon) * Math.Cos(r2);
            double x = Math.Cos(r1) * Math.Sin(r2) - Math.Sin(r1) * Math.Cos(r2) * Math.Cos(dLon);
            return (Math.Atan2(y, x) * 180.0 / Math.PI + 360.0) % 360.0;
        }

        private static double HaversineMeters(double lat1, double lon1, double lat2, double lon2)
        {
            double dLat = (lat2 - lat1) * Math.PI / 180.0;
            double dLon = (lon2 - lon1) * Math.PI / 180.0;
            double a = Math.Sin(dLat / 2) * Math.Sin(dLat / 2) +
                Math.Cos(lat1 * Math.PI / 180.0) * Math.Cos(lat2 * Math.PI / 180.0) *
                Math.Sin(dLon / 2) * Math.Sin(dLon / 2);
            return 2.0 * 6371000.0 * Math.Atan2(Math.Sqrt(a), Math.Sqrt(1.0 - a));
        }

        private sealed class MinHeap
        {
            private readonly List<int> _nodes = new List<int>(256);
            private readonly List<double> _keys = new List<double>(256);
            public int Count { get { return _nodes.Count; } }

            public void Push(int node, double key)
            {
                _nodes.Add(node);
                _keys.Add(key);
                int i = _nodes.Count - 1;
                while (i > 0)
                {
                    int p = (i - 1) >> 1;
                    if (_keys[p] <= _keys[i]) break;
                    Swap(i, p);
                    i = p;
                }
            }

            public int Pop()
            {
                int top = _nodes[0];
                int last = _nodes.Count - 1;
                _nodes[0] = _nodes[last];
                _keys[0] = _keys[last];
                _nodes.RemoveAt(last);
                _keys.RemoveAt(last);
                int i = 0;
                int n = _nodes.Count;
                while (true)
                {
                    int l = (i << 1) + 1;
                    int r = l + 1;
                    int s = i;
                    if (l < n && _keys[l] < _keys[s]) s = l;
                    if (r < n && _keys[r] < _keys[s]) s = r;
                    if (s == i) break;
                    Swap(i, s);
                    i = s;
                }
                return top;
            }

            private void Swap(int a, int b)
            {
                int tn = _nodes[a]; _nodes[a] = _nodes[b]; _nodes[b] = tn;
                double tk = _keys[a]; _keys[a] = _keys[b]; _keys[b] = tk;
            }
        }
    }

    public sealed class OfflineVectorWay
    {
        public bool IsMajor;
        public List<BasicGeoposition> Points;
    }

    public static class OfflineVectorCache
    {
        private static readonly object _lock = new object();
        private static int _lastFileCount = -1;
        private static List<OfflineVectorWay> _cachedWays = new List<OfflineVectorWay>();

        public static void Invalidate()
        {
            lock (_lock) { _lastFileCount = -1; _cachedWays.Clear(); }
        }

        public static List<OfflineVectorWay> GetWaysInViewport(double minLat, double minLon, double maxLat, double maxLon, int maxWays)
        {
            var result = new List<OfflineVectorWay>(Math.Min(maxWays, 200));
            try
            {
                string dir = Path.Combine(ApplicationData.Current.LocalFolder.Path, "OfflineRouting");
                if (!Directory.Exists(dir)) return result;
                string[] files = Directory.GetFiles(dir, "graph_*.txt");
                if (files == null || files.Length == 0) return result;

                List<OfflineVectorWay> pool;
                lock (_lock)
                {
                    if (_lastFileCount != files.Length)
                    {
                        var loaded = new List<OfflineVectorWay>(1024);
                        foreach (string f in files)
                        {
                            string[] lines = File.ReadAllLines(f);
                            for (int li = 1; li < lines.Length && loaded.Count < 4500; li++)
                            {
                                string line = lines[li];
                                if (!line.StartsWith("W|")) continue;
                                string[] parts = line.Split('|');
                                if (parts.Length < 4) continue;
                                string hw = parts[2];
                                bool isMajor = hw.StartsWith("motorway") || hw.StartsWith("trunk") || hw.StartsWith("primary");
                                var pts = new List<BasicGeoposition>();
                                foreach (string pair in parts[3].Split(';'))
                                {
                                    string[] ll = pair.Split(',');
                                    if (ll.Length == 2)
                                    {
                                        pts.Add(new BasicGeoposition
                                        {
                                            Latitude = double.Parse(ll[0], CultureInfo.InvariantCulture),
                                            Longitude = double.Parse(ll[1], CultureInfo.InvariantCulture)
                                        });
                                    }
                                }
                                if (pts.Count >= 2) loaded.Add(new OfflineVectorWay { IsMajor = isMajor, Points = pts });
                            }
                        }
                        _cachedWays = loaded;
                        _lastFileCount = files.Length;
                    }
                    pool = _cachedWays;
                }

                for (int i = 0; i < pool.Count && result.Count < maxWays; i++)
                {
                    var w = pool[i];
                    var p0 = w.Points[0];
                    var p1 = w.Points[w.Points.Count - 1];
                    bool inBox =
                        (p0.Latitude >= minLat && p0.Latitude <= maxLat && p0.Longitude >= minLon && p0.Longitude <= maxLon) ||
                        (p1.Latitude >= minLat && p1.Latitude <= maxLat && p1.Longitude >= minLon && p1.Longitude <= maxLon);
                    if (inBox) result.Add(w);
                }
            }
            catch { }
            return result;
        }
    }

}
