package dev.faceforge.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.faceforge.core.FaceServer
import dev.faceforge.core.ZpkPackager

@Composable
fun InstallScreen(state: FaceState, model: FaceViewModel, onSettings: () -> Unit) {
    val context = LocalContext.current
    val packages = state.packages ?: return
    val qrText = state.qrText ?: return
    val qr = remember(qrText) { qrBitmap(qrText) }
    var showOthers by remember { mutableStateOf(false) }

    Scaffold(topBar = { MainBar(onSettings) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Install on your watch", style = MaterialTheme.typography.headlineMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    state.preview?.let {
                        Image(it.asImageBitmap(), "Preview of the watch face", Modifier.weight(1f).aspectRatio(1f).clip(CircleShape))
                    }
                    Image(qr.asImageBitmap(), "Install QR code", Modifier.weight(1f).aspectRatio(1f))
                }
                Button(
                    onClick = {
                        runCatching {
                            saveToGallery(context, qr)
                            if (!state.online) KeepAliveService.start(context)
                        }.onSuccess {
                            model.say(if (openZepp(context)) null else "QR code saved, but the Zepp app is not installed on this phone.")
                        }.onFailure { model.say(it.message ?: "Could not save the QR code.") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save QR code and open Zepp") }
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                Text(
                    "Then, in Zepp:\n" +
                        "1. Open your profile and tap your watch.\n" +
                        "2. Tap Developer Mode at the bottom, then +, then Scan.\n" +
                        "3. Tap the gallery button and pick the newest picture.",
                )
                InstallStatus(state)
                HorizontalDivider()

                Text("If Zepp shows an error", style = MaterialTheme.typography.titleMedium)
                if (state.online) {
                    Text("The QR code above now uses the online link. Save it and scan it again. The link stops working after an hour.")
                } else {
                    Text("Some Zepp versions only accept online links. This uploads the face to litterbox.catbox.moe, where anyone with the link can download it for one hour.")
                    OutlinedButton(onClick = model::useOnlineLink, modifier = Modifier.fillMaxWidth()) { Text("Use an online link instead") }
                }
                HorizontalDivider()

                TextButton(onClick = { showOthers = !showOthers }) { Text(if (showOthers) "Hide other options" else "Other options") }
                if (showOthers) OtherOptions(state, packages, model)
                TextButton(onClick = model::back) { Text("Back to editing") }
            }
            state.busy?.let { BusyOverlay(it) }
        }
    }
}

/** What happened to the local link, so a failed install can be told apart from one Zepp never tried. */
@Composable
private fun InstallStatus(state: FaceState) {
    if (state.online) return
    val text = when (state.serverEvent) {
        FaceServer.Event.SENT -> "Zepp has downloaded the face and should now be sending it to the watch."
        FaceServer.Event.WANTS_HTTPS -> "This Zepp version needs an online link. Use the button below, then scan again."
        null -> return
    }
    Text(text, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun OtherOptions(state: FaceState, packages: ZpkPackager.Packages, model: FaceViewModel) {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        shareFile(context, exportFile(context, "face.zpk", packages.zpk), "application/octet-stream")
    }, modifier = Modifier.fillMaxWidth()) { Text("Share face file (.zpk)") }
    state.projectZip?.let { zip ->
        OutlinedButton(onClick = {
            shareFile(context, exportFile(context, "face-source.zip", zip), "application/zip")
        }, modifier = Modifier.fillMaxWidth()) { Text("Share editable source") }
    }
    OutlinedButton(onClick = {
        val uri = exportFile(context, "face-device.zip", packages.deviceZip)
        if (!openInGadgetbridge(context, uri)) model.say("Gadgetbridge is not installed.")
    }, modifier = Modifier.fillMaxWidth()) { Text("Open in Gadgetbridge") }
    Text("Gadgetbridge only works if the watch is paired with it instead of Zepp.")
}
