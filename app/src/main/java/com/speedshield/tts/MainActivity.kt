package com.speedshield.tts

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.speedshield.tts.ui.CameraDatabaseScreen
import com.speedshield.tts.ui.DashboardScreen
import com.speedshield.tts.ui.MainViewModel
import com.speedshield.tts.ui.TtsSettingsScreen
import com.speedshield.tts.ui.theme.SlateSurface
import com.speedshield.tts.ui.theme.SpeedShieldTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            SpeedShieldTheme {
                val radarState by viewModel.radarState.collectAsState()
                val settings by viewModel.settings.collectAsState()
                val ttsStatus by viewModel.ttsStatus.collectAsState()
                val cameras by viewModel.cameras.collectAsState()
                val dbFeedback by viewModel.dbFeedback.collectAsState()

                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                var hasLocPerm by remember { mutableStateOf(checkLocationGranted()) }
                var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(this)) }

                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasLocPerm = checkLocationGranted()
                            hasOverlayPerm = Settings.canDrawOverlays(this@MainActivity)
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    hasLocPerm = checkLocationGranted()
                    if (hasLocPerm) {
                        viewModel.startRadarService()
                    }
                }

                val requestLocationAndNotif = {
                    val perms = buildList {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.toTypedArray()
                    permissionLauncher.launch(perms)
                }

                val requestOverlay = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }

                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    text = when (selectedTab) {
                                        0 -> "自訂語音神盾"
                                        1 -> "自訂 TTS 引擎與播報台詞"
                                        else -> "警政署與自訂測速資料庫"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = SlateSurface
                            )
                        )
                    },
                    bottomBar = {
                        NavigationBar(containerColor = SlateSurface) {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Default.Speed, contentDescription = null) },
                                label = { Text("行車儀表") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Default.RecordVoiceOver, contentDescription = null) },
                                label = { Text("自訂 TTS") }
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Default.CloudDownload, contentDescription = null) },
                                label = { Text("測速點位庫") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (selectedTab) {
                            0 -> DashboardScreen(
                                radarState = radarState,
                                settings = settings,
                                totalCameraCount = cameras.size,
                                hasLocationPermission = hasLocPerm,
                                hasOverlayPermission = hasOverlayPerm,
                                onRequestLocationPermission = requestLocationAndNotif,
                                onRequestOverlayPermission = requestOverlay,
                                onStartService = { viewModel.startRadarService() },
                                onStopService = { viewModel.stopRadarService() },
                                onToggleSimulation = { viewModel.toggleSimulation() },
                                onToggleMute = { viewModel.toggleMute() },
                                onToggleFloatingHud = { viewModel.setFloatingHudEnabled(it) },
                                onMinimizeToFloatingHud = { moveTaskToBack(true) }
                            )

                            1 -> TtsSettingsScreen(
                                settings = settings,
                                ttsStatus = ttsStatus,
                                onSelectEngine = { viewModel.selectTtsEngine(it) },
                                onSelectVoice = { viewModel.selectTtsVoice(it) },
                                onUpdateRatePitch = { r, p -> viewModel.updateSpeechRateAndPitch(r, p) },
                                onRescanEngines = { viewModel.rescanTtsEngines() },
                                onPreviewTemplate = { viewModel.previewTemplate(it) },
                                onSaveTemplates = { a, c, o, p, n ->
                                    viewModel.saveTemplates(a, c, o, p, n)
                                },
                                onResetTemplates = { viewModel.resetDefaultTemplates() },
                                onUpdateRadarPrefs = { u, h, f, tol, head, beep, chime ->
                                    viewModel.updateRadarPreferences(u, h, f, tol, head, beep, chime)
                                }
                            )

                            2 -> CameraDatabaseScreen(
                                cameras = cameras,
                                radarState = radarState,
                                feedback = dbFeedback,
                                onSyncNpa = { viewModel.syncTaiwanNpaOpenData() },
                                onImportFile = { uri, merge -> viewModel.importCamerasFromUri(uri, merge) },
                                onExportFile = { uri -> viewModel.exportCamerasToUri(uri) },
                                onAddManualCamera = { lat, lon, limit, road, dir, type ->
                                    viewModel.addManualCamera(lat, lon, limit, road, dir, type)
                                },
                                onPreviewCameraVoice = { viewModel.previewSpecificCamera(it) },
                                onDeleteCamera = { viewModel.deleteCamera(it) }
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkLocationGranted(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }
}
