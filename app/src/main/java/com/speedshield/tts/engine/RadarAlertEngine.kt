package com.speedshield.tts.engine

import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.model.SpeedCamera
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.max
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

    // 已觸發語音播報之相機 ID 鎖定集合：只要 ID 仍在集合中，後續 GPS 更新絕不重複觸發語音播報
    private val alertedCameraIds = mutableSetOf<String>()

    // 上一次有效移動 (>= 3 m/s) 時的行進方位角，供低速或靜止飄移時沿用
    private var lastValidBearing: Float? = null

    // 持續車速 > 75 km/h 判定狀態（防單點 GPS 暴衝）
    private var hasObservedSubHighSpeed = false
    private var consecutiveHighSpeedFixes = 0
    private var highSpeedStreakStartMs: Long? = null

    private var lastOverspeedBeepAtMs = 0L

    fun getAlertedCameraIds(): Set<String> = alertedCameraIds.toSet()

    fun isCameraAlerted(cameraId: String): Boolean = cameraId in alertedCameraIds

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
        alertedCameraIds.clear()
        lastValidBearing = null
        hasObservedSubHighSpeed = false
        consecutiveHighSpeedFixes = 0
        highSpeedStreakStartMs = null
        lastOverspeedBeepAtMs = 0L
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
        // 模組 3-1：直接丟棄水平誤差半徑 > 25 公尺（或異常負值）的低精準度定位點
        if (accuracyMeters != null && (accuracyMeters < 0f || accuracyMeters > MAX_GPS_ACCURACY_METERS)) {
            return emptyList()
        }

        val cleanSpeedMps = speedMetersPerSec.coerceAtLeast(0f)
        val speedKmhFloat = cleanSpeedMps * 3.6f
        val speedKmh = speedKmhFloat.roundToInt()

        // 模組 3-2：車速低於 3 m/s（約 10.8 km/h）時，沿用上一次有效移動時的 bearing，忽略靜止飄移跳動的方向角
        if (cleanSpeedMps >= MIN_BEARING_SPEED_MPS && bearingDeg != null) {
            lastValidBearing = GeoMath.normalizeBearing(bearingDeg)
        }
        val effectiveBearing = lastValidBearing
        val isSustainedHighSpeed = updateAndCheckSustainedHighSpeed(speedKmhFloat, nowMs)

        // 模組 1-3：低速凍結判斷（車速 < 10 km/h 時凍結當前觸發與遲滯解除判斷，僅更新儀表時速與定位狀態）
        if (speedKmhFloat < LOW_SPEED_FREEZE_KMH) {
            _uiState.value = _uiState.value.copy(
                hasGpsFix = true,
                latitude = latitude,
                longitude = longitude,
                speedKmh = speedKmh,
                bearing = effectiveBearing,
                accuracyMeters = accuracyMeters?.roundToInt()
            )
            return emptyList()
        }

        val actions = mutableListOf<TriggeredAlertAction>()

        // 模組 1-2：遲滯重置條件（進入與離開門檻分離）
        // 解除鎖定門檻：距離該相機 > 750 公尺，或已通過該相機後方超過 100 公尺（目標相對方位角 > 90 度）
        val cameraById = cameras.associateBy { it.id }
        var unlockedByPass = false
        val iterator = alertedCameraIds.iterator()
        while (iterator.hasNext()) {
            val alertedId = iterator.next()
            val cam = cameraById[alertedId]
            if (cam == null) {
                iterator.remove()
                continue
            }

            val dist = GeoMath.distanceMeters(latitude, longitude, cam.latitude, cam.longitude)
            val isBeyondReleaseDistance = dist > HYSTERESIS_RELEASE_DISTANCE_METERS
            val isPassedBehind = if (effectiveBearing != null) {
                val bearingToCam = GeoMath.bearingDegrees(latitude, longitude, cam.latitude, cam.longitude)
                val relativeAngle = GeoMath.angleDifference(effectiveBearing, bearingToCam)
                relativeAngle > PASSED_RELATIVE_ANGLE_DEG && dist > PASSED_RELEASE_DISTANCE_METERS
            } else {
                false
            }

            if (isBeyondReleaseDistance || isPassedBehind) {
                iterator.remove()
                if (isPassedBehind) {
                    unlockedByPass = true
                }
            }
        }

        if (unlockedByPass && settings.passChimeEnabled) {
            actions.add(
                TriggeredAlertAction(
                    eventType = AlertEventType.PASSED,
                    speechText = null,
                    playPassChime = true
                )
            )
        }

        // 模組 2：動態預警距離與四層空間／速度過濾
        val alertDistance = calculateDynamicAlertDistance(cleanSpeedMps)
        var nearby3Km = 0
        var bestNewCandidate: CandidateMatch? = null
        var bestHudDisplayCandidate: Pair<SpeedCamera, Double>? = null

        for (cam in cameras) {
            // 快速經緯度粗篩 (約 ±3.5km)，節省數千筆點位運算耗電
            if (abs(cam.latitude - latitude) > 0.035 ||
                abs(cam.longitude - longitude) > 0.035
            ) {
                continue
            }

            val dist = GeoMath.distanceMeters(latitude, longitude, cam.latitude, cam.longitude)
            if (dist <= 3000.0) nearby3Km++

            // 空間方向與橫向距離過濾須具備有效行進方位角
            if (effectiveBearing == null) continue

            // 已在 alertedCameraIds 中的相機：絕對不可重複播報語音，僅檢查是否仍在車頭前方供 HUD 顯示距離倒數
            if (cam.id in alertedCameraIds) {
                if (isAheadOnSameTrackForHud(latitude, longitude, effectiveBearing, cam, dist, alertDistance, settings)) {
                    if (bestHudDisplayCandidate == null || dist < bestHudDisplayCandidate.second) {
                        bestHudDisplayCandidate = cam to dist
                    }
                }
                continue
            }

            // 動態預警距離門檻：alertDistance = max(250, speed_m_s * 18)
            if (dist > alertDistance) continue

            // 第 1 ~ 3 層空間過濾：拍攝方向 (< 35°)、前方錐形 (< 30°)、橫向垂直距離 (< 18m)
            if (!passesSpatialFilters(latitude, longitude, effectiveBearing, cam, settings)) {
                continue
            }

            // 第 4 層高架／國道速限輔助判斷：持續車速 > 75 km/h 時過濾速限 <= 50 km/h 的平面道路點位
            if (isSustainedHighSpeed && cam.speedLimit in 1..SURFACE_FILTER_MAX_SPEED_LIMIT) {
                continue
            }

            val isHighwayPriority = isSustainedHighSpeed && cam.speedLimit >= HIGHWAY_PRIORITY_SPEED_LIMIT
            val candidate = CandidateMatch(
                camera = cam,
                distanceMeters = dist,
                isHighwayPriority = isHighwayPriority
            )
            if (isBetterCandidate(candidate, bestNewCandidate)) {
                bestNewCandidate = candidate
            }
        }

        // 觸發新鎖定相機之單次語音播報，並立即寫入 alertedCameraIds
        if (bestNewCandidate != null) {
            val cam = bestNewCandidate.camera
            val dist = bestNewCandidate.distanceMeters
            val distInt = dist.roundToInt()

            alertedCameraIds.add(cam.id)

            val tpl = if (cam.speedLimit > 0) settings.templateApproach else settings.templateNoLimit
            val speech = renderTemplate(tpl, cam, distInt, speedKmh)
            actions.add(
                TriggeredAlertAction(
                    eventType = AlertEventType.APPROACH,
                    speechText = speech
                )
            )

            if (bestHudDisplayCandidate == null || dist < bestHudDisplayCandidate.second) {
                bestHudDisplayCandidate = cam to dist
            }
        }

        // 更新 HUD 畫面狀態與非語音之超速提示嗶聲（不重複播報語音）
        var activeAlert: ActiveCameraAlert? = null
        if (bestHudDisplayCandidate != null) {
            val (hudCam, hudDist) = bestHudDisplayCandidate
            val hudDistInt = hudDist.roundToInt()
            val warnRangeInt = alertDistance.roundToInt().coerceAtLeast(hudDistInt)
            val isOverspeed = hudCam.speedLimit > 0 &&
                speedKmh > (hudCam.speedLimit + settings.overspeedToleranceKmh)

            if (isOverspeed &&
                actions.none { !it.speechText.isNullOrBlank() } &&
                settings.overspeedBeepEnabled &&
                (nowMs - lastOverspeedBeepAtMs >= OVERSPEED_BEEP_COOLDOWN_MS)
            ) {
                lastOverspeedBeepAtMs = nowMs
                actions.add(
                    TriggeredAlertAction(
                        eventType = AlertEventType.OVERSPEED,
                        speechText = null,
                        playBeepTone = true
                    )
                )
            }

            val progress = (1f - (hudDist.toFloat() / warnRangeInt.toFloat())).coerceIn(0.05f, 1f)
            activeAlert = ActiveCameraAlert(
                camera = hudCam,
                distanceMeters = hudDistInt,
                warnRangeMeters = warnRangeInt,
                progressFraction = progress,
                isOverspeed = isOverspeed
            )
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

    private fun passesSpatialFilters(
        latitude: Double,
        longitude: Double,
        effectiveBearing: Float,
        camera: SpeedCamera,
        settings: AppSettings
    ): Boolean {
        // 1. 拍攝方向比對：行進方位角與相機拍攝方向角度差須 < 35 度（雙向正反兩向皆可）
        if (!matchesCameraDirection(effectiveBearing, camera, settings)) {
            return false
        }

        // 2. 前方錐形範圍確認：車輛指向相機方位角與行進方位角夾角須 < 30 度
        val bearingToCam = GeoMath.bearingDegrees(latitude, longitude, camera.latitude, camera.longitude)
        val forwardConeAngle = GeoMath.angleDifference(effectiveBearing, bearingToCam)
        if (forwardConeAngle >= MAX_FORWARD_CONE_DEG) {
            return false
        }

        // 3. 橫向垂直距離過濾（Cross-Track Distance）：須 < 18 公尺
        val crossTrackMeters = GeoMath.crossTrackDistanceMeters(
            currentLat = latitude,
            currentLon = longitude,
            trackBearingDeg = effectiveBearing,
            targetLat = camera.latitude,
            targetLon = camera.longitude
        )
        if (crossTrackMeters >= MAX_CROSS_TRACK_METERS) {
            return false
        }

        return true
    }

    private fun isAheadOnSameTrackForHud(
        latitude: Double,
        longitude: Double,
        effectiveBearing: Float,
        camera: SpeedCamera,
        distanceMeters: Double,
        alertDistance: Double,
        settings: AppSettings
    ): Boolean {
        if (distanceMeters > max(alertDistance, HYSTERESIS_RELEASE_DISTANCE_METERS)) return false
        if (!matchesCameraDirection(effectiveBearing, camera, settings)) return false

        val bearingToCam = GeoMath.bearingDegrees(latitude, longitude, camera.latitude, camera.longitude)
        if (GeoMath.angleDifference(effectiveBearing, bearingToCam) >= PASSED_RELATIVE_ANGLE_DEG) {
            return false
        }

        val crossTrackMeters = GeoMath.crossTrackDistanceMeters(
            currentLat = latitude,
            currentLon = longitude,
            trackBearingDeg = effectiveBearing,
            targetLat = camera.latitude,
            targetLon = camera.longitude
        )
        return crossTrackMeters < MAX_CROSS_TRACK_METERS
    }

    private fun matchesCameraDirection(
        effectiveBearing: Float,
        camera: SpeedCamera,
        settings: AppSettings
    ): Boolean {
        if (!settings.headingFilterEnabled) return true
        val allowedBearings = camera.resolveAllowedBearings()
        if (allowedBearings.isNullOrEmpty()) return true
        val minDiff = allowedBearings.minOf { allowed ->
            GeoMath.angleDifference(effectiveBearing, allowed)
        }
        return minDiff < MAX_CAMERA_DIRECTION_DIFF_DEG
    }

    private fun updateAndCheckSustainedHighSpeed(speedKmhFloat: Float, nowMs: Long): Boolean {
        return if (speedKmhFloat > SUSTAINED_HIGH_SPEED_KMH) {
            consecutiveHighSpeedFixes++
            val startMs = highSpeedStreakStartMs ?: nowMs.also { highSpeedStreakStartMs = it }
            val elapsedMs = (nowMs - startMs).coerceAtLeast(0L)
            !hasObservedSubHighSpeed ||
                consecutiveHighSpeedFixes >= SUSTAINED_HIGH_SPEED_MIN_FIXES ||
                (consecutiveHighSpeedFixes >= 2 && elapsedMs >= SUSTAINED_HIGH_SPEED_MIN_DURATION_MS)
        } else {
            hasObservedSubHighSpeed = true
            consecutiveHighSpeedFixes = 0
            highSpeedStreakStartMs = null
            false
        }
    }

    private fun isBetterCandidate(
        candidate: CandidateMatch,
        existing: CandidateMatch?
    ): Boolean {
        if (existing == null) return true
        if (candidate.isHighwayPriority != existing.isHighwayPriority) {
            return candidate.isHighwayPriority
        }
        return candidate.distanceMeters < existing.distanceMeters
    }

    private data class CandidateMatch(
        val camera: SpeedCamera,
        val distanceMeters: Double,
        val isHighwayPriority: Boolean
    )

    companion object {
        const val MAX_GPS_ACCURACY_METERS = 25.0f
        const val MIN_BEARING_SPEED_MPS = 3.0f
        const val LOW_SPEED_FREEZE_KMH = 10.0f

        const val MIN_DYNAMIC_ALERT_METERS = 250.0
        const val DYNAMIC_ALERT_TIME_SECONDS = 18.0

        const val HYSTERESIS_RELEASE_DISTANCE_METERS = 750.0
        const val PASSED_RELEASE_DISTANCE_METERS = 100.0
        const val PASSED_RELATIVE_ANGLE_DEG = 90.0f

        const val MAX_CAMERA_DIRECTION_DIFF_DEG = 35.0f
        const val MAX_FORWARD_CONE_DEG = 30.0f
        const val MAX_CROSS_TRACK_METERS = 18.0

        const val SUSTAINED_HIGH_SPEED_KMH = 75.0f
        const val HIGHWAY_PRIORITY_SPEED_LIMIT = 70
        const val SURFACE_FILTER_MAX_SPEED_LIMIT = 50

        private const val SUSTAINED_HIGH_SPEED_MIN_FIXES = 3
        private const val SUSTAINED_HIGH_SPEED_MIN_DURATION_MS = 3_000L
        private const val OVERSPEED_BEEP_COOLDOWN_MS = 2_200L

        fun calculateDynamicAlertDistance(speedMetersPerSec: Float): Double {
            return max(
                MIN_DYNAMIC_ALERT_METERS,
                speedMetersPerSec.coerceAtLeast(0f).toDouble() * DYNAMIC_ALERT_TIME_SECONDS
            )
        }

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
