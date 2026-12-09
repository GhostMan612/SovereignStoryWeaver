package com.sovereign.storyweaver.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.R

/**
 * WO-009 splash, Layer 3: launch composable shown while the startup load
 * runs, replacing the old bare "Loading seed book…" text.
 *
 * WO-010 wires the delivered logo: the golden storybook/orb drawable
 * (drawable-nodpi/splash_logo.png) sits above the app's real name in Material
 * typography, on the splash background (Day paper / Night charcoal, from the
 * real reader profiles via [SplashTiming]), fading in over
 * [SplashTiming.FADE_IN_MS].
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.splash_logo),
                contentDescription = null,
                modifier = Modifier.size(160.dp),
            )
            Text(
                text = "Sovereign StoryWeaver",
                style = MaterialTheme.typography.headlineLarge,
                color = Color(SplashTiming.textColor(darkTheme)),
            )
        }
    }
}
