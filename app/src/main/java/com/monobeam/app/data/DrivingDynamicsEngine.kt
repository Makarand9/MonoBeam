package com.monobeam.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

data class WorldLanguageOption(val code: String, val nativeLabel: String, val englishName: String)

data class DrivingDynamicsSnapshot(
    val carDayHwy: Double = 1.0,
    val carDayCity: Double = 1.0,
    val carNightHwy: Double = 0.90,
    val carNightCity: Double = 0.92,
    val bikeDayHwy: Double = 0.96,
    val bikeDayCity: Double = 1.08,
    val bikeNightHwy: Double = 0.86,
    val bikeNightCity: Double = 0.96,
    val stopRatio: Double = 0.12,
    val climbFactor: Double = 1.0,
    val totalElevationGainM: Long = 0L,
    val avgEtaErrorMin: Double = 0.0,
    val completedTrips: Int = 0,
    val samplesCount: Int = 0
)

class DrivingDynamicsEngine(context: Context) {

    companion object {
        val WORLD_LANGUAGES: List<WorldLanguageOption> = listOf(
            WorldLanguageOption("en", "English", "English"),
            WorldLanguageOption("mr", "मराठी", "Marathi"),
            WorldLanguageOption("hi", "हिन्दी", "Hindi"),
            WorldLanguageOption("gu", "ગુજરાતી", "Gujarati"),
            WorldLanguageOption("ta", "தமிழ்", "Tamil"),
            WorldLanguageOption("te", "తెలుగు", "Telugu"),
            WorldLanguageOption("kn", "ಕನ್ನಡ", "Kannada"),
            WorldLanguageOption("ml", "മലയാളം", "Malayalam"),
            WorldLanguageOption("bn", "বাংলা", "Bengali"),
            WorldLanguageOption("pa", "ਪੰਜਾਬੀ", "Punjabi"),
            WorldLanguageOption("ur", "اردو", "Urdu"),
            WorldLanguageOption("ar", "العربية", "Arabic"),
            WorldLanguageOption("es", "Español", "Spanish"),
            WorldLanguageOption("fr", "Français", "French"),
            WorldLanguageOption("de", "Deutsch", "German"),
            WorldLanguageOption("it", "Italiano", "Italian"),
            WorldLanguageOption("pt", "Português", "Portuguese"),
            WorldLanguageOption("nl", "Nederlands", "Dutch"),
            WorldLanguageOption("ru", "Русский", "Russian"),
            WorldLanguageOption("tr", "Türkçe", "Turkish"),
            WorldLanguageOption("ja", "日本語", "Japanese"),
            WorldLanguageOption("ko", "한국어", "Korean"),
            WorldLanguageOption("zh", "中文", "Chinese"),
            WorldLanguageOption("th", "ไทย", "Thai"),
            WorldLanguageOption("vi", "Tiếng Việt", "Vietnamese"),
            WorldLanguageOption("id", "Bahasa Indonesia", "Indonesian"),
            WorldLanguageOption("ms", "Bahasa Melayu", "Malay"),
            WorldLanguageOption("pl", "Polski", "Polish"),
            WorldLanguageOption("sv", "Svenska", "Swedish"),
            WorldLanguageOption("sw", "Kiswahili", "Swahili")
        )
    }

    private val prefs = context.getSharedPreferences("monobeam_driving_dynamics", Context.MODE_PRIVATE)
    private val _snapshot = MutableStateFlow(load())
    val snapshot: StateFlow<DrivingDynamicsSnapshot> = _snapshot.asStateFlow()

    // Live trip runtime telemetry (reset per trip)
    @Volatile private var smoothedMovingSpeedMps: Double = 0.0
    @Volatile private var lastAltM: Double? = null
    @Volatile private var recentClimbRateMPerKm: Double = 0.0
    @Volatile private var tripNavSamples: Int = 0
    @Volatile private var tripStoppedSamples: Int = 0
    @Volatile private var tripPredictedSec: Double = 0.0
    @Volatile private var tripElevGainM: Double = 0.0

