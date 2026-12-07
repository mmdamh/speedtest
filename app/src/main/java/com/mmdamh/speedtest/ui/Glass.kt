package com.mmdamh.speedtest.ui

import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Type scale. No letter-spacing anywhere: it breaks Persian letter joining. */
object AppType {
    val largeTitle = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
    val title = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold)
    val headline = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
    val callout = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium)
    val metric = TextStyle(fontSize = 26.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
    val gaugeNumber = TextStyle(fontSize = 64.sp, lineHeight = 68.sp, fontWeight = FontWeight.Bold)
}

/**
 * Translucent "glass" surface: a faint vertical tint and a specular rim that is brighter at the
 * top-left, like light catching an edge. There is deliberately no drop shadow: a shadow under a
 * translucent surface shows through it and makes it look dirty.
 */
fun Modifier.liquidGlass(shape: Shape, tint: Color = Color.White, fill: Float = 1f): Modifier = this
    .clip(shape)
    .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.13f * fill), tint.copy(alpha = 0.05f * fill))))
    .border(
        1.dp,
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.40f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.18f))),
        shape
    )

/** True when the user turned animations off in system settings. */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Responds on touch-down, not on release: the surface shrinks a little immediately and springs
 * back (critically damped, so there is no wobble). Only a graphicsLayer scale changes, which is
 * read in the draw phase, so pressing never triggers recomposition or layout.
 */
fun Modifier.pressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    role: Role = Role.Button,
    pressedScale: Float = 0.96f,
    onClickLabel: String? = null
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 700f),
        label = "press"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClickLabel = onClickLabel,
            onClick = onClick
        )
}

/** Haptics through the view, so they respect the system setting and need no permission. */
class Haptics(private val view: View?, private val enabled: Boolean) {
    fun tick() = perform(HapticFeedbackConstants.CLOCK_TICK)
    fun soft() = perform(HapticFeedbackConstants.KEYBOARD_TAP)
    fun confirm() = perform(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    fun reject() = perform(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS)

    private fun perform(kind: Int) {
        if (enabled) view?.performHapticFeedback(kind)
    }
}

val LocalHaptics = staticCompositionLocalOf { Haptics(null, false) }

/**
 * Background: a flat colour with three soft radial blobs. The blobs drift only while a test is
 * running, so the idle screen costs nothing. The drift value is read in the draw phase only.
 */
@Composable
fun Aurora(running: Boolean, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val reduceMotion = rememberReduceMotion()
    val drift = remember { Animatable(0f) }
    LaunchedEffect(running, reduceMotion) {
        if (running && !reduceMotion) {
            while (true) {
                drift.animateTo(1f, tween(9000, easing = LinearEasing))
                drift.animateTo(0f, tween(9000, easing = LinearEasing))
            }
        } else if (reduceMotion) {
            drift.snapTo(0f)
        } else {
            drift.animateTo(0f, tween(1200))
        }
    }
    Box(
        modifier
            .fillMaxSize()
            .background(palette.background)
            .drawBehind {
                val d = drift.value
                val w = size.width
                val h = size.height
                fun blob(color: Color, cx: Float, cy: Float, radius: Float) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(color, Color.Transparent),
                            center = Offset(cx, cy),
                            radius = radius
                        ),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                }
                blob(palette.accent.copy(alpha = 0.34f), w * (0.18f + 0.10f * d), h * (0.12f + 0.04f * d), w * 0.85f)
                blob(palette.accent2.copy(alpha = 0.22f), w * (0.92f - 0.12f * d), h * (0.42f + 0.05f * d), w * 0.75f)
                blob(palette.accent.copy(alpha = 0.16f), w * (0.30f + 0.15f * d), h * (0.95f - 0.06f * d), w * 0.9f)
            }
    )
}
