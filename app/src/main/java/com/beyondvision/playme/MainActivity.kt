package com.beyondvision.playme

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    /** The language chosen in settings (the activity is recreated when it changes). */
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Settings.localized(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        PlaylistStore.init(this)
        LibraryRepository.init(this)
        setContent {
            val theme = Settings.theme
            val dark = when (theme) {
                AppTheme.System -> isSystemInDarkTheme()
                AppTheme.Light -> false
                AppTheme.Dark, AppTheme.PlayME -> true
            }
            val style = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
            LaunchedEffect(dark) { enableEdgeToEdge(style, style) }
            PlayTheme(theme, dark) { LibraryScreen() }
        }
    }

    override fun onStart() {
        super.onStart()
        // Picks up music copied while the app was away, and access granted in system settings.
        LibraryRepository.start()
        PlayerController.connect(this)
    }

    override fun onStop() {
        PlayerController.disconnect()
        super.onStop()
    }
}

/**
 * The Windows themes with its red accent (#FF3B2E): Light, Dark, and PlayME, a dark theme in the logo's black
 * and red (Windows `PlayMePalette`). System picks Light or Dark from the device.
 */
@Composable
fun PlayTheme(theme: AppTheme, dark: Boolean, content: @Composable () -> Unit) {
    val scheme = if (theme == AppTheme.PlayME) darkColorScheme(
        primary = Color(0xFFFF3B2E),
        onPrimary = Color.White,
        secondaryContainer = Color(0xFF5A1A14),
        onSecondaryContainer = Color(0xFFFFDAD5),
        background = Color(0xFF110608),
        surface = Color(0xFF110608),
        surfaceContainer = Color(0xFF1B0D10),
        surfaceContainerHigh = Color(0xFF2A1416),
        surfaceContainerHighest = Color(0xFF341A1D),
        surfaceVariant = Color(0xFF3A1E21),
        onBackground = Color(0xFFF8EEEE),
        onSurface = Color(0xFFF8EEEE),
        onSurfaceVariant = Color(0xFFBFA0A2),
        outlineVariant = Color(0xFF4A2427),
    ) else if (dark) darkColorScheme(
        primary = Color(0xFFFF5F52),
        onPrimary = Color(0xFF3A0703),
        secondaryContainer = Color(0xFF4A1A16),
        onSecondaryContainer = Color(0xFFFFDAD5),
        background = Color(0xFF141214),
        surface = Color(0xFF141214),
        surfaceContainer = Color(0xFF1E1B1D),
        surfaceContainerHigh = Color(0xFF282426),
        surfaceContainerHighest = Color(0xFF302B2D),
        surfaceVariant = Color(0xFF2E292B),
        onBackground = Color(0xFFF4F0F1),
        onSurface = Color(0xFFF4F0F1),
        onSurfaceVariant = Color(0xFF9C9497),
    ) else lightColorScheme(
        primary = Color(0xFFC4180F),
        onPrimary = Color.White,
        secondaryContainer = Color(0xFFFFDAD5),
        onSecondaryContainer = Color(0xFF410001),
        background = Color(0xFFFAF8F8),
        surface = Color(0xFFFAF8F8),
        surfaceContainer = Color(0xFFFFFFFF),
        surfaceContainerHigh = Color(0xFFF0ECED),
        surfaceContainerHighest = Color(0xFFE9E4E5),
        surfaceVariant = Color(0xFFE8E2E3),
        onSurfaceVariant = Color(0xFF625B5D),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}
