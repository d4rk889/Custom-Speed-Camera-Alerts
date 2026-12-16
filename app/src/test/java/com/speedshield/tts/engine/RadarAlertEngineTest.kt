package com.speedshield.tts.engine

import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.model.CameraType
import com.speedshield.tts.model.DirectionParser
import com.speedshield.tts.model.SpeedCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarAlertEngineTest {

    private val baseLat = 25.0500
    private val baseLon = 121.5300
    private val defaultSettings = AppSettings()

    /**
     * 以相機座標為基準，逆推車輛在「距離相機後方/前方 alongMeters 公尺」且「橫向偏移 lateralEastMeters 公尺」的經緯度。
     * (假設道路為正北向 0°：aheadMeters > 0 代表車輛仍在相機南側尚未通過；aheadMeters < 0 代表已通過至相機北側後方)
     */
    private fun positionRelativeToNorthboundCamera(
        camera: SpeedCamera,
        aheadMeters: Double,
        lateralEastMeters: Double = 0.0
    ): Pair<Double, Double> {
        val (alongLat, alongLon) = if (aheadMeters >= 0.0) {
            GeoMath.destinationPoint(camera.latitude, camera.longitude, 180f, aheadMeters)
        } else {
            GeoMath.destinationPoint(camera.latitude, camera.longitude, 0f, -aheadMeters)
        }
        return when {
            lateralEastMeters > 0.0 -> GeoMath.destinationPoint(alongLat, alongLon, 90f, lateralEastMeters)
            lateralEastMeters < 0.0 -> GeoMath.destinationPoint(alongLat, alongLon, 270f, -lateralEastMeters)
            else -> alongLat to alongLon
        }
    }

    /**
     * 驗證情境 (1)：車輛停在距離測速點 500 公尺處來回飄移 30 秒只會播報 1 次
     */
    @Test
    fun scenario1_stoppedAt500mWith30SecondsOfGpsDrift_alertsOnlyOnce() {
        val engine = RadarAlertEngine()
        val camera = SpeedCamera(
            id = "cam-north-500",
            latitude = baseLat,
            longitude = baseLon,
            speedLimit = 90,
            type = CameraType.FIXED_SPEED,
            bearing = 0f,
            directionText = "南向北",
            road = "測試快速道路北向"
        )
        val cameras = listOf(camera)

        var spokenCount = 0
        var nowMs = 1_000_000L

        // 車輛以 30 m/s (108 km/h，動態預警距離 = max(250, 30 * 18) = 540m) 抵達距離相機 500m 處 -> 觸發第 1 次播報
        val (entryLat, entryLon) = positionRelativeToNorthboundCamera(camera, aheadMeters = 500.0)
        val entryActions = engine.processLocationUpdate(
            latitude = entryLat,
            longitude = entryLon,
            speedMetersPerSec = 30f,
            bearingDeg = 0f,
            accuracyMeters = 6f,
            cameras = cameras,
            settings = defaultSettings,
            nowMs = nowMs
        )
        spokenCount += entryActions.count { !it.speechText.isNullOrBlank() }
        assertEquals("進入動態預警範圍時應觸發第 1 次語音播報", 1, spokenCount)
        assertTrue("觸發播報後相機 ID 應立即寫入 alertedCameraIds", engine.isCameraAlerted(camera.id))

        // 接著車輛停在 500m 處（塞車/停等），連續 30 秒每秒產生來回座標飄移 (485m ~ 518m)、隨機跳動方位角 (0°~359°) 與低速蠕行
        val driftOffsetsAhead = listOf(-12.0, -5.0, 8.0, 18.0, 3.0, -15.0)
        val driftLateralOffsets = listOf(-4.0, 3.0, 6.0, -5.0, 2.0, 0.0)
        val noisyBearings = listOf(185f, 270f, 95f, 179f, 350f, 140f)
        // 包含靜止 (0 m/s)、飄移假速度 (1.8 m/s = 6.5 km/h)，以及偶發蠕行起步 (4.0 m/s = 14.4 km/h 與再加速至 30 m/s)
        val simulatedSpeedsMps = listOf(0.0f, 1.2f, 2.4f, 0.5f, 4.0f, 30.0f)

        for (sec in 1..30) {
            nowMs += 1_000L
            val idx = sec % driftOffsetsAhead.size
            val aheadDist = 500.0 + driftOffsetsAhead[idx]
            val lateralDist = driftLateralOffsets[idx]
            val (driftLat, driftLon) = positionRelativeToNorthboundCamera(
                camera = camera,
                aheadMeters = aheadDist,
                lateralEastMeters = lateralDist
            )
            val simSpeed = simulatedSpeedsMps[idx]
            // 當車速 >= 3 m/s 蠕行時仍朝北行進 (2°)，靜止飄移時則餵入亂跳的反向角度驗證 bearing 沿用保護
            val simBearing = if (simSpeed >= 3.0f) 2f else noisyBearings[idx]

            val actions = engine.processLocationUpdate(
                latitude = driftLat,
                longitude = driftLon,
                speedMetersPerSec = simSpeed,
                bearingDeg = simBearing,
                accuracyMeters = 8f,
                cameras = cameras,
                settings = defaultSettings,
                nowMs = nowMs
            )
            spokenCount += actions.count { !it.speechText.isNullOrBlank() }
        }

        assertEquals("30 秒來回飄移與走走停停期間，總語音播報次數必須嚴格為 1 次", 1, spokenCount)
        assertTrue("尚未超過 750m 或通過後方 100m 前，鎖定狀態不可被誤解除", engine.isCameraAlerted(camera.id))
    }

    /**
     * 驗證情境 (2)：駛離相機後方 100 公尺後狀態正確解除
     */
    @Test
    fun scenario2_hysteresisLockRemainsUntilPassing100mBehindOr750mAway() {
        val engine = RadarAlertEngine()
        val camera = SpeedCamera(
            id = "cam-pass-unlock",
            latitude = baseLat,
            longitude = baseLon,
            speedLimit = 60,
            type = CameraType.FIXED_SPEED,
            bearing = null,
            directionText = "南向北",
            road = "測試平面道路北向"
        )
        val cameras = listOf(camera)
        var nowMs = 2_000_000L

        // 1. 車輛以 16.67 m/s (60 km/h，alertDistance = 300m) 在前方 260m 處進入預警區
        val (approachLat, approachLon) = positionRelativeToNorthboundCamera(camera, aheadMeters = 260.0)
        val firstActions = engine.processLocationUpdate(
            latitude = approachLat,
            longitude = approachLon,
            speedMetersPerSec = 16.67f,
            bearingDeg = 0f,
            accuracyMeters = 5f,
            cameras = cameras,
            settings = defaultSettings,
            nowMs = nowMs
        )
        assertEquals(1, firstActions.count { !it.speechText.isNullOrBlank() })
        assertTrue(engine.isCameraAlerted(camera.id))

        // 2. 剛通過相機後方 50m 與 95m（相對方位角約 180° > 90°，但距離 <= 100m）：仍須維持鎖定
        for (behindMeters in listOf(50.0, 95.0)) {
            nowMs += 3_000L
            val (lat, lon) = positionRelativeToNorthboundCamera(camera, aheadMeters = -behindMeters)
            val actions = engine.processLocationUpdate(
                latitude = lat,
                longitude = lon,
                speedMetersPerSec = 16.67f,
                bearingDeg = 0f,
                accuracyMeters = 5f,
                cameras = cameras,
                settings = defaultSettings,
                nowMs = nowMs
            )
            assertEquals(0, actions.count { !it.speechText.isNullOrBlank() })
            assertTrue("後方 ${behindMeters}m 尚未超過 100m 門檻，應維持鎖定", engine.isCameraAlerted(camera.id))
        }

        // 3. 駛離相機後方 105m（相對方位角 > 90° 且距離 > 100m）：狀態應正確解除
        nowMs += 2_000L
        val (unlockLat, unlockLon) = positionRelativeToNorthboundCamera(camera, aheadMeters = -105.0)
        val unlockActions = engine.processLocationUpdate(
            latitude = unlockLat,
            longitude = unlockLon,
            speedMetersPerSec = 16.67f,
            bearingDeg = 0f,
            accuracyMeters = 5f,
            cameras = cameras,
            settings = defaultSettings,
            nowMs = nowMs
        )
        assertEquals(0, unlockActions.count { !it.speechText.isNullOrBlank() })
        assertFalse("駛離相機後方超過 100m 後，alertedCameraIds 應解除該 ID", engine.isCameraAlerted(camera.id))

        // 4. 解除鎖定後若車輛繞一圈重新從前方 240m 接近，應可正常再次觸發播報
        nowMs += 60_000L
        val (reEntryLat, reEntryLon) = positionRelativeToNorthboundCamera(camera, aheadMeters = 240.0)
        val reEntryActions = engine.processLocationUpdate(
            latitude = reEntryLat,
            longitude = reEntryLon,
            speedMetersPerSec = 16.67f,
            bearingDeg = 0f,
            accuracyMeters = 5f,
            cameras = cameras,
            settings = defaultSettings,
            nowMs = nowMs
        )
        assertEquals("狀態解除後重新駛入預警區應可再次正常播報", 1, reEntryActions.count { !it.speechText.isNullOrBlank() })
        assertTrue(engine.isCameraAlerted(camera.id))

        // 5. 另驗證另一解除條件：距離該相機 > 750 公尺時亦應解除鎖定
        nowMs += 30_000L
        val (farLat, farLon) = positionRelativeToNorthboundCamera(camera, aheadMeters = 760.0)
        engine.processLocationUpdate(
            latitude = farLat,
            longitude = farLon,
            speedMetersPerSec = 16.67f,
            bearingDeg = 0f,
            accuracyMeters = 5f,
            cameras = cameras,
            settings = defaultSettings,
            nowMs = nowMs
        )
        assertFalse("距離超過 750m 後應解除 alertedCameraIds 鎖定", engine.isCameraAlerted(camera.id))
    }

    /**
     * 驗證情境 (3)：對向車道與橫向偏移 25 公尺的平行道路相機不會誤報
     */
    @Test
    fun scenario3_oppositeLaneAnd25mParallelRoadCamera_doNotFalseAlert() {
        val engine = RadarAlertEngine()

        // 相機 A：同條路正前方 220m，但拍攝對向車道（北向南 180°）
        val oppositeCamera = SpeedCamera(
            id = "cam-opposite",
            latitude = baseLat,
            longitude = baseLon,
            speedLimit = 60,
            type = CameraType.FIXED_SPEED,
            bearing = null,
            directionText = "北向南",
            road = "對向車道測速桿"
        )

        // 相機 B：同向（南向北 0°），位於前方 300m，但橫向偏移 25 公尺的隔壁平行道路
        // 注意：在 300m 處橫向偏移 25m 的前方夾角僅約 4.76° (< 30°)，必須靠 Cross-Track Distance (< 18m) 攔截！
        val (parallelCamLat, parallelCamLon) = GeoMath.destinationPoint(baseLat, baseLon, 90f, 25.0)
        val parallelRoadCamera = SpeedCamera(
            id = "cam-parallel-25m",
            latitude = parallelCamLat,
            longitude = parallelCamLon,
            speedLimit = 60,
            type = CameraType.FIXED_SPEED,
            bearing = 0f,
            directionText = "南向北",
            road = "平行側車道測速桿"
        )

        // 車輛位於基準點南方 240m 處，以 16.67 m/s (60 km/h，alertDistance = 300m) 往正北 (0°) 行駛
        // 此時距離對向相機 240m (<= 300m)，距離平行道路相機 sqrt(240^2 + 25^2) ≈ 241.3m (<= 300m)
        val (carLat, carLon) = GeoMath.destinationPoint(baseLat, baseLon, 180f, 240.0)
        val actions = engine.processLocationUpdate(
            latitude = carLat,
            longitude = carLon,
            speedMetersPerSec = 16.67f,
            bearingDeg = 0f,
            accuracyMeters = 5f,
            cameras = listOf(oppositeCamera, parallelRoadCamera),
            settings = defaultSettings,
            nowMs = 3_000_000L
        )

        assertEquals("對向車道與橫向偏移 25m 的平行道路相機皆不可誤報", 0, actions.count { !it.speechText.isNullOrBlank() })
        assertTrue(engine.getAlertedCameraIds().isEmpty())

        // 對照驗證：若同向相機橫向偏移僅 6 公尺（同一道路路肩），則應正常播報
        val (sameRoadCamLat, sameRoadCamLon) = GeoMath.destinationPoint(baseLat, baseLon, 90f, 6.0)
        val sameRoadCamera = SpeedCamera(
            id = "cam-same-road-6m",
            latitude = sameRoadCamLat,
            longitude = sameRoadCamLon,
            speedLimit = 60,
            type = CameraType.FIXED_SPEED,
            bearing = 0f,
            directionText = "南向北",
            road = "主線車道測速桿"
        )
        val validActions = engine.processLocationUpdate(
            latitude = carLat,
            longitude = carLon,
            speedMetersPerSec = 16.67f,
            bearingDeg = 0f,
            accuracyMeters = 5f,
            cameras = listOf(oppositeCamera, parallelRoadCamera, sameRoadCamera),
            settings = defaultSettings,
            nowMs = 3_001_000L
        )
        assertEquals(1, validActions.count { !it.speechText.isNullOrBlank() })
        assertTrue(engine.isCameraAlerted(sameRoadCamera.id))
    }

    /**
     * 額外驗證：GPS 誤差 > 25m 丟棄、雙向正反向匹配、以及持續高速 (> 75 km/h) 過濾平面點位並優先匹配 >= 70 km/h 相機
     */
    @Test
    fun gpsNoiseFilterBidirectionalMatchingAndHighwaySpeedPrioritization_workAsSpecified() {
        // 1. 驗證 DirectionParser 對「南向北」、「東向西」與「南北雙向」的解析
        val northDeg = DirectionParser.parseBearingFromText("南向北")
        val southDeg = DirectionParser.parseBearingFromText("由北往南")
        val westDeg = DirectionParser.parseBearingFromText("東向西")
        assertNotNull(northDeg)
        assertNotNull(southDeg)
        assertNotNull(westDeg)
        assertEquals(0f, northDeg!!, 0.01f)
        assertEquals(180f, southDeg!!, 0.01f)
        assertEquals(270f, westDeg!!, 0.01f)
        assertNull(DirectionParser.parseBearingFromText("南北雙向"))
        assertEquals(listOf(0f, 180f), DirectionParser.parseAllowedBearings("南北雙向"))

        val engine = RadarAlertEngine()
        val surfaceCam40 = SpeedCamera(
            id = "surface-40",
            latitude = baseLat,
            longitude = baseLon,
            speedLimit = 40,
            bearing = 0f,
            directionText = "南向北",
            road = "橋下平面道路"
        )
        val (elevatedLat, elevatedLon) = GeoMath.destinationPoint(baseLat, baseLon, 0f, 40.0)
        val elevatedCam80 = SpeedCamera(
            id = "elevated-80",
            latitude = elevatedLat,
            longitude = elevatedLon,
            speedLimit = 80,
            bearing = 0f,
            directionText = "南北雙向",
            road = "高架快速道路"
        )

        val (carLat, carLon) = GeoMath.destinationPoint(baseLat, baseLon, 180f, 350.0)

        // 2. accuracy = 28m (> 25m) 應直接丟棄不觸發
        val noisyActions = engine.processLocationUpdate(
            latitude = carLat,
            longitude = carLon,
            speedMetersPerSec = 25f, // 90 km/h
            bearingDeg = 0f,
            accuracyMeters = 28f,
            cameras = listOf(surfaceCam40, elevatedCam80),
            settings = defaultSettings,
            nowMs = 4_000_000L
        )
        assertTrue("accuracy > 25m 的定位點應直接丟棄", noisyActions.isEmpty())
        assertTrue(engine.getAlertedCameraIds().isEmpty())

        // 3. accuracy = 8m (<= 25m) 且持續車速 90 km/h (> 75 km/h)：
        // 即使橋下速限 40 km/h 相機距離較近 (350m vs 390m)，仍應被過濾並命中速限 80 km/h 的高架雙向相機
        val validActions = engine.processLocationUpdate(
            latitude = carLat,
            longitude = carLon,
            speedMetersPerSec = 25f, // 90 km/h (> 75 km/h), alertDistance = 450m
            bearingDeg = 0f,
            accuracyMeters = 8f,
            cameras = listOf(surfaceCam40, elevatedCam80),
            settings = defaultSettings,
            nowMs = 4_001_000L
        )
        assertEquals(1, validActions.count { !it.speechText.isNullOrBlank() })
        assertFalse("高速行駛時應過濾速限 <= 50 km/h 的平面點位", engine.isCameraAlerted(surfaceCam40.id))
        assertTrue("應優先匹配速限 >= 70 km/h 的高架雙向相機", engine.isCameraAlerted(elevatedCam80.id))
    }
}
