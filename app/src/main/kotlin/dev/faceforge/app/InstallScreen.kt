package dev.faceforge.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun InstallScreen(state: FaceState, model: FaceViewModel, onSettings: () -> Unit) {
    val context = LocalContext.current
    val packages = state.packages ?: return
    val askBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { model.findWatch() }

    Scaffold(topBar = { MainBar(onSettings) }) { insets ->
        Box(Modifier.fillMaxSize().padding(insets)) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Install", style = MaterialTheme.typography.headlineMedium)
                state.preview?.let {
                    Image(it.asImageBitmap(), "Preview of the watch face", Modifier.size(260.dp).clip(CircleShape).align(Alignment.CenterHorizontally))
                }
                state.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }

                ZeppSection(state, model)
                HorizontalDivider()

                Text("With Gadgetbridge", style = MaterialTheme.typography.titleLarge)
                Text("Sends the face over Bluetooth with no upload. The watch must already be paired with Gadgetbridge instead of Zepp.")
                Button(
                    onClick = {
                        val uri = exportFile(context, "face-device.zip", packages.deviceZip)
                        if (!openInGadgetbridge(context, uri)) model.say("Gadgetbridge is not installed.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open in Gadgetbridge") }
                TextButton(onClick = {
                    askBluetooth.launch(WatchFinder.PERMISSIONS)
                }) { Text("Check that the watch is nearby") }
                state.watch?.let { Text(describe(it)) }
                HorizontalDivider()

                Text("Files", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = {
                    shareFile(context, exportFile(context, "face.zab", packages.zab), "application/octet-stream")
                }, modifier = Modifier.fillMaxWidth()) { Text("Share package (.zab)") }
                OutlinedButton(onClick = {
                    shareFile(context, exportFile(context, "face.zpk", packages.zpk), "application/octet-stream")
                }, modifier = Modifier.fillMaxWidth()) { Text("Share package (.zpk)") }
                state.projectZip?.let { zip ->
                    OutlinedButton(onClick = {
                        shareFile(context, exportFile(context, "face-source.zip", zip), "application/zip")
                    }, modifier = Modifier.fillMaxWidth()) { Text("Share editable source") }
                }
                TextButton(onClick = model::back) { Text("Back to editing") }
            }
            state.busy?.let { BusyOverlay(it) }
        }
    }
}

@Composable
private fun ZeppSection(state: FaceState, model: FaceViewModel) {
    val context = LocalContext.current
    var repository by remember { mutableStateOf("MrMEC/AmazWatch") }
    var token by remember { mutableStateOf("") } // memory only, never written to disk

    Text("With the Zepp app", style = MaterialTheme.typography.titleLarge)
    val qrText = state.qrText
    if (qrText == null) {
        Text("Zepp downloads the face from a web address. This puts it in a public GitHub repository of yours, where anyone can see it, and makes the QR code.")
        OutlinedTextField(repository, { repository = it }, label = { Text("Repository (owner/name)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            token, { token = it }, label = { Text("GitHub token") }, singleLine = true,
            supportingText = { Text("Fine-grained, this repository only, Contents: read and write. Not saved.") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { model.publish(repository, token) },
            enabled = repository.isNotBlank() && token.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Upload publicly and make QR code") }
    } else {
        val qr = remember(qrText) { qrBitmap(qrText) }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Image(qr.asImageBitmap(), "Install QR code", Modifier.size(240.dp))
        }
        Button(
            onClick = {
                model.say(
                    runCatching { saveToGallery(context, qr, "faceforge-${System.currentTimeMillis()}.png") }
                        .fold({ "QR code saved to Pictures/AmazWatch." }, { it.message ?: "Could not save the QR code." }),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save QR code to gallery") }
        Text(
            "1. In Zepp, open your profile (on newer versions, your picture on the Home tab), then Settings, About, and tap the Zepp logo seven times.\n" +
                "2. Open Profile, your watch, Developer Mode, then +, Scan.\n" +
                "3. Use the gallery button there and pick the saved QR code.",
        )
    }
}

private fun describe(result: WatchFinder.Result): String = when (result) {
    is WatchFinder.Result.Found -> "Found ${result.name}" + if (result.paired) ", paired with this phone." else ". It is not paired with this phone."
    WatchFinder.Result.NotFound -> "Watch not found. Keep it close and try again."
    WatchFinder.Result.BluetoothOff -> "Bluetooth is off."
    WatchFinder.Result.PermissionMissing -> "Allow Nearby devices for AmazWatch in Android settings to look for the watch."
    is WatchFinder.Result.ScanFailed -> "Android could not start the scan (code ${result.code})."
}
