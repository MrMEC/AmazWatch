package dev.faceforge.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: FaceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openShared(intent)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF7FD1C0), secondary = Color(0xFFF2B872))) {
                val state by model.state.collectAsStateWithLifecycle()
                BackHandler(enabled = state.step != Step.PICK && state.busy == null) { model.back() }
                if (state.step == Step.INSTALL) InstallScreen(state, model) else ScreenshotImporterScreen(state, model)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShared(intent)
    }

    private fun openShared(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            ?.takeIf { it.scheme == "content" } // never a raw file path chosen by another app
            ?.let(model::open)
    }
}
