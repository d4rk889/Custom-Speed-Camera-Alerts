package com.speedshield.tts.engine

import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.model.SpeedCamera
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

enum class AlertEventType {
    APPROACH,
    CLOSER,
    OVERSPEED,
    PASSED
}

data class ActiveCameraAlert(
    val camera: SpeedCamera,
    val distanceMeters: Int,
    val warnRangeMeters: Int,
    val progressFraction: Float,
    val isOverspeed: Boolean
)

data class RadarUiState(
    val isServiceRunning: Boolean = false,
    val isSimulating: Boolean = false,
    val hasGpsFix: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedKmh: Int = 0,
    val bearing: Float? = null,
    val accuracyMeters: Int? = null,
    val activeAlert: ActiveCameraAlert? = null,
    val nearbyWithin3KmCount: Int = 0,
    val lastSpokenMessage: String = "尚未觸發語音播報"
)

data class TriggeredAlertAction(
    val eventType: AlertEventType,
    val speechText: String?,
    val playBeepTone: Boolean = false,
    val playPassChime: Boolean = false
)

class RadarAlertEngine {

    private val _uiState = MutableStateFlow(RadarUiState())
    val uiState: StateFlow<RadarUiState> = _uiState.asStateFlow()

    // 目前鎖定追蹤中的測速點狀態
    private var trackedCameraId: String? = null
    private var minTrackedDistance: Double = Double.MAX_VALUE
    private var triggeredApproach = false
    private var triggeredCloser = false
    private var lastOverspeedSpeechAtMs = 0L
    private var lastOverspeedBeepAtMs = 0L
    private val recentlyPassedCooldown = mutableMapOf<String, Long>()

    fun setServiceRunning(running: Boolean) {
        _uiState.value = _uiState.value.copy(isServiceRunning = running)
        if (!running) {
            resetTracking()
            _uiState.value = RadarUiState(isServiceRunning = false)
        }
    }

    fun setSimulating(simulating: Boolean) {
        _uiState.value = _uiState.value.copy(isSimulating = simulating)
        if (!simulating) {
            resetTracking()
        }
    }

    fun recordSpokenMessage(message: String) {
        _uiState.value = _uiState.value.copy(lastSpokenMessage = message)
    }

    fun resetTracking() {
        trackedCameraId = null
        minTrackedDistance = Double.MAX_VALUE
        triggeredApproach = false
        triggeredCloser = false
        _uiState.value = _uiState.value.copy(activeAlert = null)
    }