    fun isNightNow(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val m = Calendar.getInstance().get(Calendar.MINUTE)
        return h >= 20 || (h == 19 && m >= 30) || h < 6
    }

    fun isPeakHourNow(): Boolean {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return (h in 8..10) || (h in 17..20)
    }

    fun startTripTelemetry(predictedSeconds: Double, initialAltMeters: Double?) {
        smoothedMovingSpeedMps = 0.0
        lastAltM = initialAltMeters
        recentClimbRateMPerKm = 0.0
        tripNavSamples = 0
        tripStoppedSamples = 0
        tripPredictedSec = predictedSeconds
        tripElevGainM = 0.0
    }

    /**
     * Practical real-world route ETA calibration across ALL routing engines
     * (TomTom, OSRM, GraphHopper 9.1) — both online and offline.
     * Zero manual speed overrides: purely road-tier + traffic + turn buffer + learned personal pace.
     */
    fun calibrateRouteDurationSeconds(
        distanceMeters: Double,
        rawDurationSeconds: Double,
        turnCount: Int,
        mode: TravelMode,
        hasLiveTraffic: Boolean
    ): Double {
        if (distanceMeters <= 10.0) return rawDurationSeconds.coerceAtLeast(15.0)
        if (mode == TravelMode.WALK) return rawDurationSeconds.coerceAtLeast(30.0)

        val s = _snapshot.value
        val distKm = distanceMeters / 1000.0
        val night = isNightNow()
        val isHighwayHeavy = distKm >= 18.0
        val isUrbanShort = distKm < 10.0

        // 1. Practical baseline speed realism (Car vs Bike/Two-Wheeler)
        val rawAvgKmh = (distKm / (rawDurationSeconds.coerceAtLeast(1.0) / 3600.0)).coerceIn(8.0, 120.0)
        var effectiveKmh = when (mode) {
            TravelMode.BIKE -> {
                // Two-wheelers filter faster in urban cores, but cap realistically ~74 km/h on highways
                val base = if (isUrbanShort) (rawAvgKmh * 1.07).coerceAtMost(48.0)
                else (rawAvgKmh * 0.94).coerceAtMost(74.0)
                base
            }
            else -> {
                // Cars face slightly heavier urban friction without live traffic; strong on highways
                if (!hasLiveTraffic && isUrbanShort) (rawAvgKmh * 0.88).coerceAtLeast(16.0)
                else rawAvgKmh.coerceAtMost(95.0)
            }
        }

        // 2. Urban peak-hour weighting when offline / OSRM (without live TomTom traffic)
        if (!hasLiveTraffic && isPeakHourNow()) {
            effectiveKmh *= if (mode == TravelMode.BIKE) {
                if (isUrbanShort) 0.90 else 0.95
            } else {
                if (isUrbanShort) 0.78 else 0.90
            }
        }

        // 3. Apply user's learned Day/Night x Car/Bike x Road-Tier pace multiplier
        val learnedFactor = when (mode) {
            TravelMode.BIKE -> when {
                night && isHighwayHeavy -> s.bikeNightHwy
                night -> s.bikeNightCity
                isHighwayHeavy -> s.bikeDayHwy
                else -> s.bikeDayCity
            }
            else -> when {
                night && isHighwayHeavy -> s.carNightHwy
                night -> s.carNightCity
                isHighwayHeavy -> s.carDayHwy
                else -> s.carDayCity
            }
        }.coerceIn(0.65, 1.45)

        effectiveKmh = (effectiveKmh * learnedFactor).coerceIn(10.0, 115.0)
        var sec = (distKm / effectiveKmh) * 3600.0

        // 4. Highway-to-city transition & turn/junction buffer (+10s per major maneuver)
        val majorTurns = turnCount.coerceIn(0, 60)
        val turnBufferSec = majorTurns * (if (mode == TravelMode.BIKE) 7.0 else 10.0)
        val urbanTransitionSec = if (isHighwayHeavy) (if (mode == TravelMode.BIKE) 90.0 else 150.0) else 0.0
        sec += turnBufferSec + urbanTransitionSec

        // 5. Learned stop-ratio adjustment for city-heavy trips without live traffic
        if (!hasLiveTraffic) {
            val stopPenalty = ((s.stopRatio - 0.10).coerceIn(-0.05, 0.25)) * (if (isUrbanShort) 1.0 else 0.35)
            sec *= (1.0 + stopPenalty)
        }

        return sec.coerceAtLeast(30.0)
    }

