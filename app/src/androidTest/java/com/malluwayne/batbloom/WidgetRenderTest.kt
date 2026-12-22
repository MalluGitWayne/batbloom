package com.malluwayne.batbloom

import androidx.test.platform.app.InstrumentationRegistry
import com.malluwayne.batbloom.widget.BloomWidget
import com.malluwayne.batbloom.widget.Calendars
import com.malluwayne.batbloom.widget.WidgetLook
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** Draws the widget pictures in every look and saves them, so they can be checked by eye. */
class WidgetRenderTest {
    @Test fun renderAll() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(ctx.getExternalFilesDir(null), "widgets").apply { mkdirs() }
        val today = LocalDate.now()
        val study = Calendars.study(emptyList(), today, ZoneId.systemDefault(), 240).copy(
            level = mapOf(3 to 1f, 4 to 0.7f, 5 to 1f, 10 to 0.6f, 11 to 1f, today.dayOfMonth to 1f),
        )
        val smoke = Calendars.smokeFree(today.minusDays(5), today, ZoneId.systemDefault(), 10, 20, 340.0)
        for ((name, look) in listOf("dark" to WidgetLook.Dark, "oled" to WidgetLook.Oled, "light" to WidgetLook.Light)) {
            Calendars.draw(ctx, 330, 170, study, today, look).compress(android.graphics.Bitmap.CompressFormat.PNG, 90, File(out, "study_$name.png").outputStream())
            Calendars.draw(ctx, 330, 170, smoke, today, look).compress(android.graphics.Bitmap.CompressFormat.PNG, 90, File(out, "smoke_$name.png").outputStream())
            BloomWidget.paint(ctx, 330, 190, 24f, floatArrayOf(150f, 50f, 260f, 136f), "moonflower", 0.8f, false,
                listOf("bat_orchid" to false, "moonflower" to true), 60f, look,
            ).compress(android.graphics.Bitmap.CompressFormat.PNG, 90, File(out, "bloom_$name.png").outputStream())
        }
    }

    /**
     * The medications widget, inflated the way a home screen does it (RemoteViews.apply refuses views a widget
     * can't show), in the dark and light looks, at its smallest size.
     */
    @Test fun medsWidgetInflates() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(ctx.getExternalFilesDir(null), "widgets").apply { mkdirs() }
        val dm = ctx.resources.displayMetrics
        for ((name, look) in listOf("dark" to WidgetLook.Dark, "light" to WidgetLook.Light)) {
            val rv = android.widget.RemoteViews(ctx.packageName, R.layout.widget_meds)
            rv.setInt(R.id.m_root, "setBackgroundResource", if (look.light) R.drawable.widget_bg_light else R.drawable.widget_bg)
            rv.setTextViewText(R.id.m_title, "Late · 8:00 PM")
            rv.setTextViewText(R.id.m_name, "Metformin +1")
            rv.setTextViewText(R.id.m_count, "2 of 5 taken today")
            rv.setTextColor(R.id.m_name, look.text); rv.setTextColor(R.id.m_title, look.muted); rv.setTextColor(R.id.m_count, look.muted)
            val parent = android.widget.FrameLayout(ctx)
            val root = rv.apply(ctx, parent)
            val w = (120 * dm.density).toInt()
            val h = (120 * dm.density).toInt()
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            val took = root.findViewById<android.widget.TextView>(R.id.m_took)
            org.junit.Assert.assertTrue("the button doesn't fit at 120dp", took.bottom <= h)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bmp))
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, File(out, "meds_$name.png").outputStream())
        }
    }

    /** The main widget with a dose due: both buttons fit at the lowest height that shows both. */
    @Test fun bloomWidgetFitsBothButtons() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(ctx.getExternalFilesDir(null), "widgets").apply { mkdirs() }
        val dm = ctx.resources.displayMetrics
        for ((name, look) in listOf("dark" to WidgetLook.Dark, "light" to WidgetLook.Light)) for ((hDp, dose) in listOf(192 to true, 230 to false)) {
            val root = android.view.LayoutInflater.from(ctx).inflate(if (look.light) R.layout.widget_bloom_light else R.layout.widget_bloom, null)
            fun text(id: Int, s: String) = root.findViewById<android.widget.TextView>(id).apply { text = s; visibility = android.view.View.VISIBLE }
            text(R.id.w_title, "Focused today"); text(R.id.w_main, "1h 40m"); val focus = text(R.id.w_focus, "Focus 50m")
            if (dose) {
                text(R.id.w_dose, "Took Metformin")
                focus.setBackgroundResource(if (look.light) R.drawable.widget_btn_quiet_light else R.drawable.widget_btn_quiet); focus.setTextColor(look.text)
                root.findViewById<android.view.View>(R.id.w_sub).visibility = android.view.View.GONE
            } else text(R.id.w_sub, "Streak 20 days · 1 bloom today\nMeds 1 of 4 taken today\nFMGE 50m of 4h 00m")
            val bottom = hDp - 60f - if (dose) 52f else 0f
            val side = (bottom - 16f).coerceIn(56f, 330 * 0.46f)
            val art = BloomWidget.paint(ctx, 330, hDp, 24f, floatArrayOf(330 * 0.72f - side / 2, bottom - side, 330 * 0.72f + side / 2, bottom), "moonflower", 0.8f, false, emptyList(), 0f, look)
            root.findViewById<android.widget.ImageView>(R.id.w_art).setImageBitmap(art)
            val w = (330 * dm.density).toInt(); val h = (hDp * dm.density).toInt()
            fun exactly(v: Int) = android.view.View.MeasureSpec.makeMeasureSpec(v, android.view.View.MeasureSpec.EXACTLY)
            root.measure(exactly(w), exactly(h)); root.layout(0, 0, w, h)
            org.junit.Assert.assertTrue("button cut off at ${hDp}dp", focus.height >= (43 * dm.density).toInt())
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bmp))
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, File(out, "main_${name}_$hDp.png").outputStream())
        }
    }

    /** The dose button with a long label at a narrow widget width: it must stay on one line, ending in "…". */
    @Test fun doseButtonLongLabel() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val out = File(ctx.getExternalFilesDir(null), "widgets").apply { mkdirs() }
        val dm = ctx.resources.displayMetrics
        for ((dp, label) in listOf(250 to "Took Vitamin D3 Cholecalciferol +2", 180 to "Took Metformin +1")) {
            val root = android.view.LayoutInflater.from(ctx).inflate(R.layout.widget_bloom, null)
            val dose = root.findViewById<android.widget.TextView>(R.id.w_dose)
            dose.text = label
            dose.visibility = android.view.View.VISIBLE
            val w = (dp * dm.density).toInt()
            val h = (190 * dm.density).toInt()
            root.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            root.layout(0, 0, w, h)
            org.junit.Assert.assertEquals("label wrapped at ${dp}dp", 1, dose.lineCount)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bmp))
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, File(out, "dose_${dp}dp.png").outputStream())
        }
    }
}
