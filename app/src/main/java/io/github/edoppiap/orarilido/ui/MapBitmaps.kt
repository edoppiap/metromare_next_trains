package io.github.edoppiap.orarilido.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.ui.unit.Density
import kotlin.math.ceil

/*
 * Immagini disegnate a mano per la mappa nuova (MapLibre): le etichette
 * ("🚶 5 min", "→ Ostia", il nome di un punto toccato...) e il cono di
 * orientamento. MapLibre non disegna componenti Compose: gli si danno
 * immagini, e lui le tiene attaccate alla mappa mentre la sposti.
 * Le scritte usano il carattere del telefono (come il resto dell'app), così
 * si vedono anche le emoji. Misure in dp/sp, come nella vecchia mappa Google.
 */

/** Carattere di sistema con un certo peso (500 = medio, 600 = semigrassetto). */
private fun typeface(weight: Int): Typeface =
    if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, weight, false)
    else if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT

/**
 * Etichetta su fondino arrotondato: [text] di [sizeSp] sp, margini interni
 * [padH]/[padV] dp, angoli [radiusDp] (null = pillola, del tutto tonda ai lati).
 */
internal fun labelBitmap(
    text: String,
    sizeSp: Float,
    weight: Int,
    textColor: Int,
    bg: Int,
    padH: Float,
    padV: Float,
    radiusDp: Float?,
    density: Density,
): Bitmap {
    val d = density.density
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizeSp * density.fontScale * d
        color = textColor
        typeface = typeface(weight)
    }
    val fm = paint.fontMetrics
    val w = ceil(paint.measureText(text) + 2 * padH * d).toInt().coerceAtLeast(1)
    val h = ceil(fm.descent - fm.ascent + 2 * padV * d).toInt().coerceAtLeast(1)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val r = radiusDp?.let { it * d } ?: (h / 2f)
    c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
    c.drawText(text, padH * d, padV * d - fm.ascent, paint)
    return bmp
}

/**
 * Fumetto su due righe (fermata del bus toccata): [title] in grassetto e
 * [detail] più piccolo, larghezza massima [maxWidthDp], a capo se serve.
 */
internal fun twoLineBitmap(
    title: String,
    detail: String,
    titleColor: Int,
    detailColor: Int,
    bg: Int,
    maxWidthDp: Float,
    density: Density,
): Bitmap {
    val d = density.density
    val padH = 8 * d
    val padV = 4 * d
    fun paint(sp: Float, weight: Int, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp * density.fontScale * d
        this.color = color
        typeface = typeface(weight)
    }
    val tp = paint(12f, 700, titleColor)
    val dp = paint(11f, 400, detailColor)
    val maxText = (maxWidthDp * d - 2 * padH).toInt()
    val textW = minOf(maxText, ceil(maxOf(tp.measureText(title), dp.measureText(detail))).toInt()).coerceAtLeast(1)
    fun layout(s: String, p: TextPaint) =
        StaticLayout.Builder.obtain(s, 0, s.length, p, textW).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
    val lt = layout(title, tp)
    val ld = layout(detail, dp)
    val w = (textW + 2 * padH).toInt()
    val h = (lt.height + ld.height + 2 * padV).toInt()
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 8 * d, 8 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg })
    c.save(); c.translate(padH, padV); lt.draw(c); c.translate(0f, lt.height.toFloat()); ld.draw(c); c.restore()
    return bmp
}

/**
 * Cono di orientamento: ventaglio sfumato di 60° che punta in ALTO (verso il
 * nord dell'immagine). La mappa lo ruota coi gradi della bussola.
 */
internal fun coneBitmap(color: Int, density: Density): Bitmap {
    val s = (72 * density.density).toInt()
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val half = s / 2f
    val start = (color and 0x00FFFFFF) or (0x8C shl 24)   // 55% di opacità al centro
    val end = color and 0x00FFFFFF                           // trasparente sul bordo
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(half, half, half, start, end, Shader.TileMode.CLAMP)
    }
    Canvas(bmp).drawArc(RectF(0f, 0f, s.toFloat(), s.toFloat()), -90f - 30f, 60f, true, paint)
    return bmp
}

/** Pallino pieno di [sizeDp] dp (i puntini del percorso suggerito). */
internal fun dotBitmap(color: Int, sizeDp: Float, density: Density): Bitmap {
    val px = ceil(sizeDp * density.density).toInt().coerceAtLeast(2)
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    Canvas(bmp).drawCircle(px / 2f, px / 2f, px / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    return bmp
}
