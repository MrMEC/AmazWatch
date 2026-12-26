package dev.faceforge.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: FaceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the clock and status icons must be light even in light mode.
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) openShared(intent)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF7FD1C0), onPrimary = Color(0xFF00382F), secondary = Color(0xFFF2B872))) {
                val state by model.state.collectAsStateWithLifecycle()
                BackHandler(enabled = state.step != Step.HOME && state.busy == null) { model.back() }
                var settingsOpen by rememberSaveable { mutableStateOf(false) }
                val galleryGrid = rememberLazyGridState() // kept here so the list stays put after looking at a face
                val openSettings = { settingsOpen = true }
                // Settings covers the current screen instead of replacing it, so the crop and typed text survive.
                Box(if (settingsOpen) Modifier.clearAndSetSemantics { } else Modifier) {
                    if (state.step == Step.INSTALL) InstallScreen(state, model, openSettings)
                    else if (state.step == Step.HOME) GalleryScreen(state, model, galleryGrid, openSettings)
                    else ScreenshotImporterScreen(state, model, openSettings)
                }
                if (settingsOpen) {
                    BackHandler { settingsOpen = false }
                    SettingsScreen(model.spec.name) { settingsOpen = false }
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
