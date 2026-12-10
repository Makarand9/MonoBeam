package com.monobeam.wear

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

data class WearLanguageOption(val code: String, val nativeLabel: String, val englishName: String)

data class WearDynamicsSnapshot(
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

class WearDrivingDynamics private constructor(context: Context) {

    companion object {
        @Volatile private var instance: WearDrivingDynamics? = null

        fun get(context: Context): WearDrivingDynamics =
            instance ?: synchronized(this) {
                instance ?: WearDrivingDynamics(context.applicationContext).also { instance = it }
            }

        val WORLD_LANGUAGES: List<WearLanguageOption> = listOf(
            WearLanguageOption("en", "English", "English"),
            WearLanguageOption("hi", "हिन्दी", "Hindi"),
            WearLanguageOption("mr", "मराठी", "Marathi"),
            WearLanguageOption("ta", "தமிழ்", "Tamil"),
            WearLanguageOption("te", "తెలుగు", "Telugu"),
            WearLanguageOption("kn", "ಕನ್ನಡ", "Kannada"),
            WearLanguageOption("ml", "മലയാളം", "Malayalam"),
            WearLanguageOption("gu", "ગુજરાતી", "Gujarati"),
            WearLanguageOption("bn", "বাংলা", "Bengali"),
            WearLanguageOption("pa", "ਪੰਜਾਬੀ", "Punjabi"),
            WearLanguageOption("ur", "اردو", "Urdu"),
            WearLanguageOption("or", "ଓଡ଼ିଆ", "Odia"),
            WearLanguageOption("as", "অসমীয়া", "Assamese"),
            WearLanguageOption("es", "Español", "Spanish"),
            WearLanguageOption("fr", "Français", "French"),
            WearLanguageOption("de", "Deutsch", "German"),
            WearLanguageOption("pt", "Português", "Portuguese"),
            WearLanguageOption("it", "Italiano", "Italian"),
            WearLanguageOption("nl", "Nederlands", "Dutch"),
            WearLanguageOption("ru", "Русский", "Russian"),
            WearLanguageOption("ar", "العربية", "Arabic"),
            WearLanguageOption("zh", "中文", "Chinese"),
            WearLanguageOption("ja", "日本語", "Japanese"),
            WearLanguageOption("ko", "한국어", "Korean"),
            WearLanguageOption("tr", "Türkçe", "Turkish"),
            WearLanguageOption("id", "Bahasa Indonesia", "Indonesian"),
            WearLanguageOption("th", "ไทย", "Thai"),
            WearLanguageOption("vi", "Tiếng Việt", "Vietnamese"),
            WearLanguageOption("pl", "Polski", "Polish"),
            WearLanguageOption("sv", "Svenska", "Swedish")
        )

        fun toTomTomLanguage(code: String): String = when (code.lowercase()) {
            "en" -> "en-GB"; "hi" -> "hi-IN"; "mr" -> "mr-IN"; "ta" -> "ta-IN"
            "te" -> "te-IN"; "kn" -> "kn-IN"; "ml" -> "ml-IN"; "gu" -> "gu-IN"
            "bn" -> "bn-IN"; "pa" -> "pa-IN"; "ur" -> "ur-PK"; "es" -> "es-ES"
            "fr" -> "fr-FR"; "de" -> "de-DE"; "pt" -> "pt-BR"; "it" -> "it-IT"
            "nl" -> "nl-NL"; "ru" -> "ru-RU"; "ar" -> "ar"; "zh" -> "zh-CN"
            "ja" -> "ja-JP"; "ko" -> "ko-KR"; "tr" -> "tr-TR"; "id" -> "id-ID"
            "th" -> "th-TH"; "vi" -> "vi-VN"; "pl" -> "pl-PL"; "sv" -> "sv-SE"
            else -> "en-GB"
        }
    }

    private val prefs = context.getSharedPreferences("monobeam_wear_dynamics", Context.MODE_PRIVATE)
    private val _snapshot = MutableStateFlow(loadSnapshot())
    val snapshot: StateFlow<WearDynamicsSnapshot> = _snapshot.asStateFlow()

    private var smoothedMovingSpeedMps: Double = 0.0
    private var lastSampleMs: Long = 0L
    private var lastAltMeters: Double? = null
    private var recentClimbRateMPerKm: Double = 0.0
    private var tripPredictedSec: Double = 0.0
    private var tripElevationGainM: Double = 0.0

    private fun loadSnapshot(): WearDynamicsSnapshot = WearDynamicsSnapshot(
        carDayHwy = prefs.getFloat("car_day_hwy", 1.0f).toDouble(),
        carDayCity = prefs.getFloat("car_day_city", 1.0f).toDouble(),
        carNightHwy = prefs.getFloat("car_night_hwy", 0.90f).toDouble(),
        carNightCity = prefs.getFloat("car_night_city", 0.92f).toDouble(),
        bikeDayHwy = prefs.getFloat("bike_day_hwy", 0.96f).toDouble(),
        bikeDayCity = prefs.getFloat("bike_day_city", 1.08f).toDouble(),
        bikeNightHwy = prefs.getFloat("bike_night_hwy", 0.86f).toDouble(),
        bikeNightCity = prefs.getFloat("bike_night_city", 0.96f).toDouble(),
        stopRatio = prefs.getFloat("stop_ratio", 0.12f).toDouble(),
        climbFactor = prefs.getFloat("climb_factor", 1.0f).toDouble(),
        totalElevationGainM = prefs.getLong("total_elev_gain_m", 0L),
        avgEtaErrorMin = prefs.getFloat("avg_eta_err_min", 0.0f).toDouble(),
        completedTrips = prefs.getInt("completed_trips", 0),
        samplesCount = prefs.getInt("samples_count", 0)
    )

    private fun saveSnapshot(s: WearDynamicsSnapshot) {
        prefs.edit()
            .putFloat("car_day_hwy", s.carDayHwy.toFloat())
            .putFloat("car_day_city", s.carDayCity.toFloat())
            .putFloat("car_night_hwy", s.carNightHwy.toFloat())
            .putFloat("car_night_city", s.carNightCity.toFloat())
            .putFloat("bike_day_hwy", s.bikeDayHwy.toFloat())
            .putFloat("bike_day_city", s.bikeDayCity.toFloat())
            .putFloat("bike_night_hwy", s.bikeNightHwy.toFloat())
            .putFloat("bike_night_city", s.bikeNightCity.toFloat())
            .putFloat("stop_ratio", s.stopRatio.toFloat())
            .putFloat("climb_factor", s.climbFactor.toFloat())
            .putLong("total_elev_gain_m", s.totalElevationGainM)
            .putFloat("avg_eta_err_min", s.avgEtaErrorMin.toFloat())
            .putInt("completed_trips", s.completedTrips)
            .putInt("samples_count", s.samplesCount)
            .apply()
        _snapshot.value = s
    }

    fun isNightNow(): Boolean {
        val cal = Calendar.getInstance()
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return mins >= (19 * 60 + 30) || mins < (6 * 60)
    }

    fun isPeakHourNow(): Boolean {
        val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return (hr in 8..11) || (hr in 17..21)
    }

    fun startTripTelemetry(predictedSeconds: Double, initialAltMeters: Double?) {
        smoothedMovingSpeedMps = 0.0
        lastSampleMs = 0L
        lastAltMeters = initialAltMeters
        recentClimbRateMPerKm = 0.0
        tripPredictedSec = predictedSeconds.coerceAtLeast(60.0)
        tripElevationGainM = 0.0
    }

    fun calibrateRouteDurationSeconds(
        rawDistanceMeters: Double,
        rawDurationSeconds: Double,
        mode: String,
        stepCount: Int,
        hasLiveTraffic: Boolean
    ): Double {
        if (rawDistanceMeters <= 10.0) return rawDurationSeconds.coerceAtLeast(30.0)
        val m = mode.lowercase()
        if (m == "walk") return (rawDistanceMeters / 1.35).coerceAtLeast(30.0)

        val s = _snapshot.value
        val night = isNightNow()
        val peak = isPeakHourNow()
        val rawAvgKmh = (rawDistanceMeters / rawDurationSeconds.coerceAtLeast(1.0)) * 3.6
        val isHighway = rawDistanceMeters >= 18_000.0 || rawAvgKmh >= 52.0

        val practicalKmh = when (m) {
            "bike" -> if (isHighway) 58.0 else if (rawAvgKmh >= 34.0) 39.0 else 28.0
            else -> if (isHighway) 72.0 else if (rawAvgKmh >= 34.0) 36.0 else 24.0
        }

        val baseSec = if (hasLiveTraffic) {
            rawDurationSeconds
        } else {
            val practicalSec = (rawDistanceMeters / 1000.0) / practicalKmh * 3600.0
            val blended = rawDurationSeconds * 0.40 + practicalSec * 0.60
            val trafficMult = when {
                peak && !isHighway -> if (m == "bike") 1.14 else 1.24
                peak && isHighway -> 1.07
                night -> 0.94
                else -> 1.04
            }
            blended * trafficMult
        }

        val paceFactor = when (m) {
            "bike" -> when {
                night && isHighway -> s.bikeNightHwy
                night -> s.bikeNightCity
                isHighway -> s.bikeDayHwy
                else -> s.bikeDayCity
            }
            else -> when {
                night && isHighway -> s.carNightHwy
                night -> s.carNightCity
                isHighway -> s.carDayHwy
                else -> s.carDayCity
            }
        }.coerceIn(0.65, 1.45)

        val turnBufferSec = stepCount.coerceAtMost(45) * (if (m == "bike") 5.0 else 8.0)
        val transitionBufferSec = if (rawDistanceMeters >= 12_000.0) 90.0 else 0.0
        val stopAdjustment = if (hasLiveTraffic) 1.0 else (1.0 + (s.stopRatio - 0.12).coerceIn(-0.08, 0.25) * 0.55)

        return ((baseSec / paceFactor) * stopAdjustment + turnBufferSec + transitionBufferSec).coerceAtLeast(45.0)
    }

    fun recordLiveSampleAndComputeRemainingSeconds(
        remainingDistanceMeters: Double,
        baseRouteSpeedMps: Double,
        currentSpeedMps: Float,
        currentAltMeters: Double?,
        mode: String,
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val m = mode.lowercase()
        val safeBaseMps = baseRouteSpeedMps.coerceIn(1.5, 32.0)
        val spd = currentSpeedMps.toDouble().coerceIn(0.0, 48.0)
        val dtSec = if (lastSampleMs > 0L) ((nowMs - lastSampleMs) / 1000.0).coerceIn(0.5, 30.0) else 0.0
        lastSampleMs = nowMs

        if (m != "walk" && dtSec >= 0.8) {
            var s = _snapshot.value
            val isStopped = spd < (5.0 / 3.6)
            val newStopRatio = (s.stopRatio * 0.985 + (if (isStopped) 1.0 else 0.0) * 0.015).coerceIn(0.02, 0.45)

            if (currentAltMeters != null) {
                val prevAlt = lastAltMeters
                if (prevAlt != null) {
                    val dAlt = currentAltMeters - prevAlt
                    if (dAlt in 1.5..60.0) {
                        tripElevationGainM += dAlt
                        val movedKm = (spd * dtSec / 1000.0).coerceAtLeast(0.02)
                        val instantGradeMPerKm = (dAlt / movedKm).coerceIn(0.0, 140.0)
                        recentClimbRateMPerKm = recentClimbRateMPerKm * 0.75 + instantGradeMPerKm * 0.25
                    } else if (dAlt < -1.0) {
                        recentClimbRateMPerKm *= 0.80
                    }
                }
                lastAltMeters = currentAltMeters
            }

            if (!isStopped && spd >= 2.8) {
                smoothedMovingSpeedMps = if (smoothedMovingSpeedMps <= 0.1) spd else smoothedMovingSpeedMps * 0.82 + spd * 0.18
                val ratio = (spd / safeBaseMps).coerceIn(0.60, 1.50)
                val night = isNightNow()
                val isHwy = spd >= (52.0 / 3.6)
                val alpha = 0.018
                s = when (m) {
                    "bike" -> when {
                        night && isHwy -> s.copy(bikeNightHwy = (s.bikeNightHwy * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                        night -> s.copy(bikeNightCity = (s.bikeNightCity * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                        isHwy -> s.copy(bikeDayHwy = (s.bikeDayHwy * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                        else -> s.copy(bikeDayCity = (s.bikeDayCity * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                    }
                    else -> when {
                        night && isHwy -> s.copy(carNightHwy = (s.carNightHwy * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                        night -> s.copy(carNightCity = (s.carNightCity * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                        isHwy -> s.copy(carDayHwy = (s.carDayHwy * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                        else -> s.copy(carDayCity = (s.carDayCity * (1 - alpha) + ratio * alpha).coerceIn(0.65, 1.45))
                    }
                }
            }
            s = s.copy(stopRatio = newStopRatio, samplesCount = s.samplesCount + 1)
            if (s.samplesCount % 5 == 0) saveSnapshot(s) else _snapshot.value = s
        }

        val liveBlendMps = if (smoothedMovingSpeedMps >= 2.5) {
            val liveWeight = when {
                remainingDistanceMeters <= 3_000.0 -> 0.70
                remainingDistanceMeters <= 15_000.0 -> 0.55
                else -> 0.35
            }
            (smoothedMovingSpeedMps * liveWeight + safeBaseMps * (1.0 - liveWeight)).coerceIn(1.5, 38.0)
        } else {
            safeBaseMps
        }

        val ghatPenalty = if (recentClimbRateMPerKm >= 25.0) {
            (1.0 + ((recentClimbRateMPerKm - 20.0) / 180.0)).coerceIn(1.0, 1.38)
        } else 1.0

        return (remainingDistanceMeters / liveBlendMps * ghatPenalty).coerceAtLeast(15.0)
    }

    fun computeTurnWarnDistancesMeters(currentSpeedMps: Float, mode: String): Pair<Double, Double> {
        if (mode.equals("walk", ignoreCase = true)) return 100.0 to 30.0
        val spd = currentSpeedMps.toDouble().let { if (it > 1.0) it else 11.0 }.coerceIn(4.0, 36.0)
        return (spd * 24.0).coerceIn(180.0, 900.0) to (spd * 7.5).coerceIn(55.0, 260.0)
    }

    fun finishTripTelemetry(actualDurationSeconds: Double) {
        if (actualDurationSeconds < 90.0) return
        val s = _snapshot.value
        val errMin = if (tripPredictedSec > 60.0) abs(actualDurationSeconds - tripPredictedSec) / 60.0 else 0.0
        val newErr = if (s.completedTrips == 0) errMin else (s.avgEtaErrorMin * 0.75 + errMin * 0.25)
        saveSnapshot(
            s.copy(
                totalElevationGainM = s.totalElevationGainM + tripElevationGainM.roundToInt(),
                avgEtaErrorMin = newErr,
                completedTrips = s.completedTrips + 1
            )
        )
        tripElevationGainM = 0.0
        tripPredictedSec = 0.0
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
        val cur = _snapshot.value
        val remoteSamples = obj.optInt("samplesCount", 0)
        if (remoteSamples <= 0) return
        val w = (remoteSamples.toDouble() / (cur.samplesCount + remoteSamples).coerceAtLeast(1)).coerceIn(0.25, 0.75)
        fun blend(a: Double, key: String, lo: Double, hi: Double): Double {
            val b = obj.optDouble(key, a)
            return (a * (1.0 - w) + b * w).coerceIn(lo, hi)
        }
        saveSnapshot(
            cur.copy(
                carDayHwy = blend(cur.carDayHwy, "carDayHwy", 0.65, 1.45),
                carDayCity = blend(cur.carDayCity, "carDayCity", 0.65, 1.45),
                carNightHwy = blend(cur.carNightHwy, "carNightHwy", 0.65, 1.45),
                carNightCity = blend(cur.carNightCity, "carNightCity", 0.65, 1.45),
                bikeDayHwy = blend(cur.bikeDayHwy, "bikeDayHwy", 0.65, 1.45),
                bikeDayCity = blend(cur.bikeDayCity, "bikeDayCity", 0.65, 1.45),
                bikeNightHwy = blend(cur.bikeNightHwy, "bikeNightHwy", 0.65, 1.45),
                bikeNightCity = blend(cur.bikeNightCity, "bikeNightCity", 0.65, 1.45),
                stopRatio = blend(cur.stopRatio, "stopRatio", 0.02, 0.45),
                totalElevationGainM = maxOf(cur.totalElevationGainM, obj.optLong("totalElevationGainM", cur.totalElevationGainM)),
                completedTrips = maxOf(cur.completedTrips, obj.optInt("completedTrips", cur.completedTrips)),
                samplesCount = maxOf(cur.samplesCount, remoteSamples)
            )
        )
    }

    fun reset() {
        smoothedMovingSpeedMps = 0.0
        lastAltMeters = null
        recentClimbRateMPerKm = 0.0
        tripElevationGainM = 0.0
        saveSnapshot(WearDynamicsSnapshot())
    }
}
