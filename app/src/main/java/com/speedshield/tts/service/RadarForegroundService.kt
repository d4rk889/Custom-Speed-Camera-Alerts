package com.speedshield.tts.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.speedshield.tts.MainActivity
import com.speedshield.tts.R
import com.speedshield.tts.SpeedShieldApp
import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.engine.GeoMath
import com.speedshield.tts.engine.RadarAlertEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class RadarForegroundService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.speedshield.tts.action.START"
        const val ACTION_STOP = "com.speedshield.tts.action.STOP"
        const val ACTION_START_SIMULATION = "com.speedshield.tts.action.START_SIM"
        const val ACTION_STOP_SIMULATION = "com.speedshield.tts.action.STOP_SIM"

        private const val CHANNEL_ID = "speed_shield_radar_channel"
        private const val NOTIFICATION_ID = 1001
    }

    private val app: SpeedShieldApp
        get() = application as SpeedShieldApp

    private lateinit var locationManager: LocationManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var floatingHudManager: FloatingHudManager

    private var latestSettings = AppSettings()
    private var simulationJob: Job? = null
    private var isGpsListening = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            // 若正在進行室內模擬行車測試，暫不以真實靜止 GPS 覆蓋模擬座標
            if (simulationJob?.isActive == true) return
            // 前置過濾水平誤差半徑 > 25m 的低精準度定位點（如粗略基地台/Wi-Fi 定位）
            if (location.hasAccuracy() && location.accuracy > RadarAlertEngine.MAX_GPS_ACCURACY_METERS) return
            handleNewLocation(
                lat = location.latitude,
                lon = location.longitude,
                speedMps = if (location.hasSpeed()) location.speed else 0f,
                bearing = if (location.hasBearing()) location.bearing else null,
                accuracy = if (location.hasAccuracy()) location.accuracy else null
            )
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        floatingHudManager = FloatingHudManager(this)
        createNotificationChannel()

        lifecycleScope.launch {
            app.settingsRepository.settingsFlow.collectLatest { settings ->
                latestSettings = settings
                if (app.radarEngine.uiState.value.isServiceRunning) {
                    if (settings.floatingHudEnabled) {
                        floatingHudManager.showIfPermitted()
                    } else {
                        floatingHudManager.hide()
                    }
                }
            }
        }

        lifecycleScope.launch {
            app.radarEngine.uiState.collectLatest { uiState ->
                if (uiState.isServiceRunning) {
                    floatingHudManager.updateState(uiState)
                    notificationManager.notify(NOTIFICATION_ID, buildNotification(uiState.speedKmh, uiState.activeAlert?.distanceMeters))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                stopRadarService()
                return START_NOT_STICKY
            }
            ACTION_START_SIMULATION -> {
                if (!ensureForegroundStarted()) return START_NOT_STICKY
                startSimulatedDrive()
            }
            ACTION_STOP_SIMULATION -> {
                stopSimulatedDrive()
            }
            else -> {
                if (!ensureForegroundStarted()) return START_NOT_STICKY
                startGpsUpdatesIfPermitted()
            }
        }
        return START_STICKY
    }

    private fun ensureForegroundStarted(): Boolean {
        if (!hasLocationPermission()) {
            stopSelf()
            return false
        }
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(0, null),
            fgsType
        )
        app.radarEngine.setServiceRunning(true)
        if (latestSettings.floatingHudEnabled) {
            floatingHudManager.showIfPermitted()
        }
        startGpsUpdatesIfPermitted()
        return true
    }

    @SuppressLint("MissingPermission")
    private fun startGpsUpdatesIfPermitted() {
        if (isGpsListening || !hasLocationPermission()) return
        runCatching {
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    800L,
                    0f,
                    locationListener,
                    Looper.getMainLooper()
                )
                isGpsListening = true
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    2000L,
                    0f,
                    locationListener,
                    Looper.getMainLooper()
                )
                isGpsListening = true
            }
        }
    }

    /**
     * 室內模擬測速行車：自動選取一筆測速照相點，從距離 650 公尺處模擬開車接近、超速、減速並通過點位，
     * 讓使用者免出門就能立即測試自己的第三方 TTS 語音與自訂台詞效果！
     */
    private fun startSimulatedDrive() {
        simulationJob?.cancel()
        simulationJob = lifecycleScope.launch {
            latestSettings = app.settingsRepository.settingsFlow.first()
            val cameras = app.cameraRepository.cameras.value
            val targetCam = cameras.firstOrNull { it.speedLimit in 50..90 }
                ?: cameras.firstOrNull()
                ?: return@launch

            app.radarEngine.resetTracking()
            app.radarEngine.setSimulating(true)

            val travelBearing = targetCam.resolveAllowedBearings()?.firstOrNull() ?: 180f
            val reverseBearing = (travelBearing + 180f) % 360f
            val targetLimit = if (targetCam.speedLimit > 0) targetCam.speedLimit else 60
            val initialSpeedMps = (targetLimit + 14) / 3.6f
            var distanceRemaining = RadarAlertEngine.calculateDynamicAlertDistance(initialSpeedMps) + 80.0

            while (isActive && distanceRemaining >= -130.0) {
                // 前半段故意超速 +14 km/h 觸發超速提示，接近 220m 後減速至安全車速，並駛離後方超過 100m 解除鎖定
                val simSpeedKmh = if (distanceRemaining > 230.0) {
                    targetLimit + 14
                } else {
                    (targetLimit - 5).coerceAtLeast(30)
                }
                val simSpeedMps = simSpeedKmh / 3.6f

                val (lat, lon) = if (distanceRemaining >= 0) {
                    GeoMath.destinationPoint(
                        targetCam.latitude,
                        targetCam.longitude,
                        reverseBearing,
                        distanceRemaining
                    )
                } else {
                    GeoMath.destinationPoint(
                        targetCam.latitude,
                        targetCam.longitude,
                        travelBearing,
                        -distanceRemaining
                    )
                }

                handleNewLocation(
                    lat = lat,
                    lon = lon,
                    speedMps = simSpeedMps,
                    bearing = travelBearing,
                    accuracy = 4f
                )

                delay(600L)
                distanceRemaining -= (simSpeedMps * 0.6)
            }

            app.radarEngine.setSimulating(false)
        }
    }

    private fun stopSimulatedDrive() {
        simulationJob?.cancel()
        simulationJob = null
        app.radarEngine.setSimulating(false)
    }

    private fun handleNewLocation(
        lat: Double,
        lon: Double,
        speedMps: Float,
        bearing: Float?,
        accuracy: Float?
    ) {
        val actions = app.radarEngine.processLocationUpdate(
            latitude = lat,
            longitude = lon,
            speedMetersPerSec = speedMps,
            bearingDeg = bearing,
            accuracyMeters = accuracy,
            cameras = app.cameraRepository.cameras.value,
            settings = latestSettings
        )

        for (action in actions) {
            if (action.playBeepTone) {
                app.ttsManager.playOverspeedBeep()
            }
            if (action.playPassChime) {
                app.ttsManager.playPassChime()
            }
            action.speechText?.takeIf { it.isNotBlank() }?.let { text ->
                app.radarEngine.recordSpokenMessage(text)
                app.ttsManager.speak(text, flushQueue = true)
            }
        }
    }

    private fun stopRadarService() {
        stopSimulatedDrive()
        if (isGpsListening) {
            runCatching { locationManager.removeUpdates(locationListener) }
            isGpsListening = false
        }
        floatingHudManager.hide()
        app.radarEngine.setServiceRunning(false)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopSimulatedDrive()
        if (isGpsListening) {
            runCatching { locationManager.removeUpdates(locationListener) }
            isGpsListening = false
        }
        floatingHudManager.hide()
        app.radarEngine.setServiceRunning(false)
        super.onDestroy()
    }

    private fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "神盾背景測速偵測服務",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "持續於背景偵測前方測速照相並以自訂 TTS 語音播報"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(speedKmh: Int, alertDistanceMeters: Int?): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingOpen = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, RadarForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = if (alertDistanceMeters != null) {
            "目前時速 $speedKmh km/h ｜ 前方測速剩餘 $alertDistanceMeters 公尺"
        } else {
            "目前時速 $speedKmh km/h ｜ 背景測速巡航守護中"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_app_logo)
            .setContentTitle("自訂語音神盾執行中")
            .setContentText(contentText)
            .setContentIntent(pendingOpen)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "停止偵測", pendingStop)
            .build()
    }
}
