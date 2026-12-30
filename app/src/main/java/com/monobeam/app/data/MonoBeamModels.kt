package com.monobeam.app.data

data class LatLon(val lat: Double, val lon: Double)

enum class MapTheme { DARK_MONO, LIGHT_MONO }

enum class VoiceMode(val label: String) {
    VOICE_AND_CHIMES("Voice and chimes"),
    CHIMES_ONLY("Chimes only"),
    MUTED("Muted")
}

enum class TravelMode(val label: String, val osrmProfile: String, val tomTomMode: String) {
    DRIVE("Drive", "driving", "car"),
    BIKE("Bike", "driving", "motorcycle"),
    WALK("Walk", "foot", "pedestrian")
}

data class SavedPlace(
    val id: String,
    val name: String,
    val subtitle: String,
    val lat: Double,
    val lon: Double
)

data class SearchResult(
    val name: String,
    val subtitle: String,
    val lat: Double,
    val lon: Double
)

data class RouteStep(
    val instruction: String,
    val roadName: String,
    val maneuverType: String,
    val modifier: String,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val location: LatLon,
    val lanes: String = ""
)

data class NavRoute(
    val points: List<LatLon>,
    val steps: List<RouteStep>,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Double,
    val sourceLabel: String,
    val trafficDelaySeconds: Int = 0,
    val routeTag: String = "Fastest",
    val badgeNote: String = ""
)

data class OfflinePack(
    val slug: String,
    val displayName: String,
    val country: String = "India",
    val continent: String = "Asia",
    val placesUrl: String? = null,
    val tilesUrl: String,
    val tilesSizeBytes: Long,
    val routingUrl: String?,
    val routingSizeBytes: Long,
    val extraSizeBytes: Long = 0L,
    val updatedAt: String,
    val downloaded: Boolean = false,
    val updateAvailable: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalDownloadBytes: Long = 0L,
    val statusNote: String = ""
)

data class NavUiState(
    val currentLocation: LatLon? = null,
    val headingDegrees: Float = 0f,
    val speedKmh: Int = 0,
    val gpsAccuracyMeters: Float = 0f,
    val altitudeMeters: Int? = null,
    val gpsReady: Boolean = false,
    val statusMessage: String = "Finding where you are — just a moment",
    val selectedPlace: SearchResult? = null,
    val travelMode: TravelMode = TravelMode.DRIVE,
    val route: NavRoute? = null,
    val calculatingRoute: Boolean = false,
    val navigating: Boolean = false,
    val arrived: Boolean = false,
    val currentStepIndex: Int = 0,
    val distanceToNextTurnMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val remainingSeconds: Double = 0.0,
    val outOfOfflineAreaWarning: String? = null,
    val oledPowerSavingActive: Boolean = false,
    val routeOptions: List<NavRoute> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val waypoints: List<SearchResult> = emptyList(),
    val nextTurnPreview: String = "",
    val activeLanes: String = "",
    val recommendedZoom: Double = 16.5
)
