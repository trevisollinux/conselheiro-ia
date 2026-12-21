package com.trevisolli.agendawidget.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.trevisolli.agendawidget.data.Settings
import com.trevisolli.agendawidget.data.WidgetTheme
import com.trevisolli.agendawidget.ui.isDarkTheme

/** Fundos minimalistas do widget: Papel, Noir, Caderno ou Menta. */
object Backgrounds {
    data class Result(val bitmap: Bitmap, val dark: Boolean, val label: String)

    fun render(context: Context, width: Int, height: Int, cornerPx: Float): Result {
        val settings = Settings(context)
        val opacity = settings.widgetOpacity / 100f
        val night = darkMode(context, settings)
        val theme = if (settings.widgetFollowsAppTheme) settings.appTheme.toWidgetTheme(night) else settings.widgetTheme
        return paper(theme, width.coerceAtLeast(64), height.coerceAtLeast(64), opacity, cornerPx, night)
    }

    /** O widget segue o tema do app (claro, escuro ou o do celular). */
    fun darkMode(context: Context, settings: Settings): Boolean {
        val systemNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return isDarkTheme(settings.appTheme, systemNight)
    }

    private fun paper(theme: WidgetTheme, w: Int, h: Int, opacity: Float, corner: Float, night: Boolean): Result {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.clipPath(Path().apply { addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), corner, corner, Path.Direction.CW) })
        c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (opacity.coerceIn(0f, 1f) * 255).toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val unit = w / 360f
        when (theme) {
            WidgetTheme.LIGHT, WidgetTheme.DARK -> {
                val noir = night || theme == WidgetTheme.DARK
                p.shader = if (noir) {
                    LinearGradient(0f, 0f, w * 0.4f, h.toFloat(), 0xFF2A2226.toInt(), 0xFF141114.toInt(), Shader.TileMode.CLAMP)
                } else {
                    LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFFFFFBF4.toInt(), 0xFFF6EEE1.toInt(), Shader.TileMode.CLAMP)
                }
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.2f * unit
                p.color = if (noir) 0x55E8C877 else 0x55C9A24A
                val inset = 5 * unit
                c.drawRoundRect(RectF(inset, inset, w - inset, h - inset), corner - inset, corner - inset, p)
                p.style = Paint.Style.FILL
            }
            WidgetTheme.NOTEBOOK -> {
                p.color = if (night) 0xFF26241C.toInt() else 0xFFFFF4B0.toInt()
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.color = if (night) 0xFF4A4428.toInt() else 0xFFEAD77A.toInt()
                c.drawRect(0f, 0f, w.toFloat(), 10 * unit, p)
                p.color = if (night) 0x3374A9D6 else 0x5574A9D6
                p.strokeWidth = 1.2f * unit
                var y = 64 * unit
                while (y < h) {
                    c.drawLine(0f, y, w.toFloat(), y, p)
                    y += 26 * unit
                }
                p.color = 0x88E57373.toInt()
                c.drawLine(30 * unit, 10 * unit, 30 * unit, h.toFloat(), p)
            }
            WidgetTheme.MINT -> {
                p.shader = if (night) {
                    LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF1F2E25.toInt(), 0xFF18241D.toInt(), Shader.TileMode.CLAMP)
                } else {
                    LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFFDDF5E3.toInt(), 0xFFC9EBD2.toInt(), Shader.TileMode.CLAMP)
                }
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = null
                val fold = 34 * unit
                p.color = if (night) 0xFF2C4235.toInt() else 0xFFB2D9BD.toInt()
                c.drawPath(
                    Path().apply {
                        moveTo(w - fold, h.toFloat())
                        lineTo(w.toFloat(), h - fold)
                        lineTo(w - fold, h - fold)
                        close()
                    },
                    p,
                )
            }
        }
        c.restore()
        return Result(bmp, dark = night || theme == WidgetTheme.DARK, label = theme.label)
    }
}
