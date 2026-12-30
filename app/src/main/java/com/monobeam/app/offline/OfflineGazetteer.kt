package com.monobeam.app.offline

import android.content.Context
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.SearchResult
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.*

/**
 * 100% on-device offline place search index covering:
 * - All 249 world countries & capitals (world_countries.csv)
 * - Major global metropolitan cities
 * - All 735 Indian districts & states (india_districts.csv)
 */
object OfflineGazetteer {
    private data class Entry(val name: String, val subtitle: String, val lat: Double, val lon: Double, val searchKey: String)

    @Volatile
    private var cached: List<Entry>? = null

    private val majorWorldCities = listOf(
        Triple("New York", "United States", 40.7128 to -74.0060),
        Triple("Los Angeles", "United States", 34.0522 to -118.2437),
        Triple("Chicago", "United States", 41.8781 to -87.6298),
        Triple("San Francisco", "United States", 37.7749 to -122.4194),
        Triple("Toronto", "Canada", 43.6532 to -79.3832),
        Triple("Vancouver", "Canada", 49.2827 to -123.1207),
        Triple("London", "United Kingdom", 51.5074 to -0.1278),
        Triple("Manchester", "United Kingdom", 53.4808 to -2.2426),
        Triple("Paris", "France", 48.8566 to 2.3522),
        Triple("Berlin", "Germany", 52.5200 to 13.4050),
        Triple("Munich", "Germany", 48.1351 to 11.5820),
        Triple("Frankfurt", "Germany", 50.1109 to 8.6821),
        Triple("Amsterdam", "Netherlands", 52.3676 to 4.9041),
        Triple("Madrid", "Spain", 40.4168 to -3.7038),
        Triple("Barcelona", "Spain", 41.3874 to 2.1686),
        Triple("Rome", "Italy", 41.9028 to 12.4964),
        Triple("Milan", "Italy", 45.4642 to 9.1900),
        Triple("Zurich", "Switzerland", 47.3769 to 8.5417),
        Triple("Dubai", "United Arab Emirates", 25.2048 to 55.2708),
        Triple("Abu Dhabi", "United Arab Emirates", 24.4539 to 54.3773),
        Triple("Singapore", "Singapore", 1.3521 to 103.8198),
        Triple("Tokyo", "Japan", 35.6762 to 139.6503),
        Triple("Osaka", "Japan", 34.6937 to 135.5023),
        Triple("Seoul", "South Korea", 37.5665 to 126.9780),
        Triple("Sydney", "Australia", -33.8688 to 151.2093),
        Triple("Melbourne", "Australia", -37.8136 to 144.9631),
        Triple("Auckland", "New Zealand", -36.8485 to 174.7633),
        Triple("Sao Paulo", "Brazil", -23.5505 to -46.6333),
        Triple("Mexico City", "Mexico", 19.4326 to -99.1332),
        Triple("Istanbul", "Turkey", 41.0082 to 28.9784),
        Triple("Cairo", "Egypt", 30.0444 to 31.2357),
        Triple("Johannesburg", "South Africa", -26.2041 to 28.0473),
        Triple("Bangkok", "Thailand", 13.7563 to 100.5018),
        Triple("Kuala Lumpur", "Malaysia", 3.1390 to 101.6869),
        Triple("Hong Kong", "China", 22.3193 to 114.1694),
        Triple("Shanghai", "China", 31.2304 to 121.4737),
        Triple("Beijing", "China", 39.9042 to 116.4074),
        Triple("Mumbai", "Maharashtra, India", 19.0760 to 72.8777),
        Triple("Pune", "Maharashtra, India", 18.5204 to 73.8567),
        Triple("Nagpur", "Maharashtra, India", 21.1458 to 79.0882),
        Triple("Nashik", "Maharashtra, India", 19.9975 to 73.7898),
        Triple("Chhatrapati Sambhajinagar", "Maharashtra, India", 19.8762 to 75.3433),
        Triple("Aurangabad", "Maharashtra, India", 19.8762 to 75.3433),
        Triple("Jalgaon", "Maharashtra, India", 21.0077 to 75.5626),
        Triple("Bengaluru", "Karnataka, India", 12.9716 to 77.5946),
        Triple("Hyderabad", "Telangana, India", 17.3850 to 78.4867),
        Triple("Chennai", "Tamil Nadu, India", 13.0827 to 80.2707),
        Triple("Kolkata", "West Bengal, India", 22.5726 to 88.3639),
        Triple("New Delhi", "Delhi, India", 28.6139 to 77.2090),
        Triple("Ahmedabad", "Gujarat, India", 23.0225 to 72.5714),
        Triple("Surat", "Gujarat, India", 21.1702 to 72.8311),
        Triple("Jaipur", "Rajasthan, India", 26.9124 to 75.7873),
        Triple("Indore", "Madhya Pradesh, India", 22.7196 to 75.8577)
    )

