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
        tomTomApiKey: String,
        showLiveTraffic: Boolean,
        isOnline: Boolean = isDeviceOnline(context)
    ): String {
        val isDark = theme == MapTheme.DARK_MONO
        val bg = if (isDark) "#111316" else "#F4F4F2"
        val water = if (isDark) "#090B0D" else "#DCDCD8"
        val park = if (isDark) "#171A1E" else "#EAEAE6"
        val building = if (isDark) "#1E2228" else "#E2E2DE"
        val roadMinor = if (isDark) "#2B3038" else "#CFCFCB"
        val roadSecondary = if (isDark) "#5A626D" else "#9A9FA6"
        val roadPrimary = if (isDark) "#C8CDD4" else "#2B2F36"
        val motorway = if (isDark) "#FFFFFF" else "#111316"
        val railColor = if (isDark) "#464C56" else "#8A9098"
        val labelColor = if (isDark) "#D8DCE2" else "#202328"
        val mutedLabel = if (isDark) "#8D95A0" else "#5D646E"
        val labelHalo = if (isDark) "#111316" else "#F4F4F2"
        val trafficSlow = if (isDark) "#C8922E" else "#B87A14"
        val trafficJam = if (isDark) "#FFB000" else "#D98200"

        // Always prefer live global online maps when connected; automatically fall back to downloaded PMTiles when offline
        val useOffline = !isOnline && offlinePmtilesFile != null && offlinePmtilesFile.exists()
        val vectorSource = if (useOffline) {
            "\"url\": \"pmtiles://file://${offlinePmtilesFile!!.absolutePath}\""
        } else {
            "\"url\": \"https://tiles.openfreemap.org/planet\""
        }

        val hasTraffic = showLiveTraffic && tomTomApiKey.isNotBlank()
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
      "layout": { "line-join": "round", "line-cap": "round" },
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
      "id": "traffic-incidents-icons",
      "type": "symbol",
      "source": "tomtom_incidents",
      "source-layer": "Traffic incident",
      "minzoom": 10,
      "layout": {
        "icon-image": "mb-traffic-incident",
        "icon-size": 0.65,
        "icon-allow-overlap": true
      }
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
    }$trafficSourcesBlock
  },
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "$bg" } },
    { "id": "landuse-park", "type": "fill", "source": "openmaptiles", "source-layer": "park", "paint": { "fill-color": "$park" } },
    { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water", "paint": { "fill-color": "$water" } },
    {
      "id": "building-3d",
      "type": "fill-extrusion",
      "source": "openmaptiles",
      "source-layer": "building",
      "minzoom": 14,
      "paint": {
        "fill-extrusion-color": "$building",
        "fill-extrusion-height": ["coalesce", ["get", "render_height"], 8],
        "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0],
        "fill-extrusion-opacity": 0.78
      }
    },
    {
      "id": "road-rail",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "rail", "transit"],
      "paint": {
        "line-color": "$railColor",
        "line-width": ["interpolate", ["linear"], ["zoom"], 10, 1.0, 16, 2.5],
        "line-dasharray": [4, 3]
      }
    },
    {
      "id": "road-minor",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "minor", "service", "path", "track"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "$roadMinor", "line-width": ["interpolate", ["linear"], ["zoom"], 12, 0.8, 16, 3.0] }
    },
    {
      "id": "road-secondary",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "secondary", "tertiary"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "$roadSecondary", "line-width": ["interpolate", ["linear"], ["zoom"], 9, 1.0, 15, 4.5] }
    },
    {
      "id": "road-major-casing",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "primary", "trunk", "motorway"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "${if (isDark) "#040507" else "#C2C6CC"}", "line-width": ["interpolate", ["linear"], ["zoom"], 6, 2.8, 15, 9.0] }
    },
    {
      "id": "road-primary",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "primary", "trunk"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "$roadPrimary", "line-width": ["interpolate", ["linear"], ["zoom"], 7, 1.2, 15, 5.5] }
    },
    {
      "id": "road-motorway",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["==", "class", "motorway"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "$motorway", "line-width": ["interpolate", ["linear"], ["zoom"], 6, 1.5, 15, 6.5] }
    }$trafficLayersBlock,
    {
      "id": "water-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "water_name",
      "layout": {
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11
      },
      "paint": { "text-color": "$mutedLabel", "text-halo-color": "$labelHalo", "text-halo-width": 1.2 }
    },
    {
      "id": "housenumber-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "housenumber",
      "minzoom": 17,
      "layout": {
        "text-field": ["get", "housenumber"],
        "text-font": ["Noto Sans Regular"],
        "text-size": 10
      },
      "paint": { "text-color": "$mutedLabel", "text-halo-color": "$labelHalo", "text-halo-width": 1.0 }
    },
    {
      "id": "road-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "transportation_name",
      "minzoom": 13,
      "layout": {
        "symbol-placement": "line",
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.2 }
    },
    {
      "id": "poi-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "poi",
      "minzoom": 14,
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
        "icon-size": 0.65,
        "icon-anchor": "bottom",
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": 11,
        "text-anchor": "top",
        "text-offset": [0, 0.3],
        "text-optional": true
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.3 }
    },
    {
      "id": "place-labels",
      "type": "symbol",
      "source": "openmaptiles",
      "source-layer": "place",
      "layout": {
        "text-field": ["coalesce", ["get", "name:en"], ["get", "name"]],
        "text-font": ["Noto Sans Regular"],
        "text-size": ["interpolate", ["linear"], ["zoom"], 5, 11, 12, 15]
      },
      "paint": { "text-color": "$labelColor", "text-halo-color": "$labelHalo", "text-halo-width": 1.5 }
    }
  ]
}
        """.trimIndent()
        val modeTag = if (useOffline) "offline" else "online"
        val trTag = if (hasTraffic) "tr" else "notr"
        val f = File(context.cacheDir, "monobeam_style_${theme.name.lowercase()}_${modeTag}_${trTag}.json")
        f.writeText(json)
        return "file://${f.absolutePath}"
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
