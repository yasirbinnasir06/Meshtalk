package com.meshtalk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.meshtalk.ui.navigation.MeshTalkNavHost
import com.meshtalk.ui.navigation.Routes
import com.meshtalk.ui.theme.MeshTalkTheme
import com.meshtalk.ui.viewmodel.AppState
import com.meshtalk.ui.viewmodel.AppViewModel
import com.meshtalk.ui.viewmodel.appViewModel
import androidx.compose.ui.Modifier

@Composable
fun MeshTalkRoot() {
    val vm = appViewModel { AppViewModel(it.profileRepository, it.settingsRepository) }
    val state by vm.state.collectAsStateWithLifecycle()
    val theme by vm.themeMode.collectAsStateWithLifecycle()

    MeshTalkTheme(theme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (state == AppState.Loading) {
                Box(Modifier.fillMaxSize())
            } else {
                // Decided once, from the first loaded state; later changes are handled inside the NavHost.
                val start = rememberSaveable { if (state == AppState.Ready) Routes.HOME else Routes.WELCOME }
                MeshTalkNavHost(rememberNavController(), start, signedOut = state == AppState.NeedsOnboarding)
            }
        }
    }
}
