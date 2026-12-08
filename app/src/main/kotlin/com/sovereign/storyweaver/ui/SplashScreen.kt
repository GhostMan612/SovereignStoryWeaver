package com.sovereign.storyweaver.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color

/**
 * WO-009 splash, Layer 3: launch composable shown while the startup load
 * runs, replacing the old bare "Loading seed book…" text.
 *
 * Deliberately image-free for now: no logo drawable exists in this repo,
 * and no logo is invented here. The screen is the splash background color
 * (Day paper / Night charcoal, from the real reader profiles via
 * [SplashTiming]) with the app's real name in Material typography, fading
 * in over [SplashTiming.FADE_IN_MS]. The animated-image part of this layer
 * is the logo design task — see docs/splash/LOGO_DESIGN_SPEC.md — which
 * will add the drawable and wire it in as an Image here.
 *
 * Duration is bounded by [SplashTiming]: the caller shows this only while
 * [SplashTiming.shouldShowSplash] is true, so the screen lasts seconds,
 * never indefinitely. No video player anywhere on the launch path.
 */
@Composable
fun SplashScreen(
    elapsedMs: Long,
    modifier: Modifier = Modifier,
) {
    val darkTheme = isSystemInDarkTheme()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(SplashTiming.backgroundColor(darkTheme)))
            .alpha(SplashTiming.fadeAlpha(elapsedMs)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "Sovereign StoryWeaver",
            style = MaterialTheme.typography.headlineLarge,
            color = Color(SplashTiming.textColor(darkTheme)),
        )
    }
}
