package com.monobeam.wear

import android.content.Context
import org.maplibre.android.geometry.LatLng
import java.io.File
import java.util.PriorityQueue
import kotlin.math.*

/**
 * Lightweight, memory-safe standalone offline A* road router for Wear OS.
 * Streams only roads inside a padded corridor around (from -> to) from any downloaded
 * <slug>-graph.txt file in WatchOfflineDownloader.packsDir(context).
 */
object WearOfflineRouter {
    private data class Edge(val to: Int, val distM: Double, val costSec: Double)

    fun graphFile(context: Context, slug: String): File =
        File(WatchOfflineDownloader.packsDir(context), "$slug-graph.txt")

    fun tryRouteOffline(context: Context, from: LatLng, to: LatLng): Pair<List<LatLng>, Double>? {
        val dir = WatchOfflineDownloader.packsDir(context)
        val graphs = dir.listFiles()?.filter { it.name.endsWith("-graph.txt") && it.length() > 512L } ?: return null
        if (graphs.isEmpty()) return null

        val pad = 0.25
        val cMinLat = min(from.latitude, to.latitude) - pad
        val cMaxLat = max(from.latitude, to.latitude) + pad
        val cMinLon = min(from.longitude, to.longitude) - pad
        val cMaxLon = max(from.longitude, to.longitude) + pad

        for (gf in graphs) {
            val res = runCatching { routeInFile(gf, from, to, cMinLat, cMaxLat, cMinLon, cMaxLon) }.getOrNull()
            if (res != null && res.first.size >= 3) return res
        }
        return null
    }

    private fun routeInFile(
        file: File,
        from: LatLng,
        to: LatLng,
        cMinLat: Double,
        cMaxLat: Double,
        cMinLon: Double,
        cMaxLon: Double
    ): Pair<List<LatLng>, Double>? {
        val nodeIndex = HashMap<Long, Int>(4096)
        val nodeLat = ArrayList<Double>(4096)
        val nodeLon = ArrayList<Double>(4096)
        val adj = ArrayList<MutableList<Edge>>(4096)

        fun getOrAdd(lat: Double, lon: Double): Int {
            val qLat = (lat * 2000.0).roundToLong() // ~55m snap grid keeps watch RAM tiny
            val qLon = (lon * 2000.0).roundToLong()
            val key = (qLat shl 32) xor (qLon and 0xFFFFFFFFL)
            nodeIndex[key]?.let { return it }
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
                val ptsRaw = p[3].split(';')
                if (ptsRaw.size < 2) continue
                // Quick corridor reject on first point
                val p0 = ptsRaw[0].split(',')
                if (p0.size < 2) continue
                val lat0 = p0[0].toDoubleOrNull() ?: continue
                val lon0 = p0[1].toDoubleOrNull() ?: continue
                if (lat0 < cMinLat || lat0 > cMaxLat || lon0 < cMinLon || lon0 > cMaxLon) continue

                var prevId = getOrAdd(lat0, lon0)
                var prevLat = lat0
                var prevLon = lon0
                for (i in 1 until ptsRaw.size) {
                    val seg = ptsRaw[i].split(',')
                    if (seg.size < 2) continue
                    val la = seg[0].toDoubleOrNull() ?: continue
                    val lo = seg[1].toDoubleOrNull() ?: continue
                    val id = getOrAdd(la, lo)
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
                if (nodeLat.size > 45_000) break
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
