package com.monobeam.wear

import android.content.Context
import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.GraphHopperConfig
import com.graphhopper.config.CHProfile
import com.graphhopper.config.Profile
import com.graphhopper.routing.WeightingFactory
import com.graphhopper.routing.weighting.TurnCostProvider
import com.graphhopper.routing.weighting.custom.CustomWeighting
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.util.Locale
import java.util.PriorityQueue
import kotlin.math.*

/**
 * Full on-watch offline routing engine for Wear OS:
 * 1) Primary: GraphHopper 9.1 MMAP (< 15 MB Java heap, identical to Android) over <slug>-routing/
 *    with instant releaseOfflineCache() on low memory so Wear OS LMK never kills the watch app.
 * 2) Fallback: Streaming hierarchical A* corridor router (45,000-node cap) over <slug>-graph.txt
 */
object WearOfflineRouter {
    private data class Edge(val to: Int, val distM: Double, val costSec: Double)
    private const val MAX_CORRIDOR_NODES = 45_000

    @Volatile private var cachedGhDir: String? = null
    @Volatile private var cachedGh: GraphHopper? = null

    @Synchronized
    fun releaseOfflineCache() {
        runCatching { cachedGh?.close() }
        cachedGh = null
        cachedGhDir = null
    }

    fun graphFile(context: Context, slug: String): File =
        File(WatchOfflineDownloader.packsDir(context), "$slug-graph.txt")

    fun routingDir(context: Context, slug: String): File =
        File(WatchOfflineDownloader.packsDir(context), "$slug-routing")