    private fun loadAll(context: Context): List<Entry> {
        cached?.let { return it }
        val list = ArrayList<Entry>(1200)
        majorWorldCities.forEach { (name, sub, ll) ->
            list.add(Entry(name, "Offline · $sub", ll.first, ll.second, "$name $sub".lowercase()))
        }
        // 1. Load all 735 Indian districts
        runCatching {
            context.assets.open("india_districts.csv").use { ins ->
                BufferedReader(InputStreamReader(ins)).forEachLine { line ->
                    val p = line.split('|')
                    if (p.size >= 7) {
                        val name = p[1].trim()
                        val state = p[2].trim()
                        val minLat = p[3].toDoubleOrNull() ?: return@forEachLine
                        val minLon = p[4].toDoubleOrNull() ?: return@forEachLine
                        val maxLat = p[5].toDoubleOrNull() ?: return@forEachLine
                        val maxLon = p[6].toDoubleOrNull() ?: return@forEachLine
                        val cLat = (minLat + maxLat) * 0.5
                        val cLon = (minLon + maxLon) * 0.5
                        list.add(Entry(name, "Offline · $state, India", cLat, cLon, "$name $state india".lowercase()))
                    }
                }
            }
        }
        // 2. Load all 249 world countries & capitals
        runCatching {
            context.assets.open("world_countries.csv").use { ins ->
                BufferedReader(InputStreamReader(ins)).forEachLine { line ->
                    val p = line.split('|')
                    if (p.size >= 9) {
                        val region = p[2].trim()
                        val country = p[3].trim()
                        val capital = p[4].trim()
                        val minLat = p[5].toDoubleOrNull() ?: return@forEachLine
                        val minLon = p[6].toDoubleOrNull() ?: return@forEachLine
                        val maxLat = p[7].toDoubleOrNull() ?: return@forEachLine
                        val maxLon = p[8].toDoubleOrNull() ?: return@forEachLine
                        val cLat = (minLat + maxLat) * 0.5
                        val cLon = (minLon + maxLon) * 0.5
                        if (capital.isNotBlank()) {
                            list.add(Entry(capital, "Offline · $country ($region)", cLat, cLon, "$capital $country $region".lowercase()))
                        }
                        list.add(Entry(country, "Offline · $region", cLat, cLon, "$country $capital $region".lowercase()))
                    }
                }
            }
        }
        cached = list
        return list
    }

    private data class RankedHit(
        val name: String,
        val subtitle: String,
        val lat: Double,
        val lon: Double,
        val matchTier: Int,
        val placeRank: Int,
        val distSq: Double
    )

    private fun packPlacesFiles(context: Context): List<File> =
        File(context.filesDir, "monobeam_packs")
            .listFiles()
            ?.filter { it.isFile && it.name.endsWith("-places.gz") && it.length() > 64L }
            .orEmpty()


    private val indianPinPrefixes = listOf(
        Triple("425302", "Sakli · Jalgaon, Maharashtra", 21.1585 to 75.5682),
        Triple("425001", "Jalgaon, Maharashtra", 21.0077 to 75.5626),
        Triple("425201", "Bhusawal · Jalgaon, Maharashtra", 21.0455 to 75.7873),
        Triple("425405", "Chopda · Jalgaon, Maharashtra", 21.2494 to 75.2952),
        Triple("431001", "Chhatrapati Sambhajinagar, Maharashtra", 19.8762 to 75.3433),
        Triple("411001", "Pune, Maharashtra", 18.5204 to 73.8567),
        Triple("400001", "Mumbai, Maharashtra", 19.0760 to 72.8777),
        Triple("440001", "Nagpur, Maharashtra", 21.1458 to 79.0882),
        Triple("422001", "Nashik, Maharashtra", 19.9975 to 73.7898),
        Triple("110001", "New Delhi, Delhi", 28.6139 to 77.2090),
        Triple("560001", "Bengaluru, Karnataka", 12.9716 to 77.5946),
        Triple("500001", "Hyderabad, Telangana", 17.3850 to 78.4867),
        Triple("600001", "Chennai, Tamil Nadu", 13.0827 to 80.2707),
        Triple("700001", "Kolkata, West Bengal", 22.5726 to 88.3639)
    )

