package com.speedshield.tts.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedshield.tts.SpeedShieldApp
import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.engine.RadarAlertEngine
import com.speedshield.tts.engine.RadarUiState
import com.speedshield.tts.model.CameraType
import com.speedshield.tts.model.DirectionParser
import com.speedshield.tts.model.SpeedCamera
import com.speedshield.tts.service.RadarForegroundService
import com.speedshield.tts.tts.TtsStatusState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class DbFeedbackState(
    val isLoading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SpeedShieldApp

    val radarState: StateFlow<RadarUiState> = app.radarEngine.uiState
    val ttsStatus: StateFlow<TtsStatusState> = app.ttsManager.status
    val cameras: StateFlow<List<SpeedCamera>> = app.cameraRepository.cameras

    val settings: StateFlow<AppSettings> = app.settingsRepository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings()
    )

    private val _dbFeedback = MutableStateFlow(DbFeedbackState())
    val dbFeedback: StateFlow<DbFeedbackState> = _dbFeedback.asStateFlow()

    fun startRadarService() {
        val intent = Intent(app, RadarForegroundService::class.java).apply {
            action = RadarForegroundService.ACTION_START
        }
        ContextCompat.startForegroundService(app, intent)
    }

    fun stopRadarService() {
        val intent = Intent(app, RadarForegroundService::class.java).apply {
            action = RadarForegroundService.ACTION_STOP
        }
        app.startService(intent)
    }

    fun toggleSimulation() {
        val action = if (radarState.value.isSimulating) {
            RadarForegroundService.ACTION_STOP_SIMULATION
        } else {
            RadarForegroundService.ACTION_START_SIMULATION
        }
        val intent = Intent(app, RadarForegroundService::class.java).apply {
            this.action = action
        }
        ContextCompat.startForegroundService(app, intent)
    }

    fun toggleMute() {
        viewModelScope.launch {
            app.settingsRepository.updateTtsConfig(mute = !settings.value.muteVoice)
        }
    }

    fun setFloatingHudEnabled(enabled: Boolean) {
        viewModelScope.launch {
            app.settingsRepository.updateRadarConfig(floatingHudEnabled = enabled)
        }
    }

    // ---- TTS 設定操作 ----

    fun selectTtsEngine(packageName: String) {
        viewModelScope.launch {
            app.settingsRepository.updateTtsConfig(
                enginePackage = packageName,
                voiceName = ""
            )
        }
    }

    fun selectTtsVoice(voiceName: String) {
        viewModelScope.launch {
            app.settingsRepository.updateTtsConfig(voiceName = voiceName)
        }
    }

    fun updateSpeechRateAndPitch(rate: Float, pitch: Float) {
        viewModelScope.launch {
            app.settingsRepository.updateTtsConfig(rate = rate, pitch = pitch)
        }
    }

    fun rescanTtsEngines() {
        app.ttsManager.initEngine(settings.value.ttsEnginePackage)
    }

    fun previewTemplate(template: String) {
        val sampleCam = cameras.value.firstOrNull() ?: SpeedCamera(
            id = "sample",
            latitude = 25.0686,
            longitude = 121.5372,
            speedLimit = 70,
            type = CameraType.FIXED_SPEED,
            bearing = 180f,
            directionText = "往南",
            road = "臺北市建國高架道路"
        )
        val rendered = RadarAlertEngine.renderTemplate(
            template = template,
            camera = sampleCam,
            distanceMeters = 400,
            currentSpeedKmh = 76
        )
        app.radarEngine.recordSpokenMessage(rendered)
        app.ttsManager.speak(rendered, flushQueue = true, forceEvenIfMuted = true)
    }

    fun previewSpecificCamera(camera: SpeedCamera) {
        val tpl = if (camera.speedLimit > 0) {
            settings.value.templateApproach
        } else {
            settings.value.templateNoLimit
        }
        val rendered = RadarAlertEngine.renderTemplate(
            template = tpl,
            camera = camera,
            distanceMeters = 450,
            currentSpeedKmh = camera.speedLimit
        )
        app.radarEngine.recordSpokenMessage(rendered)
        app.ttsManager.speak(rendered, flushQueue = true, forceEvenIfMuted = true)
    }

    fun saveTemplates(
        approach: String,
        closer: String,
        overspeed: String,
        passed: String,
        noLimit: String
    ) {
        viewModelScope.launch {
            app.settingsRepository.updateTemplates(
                approach = approach,
                closer = closer,
                overspeed = overspeed,
                passed = passed,
                noLimit = noLimit
            )
        }
    }

    fun resetDefaultTemplates() {
        viewModelScope.launch {
            app.settingsRepository.resetTemplates()
        }
    }

    fun updateRadarPreferences(
        urbanWarnMeters: Int? = null,
        highwayWarnMeters: Int? = null,
        finalWarnMeters: Int? = null,
        overspeedToleranceKmh: Int? = null,
        headingFilterEnabled: Boolean? = null,
        overspeedBeepEnabled: Boolean? = null,
        passChimeEnabled: Boolean? = null
    ) {
        viewModelScope.launch {
            app.settingsRepository.updateRadarConfig(
                urbanWarnMeters = urbanWarnMeters,
                highwayWarnMeters = highwayWarnMeters,
                finalWarnMeters = finalWarnMeters,
                overspeedToleranceKmh = overspeedToleranceKmh,
                headingFilterEnabled = headingFilterEnabled,
                overspeedBeepEnabled = overspeedBeepEnabled,
                passChimeEnabled = passChimeEnabled
            )
        }
    }

    // ---- 測速資料庫同步與自訂匯入操作 ----

    fun syncTaiwanNpaOpenData() {
        viewModelScope.launch {
            _dbFeedback.value = DbFeedbackState(isLoading = true, message = "正在連線至內政部警政署開放資料平台...")
            val result = app.cameraRepository.syncFromTaiwanNpa()
            result.onSuccess { summary ->
                _dbFeedback.value = DbFeedbackState(
                    isLoading = false,
                    message = summary.message,
                    isError = false
                )
            }.onFailure { err ->
                _dbFeedback.value = DbFeedbackState(
                    isLoading = false,
                    message = "警政署資料同步失敗：${err.localizedMessage ?: "請檢查網路連線"}",
                    isError = true
                )
            }
        }
    }

    fun importCamerasFromUri(uri: Uri, mergeWithExisting: Boolean) {
        viewModelScope.launch {
            _dbFeedback.value = DbFeedbackState(isLoading = true, message = "正在解析匯入檔案...")
            val readResult = runCatching {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                        ?: error("無法讀取所選檔案")
                }
            }

            readResult.onSuccess { rawContent ->
                app.cameraRepository.importCustomContent(
                    rawContent = rawContent,
                    mergeWithExisting = mergeWithExisting
                ).onSuccess { summary ->
                    _dbFeedback.value = DbFeedbackState(
                        isLoading = false,
                        message = summary.message,
                        isError = false
                    )
                }.onFailure { err ->
                    _dbFeedback.value = DbFeedbackState(
                        isLoading = false,
                        message = "匯入解析失敗：${err.localizedMessage}",
                        isError = true
                    )
                }
            }.onFailure { err ->
                _dbFeedback.value = DbFeedbackState(
                    isLoading = false,
                    message = "檔案開啟失敗：${err.localizedMessage}",
                    isError = true
                )
            }
        }
    }

    fun exportCamerasToUri(uri: Uri) {
        viewModelScope.launch {
            _dbFeedback.value = DbFeedbackState(isLoading = true, message = "正在匯出點位 JSON...")
            runCatching {
                val jsonText = app.cameraRepository.exportAllAsJson()
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)
                        ?.bufferedWriter(Charsets.UTF_8)
                        ?.use { it.write(jsonText) }
                        ?: error("無法寫入目標檔案")
                }
            }.onSuccess {
                _dbFeedback.value = DbFeedbackState(
                    isLoading = false,
                    message = "成功匯出 ${cameras.value.size} 筆點位至 JSON 檔案",
                    isError = false
                )
            }.onFailure { err ->
                _dbFeedback.value = DbFeedbackState(
                    isLoading = false,
                    message = "匯出失敗：${err.localizedMessage}",
                    isError = true
                )
            }
        }
    }

    fun addManualCamera(
        latitude: Double,
        longitude: Double,
        speedLimit: Int,
        road: String,
        directionText: String,
        type: CameraType
    ) {
        viewModelScope.launch {
            val cam = SpeedCamera(
                id = "manual-${UUID.randomUUID().toString().take(8)}",
                latitude = latitude,
                longitude = longitude,
                speedLimit = speedLimit,
                type = type,
                bearing = DirectionParser.parseBearingFromText(directionText),
                directionText = directionText.ifBlank { "雙向" },
                road = road.ifBlank { "自訂新增測速點" },
                source = "CUSTOM"
            )
            app.cameraRepository.addCustomCamera(cam)
            _dbFeedback.value = DbFeedbackState(
                isLoading = false,
                message = "已新增自訂點位：${cam.road} (速限 ${cam.speedLimit} km/h)",
                isError = false
            )
        }
    }

    fun deleteCamera(id: String) {
        viewModelScope.launch {
            app.cameraRepository.deleteCamera(id)
        }
    }
}
