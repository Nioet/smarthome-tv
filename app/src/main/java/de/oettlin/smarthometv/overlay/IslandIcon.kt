package de.oettlin.smarthometv.overlay

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** Kleine Linien-Symbole (24er-Raster) für die Einblendungen, ohne Bilddateien. */
class IslandIcon(private val kind: String, color: Int) : Drawable() {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = color }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = color }

    override fun draw(c: Canvas) {
        val b = bounds
        c.save(); c.translate(b.left.toFloat(), b.top.toFloat()); c.scale(b.width() / 24f, b.height() / 24f)
        when (kind) {
            "dishwasher" -> { // Gehäuse, Bedienleiste oben, Korb-Linien
                c.drawRoundRect(RectF(4f, 3f, 20f, 21f), 2.5f, 2.5f, stroke)
                c.drawLine(4f, 8f, 20f, 8f, stroke)
                c.drawCircle(7.5f, 5.5f, 0.9f, fill); c.drawCircle(10.5f, 5.5f, 0.9f, fill)
                c.drawLine(8f, 13f, 16f, 13f, stroke); c.drawLine(8f, 17f, 16f, 17f, stroke)
            }
            "washer", "dryer" -> { // Gehäuse, Bullauge
                c.drawRoundRect(RectF(4f, 3f, 20f, 21f), 2.5f, 2.5f, stroke)
                c.drawCircle(7.5f, 6f, 0.9f, fill); c.drawLine(12f, 6f, 17f, 6f, stroke)
                c.drawCircle(12f, 14f, 4.5f, stroke)
                if (kind == "dryer") { val p = Path(); p.moveTo(9.5f, 14f); p.cubicTo(11f, 12f, 13f, 16f, 14.5f, 14f); c.drawPath(p, stroke) }
            }
            "coffee" -> { // Tasse mit Henkel und Dampf
                c.drawRoundRect(RectF(4f, 10f, 16f, 20f), 2f, 2f, stroke)
                c.drawArc(RectF(14f, 11.5f, 20f, 17.5f), -90f, 180f, false, stroke)
                c.drawLine(8f, 4f, 8f, 7f, stroke); c.drawLine(12f, 4f, 12f, 7f, stroke)
            }
            "printer" -> { // 3D-Drucker: Rahmen, Druckkopf, Platte
                c.drawRoundRect(RectF(3.5f, 3f, 20.5f, 21f), 2f, 2f, stroke)
                c.drawLine(3.5f, 8f, 20.5f, 8f, stroke)
                c.drawRect(RectF(10f, 8f, 14f, 11.5f), fill)
                c.drawLine(7f, 17f, 17f, 17f, stroke)
            }
            "bell" -> { // Glocke
                val p = Path(); p.moveTo(5f, 17f); p.lineTo(19f, 17f); p.cubicTo(17f, 15f, 17f, 13f, 17f, 10.5f); p.cubicTo(17f, 3f, 7f, 3f, 7f, 10.5f); p.cubicTo(7f, 13f, 7f, 15f, 5f, 17f); p.close()
                c.drawPath(p, stroke); c.drawArc(RectF(10f, 17.5f, 14f, 21.5f), 0f, 180f, false, stroke)
            }
            "bolt" -> { val p = Path(); p.moveTo(13f, 2.5f); p.lineTo(5.5f, 13.5f); p.lineTo(11.5f, 13.5f); p.lineTo(10.5f, 21.5f); p.lineTo(18.5f, 10f); p.lineTo(12.5f, 10f); p.close(); c.drawPath(p, stroke) }
            "sun" -> {
                c.drawCircle(12f, 12f, 4f, stroke)
                for (i in 0 until 8) { val a = Math.toRadians(i * 45.0); c.drawLine(12 + 7 * Math.cos(a).toFloat(), 12 + 7 * Math.sin(a).toFloat(), 12 + 9.5f * Math.cos(a).toFloat(), 12 + 9.5f * Math.sin(a).toFloat(), stroke) }
            }
            "battery" -> { c.drawRoundRect(RectF(3f, 7f, 19f, 17f), 2f, 2f, stroke); c.drawLine(21f, 10.5f, 21f, 13.5f, stroke); c.drawRect(RectF(5.5f, 9.5f, 12f, 14.5f), fill) }
            "alert" -> { val p = Path(); p.moveTo(12f, 3f); p.lineTo(22f, 20.5f); p.lineTo(2f, 20.5f); p.close(); c.drawPath(p, stroke); c.drawLine(12f, 9.5f, 12f, 14f, stroke); c.drawCircle(12f, 17.3f, 1f, fill) }
            else -> { c.drawRoundRect(RectF(4f, 3f, 20f, 21f), 2.5f, 2.5f, stroke); c.drawCircle(12f, 12f, 3f, stroke) }
        }
        c.restore()
    }

    override fun setAlpha(alpha: Int) { stroke.alpha = alpha; fill.alpha = alpha }
    override fun setColorFilter(cf: ColorFilter?) { stroke.colorFilter = cf; fill.colorFilter = cf }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        fun forAppliance(type: String) = when (type) {
            "Dishwasher" -> "dishwasher"; "Washer", "WasherDryer" -> "washer"; "Dryer" -> "dryer"; "CoffeeMaker" -> "coffee"; else -> "appliance"
        }
    }
}
