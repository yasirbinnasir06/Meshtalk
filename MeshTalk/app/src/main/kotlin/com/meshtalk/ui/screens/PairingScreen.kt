package com.meshtalk.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.meshtalk.ui.components.QrScanner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.meshtalk.domain.model.AddContactResult
import com.meshtalk.ui.viewmodel.PairingViewModel
import com.meshtalk.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(onBack: () -> Unit) {
    val vm = appViewModel { PairingViewModel(it.profileRepository, it.addContactFromPairingCode) }
    val profile by vm.profile.collectAsStateWithLifecycle()
    val code by vm.myCode.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    var pasted by remember { mutableStateOf("") }
    val context = LocalContext.current
    var scanning by remember { mutableStateOf(false) }
    var cameraDenied by remember { mutableStateOf(false) }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraDenied = !granted
        scanning = granted
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("QR pairing") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Your pairing code", style = MaterialTheme.typography.titleMedium)
            Text(
                "Let the other person see this code in person. It contains only your name and a random ID.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            code?.let { payload ->
                val bitmap = remember(payload) { generateQr(payload) }
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Your pairing QR code",
                    modifier = Modifier.size(240.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(8.dp),
                )
                Text(profile?.username.orEmpty(), style = MaterialTheme.typography.titleSmall)
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Both people must scan each other", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Your code contains your encryption key. Scanning it in person is how MeshTalk knows a message really " +
                            "comes from you. Show your code, scan theirs, and have them scan yours.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (scanning) {
                Text("Point the camera at their QR code", style = MaterialTheme.typography.titleMedium)
                QrScanner(
                    onCode = { vm.add(it); scanning = false },
                    modifier = Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(16.dp)),
                )
                TextButton(onClick = { scanning = false }) { Text("Cancel scanning") }
            } else {
                Button(
                    onClick = {
                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                        if (granted) scanning = true else cameraLauncher.launch(Manifest.permission.CAMERA)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Scan their QR code") }
                if (cameraDenied) {
                    Text(
                        "Camera permission was denied. You can still paste a pairing code below.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Text("Or paste a pairing code", style = MaterialTheme.typography.titleMedium, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                value = pasted,
                onValueChange = { pasted = it; vm.clearResult() },
                label = { Text("Paste pairing code") },
                placeholder = { Text("meshtalk://pair?…") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
            )
            Button(onClick = { vm.add(pasted) }, enabled = pasted.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("Add contact")
            }
            result?.let {
                Text(
                    when (it) {
                        AddContactResult.ADDED -> "Contact added."
                        AddContactResult.INVALID_CODE -> "That is not a valid MeshTalk pairing code."
                        AddContactResult.OWN_CODE -> "That is your own code."
                    },
                    color = if (it == AddContactResult.ADDED) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }

            code?.let {
                Text("Your code as text", style = MaterialTheme.typography.labelLarge, modifier = Modifier.fillMaxWidth())
                SelectionContainer {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Renders [content] as a black-on-white QR bitmap (always light background so it scans in dark theme). */
private fun generateQr(content: String, sizePx: Int = 720): Bitmap {
    val hints = mapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val pixels = IntArray(sizePx * sizePx)
    for (y in 0 until sizePx) {
        for (x in 0 until sizePx) {
            pixels[y * sizePx + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
        }
    }
    return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
}
