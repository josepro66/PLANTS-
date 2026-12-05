package com.relojv45.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import com.relojv45.app.data.Prefs
import com.relojv45.app.service.WatchService
import com.relojv45.app.ui.screens.ConnectScreen
import com.relojv45.app.ui.screens.ExtrasScreen
import com.relojv45.app.ui.screens.HistoryScreen
import com.relojv45.app.ui.screens.HomeScreen
import com.relojv45.app.ui.screens.MeasureScreen
import com.relojv45.app.ui.screens.NotificationsScreen
import com.relojv45.app.ui.screens.SettingsScreen
import com.relojv45.app.ui.screens.SetupScreen
import com.relojv45.app.watch.WatchManager

class MainActivity : ComponentActivity() {

    private var hasDevice by mutableStateOf(false)
    private var permissionsOk by mutableStateOf(false)

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            permissionsOk = bluetoothPermissionsGranted()
            if (permissionsOk) startBackground()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hasDevice = Prefs.mac != null
        permissionsOk = bluetoothPermissionsGranted()

        setContent {
            RelojTheme {
                if (!hasDevice) {
                    ConnectScreen(
                        permissionsOk = permissionsOk,
                        onRequestPermissions = ::askPermissions,
                        onPaired = {
                            hasDevice = true
                            startBackground()
                        },
                    )
                } else {
                    MainTabs(
                        onForget = {
                            WatchManager.forget()
                            WatchService.stop(this)
                            hasDevice = false
                        },
                    )
                }
            }
        }
        if (!permissionsOk) askPermissions()
    }

    override fun onResume() {
        super.onResume()
        permissionsOk = bluetoothPermissionsGranted()
        if (permissionsOk && Prefs.mac != null) startBackground()
    }

    private fun startBackground() {
        if (Prefs.mac == null) return
        WatchManager.ensureConnected()
        WatchService.start(this)
    }

    private fun neededPermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list += Manifest.permission.BLUETOOTH_SCAN
            list += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            list += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
        }
        return list.toTypedArray()
    }

    private fun bluetoothPermissionsGranted(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun askPermissions() {
        permLauncher.launch(neededPermissions())
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    INICIO("Inicio", Icons.Filled.Home),
    MEDIR("Medir", Icons.Filled.Favorite),
    HISTORIAL("Historial", Icons.Filled.BarChart),
    AVISOS("Avisos", Icons.Filled.Notifications),
    EXTRAS("Extras", Icons.Filled.Widgets),
    AJUSTES("Ajustes", Icons.Filled.Settings),
}

@Composable
private fun MainTabs(onForget: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var setup by rememberSaveable { mutableStateOf(!Prefs.setupDone) }
    if (setup) {
        Scaffold { padding ->
            Box(Modifier.padding(padding)) {
                SetupScreen(onClose = {
                    Prefs.setupDone = true
                    setup = false
                })
            }
        }
        return
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (Tab.entries[tab]) {
                Tab.INICIO -> HomeScreen(onSetup = { setup = true }, onExtras = { tab = Tab.EXTRAS.ordinal })
                Tab.MEDIR -> MeasureScreen()
                Tab.HISTORIAL -> HistoryScreen()
                Tab.AVISOS -> NotificationsScreen()
                Tab.EXTRAS -> ExtrasScreen()
                Tab.AJUSTES -> SettingsScreen(onForget = onForget)
            }
        }
    }
}
