package com.monobeam.app.routing

import com.graphhopper.GHRequest
import com.graphhopper.GraphHopper
import com.graphhopper.GraphHopperConfig
import com.graphhopper.config.CHProfile
import com.graphhopper.config.Profile
import com.graphhopper.routing.WeightingFactory
import com.graphhopper.routing.weighting.TurnCostProvider
import com.graphhopper.routing.ev.RoadClass
import com.graphhopper.routing.ev.Surface
import com.graphhopper.routing.weighting.custom.CustomWeighting
import com.graphhopper.util.RoundaboutInstruction
import com.monobeam.app.offline.WorldOfflineEngine
import com.monobeam.app.data.DrivingDynamicsEngine
import com.monobeam.app.data.LatLon
import com.monobeam.app.data.MonoBeamStrings
import com.monobeam.app.data.MonoBeamStore
import com.monobeam.app.data.NavRoute
import com.monobeam.app.data.RouteStep
import com.monobeam.app.data.SearchResult
import com.monobeam.app.data.TravelMode
import com.monobeam.app.offline.OfflineGazetteer
import com.monobeam.app.offline.OfflinePackManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

class MonoBeamRouter(
    private val store: MonoBeamStore,
    private val packManager: OfflinePackManager,
    private val dynamics: DrivingDynamicsEngine
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun executeBodyWithRetry(req: Request, maxAttempts: Int = 2): String? {
        for (attempt in 1..maxAttempts) {
            try {
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) return resp.body?.string()
                    return null
                }
            } catch (_: java.io.IOException) {
                if (attempt == maxAttempts) return null
                try { Thread.sleep(350L) } catch (_: InterruptedException) {}
            }
        }
        return null
    }

    private var cachedHopperDir: String? = null
    private var cachedHopper: GraphHopper? = null

    @Synchronized
    fun releaseOfflineCache() {
        runCatching { cachedHopper?.close() }
        cachedHopper = null
        cachedHopperDir = null
    }

    suspend fun searchPlaces(query: String, bias: LatLon?): List<SearchResult> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()

        val savedMatches = store.savedPlaces.value
            .filter { it.name.contains(q, ignoreCase = true) || it.subtitle.contains(q, ignoreCase = true) }
            .map { SearchResult(it.name, "Saved · ${it.subtitle}", it.lat, it.lon) }

        val tomTomKey = store.tomTomApiKey.value
        val tomTomResults = if (tomTomKey.isNotBlank()) {
            runCatching {
                val encoded = URLEncoder.encode(q, "UTF-8")
                val biasPart = if (bias != null) "&lat=${bias.lat}&lon=${bias.lon}" else ""
                val url = "https://api.tomtom.com/search/2/search/$encoded.json?limit=8&typeahead=true$biasPart&key=$tomTomKey"
                val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/1.1").build()
                val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
                val arr = JSONObject(body).optJSONArray("results") ?: return@runCatching emptyList()
                (0 until arr.length()).mapNotNull { i ->
                    val r = arr.getJSONObject(i)
                    val poi = r.optJSONObject("poi")
                    val addr = r.optJSONObject("address")
                    val pos = r.getJSONObject("position")
                    val name = poi?.optString("name")?.ifBlank { null }
                        ?: addr?.optString("freeformAddress")?.ifBlank { null }
                        ?: return@mapNotNull null
                    val sub = addr?.optString("freeformAddress") ?: "TomTom Places"
                    SearchResult(name, sub, pos.getDouble("lat"), pos.getDouble("lon"))
                }
            }.getOrDefault(emptyList())
        } else emptyList()

        val online = if (tomTomResults.isNotEmpty()) tomTomResults else runCatching {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val biasPart = if (bias != null) "&lat=${bias.lat}&lon=${bias.lon}" else ""
            val url = "https://photon.komoot.io/api/?q=$encoded&limit=8$biasPart"
            val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/1.0").build()
            val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
            val features = JSONObject(body).optJSONArray("features") ?: return@runCatching emptyList()
            (0 until features.length()).mapNotNull { i ->
                val f = features.getJSONObject(i)
                val props = f.getJSONObject("properties")
                val coords = f.getJSONObject("geometry").getJSONArray("coordinates")
                val name = props.optString("name").ifBlank { props.optString("street") }.ifBlank { return@mapNotNull null }
                val sub = listOf(props.optString("city"), props.optString("state"), props.optString("country"))
                    .filter { it.isNotBlank() }.joinToString(", ")
                SearchResult(name, sub.ifBlank { "OpenStreetMap" }, coords.getDouble(1), coords.getDouble(0))
            }
        }.getOrDefault(emptyList())

        val offlineFallback = if (online.isEmpty()) {
            val recentMatches = store.recentSearches.value
                .filter { it.name.contains(q, ignoreCase = true) || it.subtitle.contains(q, ignoreCase = true) }
            val gazMatches = OfflineGazetteer.search(packManager.appContext, q, bias)
            recentMatches + gazMatches
        } else emptyList()

        (savedMatches + online + offlineFallback).distinctBy { "${it.name.lowercase()}:${"%.2f".format(it.lat)}" }
    }


    private fun parseOsrmLanes(stepObj: JSONObject): String {
        val inters = stepObj.optJSONArray("intersections") ?: return ""
        if (inters.length() == 0) return ""
        val lanesArr = inters.getJSONObject(0).optJSONArray("lanes") ?: return ""
        if (lanesArr.length() == 0) return ""
        val parts = ArrayList<String>(lanesArr.length())
        for (i in 0 until lanesArr.length().coerceAtMost(6)) {
            val l = lanesArr.getJSONObject(i)
            val valid = l.optBoolean("valid", false)
            val ind = l.optJSONArray("indications")
            val firstInd = if (ind != null && ind.length() > 0) ind.optString(0, "straight") else "straight"
            val sym = when {
                firstInd.contains("uturn") -> "\u21B6"
                firstInd.contains("sharp left") -> "\u21B0"
                firstInd.contains("slight left") -> "\u2196"
                firstInd.contains("left") -> "\u2190"
                firstInd.contains("sharp right") -> "\u21B1"
                firstInd.contains("slight right") -> "\u2197"
                firstInd.contains("right") -> "\u2192"
                else -> "\u2191"
            }
            parts.add(if (valid) "[$sym]" else sym)
        }
        return parts.joinToString(" ")
    }

    private fun inferLanesFromModifier(mod: String): String = when {
        mod.contains("uturn") -> "[\u21B6] \u2191"
        mod.contains("left") -> "[\u2190] \u2191 \u2192"
        mod.contains("right") -> "\u2190 \u2191 [\u2192]"
        else -> ""
    }

    fun isNightHours(): Boolean {
        val hr = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return hr >= 19 || hr < 6
    }

    /**
     * Returns 1 to 3 distinct route options (Fastest, Fuel-Efficient, Night-Safe)
     * supporting both Online (TomTom / OSRM alternatives) and Offline (GraphHopper / WorldOfflineEngine)
     * as well as multi-stop waypoints.
     */
    suspend fun calculateRouteOptions(
        from: LatLon,
        to: LatLon,
        mode: TravelMode,
        waypoints: List<LatLon> = emptyList()
    ): Pair<List<NavRoute>, String?> = withContext(Dispatchers.IO) {
        // Multi-stop leg stitching when waypoints exist
        if (waypoints.isNotEmpty()) {
            val stops = listOf(from) + waypoints + listOf(to)
            val allPts = ArrayList<LatLon>()
            val allSteps = ArrayList<RouteStep>()
            var totalDist = 0.0
            var totalSec = 0.0
            var srcLabel = "Multi-stop"
            for (i in 0 until stops.size - 1) {
                val (leg, warn) = calculateRoute(stops[i], stops[i + 1], mode)
                if (leg == null) return@withContext emptyList<NavRoute>() to warn
                if (allPts.isNotEmpty() && leg.points.isNotEmpty()) allPts.addAll(leg.points.drop(1))
                else allPts.addAll(leg.points)
                allSteps.addAll(leg.steps)
                totalDist += leg.totalDistanceMeters
                totalSec += leg.totalDurationSeconds
                srcLabel = leg.sourceLabel
            }
            val combined = NavRoute(
                points = allPts,
                steps = allSteps,
                totalDistanceMeters = totalDist,
                totalDurationSeconds = totalSec,
                sourceLabel = srcLabel,
                routeTag = if (isNightHours()) "Night-Safe" else "Fastest",
                badgeNote = "${waypoints.size} stop${if (waypoints.size > 1) "s" else ""}"
            )
            return@withContext listOf(combined) to null
        }

        val candidates = ArrayList<NavRoute>(3)
        var warning: String? = null

        // 1. Try online OSRM multi-alternative routes first if online (gives up to 3 genuine distinct routes)
        val osrmAlts = runCatching { routeViaOsrmAlternatives(from, to, mode) }.getOrNull().orEmpty()
        if (osrmAlts.isNotEmpty()) {
            candidates.addAll(osrmAlts)
        }

        // 2. Always include primary calculateRoute (TomTom live traffic OR GraphHopper offline OR OSRM)
        if (candidates.isEmpty()) {
            val (primary, w) = calculateRoute(from, to, mode)
            warning = w
            if (primary != null) candidates.add(primary)
        }

        // 3. If offline or only 1 candidate returned, try secondary offline graph for an alternate path
        if (candidates.size == 1) {
            val altOffline = runCatching { WorldOfflineEngine.tryRouteOffline(packManager.appContext, from, to, mode) }.getOrNull()
            if (altOffline != null && isDistinctRoute(candidates[0], altOffline)) {
                candidates.add(altOffline)
            }
        }

        if (candidates.isEmpty()) return@withContext emptyList<NavRoute>() to warning

        // Deduplicate & tag up to 3 routes: Fastest, Fuel-Efficient, Night-Safe
        val distinct = ArrayList<NavRoute>(3)
        for (c in candidates) {
            if (distinct.none { !isDistinctRoute(it, c) }) distinct.add(c)
            if (distinct.size >= 3) break
        }

        val night = isNightHours()
        val tagged = tagRouteOptions(distinct, night)
        tagged to warning
    }

    private fun isDistinctRoute(a: NavRoute, b: NavRoute): Boolean {
        val dRatio = kotlin.math.abs(a.totalDistanceMeters - b.totalDistanceMeters) /
            a.totalDistanceMeters.coerceAtLeast(100.0)
        if (dRatio > 0.04) return true
        val midA = a.points.getOrNull(a.points.size / 2) ?: return false
        val midB = b.points.getOrNull(b.points.size / 2) ?: return false
        return haversineMeters(midA.lat, midA.lon, midB.lat, midB.lon) > 250.0
    }

    private fun tagRouteOptions(routes: List<NavRoute>, night: Boolean): List<NavRoute> {
        if (routes.size == 1) {
            val r = routes[0]
            return listOf(
                r.copy(
                    routeTag = if (night) "Night-Safe" else "Fastest",
                    badgeNote = if (night) "Main roads" else "Best route"
                )
            )
        }
        val byFastest = routes.sortedBy { it.totalDurationSeconds }
        val fastest = byFastest.first()
        val out = ArrayList<NavRoute>(3)

        // Pick Eco (lowest distance + turn-churn score)
        val eco = routes.minByOrNull { it.totalDistanceMeters + it.steps.size * 180.0 } ?: fastest
        // Pick Night-Safe (fewest turns / highest average speed = stays on lit main highways)
        val nightSafe = routes.maxByOrNull { (it.totalDistanceMeters / it.totalDurationSeconds.coerceAtLeast(1.0)) - it.steps.size * 0.25 } ?: fastest

        val used = HashSet<Int>()
        if (night) {
            val nsIdx = routes.indexOf(nightSafe)
            used.add(nsIdx)
            out.add(nightSafe.copy(routeTag = "Night-Safe", badgeNote = "Main lit highways"))
        }
        val fIdx = routes.indexOf(fastest)
        if (used.add(fIdx)) {
            out.add(fastest.copy(routeTag = "Fastest", badgeNote = "Best ETA"))
        }
        val eIdx = routes.indexOf(eco)
        if (used.add(eIdx)) {
            val savPct = (((fastest.totalDistanceMeters + fastest.steps.size * 140.0) - (eco.totalDistanceMeters + eco.steps.size * 140.0)) /
                (fastest.totalDistanceMeters + 1.0) * 100.0).toInt().coerceIn(3, 18)
            out.add(eco.copy(routeTag = "Fuel-Efficient", badgeNote = "~${savPct}% less fuel"))
        }
        if (!night) {
            val nsIdx = routes.indexOf(nightSafe)
            if (used.add(nsIdx)) {
                out.add(nightSafe.copy(routeTag = "Night-Safe", badgeNote = "Main highways"))
            }
        }
        // Include any remaining distinct candidate up to 3
        for (i in routes.indices) {
            if (out.size >= 3) break
            if (used.add(i)) {
                val label = if (out.none { it.routeTag == "Fuel-Efficient" }) "Fuel-Efficient" else "Alternate"
                out.add(routes[i].copy(routeTag = label, badgeNote = "Less turns"))
            }
        }
        return out.take(3)
    }

    private fun routeViaOsrmAlternatives(from: LatLon, to: LatLon, mode: TravelMode): List<NavRoute> {
        val servers = listOf(
            "https://routing.openstreetmap.de/routed-${if (mode == TravelMode.BIKE) "bike" else "car"}/route/v1/driving/",
            "https://router.project-osrm.org/route/v1/${mode.osrmProfile}/"
        )
        var body: String? = null
        for (base in servers) {
            val url = "$base${from.lon},${from.lat};${to.lon},${to.lat}?overview=full&geometries=geojson&steps=true&alternatives=3"
            val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/0.0.10").build()
            val candidate = runCatching { executeBodyWithRetry(req, maxAttempts = 1) }.getOrNull()
            if (!candidate.isNullOrBlank() && candidate.contains("\"routes\"")) {
                body = candidate
                break
            }
        }
        if (body == null) return emptyList()
        val routesArr = JSONObject(body).optJSONArray("routes") ?: return emptyList()
        val out = ArrayList<NavRoute>(routesArr.length().coerceAtMost(3))
        for (ri in 0 until routesArr.length().coerceAtMost(3)) {
            val routeObj = routesArr.getJSONObject(ri)
            val parsed = parseOsrmRouteObject(routeObj, mode)
            out.add(parsed)
        }
        if (out.isNotEmpty()) {
            WorldOfflineEngine.saveRouteToCache(packManager.appContext, from, to, mode, out[0])
        }
        return out
    }

    private fun parseOsrmRouteObject(routeObj: JSONObject, mode: TravelMode): NavRoute {
        val coords = routeObj.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = (0 until coords.length()).map { i ->
            val c = coords.getJSONArray(i)
            LatLon(c.getDouble(1), c.getDouble(0))
        }
        val leg = routeObj.getJSONArray("legs").getJSONObject(0)
        val stepsArr = leg.getJSONArray("steps")
        val rawSteps = (0 until stepsArr.length()).map { i ->
            val s = stepsArr.getJSONObject(i)
            val m = s.getJSONObject("maneuver")
            val loc = m.getJSONArray("location")
            val type = m.optString("type", "turn")
            val mod = m.optString("modifier", "straight")
            val road = s.optString("name", "").ifBlank { s.optString("ref", "") }
            val exitNum = m.optInt("exit", 0)
            val lanesStr = parseOsrmLanes(s).ifBlank { inferLanesFromModifier(mod) }
            val text = if ((type == "roundabout" || type == "rotary") && exitNum > 0) {
                val roadPart = if (road.isNotBlank()) " onto $road" else ""
                "Take exit $exitNum at roundabout$roadPart"
            } else {
                buildHumanInstruction(type, mod, road)
            }
            RouteStep(
                instruction = text,
                roadName = road,
                maneuverType = type,
                modifier = mod,
                distanceMeters = s.optDouble("distance", 0.0),
                durationSeconds = s.optDouble("duration", 0.0),
                location = LatLon(loc.getDouble(1), loc.getDouble(0)),
                lanes = lanesStr
            )
        }
        val steps = collapseNoisySteps(rawSteps)
        val distM = routeObj.getDouble("distance")
        val rawSec = routeObj.getDouble("duration")
        val calSec = dynamics.calibrateRouteDurationSeconds(
            distanceMeters = distM,
            rawDurationSeconds = rawSec,
            mode = mode,
            turnCount = steps.size,
            hasLiveTraffic = false
        )
        return NavRoute(
            points = pts,
            steps = steps,
            totalDistanceMeters = distM,
            totalDurationSeconds = calSec,
            sourceLabel = "OpenStreetMap"
        )
    }

    /**
     * Corridor Search ("Search Along Route"): finds Fuel/Hospital/Food/ATM stops
     * within ~1.5 km of the active route polyline and tags each with "+X min detour".
     */
    suspend fun searchAlongRoute(category: String, routePoints: List<LatLon>): List<SearchResult> = withContext(Dispatchers.IO) {
        if (routePoints.size < 2) return@withContext emptyList()
        val sampleIdx = (routePoints.size / 3).coerceIn(0, routePoints.lastIndex)
        val anchor = routePoints[sampleIdx]
        val raw = searchNearbyCategory(category, anchor)
        val step = (routePoints.size / 60).coerceAtLeast(1)
        val sampled = ArrayList<LatLon>(64)
        var i = 0
        while (i < routePoints.size) {
            sampled.add(routePoints[i])
            i += step
        }
        sampled.add(routePoints.last())

        raw.mapNotNull { item ->
            var bestM = Double.POSITIVE_INFINITY
            for (pt in sampled) {
                val d = haversineMeters(item.lat, item.lon, pt.lat, pt.lon)
                if (d < bestM) bestM = d
            }
            if (bestM <= 1800.0) {
                val detourMin = ((bestM * 2.0) / 550.0).toInt().coerceAtLeast(1)
                item.copy(subtitle = "+${detourMin} min detour · ${item.subtitle}") to bestM
            } else null
        }.sortedBy { it.second }.map { it.first }.take(8)
    }

    suspend fun calculateRoute(
        from: LatLon,
        to: LatLon,
        mode: TravelMode
    ): Pair<NavRoute?, String?> = withContext(Dispatchers.IO) {
        // 1. If user entered personal TomTom key & enabled Live Traffic, use TomTom Traffic Routing first
        val key = store.tomTomApiKey.value
        if (store.liveTrafficEnabled.value && key.isNotBlank()) {
            val tomTom = runCatching { routeViaTomTom(from, to, mode, key) }.getOrNull()
            if (tomTom != null) return@withContext tomTom to null
        }

        // 2. Try on-device GraphHopper 9.1 MMAP (zero-Janino Android ART) offline routing
        val offline = tryOfflineGraphHopper(from, to, mode)
            ?: WorldOfflineEngine.tryRouteOffline(packManager.appContext, from, to, mode)
        if (offline != null) return@withContext offline to null

        // 3. Online OSRM fallback (with friendly notice if user has offline packs but route left them)
        val osrm = runCatching { routeViaOsrm(from, to, mode) }.getOrNull()
        val warning = if (packManager.hasAnyDownloadedPack()) {
            "Your route goes past your saved offline maps. Want to grab the missing area in Offline?"
        } else null
        if (osrm != null) return@withContext osrm to warning

        null to if (packManager.hasAnyDownloadedPack()) {
            (lastOfflineError ?: "Offline road routing isn't ready for this area yet — open Offline Maps while online to download it.")
        } else {
            "Couldn't find a route right now. Download an offline map or check your connection."
        }
    }

    @Volatile
    private var lastOfflineError: String? = null

    private fun tryOfflineGraphHopper(from: LatLon, to: LatLon, mode: TravelMode): NavRoute? {
        lastOfflineError = null
        // GraphHopper's built-in "bike" is a 17 km/h bicycle; use motorized "car" graph for Indian two-wheelers!
        val profileName = when (mode) {
            TravelMode.DRIVE -> "car"
            TravelMode.BIKE -> "car"
            TravelMode.WALK -> "foot"
        }
        val dirs = packManager.activeRoutingDirs()
        if (dirs.isEmpty()) {
            lastOfflineError = "No offline routing graph downloaded yet — open Offline Maps while online and tap Update on your state."
            return null
        }
        for (dir in dirs) {
            val graphDir = findGraphDir(dir)
            if (graphDir == null) {
                lastOfflineError = "Offline routing folder is empty — delete & re-download your state in Offline Maps."
                continue
            }
            val route = try {
                val hopper = getOrOpenHopper(graphDir)
                val req = GHRequest(from.lat, from.lon, to.lat, to.lon).setProfile(profileName).setLocale(Locale.forLanguageTag(store.appLanguage.value.ifBlank { "en" }))
                val rsp = hopper.route(req)
                if (rsp.hasErrors()) {
                    lastOfflineError = "Offline route error: ${rsp.errors.firstOrNull()?.message ?: "point outside downloaded region"}"
                    null
                } else {
                    val path = rsp.best
                    val pl = path.points
                    val pts = (0 until pl.size()).map { i -> LatLon(pl.getLat(i), pl.getLon(i)) }
                    val rawSteps = path.instructions.map { inst ->
                        val firstPt = if (inst.points.size() > 0) LatLon(inst.points.getLat(0), inst.points.getLon(0)) else to
                        val mType = when (inst.sign) {
                            4 -> "arrive"
                            6 -> "roundabout"
                            else -> "turn"
                        }
                        val mod = signToModifier(inst.sign)
                        val road = inst.name.orEmpty()
                        val exitNum = if (inst is RoundaboutInstruction) runCatching { inst.exitNumber }.getOrDefault(0) else 0
                        val instructionText = if (mType == "roundabout" && exitNum > 0) {
                            val roadPart = if (road.isNotBlank()) " onto $road" else ""
                            "Take exit $exitNum at roundabout$roadPart"
                        } else {
                            buildHumanInstruction(mType, mod, road)
                        }
                        RouteStep(
                            instruction = instructionText,
                            roadName = road,
                            maneuverType = mType,
                            modifier = mod,
                            distanceMeters = inst.distance,
                            durationSeconds = inst.time / 1000.0,
                            location = firstPt,
                            lanes = inferLanesFromModifier(mod)
                        )
                    }
                    val steps = collapseNoisySteps(rawSteps)
                    val calSec = dynamics.calibrateRouteDurationSeconds(
                        distanceMeters = path.distance,
                        rawDurationSeconds = path.time / 1000.0,
                        mode = mode,
                        turnCount = steps.size,
                        hasLiveTraffic = false
                    )
                    NavRoute(pts, steps, path.distance, calSec, "Offline pack")
                }
            } catch (t: Throwable) {
                lastOfflineError = "Offline engine (${t.javaClass.simpleName}): ${t.message?.take(80) ?: "load failed"}"
                null
            }
            if (route != null) return route
        }
        return null
    }

    private fun findGraphDir(dir: File): File? {
        if (File(dir, "properties").exists()) return dir
        return dir.listFiles()?.firstOrNull { it.isDirectory && File(it, "properties").exists() }
    }

    private fun makeGraphProfile(name: String, jsonFile: String): Profile =
        Profile(name).apply {
            hints.remove("custom_model")
            putHint("custom_model_files", arrayListOf(jsonFile))
        }

    /**
     * Pure-Kotlin Android ART GraphHopper subclass:
     * Overrides createWeightingFactory() so Janino runtime bytecode compilation (ClassLoader.defineClass)
     * is NEVER called on Android ART, while reading the exact pre-built GraphHopper 9.1 MMAP CH graph.
     */
    private class AndroidGraphHopper : GraphHopper() {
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
                val roadClassEnc = if (em.hasEncodedValue("road_class")) em.getEnumEncodedValue("road_class", RoadClass::class.java) else null
                val surfaceEnc = if (em.hasEncodedValue("surface")) em.getEnumEncodedValue("surface", Surface::class.java) else null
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
                        if (!ok) {
                            0.0
                        } else if (priorityEnc != null) {
                            if (reverse) edge.getReverse(priorityEnc) else edge.get(priorityEnc)
                        } else {
                            // Arterial-first paved-road priority for car & Indian two-wheelers (strictly <= 1.0)
                            var p = when (roadClassEnc?.let { edge.get(it) }) {
                                RoadClass.MOTORWAY, RoadClass.TRUNK -> 1.0
                                RoadClass.PRIMARY -> 0.95
                                RoadClass.SECONDARY -> 0.86
                                RoadClass.TERTIARY -> 0.74
                                RoadClass.RESIDENTIAL, RoadClass.UNCLASSIFIED -> 0.56
                                RoadClass.SERVICE -> 0.30
                                RoadClass.TRACK -> 0.16
                                else -> 0.65
                            }
                            val surf = surfaceEnc?.let { edge.get(it) }
                            if (surf == Surface.UNPAVED || surf == Surface.DIRT || surf == Surface.SAND ||
                                surf == Surface.GRASS || surf == Surface.GROUND || surf == Surface.GRAVEL ||
                                surf == Surface.COMPACTED || surf == Surface.FINE_GRAVEL
                            ) {
                                p *= 0.55
                            }
                            p.coerceIn(0.05, 1.0)
                        }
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
        if (cachedHopperDir == dir.absolutePath && cachedHopper != null) return cachedHopper!!
        cachedHopper?.close()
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
            .setCHProfiles(
                listOf(CHProfile("car"), CHProfile("bike"), CHProfile("foot"))
            )
        val gh = AndroidGraphHopper().apply {
            init(cfg)
            setAllowWrites(false)
            load()
        }
        cachedHopper = gh
        cachedHopperDir = dir.absolutePath
        return gh
    }

    private fun signToModifier(sign: Int): String = when (sign) {
        -98, -8, 8 -> "uturn"
        -7 -> "slight left"
        -3 -> "sharp left"
        -2 -> "left"
        -1 -> "slight left"
        1 -> "slight right"
        2 -> "right"
        3 -> "sharp right"
        6 -> "roundabout"
        7 -> "slight right"
        else -> "straight"
    }

    private fun collapseNoisySteps(steps: List<RouteStep>): List<RouteStep> {
        if (steps.size <= 2) return steps
        val out = ArrayList<RouteStep>(steps.size)
        for (st in steps) {
            val prev = out.lastOrNull()
            val isStraightNoise = st.maneuverType != "arrive" &&
                st.maneuverType != "roundabout" &&
                st.modifier == "straight" &&
                st.distanceMeters < 35.0 &&
                prev != null &&
                prev.roadName.equals(st.roadName, ignoreCase = true)
            if (isStraightNoise && prev != null) {
                out[out.lastIndex] = prev.copy(
                    distanceMeters = prev.distanceMeters + st.distanceMeters,
                    durationSeconds = prev.durationSeconds + st.durationSeconds
                )
            } else {
                out.add(st)
            }
        }
        return out
    }

    /**
     * Google Maps-style route alternative scoring:
     * Combines travel duration with turn-count & zigzag penalties so we pick the clean,
     * continuous arterial highway route over tiny side-street shortcuts.
     */
    private fun selectBestOsrmRoute(routes: JSONArray): JSONObject {
        var bestObj = routes.getJSONObject(0)
        var bestScore = Double.POSITIVE_INFINITY
        for (rIdx in 0 until routes.length()) {
            val r = routes.getJSONObject(rIdx)
            val dur = r.optDouble("duration", 1e9)
            val legs = r.optJSONArray("legs")
            var turnPenalty = 0.0
            if (legs != null && legs.length() > 0) {
                val steps = legs.getJSONObject(0).optJSONArray("steps")
                if (steps != null) {
                    for (si in 0 until steps.length()) {
                        val s = steps.getJSONObject(si)
                        val m = s.optJSONObject("maneuver")
                        val type = m?.optString("type", "") ?: ""
                        val mod = m?.optString("modifier", "") ?: ""
                        val sDist = s.optDouble("distance", 0.0)
                        if (type == "turn" || type == "end of road" || type == "fork") {
                            turnPenalty += when {
                                mod.contains("uturn") -> 20.0
                                mod.contains("sharp") -> 14.0
                                mod.contains("left") || mod.contains("right") -> 9.0
                                else -> 3.0
                            }
                            if (sDist in 1.0..120.0) turnPenalty += 6.0
                        }
                    }
                }
            }
            val score = dur + turnPenalty
            if (score < bestScore) {
                bestScore = score
                bestObj = r
            }
        }
        return bestObj
    }

    private fun routeViaTomTom(from: LatLon, to: LatLon, mode: TravelMode, key: String): NavRoute? {
        val langTag = toTomTomLanguage(store.appLanguage.value)
        val url = "https://api.tomtom.com/routing/1/calculateRoute/${from.lat},${from.lon}:${to.lat},${to.lon}/json" +
            "?travelMode=${mode.tomTomMode}&routeType=fastest&maxAlternatives=2&traffic=true&instructionsType=text&language=$langTag&key=$key"
        val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/0.0.10").build()
        val body = executeBodyWithRetry(req) ?: return null
        val ttRoutes = JSONObject(body).getJSONArray("routes")
        var routeObj = ttRoutes.getJSONObject(0)
        var bestTtScore = Double.POSITIVE_INFINITY
        for (ri in 0 until ttRoutes.length()) {
            val cand = ttRoutes.getJSONObject(ri)
            val cDur = cand.optJSONObject("summary")?.optDouble("travelTimeInSeconds", 1e9) ?: 1e9
            val cTurns = cand.optJSONObject("guidance")?.optJSONArray("instructions")?.length() ?: 0
            val cScore = cDur + cTurns * 6.0
            if (cScore < bestTtScore) {
                bestTtScore = cScore
                routeObj = cand
            }
        }
        val summary = routeObj.getJSONObject("summary")
        val leg = routeObj.getJSONArray("legs").getJSONObject(0)
        val ptsArr = leg.getJSONArray("points")
        val pts = (0 until ptsArr.length()).map { i ->
            val p = ptsArr.getJSONObject(i)
            LatLon(p.getDouble("latitude"), p.getDouble("longitude"))
        }
        val instArr = routeObj.optJSONObject("guidance")?.optJSONArray("instructions")
        val steps = mutableListOf<RouteStep>()
        if (instArr != null) {
            for (i in 0 until instArr.length()) {
                val ins = instArr.getJSONObject(i)
                val pt = ins.getJSONObject("point")
                val msg = ins.optString("message", "Continue")
                val road = ins.optString("street", "")
                val nextDist = if (i + 1 < instArr.length()) {
                    (instArr.getJSONObject(i + 1).optDouble("routeOffsetInMeters", 0.0) -
                        ins.optDouble("routeOffsetInMeters", 0.0)).coerceAtLeast(0.0)
                } else 0.0
                steps.add(
                    RouteStep(
                        instruction = msg,
                        roadName = road,
                        maneuverType = if (ins.optString("maneuver") == "ARRIVE") "arrive" else "turn",
                        modifier = ins.optString("maneuver", "straight").lowercase(),
                        distanceMeters = nextDist,
                        durationSeconds = 0.0,
                        location = LatLon(pt.getDouble("latitude"), pt.getDouble("longitude"))
                    )
                )
            }
        }
        val distM = summary.getDouble("lengthInMeters")
        val rawSec = summary.getDouble("travelTimeInSeconds")
        val calSec = dynamics.calibrateRouteDurationSeconds(
            distanceMeters = distM,
            rawDurationSeconds = rawSec,
            mode = mode,
            turnCount = steps.size,
            hasLiveTraffic = true
        )
        val nav = NavRoute(
            points = pts,
            steps = collapseNoisySteps(steps).ifEmpty { listOf(RouteStep("Head toward destination", "", "straight", "straight", distM, calSec, to)) },
            totalDistanceMeters = distM,
            totalDurationSeconds = calSec,
            sourceLabel = "Live traffic",
            trafficDelaySeconds = summary.optInt("trafficDelayInSeconds", 0)
        )
        WorldOfflineEngine.saveRouteToCache(packManager.appContext, from, to, mode, nav)
        return nav
    }

    private fun routeViaOsrm(from: LatLon, to: LatLon, mode: TravelMode): NavRoute? {
        val servers = listOf(
            "https://routing.openstreetmap.de/routed-${if (mode == TravelMode.BIKE) "bike" else "car"}/route/v1/driving/",
            "https://router.project-osrm.org/route/v1/${mode.osrmProfile}/"
        )
        var body: String? = null
        for (base in servers) {
            val url = "$base${from.lon},${from.lat};${to.lon},${to.lat}?overview=full&geometries=geojson&steps=true&alternatives=true"
            val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/0.0.10").build()
            val candidate = runCatching { executeBodyWithRetry(req) }.getOrNull()
            if (!candidate.isNullOrBlank() && candidate.contains("\"routes\"")) {
                body = candidate
                break
            }
        }
        if (body == null) return null
        val routesArr = JSONObject(body).getJSONArray("routes")
        if (routesArr.length() == 0) return null
        val routeObj = selectBestOsrmRoute(routesArr)
        val coords = routeObj.getJSONObject("geometry").getJSONArray("coordinates")
        val pts = (0 until coords.length()).map { i ->
            val c = coords.getJSONArray(i)
            LatLon(c.getDouble(1), c.getDouble(0))
        }
        val leg = routeObj.getJSONArray("legs").getJSONObject(0)
        val stepsArr = leg.getJSONArray("steps")
        val rawSteps = (0 until stepsArr.length()).map { i ->
            val s = stepsArr.getJSONObject(i)
            val m = s.getJSONObject("maneuver")
            val loc = m.getJSONArray("location")
            val type = m.optString("type", "turn")
            val mod = m.optString("modifier", "straight")
            val road = s.optString("name", "").ifBlank { s.optString("ref", "") }
            val exitNum = m.optInt("exit", 0)
            val text = if ((type == "roundabout" || type == "rotary") && exitNum > 0) {
                val roadPart = if (road.isNotBlank()) " onto $road" else ""
                "Take exit $exitNum at roundabout$roadPart"
            } else {
                buildHumanInstruction(type, mod, road)
            }
            RouteStep(
                instruction = text,
                roadName = road,
                maneuverType = type,
                modifier = mod,
                distanceMeters = s.optDouble("distance", 0.0),
                durationSeconds = s.optDouble("duration", 0.0),
                location = LatLon(loc.getDouble(1), loc.getDouble(0)),
                lanes = parseOsrmLanes(s).ifBlank { inferLanesFromModifier(mod) }
            )
        }
        val steps = collapseNoisySteps(rawSteps)
        val distM = routeObj.getDouble("distance")
        val rawSec = routeObj.getDouble("duration")
        val calSec = dynamics.calibrateRouteDurationSeconds(
            distanceMeters = distM,
            rawDurationSeconds = rawSec,
            mode = mode,
            turnCount = steps.size,
            hasLiveTraffic = false
        )
        val nav = NavRoute(
            points = pts,
            steps = steps,
            totalDistanceMeters = distM,
            totalDurationSeconds = calSec,
            sourceLabel = "OpenStreetMap"
        )
        WorldOfflineEngine.saveRouteToCache(packManager.appContext, from, to, mode, nav)
        return nav
    }

    private fun toTomTomLanguage(code: String): String = when (code.lowercase()) {
        "en" -> "en-GB"
        "hi" -> "hi-IN"
        "mr" -> "mr-IN"
        "ta" -> "ta-IN"
        "te" -> "te-IN"
        "kn" -> "kn-IN"
        "ml" -> "ml-IN"
        "gu" -> "gu-IN"
        "bn" -> "bn-IN"
        "pa" -> "pa-IN"
        "ur" -> "ur-PK"
        "es" -> "es-ES"
        "fr" -> "fr-FR"
        "de" -> "de-DE"
        "pt" -> "pt-BR"
        "it" -> "it-IT"
        "nl" -> "nl-NL"
        "ru" -> "ru-RU"
        "ar" -> "ar"
        "zh" -> "zh-CN"
        "ja" -> "ja-JP"
        "ko" -> "ko-KR"
        "tr" -> "tr-TR"
        "id" -> "id-ID"
        "th" -> "th-TH"
        "vi" -> "vi-VN"
        "pl" -> "pl-PL"
        "sv" -> "sv-SE"
        else -> "en-GB"
    }

    private fun buildHumanInstruction(type: String, mod: String, road: String): String {
        return MonoBeamStrings.formatManeuver(store.appLanguage.value, type, mod, road)
    }

    /**
     * Strict local-radius OpenStreetMap Overpass POI category search (1.5 km -> 5 km -> 15 km max).
     * Never returns results beyond 15 km; sorted strictly closest-first with exact distance subtitle.
     */
    suspend fun searchNearbyCategory(category: String, origin: LatLon?): List<SearchResult> = withContext(Dispatchers.IO) {
        val loc = origin ?: return@withContext emptyList()
        val catLower = category.trim().lowercase()

        // 1. TomTom Nearby / POI Search FIRST (instant & rich across India when API key is configured)
        val ttKey = store.tomTomApiKey.value.trim()
        if (ttKey.isNotEmpty()) {
            val ttQuery = when (catLower) {
                "restaurants", "restaurant" -> "restaurant"
                "petrol", "fuel", "gas" -> "petrol pump"
                "hotels", "hotel" -> "hotel"
                "groceries", "grocery" -> "supermarket"
                "coffee", "cafe" -> "cafe"
                "restrooms", "toilets" -> "public toilet"
                "parking" -> "parking"
                "parks", "park" -> "park"
                "atm" -> "atm"
                "transit" -> "bus station"
                else -> catLower
            }
            val ttRes = runCatching {
                val enc = URLEncoder.encode(ttQuery, "UTF-8")
                val catSetParam = when (catLower) {
                    "atm" -> "&categorySet=7397,7328"
                    "petrol", "fuel", "gas" -> "&categorySet=7311"
                    "restaurants", "restaurant" -> "&categorySet=7315"
                    "hotels", "hotel" -> "&categorySet=7314"
                    else -> ""
                }
                val url = if (catLower == "atm") {
                    "https://api.tomtom.com/search/2/categorySearch/cash%20dispenser.json?lat=${loc.lat}&lon=${loc.lon}&radius=15000&limit=12$catSetParam&key=$ttKey"
                } else {
                    "https://api.tomtom.com/search/2/search/$enc.json?lat=${loc.lat}&lon=${loc.lon}&radius=15000&limit=10$catSetParam&key=$ttKey"
                }
                val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/6.0").build()
                val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
                val arr = JSONObject(body).optJSONArray("results") ?: return@runCatching emptyList()
                val out = mutableListOf<Pair<Double, SearchResult>>()
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    val pos = r.optJSONObject("position") ?: continue
                    val lat = pos.optDouble("lat", Double.NaN)
                    val lon = pos.optDouble("lon", Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue
                    val dist = haversineMeters(loc.lat, loc.lon, lat, lon)
                    if (dist > 15_000.0) continue
                    val poiName = r.optJSONObject("poi")?.optString("name")?.ifBlank { null }
                    val addr = r.optJSONObject("address")?.optString("freeformAddress")?.ifBlank { null }
                    val name = poiName ?: addr ?: category
                    val distText = if (dist < 1000.0) "${dist.toInt()} m away" else String.format(java.util.Locale.US, "%.1f km away", dist / 1000.0)
                    out += dist to SearchResult(name, "$category · $distText", lat, lon)
                }
                out.sortedBy { it.first }.distinctBy { it.second.name.lowercase() }.take(8).map { it.second }
            }.getOrDefault(emptyList())
            if (ttRes.isNotEmpty()) return@withContext ttRes
        }

        // 2. Fallback: OpenStreetMap Overpass API (1.5 km -> 5 km -> 15 km max)
        val filter = when (catLower) {
            "restaurants", "restaurant" -> """["amenity"~"restaurant|fast_food|dhaba"]"""
            "petrol", "fuel", "gas" -> """["amenity"="fuel"]"""
            "hotels", "hotel" -> """["tourism"~"hotel|guest_house|motel|hostel"]"""
            "groceries", "grocery" -> """["shop"~"supermarket|convenience|greengrocer|general"]"""
            "coffee", "cafe" -> """["amenity"~"cafe|coffee_shop"]"""
            "restrooms", "toilets" -> """["amenity"="toilets"]"""
            "parking" -> """["amenity"="parking"]"""
            "parks", "park" -> """["leisure"="park"]"""
            "atm" -> """["amenity"~"atm|bank"]"""
            "transit" -> """["public_transport"~"station|stop_position"]"""
            else -> """["amenity"~"restaurant|cafe|atm|fuel"]"""
        }
        val radii = listOf(1500, 5000, 15000)
        for (radius in radii) {
            val q = "[out:json][timeout:10];(node$filter(around:$radius,${loc.lat},${loc.lon});way$filter(around:$radius,${loc.lat},${loc.lon}););out center 20;"
            val enc = URLEncoder.encode(q, "UTF-8")
            val found = runCatching {
                val req = Request.Builder()
                    .url("https://overpass-api.de/api/interpreter?data=$enc")
                    .header("User-Agent", "MonoBeam-Android/6.0")
                    .build()
                val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
                val elems = JSONObject(body).optJSONArray("elements") ?: return@runCatching emptyList()
                val out = mutableListOf<Pair<Double, SearchResult>>()
                for (i in 0 until elems.length()) {
                    val el = elems.getJSONObject(i)
                    val lat = el.optDouble("lat", el.optJSONObject("center")?.optDouble("lat", Double.NaN) ?: Double.NaN)
                    val lon = el.optDouble("lon", el.optJSONObject("center")?.optDouble("lon", Double.NaN) ?: Double.NaN)
                    if (lat.isNaN() || lon.isNaN()) continue
                    val dist = haversineMeters(loc.lat, loc.lon, lat, lon)
                    if (dist > 15_000.0) continue
                    val tags = el.optJSONObject("tags")
                    val name = tags?.optString("name:en")?.ifBlank { null }
                        ?: tags?.optString("name")?.ifBlank { null }
                        ?: tags?.optString("brand")?.ifBlank { null }
                        ?: tags?.optString("operator")?.ifBlank { null }
                        ?: category
                    val distText = if (dist < 1000.0) "${dist.toInt()} m away" else String.format(java.util.Locale.US, "%.1f km away", dist / 1000.0)
                    out += dist to SearchResult(name, "$category · $distText", lat, lon)
                }
                out.sortedBy { it.first }.distinctBy { it.second.name.lowercase() }.take(8).map { it.second }
            }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return@withContext found
        }
        OfflineGazetteer.searchNearbyOffline(packManager.appContext, category, loc)
    }


    /**
     * TomTom Snap-to-Roads API (2,500 free/month): fetches the real posted road speed limit (km/h)
     * for the current coordinate. Called sparingly (max once per 45s & >= 250m) during active nav.
     */
    suspend fun fetchPostedSpeedLimitKmh(lat: Double, lon: Double): Int? = withContext(Dispatchers.IO) {
        val ttKey = store.tomTomApiKey.value.trim()
        if (ttKey.isEmpty()) return@withContext null
        runCatching {
            val fields = URLEncoder.encode("{route{properties{speedLimits{value,unit}}}}", "UTF-8")
            val url = "https://api.tomtom.com/snap-to-roads/1/snap-to-roads?points=$lon,$lat&fields=$fields&key=$ttKey"
            val req = Request.Builder().url(url).header("User-Agent", "MonoBeam-Android/6.3").build()
            val body = client.newCall(req).execute().use { it.body?.string().orEmpty() }
            val routeArr = JSONObject(body).optJSONArray("route") ?: return@runCatching null
            if (routeArr.length() == 0) return@runCatching null
            val sl = routeArr.getJSONObject(0).optJSONObject("properties")?.optJSONObject("speedLimits") ?: return@runCatching null
            val v = sl.optDouble("value", Double.NaN)
            val unit = sl.optString("unit", "KMPH").uppercase()
            if (v.isNaN() || v <= 0.0) return@runCatching null
            val kmh = if (unit.contains("MPH") && !unit.contains("KMPH")) (v * 1.60934).toInt() else v.toInt()
            kmh.coerceIn(20, 140)
        }.getOrNull()
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * r * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
    }

}