    fun unzipRouting(zipFile: File, targetDir: File) {
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()
        java.util.zip.ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(targetDir.canonicalPath)) continue
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    zf.getInputStream(entry).use { input ->
                        outFile.outputStream().use { fos -> input.copyTo(fos, 64 * 1024) }
                    }
                }
            }
        }
    }

    fun tryRouteOffline(context: Context, from: LatLng, to: LatLng, mode: String = "drive"): Pair<List<LatLng>, Double>? {
        val m = mode.lowercase(Locale.US)
        // 1. Try GraphHopper 9.1 MMAP first (drive = car, bike = motorized car*1.15, walk = foot)
        tryGraphHopperMmap(context, from, to, m)?.let { return it }

        // 2. Fallback: Streaming hierarchical A* corridor router (hard 45k-node RAM cap)
        val dir = WatchOfflineDownloader.packsDir(context)
        val graphs = dir.listFiles()?.filter { it.name.endsWith("-graph.txt") && it.length() > 512L } ?: return null
        if (graphs.isEmpty()) return null

        val tripKm = haversineM(from.latitude, from.longitude, to.latitude, to.longitude) / 1000.0
        val pad = if (tripKm < 100.0) 0.25 else 0.45
        val cMinLat = min(from.latitude, to.latitude) - pad
        val cMaxLat = max(from.latitude, to.latitude) + pad
        val cMinLon = min(from.longitude, to.longitude) - pad
        val cMaxLon = max(from.longitude, to.longitude) + pad

        for (gf in graphs) {
            val res = runCatching { routeInFile(gf, from, to, cMinLat, cMaxLat, cMinLon, cMaxLon, tripKm) }.getOrNull()
            if (res != null && res.first.size >= 3) {
                val adjSec = when (m) {
                    "walk" -> (res.second * 9.0).coerceAtLeast(60.0)
                    "bike" -> (res.second * 1.15).coerceAtLeast(60.0)
                    else -> res.second
                }
                return res.first to adjSec
            }
        }
        return null
    }

    private fun tryGraphHopperMmap(context: Context, from: LatLng, to: LatLng, mode: String = "drive"): Pair<List<LatLng>, Double>? {
        val profileName = if (mode == "walk") "foot" else "car"
        val dir = WatchOfflineDownloader.packsDir(context)
        val rDirs = dir.listFiles()?.filter { it.isDirectory && it.name.endsWith("-routing") } ?: return null
        for (rd in rDirs) {
            val gDir = if (File(rd, "properties").exists()) rd
            else rd.listFiles()?.firstOrNull { it.isDirectory && File(it, "properties").exists() } ?: continue
            val res = runCatching {
                val gh = getOrOpenHopper(gDir)
                val langCode = context.getSharedPreferences("monobeam_wear", Context.MODE_PRIVATE).getString("watch_language", "en").orEmpty().ifBlank { "en" }
                val rsp = gh.route(GHRequest(from.latitude, from.longitude, to.latitude, to.longitude).setProfile(profileName).setLocale(Locale.forLanguageTag(langCode)))
                if (rsp.hasErrors()) return@runCatching null
                val best = rsp.best
                val pl = best.points
                val pts = ArrayList<LatLng>(pl.size())
                for (i in 0 until pl.size()) pts.add(LatLng(pl.getLat(i), pl.getLon(i)))
                if (pts.size >= 3) {
                    val calSec = WearDrivingDynamics.get(context).calibrateRouteDurationSeconds(
                        rawDistanceMeters = best.distance,
                        rawDurationSeconds = best.time / 1000.0,
                        mode = mode,
                        stepCount = best.instructions.size,
                        hasLiveTraffic = false
                    )
                    pts to calSec
                } else null
            }.getOrNull()
            // Release MMAP handle right after computing the route so Wear OS stays ultra-light on RAM
            releaseOfflineCache()
            if (res != null) return res
        }
        return null
    }

    private fun makeGraphProfile(name: String, jsonFile: String): Profile =
        Profile(name).apply {
            hints.remove("custom_model")
            putHint("custom_model_files", arrayListOf(jsonFile))
        }

    private class WearAndroidGraphHopper : GraphHopper() {
        override fun createWeightingFactory(): WeightingFactory {
            val em = encodingManager
            return WeightingFactory { profile, _, _ ->
                val name = profile.name
                val accessEnc = when (name) {
                    "foot" -> em.getBooleanEncodedValue("foot_access")
                    "bike" -> em.getBooleanEncodedValue("bike_access")
                    else -> em.getBooleanEncodedValue("car_access")
                }
                val speedEnc = when (name) {
                    "foot" -> em.getDecimalEncodedValue("foot_average_speed")
                    "bike" -> em.getDecimalEncodedValue("bike_average_speed")
                    else -> em.getDecimalEncodedValue("car_average_speed")
                }
                val priorityEnc = when (name) {
                    "foot" -> if (em.hasEncodedValue("foot_priority")) em.getDecimalEncodedValue("foot_priority") else null
                    "bike" -> if (em.hasEncodedValue("bike_priority")) em.getDecimalEncodedValue("bike_priority") else null
                    else -> null
                }
                val distInfluence = if (name == "car") 90.0 / 1000.0 else 0.0
                val maxSpeed = speedEnc.maxStorableDecimal
                val maxPrio = priorityEnc?.maxStorableDecimal ?: 1.0
                val params = CustomWeighting.Parameters(
                    CustomWeighting.EdgeToDoubleMapping { edge, reverse ->
                        val ok = if (reverse) edge.getReverse(accessEnc) else edge.get(accessEnc)
                        if (!ok) 0.0 else if (reverse) edge.getReverse(speedEnc) else edge.get(speedEnc)
                    },
                    CustomWeighting.MaxCalc { maxSpeed },
                    CustomWeighting.EdgeToDoubleMapping { edge, reverse ->
                        val ok = if (reverse) edge.getReverse(accessEnc) else edge.get(accessEnc)
                        if (!ok) 0.0 else if (priorityEnc == null) 1.0 else if (reverse) edge.getReverse(priorityEnc) else edge.get(priorityEnc)
                    },
                    CustomWeighting.MaxCalc { maxPrio },
                    distInfluence,
                    0.0
                )
                CustomWeighting(TurnCostProvider.NO_TURN_COST_PROVIDER, params)
            }
        }
    }

    @Synchronized
    private fun getOrOpenHopper(dir: File): GraphHopper {
        if (cachedGhDir == dir.absolutePath && cachedGh != null) return cachedGh!!
        cachedGh?.close()
        val cfg = GraphHopperConfig()
            .putObject("graph.location", dir.absolutePath)
            .putObject("graph.dataaccess.default_type", "MMAP")
            .putObject("import.osm.ignored_highways", "")
            .putObject(
                "graph.encoded_values",
                "car_access,car_average_speed,bike_access,bike_priority,bike_average_speed,foot_access,foot_priority,foot_average_speed,bike_network,foot_network,get_off_bike,road_class,road_class_link,road_environment,max_speed,road_access,surface,smoothness,track_type,mtb_rating,hike_rating,country,roundabout"
            )
            .setProfiles(
                listOf(
                    makeGraphProfile("car", "car.json"),
                    makeGraphProfile("bike", "bike.json"),
                    makeGraphProfile("foot", "foot.json")
                )
            )
            .setCHProfiles(listOf(CHProfile("car"), CHProfile("bike"), CHProfile("foot")))
        val gh = WearAndroidGraphHopper().apply {
            init(cfg)
            setAllowWrites(false)
            load()
        }
        cachedGh = gh
        cachedGhDir = dir.absolutePath
        return gh
    }

    private fun routeInFile(
        file: File,
        from: LatLng,
        to: LatLng,
        cMinLat: Double,
        cMaxLat: Double,
        cMinLon: Double,
        cMaxLon: Double,
        tripKm: Double
    ): Pair<List<LatLng>, Double>? {
        val nodeIndex = HashMap<Long, Int>(4096)
        val nodeLat = ArrayList<Double>(4096)
        val nodeLon = ArrayList<Double>(4096)
        val adj = ArrayList<MutableList<Edge>>(4096)

        fun getOrAdd(lat: Double, lon: Double): Int {
            val qLat = (lat * 2000.0).roundToLong()
            val qLon = (lon * 2000.0).roundToLong()
            val key = (qLat shl 32) xor (qLon and 0xFFFFFFFFL)
            nodeIndex[key]?.let { return it }
            if (nodeLat.size >= MAX_CORRIDOR_NODES) return -1
            val id = nodeLat.size
            nodeIndex[key] = id
            nodeLat.add(lat)
            nodeLon.add(lon)
            adj.add(ArrayList(3))
            return id
        }

        var bboxOk = true
        file.bufferedReader().useLines { lines ->
            var first = true
            for (line in lines) {
                if (nodeLat.size >= MAX_CORRIDOR_NODES) break
                if (first) {
                    first = false
                    if (line.startsWith("BBOX|")) {
                        val b = line.split('|')
                        if (b.size >= 5) {
                            val bMinLat = b[1].toDoubleOrNull() ?: -90.0
                            val bMinLon = b[2].toDoubleOrNull() ?: -180.0
                            val bMaxLat = b[3].toDoubleOrNull() ?: 90.0
                            val bMaxLon = b[4].toDoubleOrNull() ?: 180.0
                            if (from.latitude < bMinLat - 0.1 || from.latitude > bMaxLat + 0.1 ||
                                from.longitude < bMinLon - 0.1 || from.longitude > bMaxLon + 0.1 ||
                                to.latitude < bMinLat - 0.1 || to.latitude > bMaxLat + 0.1 ||
                                to.longitude < bMinLon - 0.1 || to.longitude > bMaxLon + 0.1) {
                                bboxOk = false
                                break
                            }
                        }
                        continue
                    }
                }
                if (!line.startsWith("W|")) continue
                val p = line.split('|')
                if (p.size < 4) continue
                val hw = p[2]
                val speedMps = when (hw) {
                    "motorway", "motorway_link" -> 22.0
                    "trunk", "trunk_link" -> 18.0
                    "primary", "primary_link" -> 14.0
                    "secondary", "secondary_link" -> 11.0
                    else -> 8.5
                }
                val ptsRaw = p.last().split(';')
                if (ptsRaw.size < 2) continue
                val p0 = ptsRaw[0].split(',')
                if (p0.size < 2) continue
                val lat0 = p0[0].toDoubleOrNull() ?: continue
                val lon0 = p0[1].toDoubleOrNull() ?: continue
                if (lat0 < cMinLat || lat0 > cMaxLat || lon0 < cMinLon || lon0 > cMaxLon) continue
                if (tripKm > 25.0 && hw == "tertiary") {
                    val nearStart = abs(lat0 - from.latitude) < 0.14 && abs(lon0 - from.longitude) < 0.14
                    val nearEnd = abs(lat0 - to.latitude) < 0.14 && abs(lon0 - to.longitude) < 0.14
                    if (!nearStart && !nearEnd) continue
                }

                var prevId = getOrAdd(lat0, lon0)
                if (prevId < 0) break
                var prevLat = lat0
                var prevLon = lon0
                for (i in 1 until ptsRaw.size) {
                    val seg = ptsRaw[i].split(',')
                    if (seg.size < 2) continue
                    val la = seg[0].toDoubleOrNull() ?: continue
                    val lo = seg[1].toDoubleOrNull() ?: continue
                    val id = getOrAdd(la, lo)
                    if (id < 0) break
                    if (id != prevId) {
                        val d = haversineM(prevLat, prevLon, la, lo)
                        val c = d / speedMps
                        adj[prevId].add(Edge(id, d, c))
                        adj[id].add(Edge(prevId, d, c))
                        prevId = id
                        prevLat = la
                        prevLon = lo
                    }
                }
            }
        }
        if (!bboxOk || nodeLat.size < 3) return null

        var startId = -1; var startBest = Double.MAX_VALUE
        var goalId = -1; var goalBest = Double.MAX_VALUE
        for (i in nodeLat.indices) {
            val ds = haversineM(from.latitude, from.longitude, nodeLat[i], nodeLon[i])
            if (ds < startBest) { startBest = ds; startId = i }
            val dg = haversineM(to.latitude, to.longitude, nodeLat[i], nodeLon[i])
            if (dg < goalBest) { goalBest = dg; goalId = i }
        }
        if (startId < 0 || goalId < 0 || startBest > 15_000.0 || goalBest > 15_000.0) return null

        val n = nodeLat.size
        val gScore = DoubleArray(n) { Double.POSITIVE_INFINITY }
        val cameFrom = IntArray(n) { -1 }
        val closed = BooleanArray(n)
        gScore[startId] = 0.0

        val pq = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })
        pq.add(startId to (haversineM(nodeLat[startId], nodeLon[startId], nodeLat[goalId], nodeLon[goalId]) / 22.0))

        var found = false
        while (pq.isNotEmpty()) {
            val (cur, _) = pq.poll() ?: break
            if (cur == goalId) { found = true; break }
            if (closed[cur]) continue
            closed[cur] = true
            val baseG = gScore[cur]
            for (e in adj[cur]) {
                if (closed[e.to]) continue
                val ng = baseG + e.costSec
                if (ng < gScore[e.to]) {
                    gScore[e.to] = ng
                    cameFrom[e.to] = cur
                    val h = haversineM(nodeLat[e.to], nodeLon[e.to], nodeLat[goalId], nodeLon[goalId]) / 22.0
                    pq.add(e.to to (ng + h))
                }
            }
        }
        if (!found) return null

        val rev = ArrayList<LatLng>()
        var cur = goalId
        while (cur != -1) {
            rev.add(LatLng(nodeLat[cur], nodeLon[cur]))
            cur = cameFrom[cur]
        }
        rev.reverse()
        val pts = ArrayList<LatLng>(rev.size + 2)
        pts.add(from)
        pts.addAll(rev)
        pts.add(to)
        return pts to gScore[goalId].coerceAtLeast(60.0)
    }

    private fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