    /**
     * Feeds live GPS speed + altitude into the self-learning profile and returns
     * a smooth, speed-adaptive + ghat-climb-aware remaining ETA in seconds.
     */
    fun recordLiveSampleAndComputeRemainingSeconds(
        speedMps: Float,
        altitudeMeters: Double?,
        segmentDistMeters: Double,
        remainingDistMeters: Double,
        routeBaselineSpeedMps: Double,
        mode: TravelMode
    ): Double {
        if (mode == TravelMode.WALK) {
            val spd = if (speedMps >= 0.6f) speedMps.toDouble().coerceIn(0.8, 2.2) else routeBaselineSpeedMps.coerceIn(1.0, 1.6)
            return (remainingDistMeters / spd).coerceAtLeast(10.0)
        }

        tripNavSamples++
        val kmh = speedMps * 3.6
        if (kmh < 5.0) {
            tripStoppedSamples++
        } else if (kmh in 8.0..145.0) {
            // Smooth moving speed EMA so brief stops never jerk ETA
            smoothedMovingSpeedMps = if (smoothedMovingSpeedMps <= 0.5) {
                speedMps.toDouble()
            } else {
                smoothedMovingSpeedMps * 0.78 + speedMps.toDouble() * 0.22
            }
            // Continuously learn personal pace vs route baseline on clean moving samples
            if (tripNavSamples % 6 == 0 && routeBaselineSpeedMps >= 3.0) {
                val ratio = (smoothedMovingSpeedMps / routeBaselineSpeedMps).coerceIn(0.65, 1.45)
                val isHwy = kmh >= 52.0
                val night = isNightNow()
                learnPaceSample(mode, isHwy, night, ratio)
            }
        }

        // Ghat / hill climb tracking from live GPS altitude
        if (altitudeMeters != null && !altitudeMeters.isNaN()) {
            val prevAlt = lastAltM
            if (prevAlt != null && segmentDistMeters >= 25.0) {
                val dAlt = altitudeMeters - prevAlt
                if (dAlt in 1.5..65.0) {
                    tripElevGainM += dAlt
                    val climbPerKm = (dAlt / (segmentDistMeters / 1000.0)).coerceIn(0.0, 150.0)
                    recentClimbRateMPerKm = recentClimbRateMPerKm * 0.7 + climbPerKm * 0.3
                } else if (dAlt < -2.0) {
                    recentClimbRateMPerKm *= 0.6
                }
            }
            lastAltM = altitudeMeters
        }

        // Blend smoothed live moving speed (65%) with calibrated route baseline (35%)
        val baseSpd = routeBaselineSpeedMps.coerceIn(3.5, 30.0)
        val blendedSpd = if (smoothedMovingSpeedMps > 2.0) {
            (smoothedMovingSpeedMps * 0.65 + baseSpd * 0.35).coerceIn(3.0, 34.0)
        } else {
            baseSpd
        }

        // Apply ghat/climb slowdown when actively climbing (>= 25 m/km grade)
        val climbPenalty = if (recentClimbRateMPerKm >= 25.0) {
            (1.0 + ((recentClimbRateMPerKm - 20.0) / 400.0)).coerceIn(1.0, 1.22)
        } else 1.0

        return ((remainingDistMeters / blendedSpd) * climbPenalty).coerceAtLeast(10.0)
    }

