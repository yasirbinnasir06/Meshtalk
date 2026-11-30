package com.meshtalk.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.meshtalk.domain.model.UsernameError
import com.meshtalk.domain.model.UsernameValidator
import com.meshtalk.ui.viewmodel.UsernameViewModel
import com.meshtalk.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsernameScreen(onBack: () -> Unit, onCreated: () -> Unit) {
    val vm = appViewModel { UsernameViewModel(it.createProfile) }
    val error = vm.error

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create username") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(24.dp).imePadding()) {
            Text("Choose a name nearby people will see", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "It is stored only on this phone and shared only when you show your pairing QR code.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            OutlinedTextField(
                value = vm.username,
                onValueChange = vm::onUsernameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Username") },
                singleLine = true,
                isError = error != null,
                supportingText = {
                    Text(
                        when (error) {
                            UsernameError.TOO_SHORT -> "At least ${UsernameValidator.MIN_LENGTH} characters"
                            UsernameError.TOO_LONG -> "At most ${UsernameValidator.MAX_LENGTH} characters"
                            UsernameError.INVALID_CHARACTERS -> "Use letters, numbers, spaces, . _ - only"
                            null -> "${UsernameValidator.MIN_LENGTH}–${UsernameValidator.MAX_LENGTH} characters"
                        },
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { vm.submit(onCreated) }),
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { vm.submit(onCreated) },
                enabled = vm.canContinue && !vm.saving,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Continue") }
        }
    }
}
