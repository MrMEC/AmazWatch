package dev.faceforge.app

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource

/** Title bar of the main screens, with the way into Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainBar(onSettings: () -> Unit) {
    TopAppBar(
        title = { Text("AmazWatch") },
        actions = { IconButton(onClick = onSettings) { Icon(painterResource(R.drawable.ic_settings), "Settings") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(watchName: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val build = remember { buildNumber(context) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(painterResource(R.drawable.ic_back), "Back") } },
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())) {
            ListItem(headlineContent = { Text("Build number") }, supportingContent = { Text("$build") })
            ListItem(headlineContent = { Text("Makes faces for") }, supportingContent = { Text(watchName) })
        }
    }
}

/** Read from the installed app, so it always matches the "build-N" release it came from. */
private fun buildNumber(context: Context): Long =
    context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
