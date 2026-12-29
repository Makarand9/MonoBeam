package com.monobeam.app.offline

import android.content.Context
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.NavRoute
import com.monobeam.app.data.RouteStep
import com.monobeam.app.data.TravelMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.PriorityQueue
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class WorldCountryPack(
    val slug: String,
    val displayName: String,
    val continent: String,
    val country: String,
    val state: String,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val minZoom: Int,
    val maxZoom: Int
)

data class WorldDownloadStatus(
    val activeSlug: String? = null,
    val label: String = "",
    val progress: Float = 0f
)

private data class RoadEdge(val to: Int, val cost: Double, val road: String, val isRoundabout: Boolean = false)

object WorldOfflineEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _downloadStatus = MutableStateFlow(WorldDownloadStatus())
    val downloadStatus: StateFlow<WorldDownloadStatus> = _downloadStatus.asStateFlow()

    private val _downloadedSlugs = MutableStateFlow<Set<String>>(emptySet())
    val downloadedSlugs: StateFlow<Set<String>> = _downloadedSlugs.asStateFlow()

    private fun rootDir(context: Context): File =
        File(context.filesDir, "monobeam_world_offline").apply { mkdirs() }

    private fun routingDir(context: Context): File =
        File(rootDir(context), "routing").apply { mkdirs() }

    private fun tilesDir(context: Context, slug: String): File =
        File(File(rootDir(context), "tiles"), slug)

    private fun graphFile(context: Context, slug: String): File =
        File(routingDir(context), "graph_$slug.txt")

    private fun manifestFile(context: Context, slug: String): File =
        File(rootDir(context), "done_$slug.txt")

    fun loadWorldCountries(context: Context): List<WorldCountryPack> {
        refreshDownloadedSet(context)
        return runCatching {
            context.assets.open("world_countries.csv").bufferedReader().useLines { lines ->
                lines.mapNotNull { line ->
                    val p = line.split("|")
                    if (p.size >= 11) {
                        WorldCountryPack(
                            slug = p[0],
                            displayName = p[1],
                            continent = p[2],
                            country = p[3],
                            state = p[4],
                            minLat = p[5].toDouble(),
                            minLon = p[6].toDouble(),
                            maxLat = p[7].toDouble(),
                            maxLon = p[8].toDouble(),
                            minZoom = p[9].toInt(),
                            maxZoom = p[10].toInt()
                        )
                    } else null
                }.toList()
            }
        }.getOrDefault(emptyList())
    }

    fun refreshDownloadedSet(context: Context) {
        val dir = rootDir(context)
        val slugs = dir.listFiles()
            ?.filter { it.name.startsWith("done_") && it.name.endsWith(".txt") }
            ?.map { it.name.removePrefix("done_").removeSuffix(".txt") }
            ?.toSet()
            ?: emptySet()
        _downloadedSlugs.value = slugs
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
        _downloadStatus.value = WorldDownloadStatus()
    }

    fun deleteCountry(context: Context, slug: String) {
        runCatching { tilesDir(context, slug).deleteRecursively() }
        runCatching { graphFile(context, slug).delete() }
        runCatching { manifestFile(context, slug).delete() }
        refreshDownloadedSet(context)
    }

    fun startCountryDownload(context: Context, pack: WorldCountryPack, includeRouting: Boolean) {
        if (activeJob?.isActive == true) return
        val appCtx = context.applicationContext
        activeJob = scope.launch {
            try {
                _downloadStatus.value = WorldDownloadStatus(pack.slug, "Downloading ${pack.country} map tiles...", 0.02f)
                val coords = mutableListOf<Triple<Int, Int, Int>>()
                for (z in pack.minZoom..pack.maxZoom) {
                    val maxT = 1 shl z
                    val x0 = max(0, lonToTileX(pack.minLon, z))
                    val x1 = min(maxT - 1, lonToTileX(pack.maxLon, z))
                    val y0 = max(0, latToTileY(pack.maxLat, z))
                    val y1 = min(maxT - 1, latToTileY(pack.minLat, z))
                    for (x in x0..x1) {
                        for (y in y0..y1) {
                            if (coords.size < 450) coords.add(Triple(z, x, y))
                        }
                    }
                }
                val tDir = tilesDir(appCtx, pack.slug).apply { mkdirs() }
                var done = 0
                val total = max(1, coords.size)
                for ((z, x, y) in coords) {
                    if (!isActive) throw CancellationException()
                    val out = File(tDir, "${z}_${x}_${y}.png")
                    if (!out.exists() || out.length() < 100) {
                        val req = Request.Builder()
                            .url("https://tile.openstreetmap.org/$z/$x/$y.png")
                            .header("User-Agent", "MonoBeam-Android/2.0")
                            .build()
                        runCatching {
                            client.newCall(req).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    resp.body?.bytes()?.let { out.writeBytes(it) }
                                }
                            }
                        }
                    }
                    done++
                    if (done % 5 == 0 || done == total) {
                        val frac = (done.toFloat() / total.toFloat()) * (if (includeRouting) 0.85f else 0.98f)
                        _downloadStatus.value = WorldDownloadStatus(pack.slug, "${pack.country}: $done/$total tiles", frac)
                    }
                }

                if (includeRouting && isActive) {
                    _downloadStatus.value = WorldDownloadStatus(pack.slug, "Downloading ${pack.country} offline roads...", 0.90f)
                    downloadRoadGraph(appCtx, pack)
                }

                manifestFile(appCtx, pack.slug).writeText("${pack.country}|$done")
                refreshDownloadedSet(appCtx)
            } catch (_: CancellationException) {
            } catch (_: Exception) {
            } finally {
                _downloadStatus.value = WorldDownloadStatus()
                activeJob = null
            }
        }
    }


    fun hasRoadGraphForSlug(context: Context, slug: String): Boolean {
        val f = graphFile(context, slug)
        return f.exists() && f.length() > 512L
    }

    fun downloadRoadGraphForState(context: Context, slug: String, displayName: String) {
        if (hasRoadGraphForSlug(context, slug)) return
        val bbox = OfflineGazetteer.findStateOrCountryBbox(context, displayName)
            ?: OfflineGazetteer.findStateOrCountryBbox(context, slug)
            ?: return
        val syntheticPack = WorldCountryPack(
            slug = slug,
            displayName = displayName,
            continent = "Offline",
            country = displayName,
            state = displayName,
            minLat = bbox[0],
            minLon = bbox[1],
            maxLat = bbox[2],
            maxLon = bbox[3],
            minZoom = 6,
            maxZoom = 12
        )
        runCatching { downloadRoadGraph(context, syntheticPack) }
    }

    private fun downloadRoadGraph(context: Context, pack: WorldCountryPack) {
        val span = max(pack.maxLat - pack.minLat, pack.maxLon - pack.minLon)
        val rMinLat: Double
        val rMaxLat: Double
        val rMinLon: Double
        val rMaxLon: Double
        val hwFilter: String
        if (span <= 1.5) {
            rMinLat = pack.minLat; rMaxLat = pack.maxLat; rMinLon = pack.minLon; rMaxLon = pack.maxLon
            hwFilter = "^(motorway|trunk|primary|secondary|tertiary|unclassified|motorway_link|trunk_link|primary_link|secondary_link)$"
        } else if (span <= 4.5) {
            rMinLat = pack.minLat; rMaxLat = pack.maxLat; rMinLon = pack.minLon; rMaxLon = pack.maxLon
            hwFilter = "^(motorway|trunk|primary|secondary)$"
        } else {
            val cLat = (pack.minLat + pack.maxLat) * 0.5
            val cLon = (pack.minLon + pack.maxLon) * 0.5
            rMinLat = max(pack.minLat, cLat - 2.2); rMaxLat = min(pack.maxLat, cLat + 2.2)
            rMinLon = max(pack.minLon, cLon - 2.2); rMaxLon = min(pack.maxLon, cLon + 2.2)
            hwFilter = "^(motorway|trunk|primary)$"
        }

        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", rMinLat, rMinLon, rMaxLat, rMaxLon)
        val query = "[out:json][timeout:20];way[\"highway\"~\"$hwFilter\"]($bbox);out geom;"
        val enc = URLEncoder.encode(query, "UTF-8")
        val endpoints = listOf(
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter?data=$enc",
            "https://overpass-api.de/api/interpreter?data=$enc"
        )
        var raw: String? = null
        for (url in endpoints) {
            raw = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/2.0").build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()
            if (!raw.isNullOrEmpty() && raw.contains("\"elements\"")) break
        }
        if (raw.isNullOrEmpty()) return

        runCatching {
            val elements = JSONObject(raw).optJSONArray("elements") ?: return
            val lines = ArrayList<String>(elements.length() + 2)
            lines.add(String.format(Locale.US, "BBOX|%.5f|%.5f|%.5f|%.5f", rMinLat, rMinLon, rMaxLat, rMaxLon))
            for (i in 0 until elements.length()) {
                val el = elements.optJSONObject(i) ?: continue
                val geom = el.optJSONArray("geometry") ?: continue
                if (geom.length() < 2) continue
                val tags = el.optJSONObject("tags")
                val name = (tags?.optString("name").orEmpty().ifBlank { tags?.optString("ref").orEmpty() })
                    .replace("|", " ").replace("\n", "")
                val hw = tags?.optString("highway", "road").orEmpty().replace("|", "")
                val onewayRaw = tags?.optString("oneway", "").orEmpty().lowercase(Locale.US)
                val junctionRaw = tags?.optString("junction", "").orEmpty().lowercase(Locale.US)
                val surfaceRaw = tags?.optString("surface", "").orEmpty().lowercase(Locale.US)
                val isRoundabout = junctionRaw == "roundabout" || junctionRaw == "circular"
                val onewayFlag = when {
                    onewayRaw == "-1" || onewayRaw == "reverse" -> "B"
                    onewayRaw == "yes" || onewayRaw == "1" || onewayRaw == "true" || isRoundabout || hw == "motorway" || hw.endsWith("_link") -> "F"
                    else -> "0"
                }
                val unpavedFlag = if (surfaceRaw in setOf("unpaved", "dirt", "mud", "sand", "grass", "ground", "gravel", "earth")) "U" else ""
                val flags = onewayFlag + (if (isRoundabout) "R" else "") + unpavedFlag
                val sb = StringBuilder("W|$name|$hw|$flags|")
                for (k in 0 until geom.length()) {
                    val pt = geom.getJSONObject(k)
                    if (k > 0) sb.append(';')
                    sb.append(String.format(Locale.US, "%.5f,%.5f", pt.getDouble("lat"), pt.getDouble("lon")))
                }
                lines.add(sb.toString())
            }
            if (lines.size > 1) graphFile(context, pack.slug).writeText(lines.joinToString("\n"))
        }
    }

    fun saveRouteToCache(context: Context, origin: LatLon, dest: LatLon, mode: TravelMode, route: NavRoute) {
        scope.launch {
            runCatching {
                if (route.points.size < 3) return@launch
                val cache = File(routingDir(context), "cached_routes.txt")
                val existing = if (cache.exists()) cache.readLines().toMutableList() else mutableListOf()
                val step = max(1, route.points.size / 220)
                val sb = StringBuilder()
                var i = 0
                while (i < route.points.size) {
                    if (sb.isNotEmpty()) sb.append(';')
                    sb.append(String.format(Locale.US, "%.5f,%.5f", route.points[i].lat, route.points[i].lon))
                    i += step
                }
                val last = route.points.last()
                sb.append(';').append(String.format(Locale.US, "%.5f,%.5f", last.lat, last.lon))
                val entry = String.format(
                    Locale.US,
                    "%.4f|%.4f|%.4f|%.4f|%s|%.1f|%.1f|%s",
                    origin.lat, origin.lon, dest.lat, dest.lon, mode.name,
                    route.totalDistanceMeters, route.totalDurationSeconds, sb.toString()
                )
                existing.add(0, entry)
                cache.writeText(existing.take(25).joinToString("\n"))
            }
        }
    }

    suspend fun tryRouteOffline(context: Context, origin: LatLon, dest: LatLon, mode: TravelMode): NavRoute? =
        withContext(Dispatchers.IO) {
            // 1. Check cached online routes first
            tryLoadCachedRoute(context, origin, dest)?.let { return@withContext it }

            // 2. On-device A* across downloaded world road graphs
            runCatching {
                val files = routingDir(context).listFiles()?.filter { f -> f.name.startsWith("graph_") && f.name.endsWith(".txt") }
                    ?: return@withContext null
                if (files.isEmpty()) return@withContext null

                val minQlat = min(origin.lat, dest.lat) - 0.25
                val maxQlat = max(origin.lat, dest.lat) + 0.25
                val minQlon = min(origin.lon, dest.lon) - 0.25
                val maxQlon = max(origin.lon, dest.lon) + 0.25

                val keyToId = HashMap<Long, Int>(4096)
                val nodeLat = ArrayList<Double>(4096)
                val nodeLon = ArrayList<Double>(4096)
                val adj = ArrayList<ArrayList<RoadEdge>>(4096)

                for (f in files) {
                    val lines = f.readLines()
                    if (lines.size < 2) continue
                    if (lines[0].startsWith("BBOX|")) {
                        val b = lines[0].split("|")
                        if (b.size >= 5) {
                            val bMinLat = b[1].toDouble(); val bMinLon = b[2].toDouble()
                            val bMaxLat = b[3].toDouble(); val bMaxLon = b[4].toDouble()
                            if (bMaxLat < minQlat || bMinLat > maxQlat || bMaxLon < minQlon || bMinLon > maxQlon) continue
                        }
                    }
                    for (li in 1 until lines.size) {
                        val line = lines[li]
                        if (!line.startsWith("W|")) continue
                        val p = line.split("|")
                        if (p.size < 4) continue
                        val road = p[1]
                        val hw = p[2]
                        val hasFlags = p.size >= 5
                        val flags = if (hasFlags) p[3] else ""
                        val coordsStr = if (hasFlags) p[4] else p[3]
                        val isRoundabout = flags.contains('R')
                        val isUnpaved = flags.contains('U')
                        val forwardOnly = mode != TravelMode.WALK && flags.startsWith("F")
                        val reverseOnly = mode != TravelMode.WALK && flags.startsWith("B")
                        var speed = speedWeight(hw, mode)
                        if (isUnpaved && mode != TravelMode.WALK) speed *= 0.55
                        var prev = -1
                        for (pair in coordsStr.split(';')) {
                            val ll = pair.split(',')
                            if (ll.size != 2) continue
                            val lat = ll[0].toDouble(); val lon = ll[1].toDouble()
                            val key = ((lat * 10000.0).roundToLong() shl 24) xor ((lon * 10000.0).roundToLong() and 0xFFFFFFL)
                            val nid = keyToId.getOrPut(key) {
                                val id = nodeLat.size
                                nodeLat.add(lat); nodeLon.add(lon); adj.add(ArrayList(3))
                                id
                            }
                            if (prev >= 0 && prev != nid) {
                                val d = haversine(nodeLat[prev], nodeLon[prev], lat, lon)
                                val c = d / speed
                                if (!reverseOnly) adj[prev].add(RoadEdge(nid, c, road, isRoundabout))
                                if (!forwardOnly) adj[nid].add(RoadEdge(prev, c, road, isRoundabout))
                            }
                            prev = nid
                        }
                    }
                }

                val n = nodeLat.size
                if (n < 10) return@withContext null

                var startNode = -1; var goalNode = -1
                var bestS = 20000.0; var bestG = 20000.0
                for (i in 0 until n) {
                    val ds = haversine(origin.lat, origin.lon, nodeLat[i], nodeLon[i])
                    if (ds < bestS) { bestS = ds; startNode = i }
                    val dg = haversine(dest.lat, dest.lon, nodeLat[i], nodeLon[i])
                    if (dg < bestG) { bestG = dg; goalNode = i }
                }
                if (startNode < 0 || goalNode < 0 || startNode == goalNode) return@withContext null

                val gScore = DoubleArray(n) { Double.POSITIVE_INFINITY }
                val cameFrom = IntArray(n) { -1 }
                val cameRoad = arrayOfNulls<String>(n)
                val closed = BooleanArray(n)
                val maxSpd = if (mode == TravelMode.WALK) 1.5 else 24.0
                gScore[startNode] = 0.0
                val pq = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
                pq.add(startNode to (haversine(nodeLat[startNode], nodeLon[startNode], nodeLat[goalNode], nodeLon[goalNode]) / maxSpd))

                var expanded = 0; var found = false
                while (pq.isNotEmpty() && expanded < 40000) {
                    val cur = pq.poll()!!.first
                    if (closed[cur]) continue
                    closed[cur] = true
                    expanded++
                    if (cur == goalNode) { found = true; break }
                    val prevNode = cameFrom[cur]
                    val prevRoadName = cameRoad[cur].orEmpty()
                    for (e in adj[cur]) {
                        if (closed[e.to]) continue
                        var turnPen = 0.0
                        if (prevNode >= 0 && mode != TravelMode.WALK) {
                            val b1 = bearing(LatLon(nodeLat[prevNode], nodeLon[prevNode]), LatLon(nodeLat[cur], nodeLon[cur]))
                            val b2 = bearing(LatLon(nodeLat[cur], nodeLon[cur]), LatLon(nodeLat[e.to], nodeLon[e.to]))
                            val ang = abs(((b2 - b1 + 540.0) % 360.0) - 180.0)
                            turnPen += when {
                                ang >= 125.0 -> 18.0
                                ang >= 55.0 -> 10.0
                                ang >= 32.0 -> 5.0
                                else -> 0.0
                            }
                            if (prevRoadName.isNotEmpty() && e.road.isNotEmpty() && !prevRoadName.equals(e.road, ignoreCase = true)) {
                                turnPen += 3.5
                            }
                        }
                        val tg = gScore[cur] + e.cost + turnPen
                        if (tg < gScore[e.to]) {
                            gScore[e.to] = tg
                            cameFrom[e.to] = cur
                            cameRoad[e.to] = e.road
                            val h = haversine(nodeLat[e.to], nodeLon[e.to], nodeLat[goalNode], nodeLon[goalNode]) / maxSpd
                            pq.add(e.to to (tg + h))
                        }
                    }
                }
                if (!found) return@withContext null

                val path = ArrayList<Int>()
                val roads = ArrayList<String>()
                var cur = goalNode
                while (cur >= 0) {
                    path.add(cur); roads.add(cameRoad[cur].orEmpty()); cur = cameFrom[cur]
                }
                path.reverse(); roads.reverse()

                val pts = ArrayList<LatLon>(path.size + 2)
                pts.add(origin)
                var dist = bestS + bestG
                for (i in path.indices) {
                    val idx = path[i]
                    pts.add(LatLon(nodeLat[idx], nodeLon[idx]))
                    if (i > 0) dist += haversine(nodeLat[path[i - 1]], nodeLon[path[i - 1]], nodeLat[idx], nodeLon[idx])
                }
                pts.add(dest)
                val avgSpd = if (mode == TravelMode.WALK) 1.35 else 12.0
                NavRoute(
                    points = pts,
                    steps = buildSteps(pts, roads),
                    totalDistanceMeters = dist,
                    totalDurationSeconds = max(60.0, dist / avgSpd),
                    sourceLabel = "Offline world road map"
                )
            }.getOrNull()
        }

    private fun tryLoadCachedRoute(context: Context, origin: LatLon, dest: LatLon): NavRoute? {
        return runCatching {
            val cache = File(routingDir(context), "cached_routes.txt")
            if (!cache.exists()) return null
            for (line in cache.readLines()) {
                val p = line.split("|")
                if (p.size < 8) continue
                if (haversine(origin.lat, origin.lon, p[0].toDouble(), p[1].toDouble()) <= 2500.0 &&
                    haversine(dest.lat, dest.lon, p[2].toDouble(), p[3].toDouble()) <= 2500.0
                ) {
                    val pts = p[7].split(';').mapNotNull { pair ->
                        val ll = pair.split(',')
                        if (ll.size == 2) LatLon(ll[0].toDouble(), ll[1].toDouble()) else null
                    }
                    if (pts.size >= 3) {
                        return NavRoute(
                            points = pts,
                            steps = buildSteps(pts, null),
                            totalDistanceMeters = p[5].toDouble(),
                            totalDurationSeconds = p[6].toDouble(),
                            sourceLabel = "Offline cached route"
                        )
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun buildSteps(pts: List<LatLon>, roads: List<String>?): List<RouteStep> {
        val steps = mutableListOf<RouteStep>()
        if (pts.size < 2) return steps
        var acc = 0.0
        var prevB = bearing(pts[0], pts[1])
        var prevRoad = roads?.getOrNull(1).orEmpty()
        for (i in 1 until pts.size - 1) {
            acc += haversine(pts[i - 1].lat, pts[i - 1].lon, pts[i].lat, pts[i].lon)
            val nextB = bearing(pts[i], pts[i + 1])
            val delta = ((nextB - prevB + 540.0) % 360.0) - 180.0
            val curRoad = roads?.getOrNull(i).orEmpty()
            val absD = abs(delta)
            val roadChanged = curRoad.isNotEmpty() && !curRoad.equals(prevRoad, ignoreCase = true)
            if ((absD >= 36.0 && acc >= 35.0) || (roadChanged && acc >= 180.0)) {
                val mod = when {
                    absD >= 145.0 -> "uturn"
                    delta <= -115.0 -> "sharp left"
                    delta <= -42.0 -> "left"
                    delta <= -25.0 -> "slight left"
                    delta >= 115.0 -> "sharp right"
                    delta >= 42.0 -> "right"
                    delta >= 25.0 -> "slight right"
                    else -> "straight"
                }
                val action = when (mod) {
                    "uturn" -> "Make a U-turn"
                    "sharp left" -> "Turn sharp left"
                    "left" -> "Turn left"
                    "slight left" -> "Keep left"
                    "sharp right" -> "Turn sharp right"
                    "right" -> "Turn right"
                    "slight right" -> "Keep right"
                    else -> "Continue"
                }
                val txt = action + (if (curRoad.isNotEmpty()) " onto $curRoad" else "")
                steps.add(RouteStep(txt, curRoad, "turn", mod, max(30.0, acc), max(5.0, acc / 11.0), pts[i]))
                acc = 0.0
                prevRoad = curRoad
            }
            prevB = nextB
        }
        steps.add(RouteStep("Arrive at destination", "", "arrive", "straight", max(30.0, acc), max(5.0, acc / 11.0), pts.last()))
        return steps
    }

    private fun speedWeight(hw: String, mode: TravelMode): Double {
        if (mode == TravelMode.WALK) return 1.4
        return when {
            hw.startsWith("motorway") -> 24.0
            hw.startsWith("trunk") -> 19.0
            hw.startsWith("primary") -> 15.0
            hw.startsWith("secondary") -> 12.0
            else -> 8.5
        }
    }

    private fun lonToTileX(lon: Double, z: Int): Int = floor((lon + 180.0) / 360.0 * (1 shl z)).toInt()
    private fun latToTileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-82.0, 82.0))
        return floor((1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * (1 shl z)).toInt()
    }

    private fun bearing(a: LatLon, b: LatLon): Double {
        val r1 = Math.toRadians(a.lat); val r2 = Math.toRadians(b.lat); val dL = Math.toRadians(b.lon - a.lon)
        val y = sin(dL) * cos(r2)
        val x = cos(r1) * sin(r2) - sin(r1) * cos(r2) * cos(dL)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun haversine(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2.0 * 6371000.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }
}
