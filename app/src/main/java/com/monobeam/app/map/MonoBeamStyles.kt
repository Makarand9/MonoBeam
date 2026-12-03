package com.monobeam.app.map

import android.content.Context
import com.monobeam.app.data.MapTheme
import java.io.File

object MonoBeamStyles {

    fun buildNormalStyleUri(
        context: Context,
        theme: MapTheme,
        offlinePmtilesFile: File?,
        tomTomApiKey: String,
        showLiveTraffic: Boolean
    ): String {
        val isDark = theme == MapTheme.DARK_MONO
        val bg = if (isDark) "#111316" else "#F4F4F2"
        val water = if (isDark) "#090B0D" else "#DCDCD8"
        val park = if (isDark) "#171A1E" else "#EAEAE6"
        val building = if (isDark) "#1B1F24" else "#E3E3DF"
        val roadMinor = if (isDark) "#2B3038" else "#CFCFCB"
        val roadSecondary = if (isDark) "#5A626D" else "#9A9FA6"
        val roadPrimary = if (isDark) "#C8CDD4" else "#2B2F36"
        val motorway = if (isDark) "#FFFFFF" else "#111316"
        val labelColor = if (isDark) "#D0D4DA" else "#202328"
        val labelHalo = if (isDark) "#111316" else "#F4F4F2"
        val trafficSlow = if (isDark) "#C8922E" else "#B87A14"
        val trafficJam = if (isDark) "#FFB000" else "#D98200"

        val vectorSource = if (offlinePmtilesFile != null && offlinePmtilesFile.exists()) {
            "\"url\": \"pmtiles://file://${offlinePmtilesFile.absolutePath}\""
        } else {
            "\"url\": \"https://tiles.openfreemap.org/planet\""
        }

        val trafficSourceBlock = if (showLiveTraffic && tomTomApiKey.isNotBlank()) {
            """,
    "tomtom_traffic": {
      "type": "vector",
      "tiles": [
        "https://api.tomtom.com/traffic/map/4/tile/flow/relative/{z}/{x}/{y}.pbf?key=$tomTomApiKey"
      ],
      "minzoom": 6,
      "maxzoom": 18
    }"""
        } else ""

        val trafficLayerBlock = if (showLiveTraffic && tomTomApiKey.isNotBlank()) {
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
    }$trafficSourceBlock
  },
  "glyphs": "https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
  "layers": [
    { "id": "background", "type": "background", "paint": { "background-color": "$bg" } },
    { "id": "landuse-park", "type": "fill", "source": "openmaptiles", "source-layer": "park", "paint": { "fill-color": "$park" } },
    { "id": "water", "type": "fill", "source": "openmaptiles", "source-layer": "water", "paint": { "fill-color": "$water" } },
    { "id": "building", "type": "fill", "source": "openmaptiles", "source-layer": "building", "minzoom": 13, "paint": { "fill-color": "$building", "fill-opacity": 0.85 } },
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
    }$trafficLayerBlock,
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
        val f = File(context.cacheDir, "monobeam_style_${theme.name.lowercase()}.json")
        f.writeText(json)
        return "file://${f.absolutePath}"
    }

    fun buildOledStyleUri(context: Context, offlinePmtilesFile: File?): String {
        val vectorSource = if (offlinePmtilesFile != null && offlinePmtilesFile.exists()) {
            "\"url\": \"pmtiles://file://${offlinePmtilesFile.absolutePath}\""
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
      "paint": { "line-color": "#1E1E1E", "line-width": 1.6 }
    },
    {
      "id": "oled-roads-major",
      "type": "line",
      "source": "openmaptiles",
      "source-layer": "transportation",
      "filter": ["in", "class", "primary", "trunk", "motorway"],
      "layout": { "line-join": "round", "line-cap": "round" },
      "paint": { "line-color": "#383838", "line-width": 2.6 }
    }
  ]
}
        """.trimIndent()
        val f = File(context.cacheDir, "monobeam_style_oled.json")
        f.writeText(json)
        return "file://${f.absolutePath}"
    }
}
