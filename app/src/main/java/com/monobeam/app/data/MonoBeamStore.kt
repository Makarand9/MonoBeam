package com.monobeam.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class MonoBeamStore(context: Context) {
    private val prefs = context.getSharedPreferences("monobeam_prefs", Context.MODE_PRIVATE)

    private val _mapTheme = MutableStateFlow(
        runCatching { MapTheme.valueOf(prefs.getString("map_theme", MapTheme.DARK_MONO.name)!!) }
            .getOrDefault(MapTheme.DARK_MONO)
    )
    val mapTheme: StateFlow<MapTheme> = _mapTheme.asStateFlow()

    private val _voiceMode = MutableStateFlow(
        runCatching { VoiceMode.valueOf(prefs.getString("voice_mode", VoiceMode.VOICE_AND_CHIMES.name)!!) }
            .getOrDefault(VoiceMode.VOICE_AND_CHIMES)
    )
    val voiceMode: StateFlow<VoiceMode> = _voiceMode.asStateFlow()

    private val _tomTomApiKey = MutableStateFlow(prefs.getString("tomtom_api_key", "") ?: "")
    val tomTomApiKey: StateFlow<String> = _tomTomApiKey.asStateFlow()

    private val _keepScreenOnMode = MutableStateFlow(prefs.getInt("keep_screen_on_mode", 0))
    val keepScreenOnMode: StateFlow<Int> = _keepScreenOnMode.asStateFlow()

    fun setKeepScreenOnMode(mode: Int) {
        val m = mode.coerceIn(0, 2)
        prefs.edit().putInt("keep_screen_on_mode", m).apply()
        _keepScreenOnMode.value = m
    }

    private val _appLanguage = MutableStateFlow(prefs.getString("app_language", "en") ?: "en")
    val appLanguage: StateFlow<String> = _appLanguage.asStateFlow()

    fun setAppLanguage(code: String) {
        val clean = code.trim().lowercase().ifBlank { "en" }
        prefs.edit().putString("app_language", clean).apply()
        _appLanguage.value = clean
    }

    private val _syncRoomCode = MutableStateFlow(prefs.getString("sync_room_code", "") ?: "")
    val syncRoomCode: StateFlow<String> = _syncRoomCode.asStateFlow()

    private val _liveTrafficEnabled = MutableStateFlow(prefs.getBoolean("live_traffic_enabled", false))
    val liveTrafficEnabled: StateFlow<Boolean> = _liveTrafficEnabled.asStateFlow()

    private val _autoUpdateWifiOnly = MutableStateFlow(prefs.getBoolean("auto_update_wifi", true))
    val autoUpdateWifiOnly: StateFlow<Boolean> = _autoUpdateWifiOnly.asStateFlow()

    private val _useImperial = MutableStateFlow(prefs.getBoolean("use_imperial", false))
    val useImperial: StateFlow<Boolean> = _useImperial.asStateFlow()

    private val _speedWarningEnabled = MutableStateFlow(prefs.getBoolean("speed_warning_enabled", true))
    val speedWarningEnabled: StateFlow<Boolean> = _speedWarningEnabled.asStateFlow()

    private val _speedLimitKmh = MutableStateFlow(prefs.getInt("speed_limit_kmh", 80))
    val speedLimitKmh: StateFlow<Int> = _speedLimitKmh.asStateFlow()

    private val _watchVoiceWhenLocked = MutableStateFlow(prefs.getBoolean("watch_voice_when_locked", true))
    val watchVoiceWhenLocked: StateFlow<Boolean> = _watchVoiceWhenLocked.asStateFlow()

    private val _savedPlaces = MutableStateFlow(loadSavedPlaces())
    val savedPlaces: StateFlow<List<SavedPlace>> = _savedPlaces.asStateFlow()

    private val _recentSearches = MutableStateFlow(loadRecentSearches())
    val recentSearches: StateFlow<List<SearchResult>> = _recentSearches.asStateFlow()

    fun toggleMapTheme() {
        val next = if (_mapTheme.value == MapTheme.DARK_MONO) MapTheme.LIGHT_MONO else MapTheme.DARK_MONO
        _mapTheme.value = next
        prefs.edit().putString("map_theme", next.name).apply()
    }

    fun setVoiceMode(mode: VoiceMode) {
        _voiceMode.value = mode
        prefs.edit().putString("voice_mode", mode.name).apply()
    }

    fun setTomTomApiKey(key: String) {
        val trimmed = key.trim()
        _tomTomApiKey.value = trimmed
        prefs.edit().putString("tomtom_api_key", trimmed).apply()
        if (trimmed.isEmpty()) setLiveTrafficEnabled(false)
    }

    fun setLiveTrafficEnabled(enabled: Boolean) {
        val actual = enabled && _tomTomApiKey.value.isNotBlank()
        _liveTrafficEnabled.value = actual
        prefs.edit().putBoolean("live_traffic_enabled", actual).apply()
    }

    fun setUseImperial(imperial: Boolean) {
        _useImperial.value = imperial
        prefs.edit().putBoolean("use_imperial", imperial).apply()
    }

    fun setSpeedWarningEnabled(enabled: Boolean) {
        _speedWarningEnabled.value = enabled
        prefs.edit().putBoolean("speed_warning_enabled", enabled).apply()
    }

    fun setSpeedLimitKmh(limitKmh: Int) {
        val clamped = limitKmh.coerceIn(30, 140)
        _speedLimitKmh.value = clamped
        prefs.edit().putInt("speed_limit_kmh", clamped).apply()
    }

    fun setAutoUpdateWifiOnly(enabled: Boolean) {
        _autoUpdateWifiOnly.value = enabled
        prefs.edit().putBoolean("auto_update_wifi", enabled).apply()
    }

    fun savePlace(place: SavedPlace) {
        val updated = (_savedPlaces.value.filterNot { it.id == place.id } + place)
        _savedPlaces.value = updated
        persistSavedPlaces(updated)
    }

    fun removePlace(id: String) {
        val updated = _savedPlaces.value.filterNot { it.id == id }
        _savedPlaces.value = updated
        persistSavedPlaces(updated)
    }

    fun getPackUpdatedAt(slug: String): String? = prefs.getString("pack_date_$slug", null)

    fun setPackUpdatedAt(slug: String, updatedAt: String?) {
        val e = prefs.edit()
        if (updatedAt == null) e.remove("pack_date_$slug") else e.putString("pack_date_$slug", updatedAt)
        e.apply()
    }

    private fun loadSavedPlaces(): List<SavedPlace> {
        val raw = prefs.getString("saved_places_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SavedPlace(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    subtitle = o.optString("subtitle", ""),
                    lat = o.getDouble("lat"),
                    lon = o.getDouble("lon")
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSavedPlaces(list: List<SavedPlace>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("subtitle", p.subtitle)
                put("lat", p.lat)
                put("lon", p.lon)
            })
        }
        prefs.edit().putString("saved_places_json", arr.toString()).apply()
    }

    fun addRecentSearch(place: SearchResult) {
        if (place.name.isBlank()) return
        val filtered = _recentSearches.value.filterNot {
            it.name.equals(place.name, ignoreCase = true)
        }
        val updated = (listOf(place) + filtered).take(15)
        _recentSearches.value = updated
        saveRecentSearches(updated)
    }

    fun removeRecentSearch(place: SearchResult) {
        val updated = _recentSearches.value.filterNot {
            it.name == place.name && it.lat == place.lat && it.lon == place.lon
        }
        _recentSearches.value = updated
        saveRecentSearches(updated)
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        prefs.edit().remove("recent_searches_json").apply()
    }

    private fun loadRecentSearches(): List<SearchResult> {
        val raw = prefs.getString("recent_searches_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SearchResult(
                    name = o.optString("name", ""),
                    subtitle = o.optString("subtitle", ""),
                    lat = o.optDouble("lat", 0.0),
                    lon = o.optDouble("lon", 0.0)
                )
            }.filter { it.name.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun saveRecentSearches(list: List<SearchResult>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("name", r.name)
                put("subtitle", r.subtitle)
                put("lat", r.lat)
                put("lon", r.lon)
            })
        }
        prefs.edit().putString("recent_searches_json", arr.toString()).apply()
    }

    fun setWatchVoiceWhenLocked(enabled: Boolean) {
        _watchVoiceWhenLocked.value = enabled
        prefs.edit().putBoolean("watch_voice_when_locked", enabled).apply()
    }

    private val _homePlace = MutableStateFlow(loadSinglePlace("home_place"))
    val homePlace: StateFlow<SavedPlace?> = _homePlace.asStateFlow()

    private val _workPlace = MutableStateFlow(loadSinglePlace("work_place"))
    val workPlace: StateFlow<SavedPlace?> = _workPlace.asStateFlow()

    fun setSyncRoomCode(code: String) {
        val cleaned = code.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
        prefs.edit().putString("sync_room_code", cleaned).apply()
        _syncRoomCode.value = cleaned
    }

    fun setHomePlace(place: SavedPlace?) {
        _homePlace.value = place
        saveSinglePlace("home_place", place)
    }

    fun setWorkPlace(place: SavedPlace?) {
        _workPlace.value = place
        saveSinglePlace("work_place", place)
    }

    private fun loadSinglePlace(key: String): SavedPlace? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching {
            val o = org.json.JSONObject(raw)
            SavedPlace(
                id = o.optString("id", key),
                name = o.optString("name", if (key == "home_place") "Home" else "Work"),
                subtitle = o.optString("subtitle", ""),
                lat = o.getDouble("lat"),
                lon = o.getDouble("lon")
            )
        }.getOrNull()
    }

    private fun saveSinglePlace(key: String, place: SavedPlace?) {
        if (place == null) {
            prefs.edit().remove(key).apply()
            return
        }
        val o = org.json.JSONObject().apply {
            put("id", place.id)
            put("name", place.name)
            put("subtitle", place.subtitle)
            put("lat", place.lat)
            put("lon", place.lon)
        }
        prefs.edit().putString(key, o.toString()).apply()
    }

}