    private fun editDistanceWithin2(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 2) return false
        val m = a.length; val n = b.length
        if (m < 4 || n < 4) return false
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            var rowMin = i
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(prev[j] + 1, curr[j - 1] + 1), prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > 2) return false
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[n] <= 2
    }

    fun search(context: Context, query: String, bias: LatLon?): List<SearchResult> {
        val q = query.trim().lowercase(Locale.US)
        if (q.length < 2) return emptyList()

        val hits = ArrayList<RankedHit>(32)

        // 0. Indian 6-digit PIN code match (offline)
        if (q.length == 6 && q.all { it.isDigit() }) {
            for ((pin, label, ll) in indianPinPrefixes) {
                if (pin == q || pin.startsWith(q.take(4))) {
                    val tier = if (pin == q) 0 else 1
                    val dSq = if (bias != null) approxDist(bias.lat, bias.lon, ll.first, ll.second) else 0.0
                    hits.add(RankedHit("$pin · $label", "Offline · PIN Code", ll.first, ll.second, tier, 1, dSq))
                }
            }
        }

        // 1. Stream EVERY downloaded full-OSM <slug>-places.gz index (every town, village, taluka, POI, road!)
        for (pf in packPlacesFiles(context)) {
            runCatching {
                BufferedReader(InputStreamReader(GZIPInputStream(FileInputStream(pf).buffered(64 * 1024)), Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val bar1 = line.indexOf('|')
                        if (bar1 <= 0) continue
                        val name = line.substring(0, bar1)
                        val nameLow = name.lowercase(Locale.US)
                        val tier = when {
                            nameLow == q -> 0
                            nameLow.startsWith(q) -> 1
                            nameLow.contains(q) -> 2
                            q.length >= 4 && hits.size < 12 && editDistanceWithin2(q, nameLow.substringBefore(' ')) -> 3
                            else -> continue
                        }
                        val p = line.split('|')
                        if (p.size < 4) continue
                        val cat = p[1]
                        val lat = p[2].toDoubleOrNull() ?: continue
                        val lon = p[3].toDoubleOrNull() ?: continue
                        val rank = p.getOrNull(4)?.toIntOrNull() ?: 3
                        val dSq = if (bias != null) approxDist(bias.lat, bias.lon, lat, lon) else 0.0
                        hits.add(RankedHit(name, "Offline · $cat", lat, lon, tier, rank, dSq))
                        if (hits.size >= 400) break
                    }
                }
            }
        }

        // 2. Also include built-in districts, major cities, and world countries
        val entries = loadAll(context)
        for (e in entries) {
            if (!e.searchKey.contains(q)) continue
            val nl = e.name.lowercase(Locale.US)
            val tier = if (nl == q) 0 else if (nl.startsWith(q)) 1 else 2
            val dSq = if (bias != null) approxDist(bias.lat, bias.lon, e.lat, e.lon) else 0.0
            hits.add(RankedHit(e.name, e.subtitle, e.lat, e.lon, tier, 1, dSq))
        }

        return hits
            .sortedWith(compareBy<RankedHit>({ it.matchTier }, { it.placeRank }, { it.distSq }))
            .distinctBy { "${it.name.lowercase(Locale.US)}:${String.format(Locale.US, "%.2f", it.lat)}" }
            .take(10)
            .map { SearchResult(it.name, it.subtitle, it.lat, it.lon) }
    }

    fun searchNearbyOffline(context: Context, category: String, origin: LatLon?): List<SearchResult> {
        val loc = origin ?: return emptyList()
        val catLow = category.trim().lowercase(Locale.US)
        val wantTags = when (catLow) {
            "restaurants", "restaurant" -> setOf("restaurant")
            "petrol", "fuel", "gas" -> setOf("petrol")
            "hotels", "hotel" -> setOf("hotel")
            "groceries", "grocery" -> setOf("groceries", "mall")
            "coffee", "cafe" -> setOf("coffee")
            "restrooms", "toilets" -> setOf("restroom")
            "parking" -> setOf("parking")
            "parks", "park" -> setOf("park")
            "atm" -> setOf("atm", "atm / bank")
            "transit" -> setOf("transit", "transit / railway", "airport")
            else -> setOf(catLow)
        }
        val out = ArrayList<Pair<Double, SearchResult>>(32)
        for (pf in packPlacesFiles(context)) {
            runCatching {
                BufferedReader(InputStreamReader(GZIPInputStream(FileInputStream(pf).buffered(64 * 1024)), Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val p = line.split('|')
                        if (p.size < 4) continue
                        val cat = p[1].lowercase(Locale.US)
                        if (wantTags.none { cat.contains(it) }) continue
                        val lat = p[2].toDoubleOrNull() ?: continue
                        val lon = p[3].toDoubleOrNull() ?: continue
                        if (abs(lat - loc.lat) > 0.16 || abs(lon - loc.lon) > 0.16) continue
                        val distM = haversineM(loc.lat, loc.lon, lat, lon)
                        if (distM > 15_000.0) continue
                        val distText = if (distM < 1000.0) "${distM.toInt()} m away" else String.format(Locale.US, "%.1f km away", distM / 1000.0)
                        out.add(distM to SearchResult(p[0], "Offline ${p[1]} · $distText", lat, lon))
                    }
                }
            }
        }
        return out.sortedBy { it.first }.distinctBy { it.second.name.lowercase(Locale.US) }.take(8).map { it.second }
    }

    private fun haversineM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2.0 * 6371000.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }

    fun findStateOrCountryBbox(context: Context, slugOrName: String): DoubleArray? {
        val key = slugOrName.trim().lowercase().replace("-", " ").replace("_", " ")
        if (key.isBlank()) return null
        // Check Indian state (aggregate all matching districts)
        var minLat = 90.0; var minLon = 180.0; var maxLat = -90.0; var maxLon = -180.0; var hits = 0
        runCatching {
            context.assets.open("india_districts.csv").use { ins ->
                BufferedReader(InputStreamReader(ins)).forEachLine { line ->
                    val p = line.split('|')
                    if (p.size >= 7) {
                        val st = p[2].trim().lowercase()
                        val dist = p[1].trim().lowercase()
                        if (st == key || st.contains(key) || dist == key) {
                            val a = p[3].toDoubleOrNull() ?: return@forEachLine
                            val b = p[4].toDoubleOrNull() ?: return@forEachLine
                            val c = p[5].toDoubleOrNull() ?: return@forEachLine
                            val d = p[6].toDoubleOrNull() ?: return@forEachLine
                            if (a < minLat) minLat = a
                            if (b < minLon) minLon = b
                            if (c > maxLat) maxLat = c
                            if (d > maxLon) maxLon = d
                            hits++
                        }
                    }
                }
            }
        }
        if (hits > 0) return doubleArrayOf(minLat, minLon, maxLat, maxLon)

        // Check world countries
        var foundCountry: DoubleArray? = null
        runCatching {
            context.assets.open("world_countries.csv").use { ins ->
                BufferedReader(InputStreamReader(ins)).forEachLine { line ->
                    if (foundCountry != null) return@forEachLine
                    val p = line.split('|')
                    if (p.size >= 9) {
                        val country = p[3].trim().lowercase()
                        val slug = p[0].trim().lowercase()
                        if (country == key || country.contains(key) || slug.contains(key.replace(" ", "-"))) {
                            val a = p[5].toDoubleOrNull() ?: return@forEachLine
                            val b = p[6].toDoubleOrNull() ?: return@forEachLine
                            val c = p[7].toDoubleOrNull() ?: return@forEachLine
                            val d = p[8].toDoubleOrNull() ?: return@forEachLine
                            foundCountry = doubleArrayOf(a, b, c, d)
                        }
                    }
                }
            }
        }
        return foundCountry
    }

    private fun approxDist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = lat2 - lat1
        val dLon = lon2 - lon1
        return dLat * dLat + dLon * dLon
    }
}
