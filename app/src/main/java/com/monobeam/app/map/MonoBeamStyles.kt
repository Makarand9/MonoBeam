package com.monobeam.app.map

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.monobeam.app.data.MapTheme
import java.io.File

object MonoBeamStyles {

    fun isDeviceOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun buildNormalStyleUri(
        context: Context,
        theme: MapTheme,
        offlinePmtilesFile: File?,
        tomTomApiKey: String = "",
        showLiveTraffic: Boolean = false,
        isOnline: Boolean = isDeviceOnline(context)
    ): String {
        val isDark = theme == MapTheme.DARK_MONO
        val bg = if (isDark) "#000000" else "#F7F7F5"
        val park = if (isDark) "#07090B" else "#EAEAE6"
        val water = if (isDark) "#0B0F14" else "#D8DEE4"
        val waterway = if (isDark) "#18212B" else "#B8C4D0"
        val rail = if (isDark) "#20242A" else "#B5BAC0"
        val roadMinor = if (isDark) "#2B3038" else "#CFCFCB"
        val roadSecondary = if (isDark) "#5A626D" else "#9A9FA6"
        val roadPrimary = if (isDark) "#C8CDD4" else "#2B2F36"
        val roadMotorway = if (isDark) "#FFFFFF" else "#000000"
        val casing = if (isDark) "#000000" else "#FFFFFF"
        val labelColor = if (isDark) "#E6E9EE" else "#141619"
        val mutedLabel = if (isDark) "#8A929E" else "#5D646E"
        val labelHalo = if (isDark) "#000000" else "#F7F7F5"
        val trafficSlow = if (isDark) "#C8922E" else "#B87A14"
        val trafficJam = if (isDark) "#FFB000" else "#D98200"

        val useOffline = !isOnline && offlinePmtilesFile != null && offlinePmtilesFile.exists()
        val vectorSource = if (useOffline) {
            "\"url\": \"pmtiles://file://${offlinePmtilesFile!!.absolutePath}\""
        } else {
            "\"url\": \"https://tiles.openfreemap.org/planet\""
        }

        val hasKey = isOnline && tomTomApiKey.isNotBlank()
        val hasTraffic = showLiveTraffic && hasKey

        // TomTom Free Vector Tiles (200K/mo) enrichment when online + key set (auto-falls back to OpenFreeMap / .pmtiles if quota exhausted)
        val tomTomVectorSources = if (hasKey) {
            """,
    "tomtom_vector": {
      "type": "vector",
      "tiles": [
        "https://api.tomtom.com/map/1/tile/basic/main/{z}/{x}/{y}.pbf?key=$tomTomApiKey"
      ],
      "minzoom": 10,
      "maxzoom": 18
    },
    "tomtom_poi_vec": {
      "type": "vector",
      "tiles": [
        "https://api.tomtom.com/map/1/tile/poi/main/{z}/{x}/{y}.pbf?key=$tomTomApiKey"
      ],
      "minzoom": 14,
      "maxzoom": 18
    }"""
        } else ""

        val trafficSourcesBlock = if (hasTraffic) {
            """,
    "tomtom_traffic": {
      "type": "vector",
      "tiles": [
        "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?key=$tomTomApiKey"
      ],
      "minzoom": 6,
      "maxzoom": 18
    },
    "tomtom_incidents": {
      "type": "vector",
      "tiles": [
        "https://api.tomtom.com/traffic/map/4/tile/incidents/{z}/{x}/{y}.pbf?key=$tomTomApiKey"
      ],
      "minzoom": 8,
      "maxzoom": 18
    }"""
        } else ""

        val trafficLayersBlock = if (hasTraffic) {
            """,
    {
      "id": "traffic-flow-amber",
      "type": "line",
      "source": "tomtom_traffic",
      "source-layer": "Traffic flow",
      "filter": ["<", ["get", "traffic_level"], 0.72],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": {
        "line-color": [
          "case",
          ["<", ["get", "traffic_level"], 0.42], "$trafficJam",
          "$trafficSlow"
        ],
        "line-width": ["interpolate", ["linear"], ["zoom"], 10, 2.0, 15, 4.2],
        "line-opacity": 0.90
      }
    },
    {
      "id": "traffic-road-closures",
      "type": "symbol",
      "source": "tomtom_incidents",
      "source-layer": "Traffic incident",
      "filter": ["==", ["get", "icon_category"], 8],
      "minzoom": 10,
      "layout": {
        "icon-image": "mb-road-closed",
        "icon-size": 0.72,
        "icon-allow-overlap": true,
        "text-field": "Road closed",
        "text-font": ["Noto Sans Regular"],
        "text-size": 10,
        "text-anchor": "top",
        "text-offset": [0, 0.8],
        "text-optional": true
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.4 }
    },
    {
      "id": "traffic-incidents-icons",
      "type": "symbol",
      "source": "tomtom_incidents",
      "source-layer": "Traffic incident",
      "filter": ["!=", ["get", "icon_category"], 8],
      "minzoom": 11,
      "layout": {
        "icon-image": "mb-traffic-incident",
        "icon-size": 0.60,
        "icon-allow-overlap": true
      }
    }"""
        } else ""

        // TomTom commercial 2D street labels & minimal monochrome POIs (fills small-town Indian gaps, ZERO 3D!)
        val tomTomVectorLayers = if (hasKey) {
            """,
    {
      "id": "tomtom-street-labels",
      "type": "symbol",
      "source": "tomtom_vector",
      "source-layer": "Street",
      "minzoom": 13,
      "layout": {
        "symbol-placement": "line",
        "text-field": ["coalesce", ["get", "name"], ["get", "road_number"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 13, 10, 16, 12]
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.2 }
    },
    {
      "id": "tomtom-poi-labels",
      "type": "symbol",
      "source": "tomtom_poi_vec",
      "source-layer": "Point of Interest",
      "minzoom": 15,
      "layout": {
        "icon-image": "mb-poi-generic",
        "icon-size": 0.50,
        "icon-anchor": "bottom",
        "text-field": ["get", "name"],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11,
        "text-anchor": "top",
        "text-offset": [0, 0.25],
        "text-optional": true
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.3 }
    }"""
        } else ""

        val json = """
{
  "version": 8,
  "name": "MonoBeam-${theme.name}",
  "sources": {
    "openmaptiles": {
      "type": "vector",
      $vectorSource
    }$tomTomVectorSources$trafficSourcesBlock
  },
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "$bg" } },
    { "id": "landuse-park", "type": "fill", "source": "openmaptiles", "source-layer": "park", "paint": { "fill-color": "$park" } },
    { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water", "paint": { "fill-color": "$water" } },
    {
      "id": "waterway-rivers",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "waterway",
      "minzoom": 11,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$waterway", "line-width": ["interpolate", ["linear"], ["zoom"], 11, 0.9, 15, 2.4] }
    },
    {
      "id": "road-rail",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["==", "class", "rail"],
      "minzoom": 12,
      "paint": { "line-color": "$rail", "line-width": 1.0, "line-dasharray": [4, 4] }
    },
    {
      "id": "road-minor",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "minor", "service", "track", "path"],
      "minzoom": 12,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadMinor", "line-width": ["interpolate", ["linear"], ["zoom"], 12, 0.8, 16, 3.0] }
    },
    {
      "id": "road-secondary",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "secondary", "tertiary"],
      "minzoom": 9,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadSecondary", "line-width": ["interpolate", ["linear"], ["zoom"], 9, 1.0, 15, 4.5] }
    },
    {
      "id": "road-major-casing",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "motorway", "trunk", "primary"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$casing", "line-width": ["interpolate", ["linear"], ["zoom"], 6, 2.5, 15, 8.5] }
    },
    {
      "id": "road-primary",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "primary", "trunk"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadPrimary", "line-width": ["interpolate", ["linear"], ["zoom"], 7, 1.2, 15, 5.5] }
    },
    {
      "id": "road-motorway",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["==", "class", "motorway"],
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadMotorway", "line-width": ["interpolate", ["linear"], ["zoom"], 6, 1.6, 15, 6.8] }
    }$trafficLayersBlock,
    {
      "id": "water-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "water_name",
      "minzoom": 12,
      "layout": {
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11
      },
      "paint": { "text-color": "$mutedLabel", "text-halo-color": "$labelHalo", "text-halo-width": 1.2 }
    },
    {
      "id": "road-shields",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "transportation_name",
      "filter": ["all", ["has", "ref"], ["in", "class", "motorway", "trunk", "primary"]],
      "minzoom": 8,
      "layout": {
        "symbol-placement": "line",
        "text-field": ["get", "ref"],
        "text-font": ["Noto Sans Regular"],
        "text-size": 10,
        "text-padding": 14
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 2.0 }
    },
    {
      "id": "road-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "transportation_name",
      "minzoom": 12,
      "layout": {
        "symbol-placement": "line",
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 12, 10, 16, 12]
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.2 }
    },
    {
      "id": "poi-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "poi",
      "minzoom": 15,
      "layout": {
        "icon-image": [
          "match", ["get", "class"],
          ["restaurant", "fast_food", "food"], "mb-poi-food",
          ["cafe", "coffee_shop"], "mb-poi-cafe",
          ["fuel"], "mb-poi-fuel",
          ["hospital", "clinic", "pharmacy", "doctors"], "mb-poi-health",
          ["railway", "station", "bus", "subway", "tram"], "mb-poi-transit",
          ["parking"], "mb-poi-parking",
          ["shop", "supermarket", "mall", "grocery"], "mb-poi-shop",
          ["lodging", "hotel", "hostel"], "mb-poi-lodging",
          "mb-poi-generic"
        ],
        "icon-size": 0.55,
        "icon-anchor": "bottom",
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11,
        "text-anchor": "top",
        "text-offset": [0, 0.28],
        "text-optional": true
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.3 }
    }$tomTomVectorLayers,
    {
      "id": "place-labels-major",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "place",
      "filter": ["in", "class", "city", "town"],
      "minzoom": 4,
      "layout": {
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 4, 10, 12, 15]
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.5 }
    },
    {
      "id": "place-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "place",
      "filter": ["in", "class", "village", "suburb", "neighbourhood", "hamlet"],
      "minzoom": 12,
      "layout": {
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 12, 11, 15, 13]
      },
      "paint": { "text-color": "$mutedLabel", "text-halo-color": "$labelHalo", "text-halo-width": 1.4 }
    }
  ]
}
        """.trimIndent()
        val modeTag = if (useOffline) "offline" else "online"
        val trTag = if (hasTraffic) "tr" else "notr"
        val ttTag = if (hasKey) "tt" else "nott"
        val file = File(context.cacheDir, "monobeam_style_${theme.name.lowercase()}_${modeTag}_${trTag}_${ttTag}.json")
        file.writeText(json)
        return file.toURI().toString()
    }

    fun buildOledStyleUri(
        context: Context,
        offlinePmtilesFile: File?,
        isOnline: Boolean = isDeviceOnline(context)
    ): String {
        val useOffline = !isOnline && offlinePmtilesFile != null && offlinePmtilesFile.exists()
        val vectorSource = if (useOffline) {
            "\"url\": \"pmtiles://file://${offlinePmtilesFile!!.absolutePath}\""
        } else {
            "\"url\": \"https://tiles.openfreemap.org/planet\""
        }
        val json = """
{
  "version": 8,
  "name": "MonoBeam-OLED",
  "sources": {
    "openmaptiles": {
      "type": "vector",
      $vectorSource
    }
  },
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "#000000" } },
    {
      "id": "oled-roads-minor",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "minor", "tertiary", "secondary"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "#2B2B2B", "line-width": 1.6 }
    },
    {
      "id": "oled-roads-major",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "primary", "trunk", "motorway"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "#4E4E4E", "line-width": 2.6 }
    }
  ]
}
        """.trimIndent()
        val modeTag = if (useOffline) "offline" else "online"
        val f = File(context.cacheDir, "monobeam_style_oled_${modeTag}.json")
        f.writeText(json)
        return "file://${f.absolutePath}"
    }
}
