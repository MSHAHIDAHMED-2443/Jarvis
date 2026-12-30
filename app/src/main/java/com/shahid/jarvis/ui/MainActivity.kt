package com.shahid.jarvis.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.shahid.jarvis.data.SecureSettingsRepository
import com.shahid.jarvis.service.JarvisForegroundService
import com.shahid.jarvis.ui.screens.HomeScreen
import com.shahid.jarvis.ui.screens.OnboardingScreen
import com.shahid.jarvis.ui.screens.SettingsScreen
import com.shahid.jarvis.ui.theme.JarvisTheme

class MainActivity : ComponentActivity() {

    private lateinit var settingsRepo: SecureSettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settingsRepo = SecureSettingsRepository.getInstance(this)

        setContent {
            JarvisTheme {
                val settings by settingsRepo.settings.collectAsState()
                val navController = rememberNavController()
                val startRoute = if (settings.onboardingCompleted) "home" else "onboarding"

                NavHost(navController = navController, startDestination = startRoute) {
                    composable("onboarding") {
                        OnboardingScreen(
                            onContinue = {
                                settingsRepo.update { it.copy(onboardingCompleted = true) }
                                runCatching {
                                    JarvisForegroundService.sendAction(
                                        this@MainActivity,
                                        JarvisForegroundService.ACTION_START
                                    )
                                }
                                navController.navigate("home") {
                                    popUpTo("onboarding") { inclusive = true }
                                }
                            }
                        )
                    }
                    composable("home") {
                        HomeScreen(
                            settings = settings,
                            onOpenSettings = { navController.navigate("settings") },
                            onOpenPermissions = { navController.navigate("onboarding") }
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            settings = settings,
                            onSave = { updated -> settingsRepo.update { updated } },
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (settingsRepo.current.onboardingCompleted) {
            runCatching {
                JarvisForegroundService.sendAction(this, JarvisForegroundService.ACTION_REFRESH_OVERLAY)
            }
        }
    }
}
