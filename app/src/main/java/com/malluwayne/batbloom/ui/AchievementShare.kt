package com.malluwayne.batbloom.ui

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.FileProvider
import com.malluwayne.batbloom.quit.Badge
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Renders an earned achievement as a 1080×1350 card and opens the share sheet (WhatsApp, etc.). */
object AchievementShare {
    private const val W = 1080
    private const val H = 1350

    fun render(b: Badge, earnedAt: Long): ImageBitmap {
        val img = ImageBitmap(W, H)
        val accent = DarkPalette.accent
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(img), Size(W.toFloat(), H.toFloat())) {
            drawRect(DarkPalette.background)
            drawEmblem(b.glyph, accent, Color(0xFF2E2D4F), Offset(W / 2f, 520f), 760f)

            val nc = drawContext.canvas.nativeCanvas
            fun paint(size: Float, color: Color, bold: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = size; this.color = color.toArgb(); textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
            val muted = DarkPalette.muted
            nc.drawText("Achievement unlocked", W / 2f, 985f, paint(36f, muted, false))
            nc.drawText(b.title, W / 2f, 1095f, paint(74f, Color.White, true))
            val date = DateTimeFormatter.ofPattern("d MMM yyyy").format(Instant.ofEpochMilli(earnedAt).atZone(ZoneId.systemDefault()))
            nc.drawText("${b.tier.label} · ${b.tier.points} points · $date", W / 2f, 1220f, paint(32f, muted, false))
            nc.drawText(b.text, W / 2f, 1160f, paint(36f, Color(0xFFF2F2F7), false).also { p ->
                // shrink long descriptions to fit
                while (p.measureText(b.text) > W - 120 && p.textSize > 20f) p.textSize -= 1f
            })
            nc.drawText("Batbloom", W / 2f, 1300f, paint(30f, muted, true))
        }
        return img
    }

    fun share(context: Context, b: Badge, earnedAt: Long) {
        runCatching {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, "achievement.png")
            file.outputStream().use { render(b, earnedAt).asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, "I just unlocked \"${b.title}\" (${b.tier.label}) in Batbloom!")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share achievement").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            android.widget.Toast.makeText(context, "Couldn't share: ${it.message}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
