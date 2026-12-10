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
        isOnline: Boolean = isDeviceOnline(context),
        tomTomQuotaOk: Boolean = true,
        topoEnabled: Boolean = false,
        offlineDemFile: File? = null,
        languageCode: String = "en"
    ): String {
        val langBase = languageCode.trim().lowercase().substringBefore("-").ifBlank { "en" }
        val langKey = "name:$langBase"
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

        // Strict 3-tier waterfall:
        // Tier 1 (Online + TomTom key + quota healthy) -> TomTom Vector Tiles (ALL road classes + POIs + traffic + closures) over complete monochrome road/water base (0 missing village roads, 0 3D!)
        // Tier 2 (No key OR TomTom quota exhausted 403/429) -> Pure OpenFreeMap online
        // Tier 3 (Offline) -> Downloaded .pmtiles
        val useTomTomPrimary = isOnline && tomTomApiKey.isNotBlank() && tomTomQuotaOk
        val hasTraffic = showLiveTraffic && useTomTomPrimary

        val tomTomVectorSources = if (useTomTomPrimary) {
            """,
    "tomtom_vector": {
      "type": "vector",
      "tiles": [
        "https://api.tomtom.com/map/1/tile/basic/main/{z}/{x}/{y}.pbf?key=$tomTomApiKey"
      ],
      "minzoom": 0,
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

        // TomTom commercial roads (all small & major classes), street labels & minimal monochrome POIs (ZERO 3D!)
        val tomTomEnrichLayers = if (useTomTomPrimary) {
            """,
    {
      "id": "tt-road-minor-local",
      "type": "line",
      "source": "tomtom_vector",
      "source-layer": "Minor local road",
      "minzoom": 12,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadMinor", "line-width": ["interpolate", ["linear"], ["zoom"], 12, 0.9, 16, 3.0] }
    },
    {
      "id": "tt-road-local",
      "type": "line",
      "source": "tomtom_vector",
      "source-layer": "Local road",
      "minzoom": 11,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadMinor", "line-width": ["interpolate", ["linear"], ["zoom"], 11, 1.0, 16, 3.2] }
    },
    {
      "id": "tt-road-connecting",
      "type": "line",
      "source": "tomtom_vector",
      "source-layer": "Connecting road",
      "minzoom": 10,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadSecondary", "line-width": ["interpolate", ["linear"], ["zoom"], 10, 1.0, 15, 3.8] }
    },
    {
      "id": "tt-road-secondary",
      "type": "line",
      "source": "tomtom_vector",
      "source-layer": "Secondary road",
      "minzoom": 9,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadSecondary", "line-width": ["interpolate", ["linear"], ["zoom"], 9, 1.1, 15, 4.4] }
    },
    {
      "id": "tt-road-major",
      "type": "line",
      "source": "tomtom_vector",
      "source-layer": "Major road",
      "minzoom": 7,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadPrimary", "line-width": ["interpolate", ["linear"], ["zoom"], 7, 1.3, 15, 5.4] }
    },
    {
      "id": "tt-road-motorway",
      "type": "line",
      "source": "tomtom_vector",
      "source-layer": "Motorway",
      "minzoom": 5,
      "layout": { "line-cap": "round", "line-join": "round" },
      "paint": { "line-color": "$roadMotorway", "line-width": ["interpolate", ["linear"], ["zoom"], 5, 1.5, 15, 6.6] }
    },
    {
      "id": "tt-street-labels",
      "type": "symbol",
      "source": "tomtom_vector",
      "source-layer": "Local road",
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
        "icon-size": 0.48,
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

        val mountainPeakLayer = if (topoEnabled) """,
    {
      "id": "monobeam-mountain-peaks",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "mountain_peak",
      "minzoom": 8,
      "layout": {
        "text-field": [
          "case",
          ["has", "ele"],
          [
            "concat",
            "▲ ",
            ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"], ""],
            ["case", ["any", ["has", "name:en"], ["has", "name"]], "\n", ""],
            ["to-string", ["round", ["get", "ele"]]],
            " m"
          ],
          ["concat", "▲ ", ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"], ""]]
        ],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 8, 9.5, 13, 12],
        "text-optional": true
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.5 }
    }""" else ""

        val demSourceProp = if (offlineDemFile != null && offlineDemFile.exists()) {
            "\"url\": \"pmtiles://file://${offlineDemFile.absolutePath}\""
        } else {
            "\"tiles\": [\"https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png\"]"
        }
        val demSourceBlock = if (topoEnabled) {
            ",\n    \"monobeam-dem\": {\n      \"type\": \"raster-dem\",\n      $demSourceProp,\n      \"tileSize\": 256,\n      \"encoding\": \"terrarium\",\n      \"maxzoom\": 13\n    }"
        } else ""

        val json = """
{
  "version": 8,
  "name": "MonoBeam-${theme.name}",
  "sources": {
    "openmaptiles": {
      "type": "vector",
      $vectorSource
    }$tomTomVectorSources$trafficSourcesBlock$demSourceBlock
  },
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "$bg" } },${if (topoEnabled) {
        val sh = if (theme == MapTheme.DARK_MONO) "#000000" else "#7C7C7C"
        val hi = if (theme == MapTheme.DARK_MONO) "#666666" else "#FFFFFF"
        val ac = if (theme == MapTheme.DARK_MONO) "#2A2A2A" else "#BDBDBD"
        val ex = if (theme == MapTheme.DARK_MONO) "0.72" else "0.62"
        """
    {
      "id": "monobeam-hillshade",
      "type": "hillshade",
      "source": "monobeam-dem",
      "paint": {
        "hillshade-shadow-color": "$sh",
        "hillshade-highlight-color": "$hi",
        "hillshade-accent-color": "$ac",
        "hillshade-exaggeration": $ex
      }
    },"""
    } else ""}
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
      "paint": { "line-color": "$roadMinor", "line-width": ["interpolate", ["linear"], ["zoom"], 12, 0.9, 16, 3.0] }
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
    }$tomTomEnrichLayers$trafficLayersBlock,
    {
      "id": "water-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "water_name",
      "minzoom": 12,
      "layout": {
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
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
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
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
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11,
        "text-anchor": "top",
        "text-offset": [0, 0.28],
        "text-optional": true
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.3 }
    },
    {
      "id": "place-labels-major",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "place",
      "filter": ["in", "class", "city", "town"],
      "minzoom": 4,
      "layout": {
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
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
        "text-field": ["coalesce", ["get", "$langKey"], ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 12, 11, 15, 13]
      },
      "paint": { "text-color": "$mutedLabel", "text-halo-color": "$labelHalo", "text-halo-width": 1.4 }
    }$mountainPeakLayer
  ]
}
        """.trimIndent()
        val modeTag = if (useOffline) "offline" else "online"
        val trTag = if (hasTraffic) "tr" else "notr"
        val ttTag = if (useTomTomPrimary) "tt" else "ofm"
        val topoTag = if (topoEnabled) "topo" else "flat"
        val file = File(context.cacheDir, "monobeam_style_${theme.name.lowercase()}_${modeTag}_${trTag}_${ttTag}_${topoTag}.json")
        file.writeText(json)
        return "file://${file.absolutePath}"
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
