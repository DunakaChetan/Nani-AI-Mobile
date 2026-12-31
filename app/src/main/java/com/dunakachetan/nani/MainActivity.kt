package com.dunakachetan.nani

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dunakachetan.nani.ui.MobileScreen
import com.dunakachetan.nani.ui.NaniViewModel
import com.dunakachetan.nani.ui.screens.ChatScreen
import com.dunakachetan.nani.ui.screens.CloudBrainScreen
import com.dunakachetan.nani.ui.screens.MemoriesAndSchedulesScreen
import com.dunakachetan.nani.ui.screens.SettingsScreen
import com.dunakachetan.nani.ui.screens.VoiceModeScreen
import com.dunakachetan.nani.ui.theme.NaniTheme

class MainActivity : ComponentActivity() {
    private val vm: NaniViewModel by viewModels()

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions recorded by OS */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        preferHighestRefreshRate()

        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permLauncher.launch(perms.toTypedArray())

        setContent {
            NaniTheme {
                val screen by vm.currentScreen.collectAsState()
                when (screen) {
                    MobileScreen.CHAT -> ChatScreen(vm)
                    MobileScreen.VOICE -> VoiceModeScreen(vm)
                    MobileScreen.CLOUD_BRAIN -> CloudBrainScreen(vm)
                    MobileScreen.SETTINGS -> SettingsScreen(vm)
                    MobileScreen.MEMORIES -> MemoriesAndSchedulesScreen(vm)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
    }

    private fun preferHighestRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val disp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay
                val bestMode = disp?.supportedModes?.maxByOrNull { it.refreshRate }
                if (bestMode != null && bestMode.refreshRate >= 90f) {
                    val lp = window.attributes
                    lp.preferredDisplayModeId = bestMode.modeId
                    window.attributes = lp
                }
            }
        }
    }
}