    /**
     * Speed-adaptive turn warning look-ahead:
     * ~24s early warning (180m..900m) + ~7.5s action warning (55m..260m).
     */
    fun computeTurnWarnDistancesMeters(currentSpeedMps: Float, mode: TravelMode): Pair<Double, Double> {
        if (mode == TravelMode.WALK) return 100.0 to 30.0
        val spd = currentSpeedMps.toDouble().coerceIn(5.0, 35.0)
        val earlyM = (spd * 24.0).coerceIn(180.0, 900.0)
        val actionM = (spd * 7.5).coerceIn(55.0, 260.0)
        return earlyM to actionM
    }

    fun finishTripTelemetry(actualDurationSeconds: Double) {
        if (tripNavSamples < 10 || actualDurationSeconds < 90.0) return
        val cur = _snapshot.value
        val tripStopRatio = (tripStoppedSamples.toDouble() / tripNavSamples.coerceAtLeast(1)).coerceIn(0.02, 0.45)
        val newStop = (cur.stopRatio * 0.85 + tripStopRatio * 0.15).coerceIn(0.03, 0.40)
        val errMin = if (tripPredictedSec > 60.0) abs(actualDurationSeconds - tripPredictedSec) / 60.0 else cur.avgEtaErrorMin
        val newAvgErr = if (cur.completedTrips == 0) errMin else (cur.avgEtaErrorMin * 0.80 + errMin * 0.20)
        val updated = cur.copy(
            stopRatio = newStop,
            totalElevationGainM = cur.totalElevationGainM + tripElevGainM.roundToInt().coerceAtLeast(0),
            avgEtaErrorMin = newAvgErr,
            completedTrips = cur.completedTrips + 1
        )
        save(updated)
    }

