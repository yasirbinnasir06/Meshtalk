package com.meshtalk.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.meshtalk.ui.screens.ChatScreen
import com.meshtalk.ui.screens.DevicesScreen
import com.meshtalk.ui.screens.HomeScreen
import com.meshtalk.ui.screens.PairingScreen
import com.meshtalk.ui.screens.PrivacyScreen
import com.meshtalk.ui.screens.UsernameScreen
import com.meshtalk.ui.screens.WelcomeScreen

object Routes {
    const val WELCOME = "welcome"
    const val USERNAME = "username"
    const val HOME = "home"
    const val CHAT = "chat/{contactId}"
    const val DEVICES = "devices"
    const val PAIRING = "pairing"
    const val PRIVACY = "privacy"
    fun chat(contactId: String) = "chat/$contactId"
}

@Composable
fun MeshTalkNavHost(nav: NavHostController, startDestination: String, signedOut: Boolean) {
    // If the user deletes all data while deep in the app, return to the welcome screen.
    LaunchedEffect(signedOut) {
        if (signedOut) {
            val route = nav.currentBackStackEntry?.destination?.route
            if (route != Routes.WELCOME && route != Routes.USERNAME) {
                nav.navigate(Routes.WELCOME) { popUpTo(nav.graph.id) { inclusive = true } }
            }
        }
    }

    NavHost(navController = nav, startDestination = startDestination) {
        composable(Routes.WELCOME) {
            WelcomeScreen(onGetStarted = { nav.navigate(Routes.USERNAME) })
        }
        composable(Routes.USERNAME) {
            UsernameScreen(
                onBack = { nav.popBackStack() },
                onCreated = { nav.navigate(Routes.HOME) { popUpTo(nav.graph.id) { inclusive = true } } },
            )
        }
        composable(Routes.HOME) {
            HomeScreen(
                onOpenChat = { nav.navigate(Routes.chat(it)) },
                onOpenDevices = { nav.navigate(Routes.DEVICES) },
                onOpenPairing = { nav.navigate(Routes.PAIRING) },
                onOpenPrivacy = { nav.navigate(Routes.PRIVACY) },
            )
        }
        composable(Routes.CHAT, arguments = listOf(navArgument("contactId") { type = NavType.StringType })) { entry ->
            ChatScreen(contactId = entry.arguments?.getString("contactId").orEmpty(), onBack = { nav.popBackStack() })
        }
        composable(Routes.DEVICES) { DevicesScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.PAIRING) { PairingScreen(onBack = { nav.popBackStack() }) }
        composable(Routes.PRIVACY) { PrivacyScreen(onBack = { nav.popBackStack() }) }
    }
}
