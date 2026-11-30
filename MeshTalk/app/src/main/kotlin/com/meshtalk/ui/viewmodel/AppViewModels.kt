package com.meshtalk.ui.viewmodel

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.meshtalk.AppContainer
import com.meshtalk.MeshTalkApp

/** Creates a ViewModel scoped to the current NavBackStackEntry/Activity using the manual DI container. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(noinline create: (AppContainer) -> VM): VM {
    val container = (LocalContext.current.applicationContext as MeshTalkApp).container
    return viewModel(factory = viewModelFactory { initializer { create(container) } })
}
