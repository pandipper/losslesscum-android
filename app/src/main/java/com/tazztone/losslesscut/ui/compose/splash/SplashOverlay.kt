package com.tazztone.losslesscut.ui.compose.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tazztone.losslesscut.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Cold-start animation: a cyan lamp behind the artwork, the icon settling into place, a hairline
 * that fills while the first screen loads, then a fade to the dashboard.
 *
 * No new art is involved. The icon is the same PNG the launcher and the system splash already use,
 * and everything here is drawn in code, so the whole sequence costs one composable and a few
 * hundred milliseconds rather than a startup video or an extra activity.
 *
 * The motion is deliberately small. A big reveal on every launch is a tax on the common case —
 * opening the app to cut one clip — and this one is over before a slow first frame could finish.
 */
@Composable
fun SplashOverlay(
    visible: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!visible) return

    // Three independent clocks rather than one timeline: the icon settles early, the glow keeps
    // breathing under it, and the line fills at its own pace. Tying them to a single progress value
    // would make the whole thing read as one mechanical step.
    val iconScale = remember { Animatable(ICON_START_SCALE) }
    val glowAlpha = remember { Animatable(0f) }
    val lineProgress = remember { Animatable(0f) }
    val contentAlpha = remember { Animatable(1f) }
    var showContent by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        launch {
            glowAlpha.animateTo(
                targetValue = GLOW_PEAK_ALPHA,
                animationSpec = tween(durationMillis = GLOW_IN_MS, easing = FastOutSlowInEasing)
            )
        }
        launch {
            // Spring rather than OvershootInterpolator: the icon should look like it was placed and
            // settled, not like it bounced off a wall. Damping is high enough that there is one
            // small overshoot and no visible wobble.
            iconScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch {
            delay(LINE_START_DELAY_MS)
            lineProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = LINE_FILL_MS, easing = LinearEasing)
            )
        }

        // Hold the finished state briefly so the last frame is not a fade from mid-animation, then
        // fade the whole overlay out and hand the screen to the dashboard.
        delay(HOLD_MS)
        contentAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = FADE_OUT_MS, easing = FastOutSlowInEasing)
        )
        showContent = false
        onFinished()
    }

    if (!showContent) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .alpha(contentAlpha.value)
    ) {
        // The lamp: a cyan pool centred behind the icon, fading to black well before the edges so
        // it reads as light in a dark room rather than as a coloured panel.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            SPLASH_GLOW.copy(alpha = glowAlpha.value),
                            Color.Transparent
                        ),
                        center = Offset.Unspecified,
                        radius = GLOW_RADIUS_PX
                    )
                )
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_splash_icon),
                contentDescription = null,
                modifier = Modifier
                    .size(SPLASH_ICON_SIZE)
                    .scale(iconScale.value)
            )
        }

        // Bottom block: brand name over a hairline that fills left to right. Kept at the bottom so
        // it does not compete with the icon, and short so it never reads as a progress bar that is
        // still doing work after the app is ready.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(SPLASH_FOOTER_HEIGHT),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 3.sp
                ),
                color = SPLASH_GLOW.copy(alpha = 0.85f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .width(LINE_WIDTH)
                    .height(LINE_THICKNESS)
            ) {
                drawLine(
                    color = SPLASH_GLOW.copy(alpha = 0.18f),
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = size.height,
                    cap = StrokeCap.Round
                )
                if (lineProgress.value > 0f) {
                    drawLine(
                        color = SPLASH_GLOW,
                        start = Offset(0f, size.height / 2f),
                        end = Offset(size.width * lineProgress.value, size.height / 2f),
                        strokeWidth = size.height,
                        cap = StrokeCap.Round
                    )
                }
            }
            Spacer(modifier = Modifier.height(SPLASH_FOOTER_MARGIN))
        }
    }
}

private val SPLASH_GLOW = Color(0xFF00C8FF)

/** Where the icon starts before it settles; the overshoot happens past 1.0, not from below it. */
private const val ICON_START_SCALE = 0.78f
private const val GLOW_PEAK_ALPHA = 0.22f
private const val GLOW_RADIUS_PX = 620f
private const val GLOW_IN_MS = 520
private const val LINE_START_DELAY_MS = 180L
private const val LINE_FILL_MS = 620
private const val HOLD_MS = 180L
private const val FADE_OUT_MS = 220

private val SPLASH_ICON_SIZE = 132.dp
private val SPLASH_FOOTER_HEIGHT = 140.dp
private val SPLASH_FOOTER_MARGIN = 44.dp
private val LINE_WIDTH = 88.dp
private val LINE_THICKNESS = 2.dp
