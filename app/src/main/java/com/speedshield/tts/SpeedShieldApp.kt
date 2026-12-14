package com.speedshield.tts

import android.app.Application
import com.speedshield.tts.data.CameraRepository
import com.speedshield.tts.data.SettingsRepository
import com.speedshield.tts.engine.RadarAlertEngine
import com.speedshield.tts.tts.CustomTtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class SpeedShieldApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var cameraRepository: CameraRepository
        private set
    lateinit var radarEngine: RadarAlertEngine
        private set
    lateinit var ttsManager: CustomTtsManager
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        cameraRepository = CameraRepository(this)
        radarEngine = RadarAlertEngine()
        ttsManager = CustomTtsManager(this)

        appScope.launch {
            cameraRepository.initialize()
        }

        // 持續同步使用者在設定頁面選擇的 TTS 引擎、音色、語速與音調
        appScope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                ttsManager.applySettings(
                    enginePackage = settings.ttsEnginePackage,
                    voiceName = settings.ttsVoiceName,
                    rate = settings.speechRate,
                    pitch = settings.speechPitch,
                    mute = settings.muteVoice
                )
            }
        }
    }
}