    /**
     * 每次收到新 GPS 位置時呼叫，回傳本次需要執行的語音或音效動作清單
     */
    fun processLocationUpdate(
        latitude: Double,
        longitude: Double,
        speedMetersPerSec: Float,
        bearingDeg: Float?,
        accuracyMeters: Float?,
        cameras: List<SpeedCamera>,
        settings: AppSettings,
        nowMs: Long = System.currentTimeMillis()
    ): List<TriggeredAlertAction> {
        val actions = mutableListOf<TriggeredAlertAction>()
        val speedKmh = ((speedMetersPerSec * 3.6f).coerceAtLeast(0f)).roundToInt()
        val effectiveBearing = if (speedKmh >= 5) bearingDeg else _uiState.value.bearing

        // 清除超過 45 秒的已通過冷卻紀錄
        recentlyPassedCooldown.entries.removeAll { nowMs - it.value > 45_000L }

        // 1. 檢查先前已鎖定且曾播報過的測速點是否「剛剛通過」
        val previousId = trackedCameraId
        if (previousId != null && triggeredApproach) {
            val prevCam = cameras.firstOrNull { it.id == previousId }
            if (prevCam != null) {
                val distToPrev = GeoMath.distanceMeters(latitude, longitude, prevCam.latitude, prevCam.longitude)
                val bearingToPrev = GeoMath.bearingDegrees(latitude, longitude, prevCam.latitude, prevCam.longitude)
                val isNowBehind = effectiveBearing != null &&
                    GeoMath.angleDifference(effectiveBearing, bearingToPrev) > 95f &&
                    minTrackedDistance < 180.0
                val isMovingAwayAfterClosePass = minTrackedDistance < 85.0 && distToPrev > minTrackedDistance + 25.0

                if (isNowBehind || isMovingAwayAfterClosePass) {
                    recentlyPassedCooldown[previousId] = nowMs
                    val passSpeech = settings.templatePassed.trim().takeIf { it.isNotEmpty() }?.let {
                        renderTemplate(it, prevCam, distToPrev.roundToInt(), speedKmh)
                    }
                    actions.add(
                        TriggeredAlertAction(
                            eventType = AlertEventType.PASSED,
                            speechText = passSpeech,
                            playPassChime = settings.passChimeEnabled
                        )
                    )
                    resetTracking()
                }
            } else {
                resetTracking()
            }
        }

        // 2. 篩選附近 3 公里點位與前方有效預警範圍內的最佳目標測速點
        var nearby3Km = 0
        var bestCandidate: Pair<SpeedCamera, Double>? = null

        for (cam in cameras) {
            // 快速經緯度粗篩 (約 ±3.5km)，大幅節省數千筆警政署點位運算耗電
            if (kotlin.math.abs(cam.latitude - latitude) > 0.035 ||
                kotlin.math.abs(cam.longitude - longitude) > 0.035
            ) {
                continue
            }

            val dist = GeoMath.distanceMeters(latitude, longitude, cam.latitude, cam.longitude)
            if (dist <= 3000.0) nearby3Km++

            if (cam.id in recentlyPassedCooldown) continue

            val warnRange = getWarnRangeForCamera(cam, speedKmh, settings).toDouble()
            if (dist > warnRange) continue

            // 若車輛移動中且具有方向角，執行神盾雙錐角過濾：
            // (A) 測速點必須位於車頭前方 ±48 度扇形內（避免平行道路或後方點位誤報）
            // (B) 若開啟方向過濾且點位有單向角度，車頭方向須與取締方向相差 ±58 度內（避免對向車道誤報）
            if (effectiveBearing != null && speedKmh >= 6) {
                val bearingToCam = GeoMath.bearingDegrees(latitude, longitude, cam.latitude, cam.longitude)
                val aheadAngle = GeoMath.angleDifference(effectiveBearing, bearingToCam)
                if (aheadAngle > 48f) continue

                if (settings.headingFilterEnabled && cam.bearing != null) {
                    val headingDiff = GeoMath.angleDifference(effectiveBearing, cam.bearing)
                    if (headingDiff > 58f) continue
                }
            }

            if (bestCandidate == null || dist < bestCandidate.second) {
                bestCandidate = cam to dist
            }
        }

        // 3. 更新目標鎖定與觸發多階段語音 / 超速警示
        var activeAlert: ActiveCameraAlert? = null
        if (bestCandidate != null) {
            val (cam, dist) = bestCandidate
            val distInt = dist.roundToInt()
            val warnRange = getWarnRangeForCamera(cam, speedKmh, settings)

            if (cam.id != trackedCameraId) {
                trackedCameraId = cam.id
                minTrackedDistance = dist
                triggeredApproach = false
                triggeredCloser = false
            } else if (dist < minTrackedDistance) {
                minTrackedDistance = dist
            }

            val isOverspeed = cam.speedLimit > 0 &&
                speedKmh > (cam.speedLimit + settings.overspeedToleranceKmh)

            // 階段一：初次進入預警距離播報
            if (!triggeredApproach) {
                triggeredApproach = true
                // 若一開始進入時就已經小於最後提醒距離，直接標記階段二避免連唸兩句
                if (distInt <= settings.finalWarnMeters) {
                    triggeredCloser = true
                }
                val tpl = if (cam.speedLimit > 0) settings.templateApproach else settings.templateNoLimit
                val speech = renderTemplate(tpl, cam, distInt, speedKmh)
                actions.add(
                    TriggeredAlertAction(
                        eventType = AlertEventType.APPROACH,
                        speechText = speech
                    )
                )
            } else if (!triggeredCloser && distInt <= settings.finalWarnMeters) {
                // 階段二：接近至最後提醒距離 (預設 200m)
                triggeredCloser = true
                if (cam.speedLimit > 0 && settings.templateCloser.isNotBlank()) {
                    val speech = renderTemplate(settings.templateCloser, cam, distInt, speedKmh)
                    actions.add(
                        TriggeredAlertAction(
                            eventType = AlertEventType.CLOSER,
                            speechText = speech
                        )
                    )
                }
            }

            // 超速警示音與超速語音（具備冷卻時間避免洗版重疊）
            if (isOverspeed) {
                val shouldSpeakOverspeed = actions.isEmpty() &&
                    settings.templateOverspeed.isNotBlank() &&
                    (nowMs - lastOverspeedSpeechAtMs >= 10_000L)
                val shouldBeep = settings.overspeedBeepEnabled &&
                    (nowMs - lastOverspeedBeepAtMs >= 2_200L)

                if (shouldSpeakOverspeed || shouldBeep) {
                    val speech = if (shouldSpeakOverspeed) {
                        lastOverspeedSpeechAtMs = nowMs
                        renderTemplate(settings.templateOverspeed, cam, distInt, speedKmh)
                    } else {
                        null
                    }
                    if (shouldBeep) {
                        lastOverspeedBeepAtMs = nowMs
                    }
                    actions.add(
                        TriggeredAlertAction(
                            eventType = AlertEventType.OVERSPEED,
                            speechText = speech,
                            playBeepTone = shouldBeep
                        )
                    )
                }
            }

            val progress = (1f - (dist.toFloat() / warnRange.toFloat())).coerceIn(0.05f, 1f)
            activeAlert = ActiveCameraAlert(
                camera = cam,
                distanceMeters = distInt,
                warnRangeMeters = warnRange,
                progressFraction = progress,
                isOverspeed = isOverspeed
            )
        } else {
            trackedCameraId = null
            minTrackedDistance = Double.MAX_VALUE
            triggeredApproach = false
            triggeredCloser = false
        }

        _uiState.value = _uiState.value.copy(
            hasGpsFix = true,
            latitude = latitude,
            longitude = longitude,
            speedKmh = speedKmh,
            bearing = effectiveBearing,
            accuracyMeters = accuracyMeters?.roundToInt(),
            activeAlert = activeAlert,
            nearbyWithin3KmCount = nearby3Km
        )

        return actions
    }

    private fun getWarnRangeForCamera(
        camera: SpeedCamera,
        currentSpeedKmh: Int,
        settings: AppSettings
    ): Int {
        return if (camera.speedLimit >= 80 || currentSpeedKmh >= 80) {
            settings.highwayWarnMeters
        } else {
            settings.urbanWarnMeters
        }
    }

    companion object {
        /**
         * 將使用者自訂台詞模板中的變數替換為即時數值：
         * 支援 {distance}、{limit}、{speed}、{type}、{road}、{direction}
         */
        fun renderTemplate(
            template: String,
            camera: SpeedCamera,
            distanceMeters: Int,
            currentSpeedKmh: Int
        ): String {
            // 距離播報取整至 10 公尺更自然 (例如 453 -> 450 公尺)
            val roundedDist = if (distanceMeters >= 100) {
                ((distanceMeters + 5) / 10) * 10
            } else {
                distanceMeters
            }
            return template
                .replace("{distance}", roundedDist.toString())
                .replace("{limit}", camera.speedLimit.toString())
                .replace("{speed}", currentSpeedKmh.toString())
                .replace("{type}", camera.type.displayName)
                .replace("{road}", camera.road)
                .replace("{direction}", camera.directionText)
        }
    }
}
