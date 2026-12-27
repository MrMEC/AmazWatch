package dev.faceforge.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt

/** Width of the phone in the design. */
private const val DESIGN_WIDTH = 390

/** With large display or font sizes the phone has less room than the design, so everything is drawn smaller to fit the same. */
private fun designSize(phone: Configuration) = Configuration().apply {
    val scale = (phone.smallestScreenWidthDp / DESIGN_WIDTH.toFloat()).coerceIn(0.75f, 1f)
    fontScale = 1f
    densityDpi = (phone.densityDpi * scale).roundToInt()
    screenWidthDp = (phone.screenWidthDp / scale).roundToInt()
    screenHeightDp = (phone.screenHeightDp / scale).roundToInt()
    smallestScreenWidthDp = (phone.smallestScreenWidthDp / scale).roundToInt()
}

class MainActivity : ComponentActivity() {
    private val model: FaceViewModel by viewModels()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(designSize(base.resources.configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openShared(intent)
        setContent {
            val theme by model.preferences.theme.collectAsStateWithLifecycle()
            val dark = when (theme) {
                ThemeChoice.LIGHT -> false
                ThemeChoice.DARK -> true
                ThemeChoice.SYSTEM -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                // The clock and status icons follow the app's theme, not the phone's.
                val clear = android.graphics.Color.TRANSPARENT
                val bars = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
                enableEdgeToEdge(bars, bars)
            }
            val wallpaper by model.preferences.wallpaper.collectAsStateWithLifecycle()
            val headingSize by model.preferences.headingSize.collectAsStateWithLifecycle()
            val textSize by model.preferences.textSize.collectAsStateWithLifecycle()
            val appFont by model.preferences.appFont.collectAsStateWithLifecycle()
            val headingFont by model.preferences.headingFont.collectAsStateWithLifecycle()
            val roboto = model.fonts.family(ROBOTO)!!
            val textFamily = appFont?.let(model.fonts::family) ?: roboto
            AmazWatchTheme(dark, wallpaper, headingSize, textSize, headingFont?.let(model.fonts::family) ?: textFamily, textFamily) {
                val state by model.state.collectAsStateWithLifecycle()
                val tabs by model.tabs.collectAsStateWithLifecycle()
                BackHandler(enabled = state.step != Step.HOME && state.busy == null) { model.back() }
                BackHandler(enabled = state.step == Step.HOME && tabs.size > 1) { model.previousTab() }
                var settingsOpen by rememberSaveable { mutableStateOf(false) }
                val grids = Tab.entries.associateWith { rememberLazyGridState() } // kept here so a list stays put after looking at a face
                val openSettings = { settingsOpen = true }
                // Settings covers the current screen instead of replacing it, so the crop and typed text survive.
                Box(if (settingsOpen) Modifier.clearAndSetSemantics { } else Modifier) {
                    if (state.step == Step.INSTALL) InstallScreen(state, model, openSettings)
                    else if (state.step == Step.HOME) HomeScreen(state, model, tabs.last(), grids, if (tabs.size > 1) model::previousTab else null, openSettings)
                    else ScreenshotImporterScreen(state, model, openSettings)
                    state.busy?.let { BusyOverlay(it, state.progress) }
                }
                if (settingsOpen) {
                    BackHandler { settingsOpen = false }
                    SettingsScreen(model) { settingsOpen = false }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShared(intent)
    }

    private fun openShared(intent: Intent?) {
        val uri = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }?.takeIf { it.scheme == "content" } ?: return // never a raw file path chosen by another app
        if (intent?.type?.startsWith("image/") == true) model.open(uri) else model.openFaceFile(uri)
    }
}
