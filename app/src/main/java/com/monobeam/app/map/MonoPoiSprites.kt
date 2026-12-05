package com.monobeam.app.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.monobeam.app.data.MapTheme
import org.maplibre.android.maps.Style

object MonoPoiSprites {

    fun registerAll(style: Style, theme: MapTheme) {
        val isDark = theme == MapTheme.DARK_MONO
        val bgColor = if (isDark) Color.parseColor("#1D2127") else Color.parseColor("#FFFFFF")
        val fgColor = if (isDark) Color.parseColor("#E8ECEF") else Color.parseColor("#141619")
        val ringColor = if (isDark) Color.parseColor("#5C6470") else Color.parseColor("#A0A6AF")

        val glyphs = mapOf(
            "mb-poi-food" to "F",
            "mb-poi-cafe" to "C",
            "mb-poi-fuel" to "G",
            "mb-poi-health" to "+",
            "mb-poi-transit" to "T",
            "mb-poi-parking" to "P",
            "mb-poi-shop" to "S",
            "mb-poi-lodging" to "H",
            "mb-poi-generic" to "•",
            "mb-traffic-incident" to "!",
            "mb-road-closed" to "✕"
        )

        glyphs.forEach { (id, symbol) ->
            val useBg = if (id == "mb-traffic-incident") Color.parseColor("#FFB000") else bgColor
            val useFg = if (id == "mb-traffic-incident") Color.BLACK else fgColor
            val useRing = if (id == "mb-traffic-incident") Color.BLACK else ringColor
            style.addImage(id, createBadgeBitmap(symbol, useBg, useFg, useRing))
        }
    }

    private fun createBadgeBitmap(symbol: String, bg: Int, fg: Int, ring: Int): Bitmap {
        val size = 44
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val cx = size / 2f
        val cy = size / 2f
        val r = size / 2f - 3f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bg
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ring
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fg
            textSize = 22f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

        canvas.drawCircle(cx, cy, r, fillPaint)
        canvas.drawCircle(cx, cy, r, strokePaint)
        val yOff = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(symbol, cx, yOff, textPaint)
        return bmp
    }
}
