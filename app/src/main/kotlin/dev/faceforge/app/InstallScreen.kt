package dev.faceforge.app

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.faceforge.core.FaceServer
import dev.faceforge.core.ZpkPackager

@Composable
fun InstallScreen(state: FaceState, model: FaceViewModel, onSettings: () -> Unit) {
    val context = LocalContext.current
    val packages = state.packages ?: return
    val qrText = state.qrText ?: return
    val qr = remember(qrText) { qrBitmap(qrText) }
    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) model.installOverBluetooth()
        else model.say("Allow Nearby devices for AmazWatch in Android settings to install over Bluetooth.")
    }
    val items by model.library.items.collectAsStateWithLifecycle()
    val favorites by model.library.favorites.collectAsStateWithLifecycle()
    var showOthers by remember { mutableStateOf(false) }

    AppFrame(onBack = { model.back() }, menu = listOf(MenuEntry("Settings", onSettings))) { space ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = space.calculateTopPadding())) {
            WatchPicture(
                state.preview, Modifier.padding(vertical = 24.dp).fillMaxWidth(0.72f).align(Alignment.CenterHorizontally), "Preview of the watch face",
            )
            Box {
                Column(
                    Modifier.padding(top = 28.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = space.calculateBottomPadding() + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FaceTitle(state, model)
                    Button(
                        onClick = {
                            if (context.checkSelfPermission(BLUETOOTH_CONNECT) == PERMISSION_GRANTED) model.installOverBluetooth()
                            else askBluetooth.launch(BLUETOOTH_CONNECT)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Install over Bluetooth") }
                    state.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                    Text("Open Zepp first and wait until it shows your watch as connected.")
                    HorizontalDivider()

                    Text("Or scan a QR code in Zepp", style = MaterialTheme.typography.titleMedium)
                    Image(qr.asImageBitmap(), "Install QR code", Modifier.size(180.dp).align(Alignment.CenterHorizontally))
                    OutlinedButton(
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
                    Text(
                        "Then, in Zepp:\n" +
                            "1. Open your profile and tap your watch.\n" +
                            "2. Tap Developer Mode at the bottom, then +, then Scan.\n" +
                            "3. Tap the gallery button and pick the newest picture.",
                    )
                    InstallStatus(state)
                    HorizontalDivider()

                    // Other makers' faces are not uploaded anywhere: putting copies online is up to them.
                    val mayGoOnline = state.chosen == null || state.chosen.isMade || state.chosen.license != null
                    if (mayGoOnline) {
                        Text("If Zepp shows an error", style = MaterialTheme.typography.titleMedium)
                        if (state.online) {
                            Text("The QR code above now uses the online link. Save it and scan it again.")
                        } else {
                            Text(
                                "Some Zepp versions only accept online links. " +
                                    if (state.chosen?.license != null) "This face is already online, so nothing is uploaded."
                                    else "This uploads the face to tmpfile.link, where anyone with the link can download it for about a week.",
                            )
                            OutlinedButton(onClick = model::useOnlineLink, modifier = Modifier.fillMaxWidth()) { Text("Use an online link instead") }
                        }
                        HorizontalDivider()
                    }

                    state.itemId?.let { id ->
                        if (items.any { it.face.id == id }) TextButton(onClick = { model.removeFromItems(id) }) { Text("Remove from My Items") }
                        else TextButton(onClick = model::addToItems) { Text("Add to My Items") }
                    }
                    TextButton(onClick = { showOthers = !showOthers }) { Text(if (showOthers) "Hide other options" else "Other options") }
                    if (showOthers) OtherOptions(state, packages, model)
                }
                state.chosen?.takeIf { it.source.isNotEmpty() }?.let { face ->
                    HeartButton(
                        favorites.any { it.id == face.id }, { model.library.toggleFavorite(face) },
                        Modifier.align(Alignment.TopEnd).padding(end = 28.dp),
                    )
                }
            }
        }
    }
}

/** Name, maker and versions of the face. */
@Composable
private fun FaceTitle(state: FaceState, model: FaceViewModel) {
    val context = LocalContext.current
    val face = state.chosen
    Column(Modifier.padding(end = 72.dp)) { // clear of the heart
        Text(face?.name ?: state.layout.name.ifBlank { "My face" }, style = MaterialTheme.typography.headlineSmall)
        Text(
            when {
                face == null -> "Made by you"
                face.source.isEmpty() -> face.credit
                face.license != null -> "by ${face.author}, shared under ${face.license}"
                else -> "by ${face.author}, from amazfitwatchfaces.com"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (face == null) return
    if (face.versions.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            face.versions.forEach { version ->
                FilterChip(version == state.version, { if (version != state.version) model.choose(face, version) }, { Text(version.name) })
            }
        }
    }
    if (face.source.isNotEmpty()) {
        TextButton(onClick = { if (!openPage(context, face.source)) model.say("No browser found on this phone.") }) { Text("See the maker's page") }
    }
}

/** What happened to the local link, so a failed install can be told apart from one Zepp never tried. */
@Composable
private fun InstallStatus(state: FaceState) {
    if (state.online) return
    val text = when (state.serverEvent) {
        FaceServer.Event.SENT -> "Zepp has downloaded the face and should now be sending it to the watch."
        FaceServer.Event.WANTS_HTTPS ->
            if (state.chosen != null && !state.chosen.isMade && state.chosen.license == null) "This Zepp version does not accept QR codes from this phone. Use Bluetooth instead."
            else "This Zepp version needs an online link. Use the button below, then scan again."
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
