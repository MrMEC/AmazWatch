package dev.faceforge.app

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
        else model.say("Allow Nearby devices in Android settings first.")
    }
    val items by model.library.items.collectAsStateWithLifecycle()
    val favorites by model.library.favorites.collectAsStateWithLifecycle()
    var showOthers by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<GalleryFace?>(null) }
    removing?.let { RemoveDialog(it, model) { removing = null } }

    AppFrame(onBack = { model.back() }, actions = { ProfileMenu(listOf(MenuEntry("Settings", onSettings))) }) { space ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = space.calculateTopPadding())) {
            val place = Modifier.padding(vertical = 24.dp).fillMaxWidth(0.72f).align(Alignment.CenterHorizontally)
            if (state.live != null) LivePicture(state.live, place) else WatchPicture(state.preview, place, "Preview of the watch face")
            Box {
                Card(
                    Modifier.padding(top = 28.dp).fillMaxWidth(), MaterialTheme.shapes.extraLarge.copy(bottomStart = CornerSize(0), bottomEnd = CornerSize(0)),
                    CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow),
                ) { Column(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = space.calculateBottomPadding() + 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FaceTitle(state, model, items.any { it.face.id == state.chosen?.id })
                    Button(
                        onClick = {
                            if (context.checkSelfPermission(BLUETOOTH_CONNECT) == PERMISSION_GRANTED) model.installOverBluetooth()
                            else askBluetooth.launch(BLUETOOTH_CONNECT)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Install over Bluetooth") }
                    state.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                    Text("Connect your watch in Zepp first", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()

                    Text("Install with QR code", style = MaterialTheme.typography.titleMedium)
                    Image(qr.asImageBitmap(), "Install QR code", Modifier.size(180.dp).align(Alignment.CenterHorizontally))
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                saveToGallery(context, qr)
                                if (!state.online) KeepAliveService.start(context)
                            }.onSuccess {
                                model.say(if (openZepp(context)) null else "QR code saved. Zepp is not installed.")
                            }.onFailure { model.say(it.message ?: "Could not save the QR code.") }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save and open Zepp") }
                    Text(
                        "In Zepp: Profile > your watch > Developer Mode > + > Scan, then pick the newest picture.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    InstallStatus(state)
                    HorizontalDivider()

                    if (state.maker?.mayGoOnline != false) {
                        if (state.online) {
                            Text("Online link ready. Save and scan again.")
                        } else {
                            OutlinedButton(onClick = model::useOnlineLink, modifier = Modifier.fillMaxWidth()) { Text("Use online link") }
                            if (state.chosen?.isStored != true) Text(
                                "Uploads to tmpfile.link for about a week. Anyone with the link can download it.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider()
                    }

                    state.itemId?.let { id ->
                        val kept = items.firstOrNull { it.face.id == id }?.face
                        if (kept != null) TextButton(onClick = { removing = kept }) { Text("Remove from My Faces") }
                        else TextButton(onClick = model::addToItems) { Text("Add to My Faces") }
                    }
                    TextButton(onClick = { showOthers = !showOthers }) { Text(if (showOthers) "Fewer options" else "More options") }
                    if (showOthers) OtherOptions(state, packages, model)
                } }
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
private fun FaceTitle(state: FaceState, model: FaceViewModel, kept: Boolean) {
    val context = LocalContext.current
    val face = state.chosen
    // Clear of the heart.
    Row(Modifier.padding(end = if (face?.source.isNullOrEmpty()) 0.dp else 72.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(face?.name ?: state.layout.name.ifBlank { "My face" }, style = MaterialTheme.typography.headlineSmall)
            Text(
                when {
                    face == null -> state.origin?.author?.ifEmpty { null } ?: "Made by you"
                    face.source.isEmpty() -> face.credit
                    face.license != null -> "${face.author} · ${face.license}"
                    else -> "${face.author} · amazfitwatchfaces.com"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // A face that was just built is still open in the editor.
        if (face == null || kept) TextButton(onClick = { if (face == null) model.back() else model.edit(face) }) {
            Icon(painterResource(R.drawable.ic_edit), null, Modifier.size(ButtonDefaults.IconSize))
            Text("Edit", Modifier.padding(start = 8.dp))
        }
    }
    if (face == null) return
    if (face.versions.size > 1) {
        ChipRow(20.dp) {
            face.versions.forEach { version ->
                FilterChip(version == state.version, { if (version != state.version) model.choose(face, version) }, { Text(version.name) })
            }
        }
    }
    if (face.source.isNotEmpty()) {
        TextButton(onClick = { if (!openPage(context, face.source)) model.say("No browser found on this phone.") }) { Text("Maker's page") }
    }
}

/** What happened to the local link, so a failed install can be told apart from one Zepp never tried. */
@Composable
private fun InstallStatus(state: FaceState) {
    if (state.online) return
    val text = when (state.serverEvent) {
        FaceServer.Event.SENT -> "Zepp has the face and is sending it."
        FaceServer.Event.WANTS_HTTPS ->
            if (state.maker?.mayGoOnline == false) "Zepp refused this QR code. Use Bluetooth."
            else "Zepp refused this QR code. Use an online link."
        null -> return
    }
    Text(text, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun OtherOptions(state: FaceState, packages: ZpkPackager.Packages, model: FaceViewModel) {
    val context = LocalContext.current
    OutlinedButton(onClick = {
        shareFile(context, exportFile(context, "face.zpk", packages.zpk), "application/octet-stream")
    }, modifier = Modifier.fillMaxWidth()) { Text("Share face file") }
    state.projectZip?.let { zip ->
        OutlinedButton(onClick = {
            shareFile(context, exportFile(context, "face-source.zip", zip), "application/zip")
        }, modifier = Modifier.fillMaxWidth()) { Text("Share editable source") }
    }
    OutlinedButton(onClick = {
        val uri = exportFile(context, "face-device.zip", packages.deviceZip)
        if (!openInGadgetbridge(context, uri)) model.say("Gadgetbridge is not installed.")
    }, modifier = Modifier.fillMaxWidth()) { Text("Open in Gadgetbridge") }
}
