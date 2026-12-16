package com.speedshield.tts.engine

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /**
     * Haversine 球面距離計算 (單位：公尺)
     */
    fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(rLat1) * cos(rLat2) * sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * 從點 1 指向點 2 的真北方位角 (0~360 度)
     */
    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Float {
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)

        val y = sin(dLon) * cos(rLat2)
        val x = cos(rLat1) * sin(rLat2) - sin(rLat1) * cos(rLat2) * cos(dLon)
        val brng = Math.toDegrees(atan2(y, x))
        return (((brng + 360.0) % 360.0)).toFloat()
    }

    /**
     * 將角度正規化至 [0, 360) 範圍
     */
    fun normalizeBearing(bearingDeg: Float): Float {
        return ((bearingDeg % 360f) + 360f) % 360f
    }

    /**
     * 兩個方位角之間的最小夾角 (0~180 度)
     */
    fun angleDifference(angleA: Float, angleB: Float): Float {
        val diff = abs(normalizeBearing(angleA) - normalizeBearing(angleB)) % 360f
        return if (diff > 180f) 360f - diff else diff
    }

    /**
     * 計算目標點相對於目前行進路線軌跡（大圓航線）的橫向垂直偏移距離 Cross-Track Distance (單位：公尺)
     */
    fun crossTrackDistanceMeters(
        currentLat: Double,
        currentLon: Double,
        trackBearingDeg: Float,
        targetLat: Double,
        targetLon: Double
    ): Double {
        val dist = distanceMeters(currentLat, currentLon, targetLat, targetLon)
        if (dist == 0.0) return 0.0

        val angularDist = dist / EARTH_RADIUS_METERS
        val bearingToTargetRad = Math.toRadians(
            bearingDegrees(currentLat, currentLon, targetLat, targetLon).toDouble()
        )
        val trackBearingRad = Math.toRadians(normalizeBearing(trackBearingDeg).toDouble())
        val sinCrossTrack = (sin(angularDist) * sin(bearingToTargetRad - trackBearingRad))
            .coerceIn(-1.0, 1.0)
        return abs(kotlin.math.asin(sinCrossTrack) * EARTH_RADIUS_METERS)
    }

    /**
     * 根據起點、方位角與距離推算新座標（供模擬行車測試使用）
     */
    fun destinationPoint(
        lat: Double,
        lon: Double,
        bearingDeg: Float,
        distanceMeters: Double
    ): Pair<Double, Double> {
        val angularDist = distanceMeters / EARTH_RADIUS_METERS
        val brng = Math.toRadians(bearingDeg.toDouble())
        val lat1 = Math.toRadians(lat)
        val lon1 = Math.toRadians(lon)

        val lat2 = kotlin.math.asin(
            sin(lat1) * cos(angularDist) +
                cos(lat1) * sin(angularDist) * cos(brng)
        )
        val lon2 = lon1 + atan2(
            sin(brng) * sin(angularDist) * cos(lat1),
            cos(angularDist) - sin(lat1) * sin(lat2)
        )
        return Pair(Math.toDegrees(lat2), Math.toDegrees(lon2))
    }

    fun formatCompassDirection(bearing: Float?): String {
        if (bearing == null) return "--"
        val normalized = ((bearing % 360f) + 360f) % 360f
        return when {
            normalized < 22.5f || normalized >= 337.5f -> "北"
            normalized < 67.5f -> "東北"
            normalized < 112.5f -> "東"
            normalized < 157.5f -> "東南"
            normalized < 202.5f -> "南"
            normalized < 247.5f -> "西南"
            normalized < 292.5f -> "西"
            else -> "西北"
        }
    }
}
