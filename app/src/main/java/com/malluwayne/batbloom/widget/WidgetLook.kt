package com.malluwayne.batbloom.widget

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.scale
import com.malluwayne.batbloom.BatbloomApp
import com.malluwayne.batbloom.ui.DarkPalette
import com.malluwayne.batbloom.ui.LightPalette
import com.malluwayne.batbloom.ui.OledPalette
import com.malluwayne.batbloom.ui.Palette
import com.malluwayne.batbloom.ui.ThemeMode

/** The app's own colours for its widgets, in the theme chosen in Settings > Appearance (System follows the phone). */
data class WidgetLook(
    val kind: Kind,
    val background: Int, val text: Int, val muted: Int, val future: Int,
    val accent: Int, val onAccent: Int, val slip: Int,
) {
    enum class Kind { Dark, Oled, Light }
    val light get() = kind == Kind.Light

    companion object {
        /**
         * Sends a widget update. From Android 17 the system rejects widget images that use too much memory; our
         * images are well under the limit, but if a phone ever refuses one, it's resent at half resolution.
         */
        fun update(manager: android.appwidget.AppWidgetManager, id: Int, v: android.widget.RemoteViews, artId: Int, art: android.graphics.Bitmap) {
            // [v] comes without the picture. RemoteViews only ever add actions, so each try copies [v] and adds its
            // own picture; reusing one object would send the rejected full-size picture along with the small one.
            if (android.os.Build.VERSION.SDK_INT < 28) {
                v.setImageViewBitmap(artId, art)
                runCatching { manager.updateAppWidget(id, v) }
                return
            }
            val small = { art.scale((art.width / 2).coerceAtLeast(1), (art.height / 2).coerceAtLeast(1)) }
            for (picture in sequenceOf({ art }, small)) {
                val tryViews = android.widget.RemoteViews(v).apply { setImageViewBitmap(artId, picture()) }
                try {
                    manager.updateAppWidget(id, tryViews); return
                } catch (_: IllegalArgumentException) {
                    // Too big for this phone: try the half-size picture.
                }
            }
        }

        private fun of(kind: Kind, p: Palette, text: Long, slip: Long) = WidgetLook(
            kind, p.panel.toArgb(), text.toInt(), p.muted.toArgb(), p.muted.copy(alpha = 0.6f).toArgb(), p.accent.toArgb(), p.onAccent.toArgb(), slip.toInt(),
        )
        val Dark = of(Kind.Dark, DarkPalette, 0xFFF2F2F7, 0xFFFF6961)
        val Oled = of(Kind.Oled, OledPalette.copy(panel = OledPalette.background), 0xFFF2F2F7, 0xFFFF6961)
        val Light = of(Kind.Light, LightPalette, 0xFF1C1C1E, 0xFFD70015)

        fun of(mode: ThemeMode, systemNight: Boolean): WidgetLook = when (mode) {
            ThemeMode.Dark -> Dark
            ThemeMode.Oled -> Oled
            ThemeMode.Light -> Light
            ThemeMode.System -> if (systemNight) Dark else Light
        }

        fun current(context: Context): WidgetLook {
            val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            return of((context.applicationContext as BatbloomApp).prefs.theme.value, night)
        }
    }
}