    private fun learnPaceSample(mode: TravelMode, isHwy: Boolean, night: Boolean, ratio: Double) {
        val c = _snapshot.value
        val a = 0.08
        val updated = when (mode) {
            TravelMode.BIKE -> when {
                night && isHwy -> c.copy(bikeNightHwy = (c.bikeNightHwy * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
                night -> c.copy(bikeNightCity = (c.bikeNightCity * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
                isHwy -> c.copy(bikeDayHwy = (c.bikeDayHwy * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
                else -> c.copy(bikeDayCity = (c.bikeDayCity * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
            }
            else -> when {
                night && isHwy -> c.copy(carNightHwy = (c.carNightHwy * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
                night -> c.copy(carNightCity = (c.carNightCity * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
                isHwy -> c.copy(carDayHwy = (c.carDayHwy * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
                else -> c.copy(carDayCity = (c.carDayCity * (1 - a) + ratio * a).coerceIn(0.65, 1.45), samplesCount = c.samplesCount + 1)
            }
        }
        save(updated)
    }

    fun exportSyncJson(): JSONObject {
        val s = _snapshot.value
        return JSONObject().apply {
            put("carDayHwy", s.carDayHwy)
            put("carDayCity", s.carDayCity)
            put("carNightHwy", s.carNightHwy)
            put("carNightCity", s.carNightCity)
            put("bikeDayHwy", s.bikeDayHwy)
            put("bikeDayCity", s.bikeDayCity)
            put("bikeNightHwy", s.bikeNightHwy)
            put("bikeNightCity", s.bikeNightCity)
            put("stopRatio", s.stopRatio)
            put("totalElevationGainM", s.totalElevationGainM)
            put("avgEtaErrorMin", s.avgEtaErrorMin)
            put("completedTrips", s.completedTrips)
            put("samplesCount", s.samplesCount)
        }
    }

    fun mergeSyncJson(obj: JSONObject) {
        val c = _snapshot.value
        val remoteSamples = obj.optInt("samplesCount", 0)
        if (remoteSamples <= 0) return
        val w = if (c.samplesCount == 0) 1.0 else 0.45
        fun blend(local: Double, key: String): Double {
            val rv = obj.optDouble(key, local)
            return (local * (1.0 - w) + rv * w).coerceIn(0.65, 1.45)
        }
        val merged = c.copy(
            carDayHwy = blend(c.carDayHwy, "carDayHwy"),
            carDayCity = blend(c.carDayCity, "carDayCity"),
            carNightHwy = blend(c.carNightHwy, "carNightHwy"),
            carNightCity = blend(c.carNightCity, "carNightCity"),
            bikeDayHwy = blend(c.bikeDayHwy, "bikeDayHwy"),
            bikeDayCity = blend(c.bikeDayCity, "bikeDayCity"),
            bikeNightHwy = blend(c.bikeNightHwy, "bikeNightHwy"),
            bikeNightCity = blend(c.bikeNightCity, "bikeNightCity"),
            stopRatio = (c.stopRatio * (1.0 - w) + obj.optDouble("stopRatio", c.stopRatio) * w).coerceIn(0.03, 0.40),
            totalElevationGainM = maxOf(c.totalElevationGainM, obj.optLong("totalElevationGainM", c.totalElevationGainM)),
            samplesCount = maxOf(c.samplesCount, remoteSamples)
        )
        save(merged)
    }

    fun reset() {
        prefs.edit().clear().apply()
        _snapshot.value = DrivingDynamicsSnapshot()
    }

    private fun load(): DrivingDynamicsSnapshot = DrivingDynamicsSnapshot(
        carDayHwy = prefs.getFloat("carDayHwy", 1.0f).toDouble(),
        carDayCity = prefs.getFloat("carDayCity", 1.0f).toDouble(),
        carNightHwy = prefs.getFloat("carNightHwy", 0.90f).toDouble(),
        carNightCity = prefs.getFloat("carNightCity", 0.92f).toDouble(),
        bikeDayHwy = prefs.getFloat("bikeDayHwy", 0.96f).toDouble(),
        bikeDayCity = prefs.getFloat("bikeDayCity", 1.08f).toDouble(),
        bikeNightHwy = prefs.getFloat("bikeNightHwy", 0.86f).toDouble(),
        bikeNightCity = prefs.getFloat("bikeNightCity", 0.96f).toDouble(),
        stopRatio = prefs.getFloat("stopRatio", 0.12f).toDouble(),
        climbFactor = prefs.getFloat("climbFactor", 1.0f).toDouble(),
        totalElevationGainM = prefs.getLong("totalElevationGainM", 0L),
        avgEtaErrorMin = prefs.getFloat("avgEtaErrorMin", 0.0f).toDouble(),
        completedTrips = prefs.getInt("completedTrips", 0),
        samplesCount = prefs.getInt("samplesCount", 0)
    )

    private fun save(s: DrivingDynamicsSnapshot) {
        prefs.edit()
            .putFloat("carDayHwy", s.carDayHwy.toFloat())
            .putFloat("carDayCity", s.carDayCity.toFloat())
            .putFloat("carNightHwy", s.carNightHwy.toFloat())
            .putFloat("carNightCity", s.carNightCity.toFloat())
            .putFloat("bikeDayHwy", s.bikeDayHwy.toFloat())
            .putFloat("bikeDayCity", s.bikeDayCity.toFloat())
            .putFloat("bikeNightHwy", s.bikeNightHwy.toFloat())
            .putFloat("bikeNightCity", s.bikeNightCity.toFloat())
            .putFloat("stopRatio", s.stopRatio.toFloat())
            .putFloat("climbFactor", s.climbFactor.toFloat())
            .putLong("totalElevationGainM", s.totalElevationGainM)
            .putFloat("avgEtaErrorMin", s.avgEtaErrorMin.toFloat())
            .putInt("completedTrips", s.completedTrips)
            .putInt("samplesCount", s.samplesCount)
            .apply()
        _snapshot.value = s
    }
}
