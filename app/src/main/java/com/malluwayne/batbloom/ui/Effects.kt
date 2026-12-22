package com.malluwayne.batbloom.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.random.Random

/** A few petals rising from the plant when it blooms. Plays once; skipped when the phone's animations are off. */
@Composable
fun BloomBurst(modifier: Modifier, color: Color) {
    val t = remember { Animatable(0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(1400, easing = LinearOutSlowInEasing)) }
    val petals = remember { Random(3).let { r -> List(14) { Offset(r.nextFloat() * 2f - 1f, 0.4f + r.nextFloat() * 0.6f) } } }
    Canvas(modifier) {
        val p = t.value
        if (p >= 1f) return@Canvas
        val side = size.minDimension
        petals.forEach { (dx, speed) ->
            drawCircle(color.copy(alpha = 1f - p), side * 0.012f, Offset(size.width / 2 + dx * side * 0.45f * p, size.height * 0.45f - side * 0.4f * speed * p))
        }
    }
}
