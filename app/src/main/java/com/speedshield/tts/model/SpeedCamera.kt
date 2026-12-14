package com.speedshield.tts.model

import kotlinx.serialization.Serializable

@Serializable
enum class CameraType(val displayName: String) {
    FIXED_SPEED("固定測速照相"),
    RED_LIGHT_AND_SPEED("闖紅燈及測速照相"),
    INTERVAL_START("區間測速起點"),
    INTERVAL_END("區間測速終點"),
    TECH_ENFORCEMENT("路口科技執法"),
    MOBILE_HOTSPOT("移動式測速熱點")
}

@Serializable
data class SpeedCamera(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val speedLimit: Int,
    val type: CameraType = CameraType.FIXED_SPEED,
    /**
     * 行車偵測方位角 (0~360度，0=往北, 90=往東, 180=往南, 270=往西)
     * 若為 null 代表雙向或不限方向皆會觸發提醒
     */
    val bearing: Float? = null,
    val directionText: String = "雙向",
    val road: String = "",
    val source: String = "NPA"
)

object DirectionParser {
    /**
     * 將台灣警政署開放資料常見的中文「拍攝方向 / 行向」自動解析為行車方位角 (度)
     * 若包含「雙向」、「南北」、「東西」或無法判斷則回傳 null (雙向皆提醒)
     */
    fun parseBearingFromText(raw: String): Float? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        if (text.contains("雙") ||
            (text.contains("南") && text.contains("北")) ||
            (text.contains("東") && text.contains("西"))
        ) {
            return null
        }

        // 若直接填寫數字角度 (例如 "180" 或 "90.5")
        text.removeSuffix("度").trim().toFloatOrNull()?.let { deg ->
            return ((deg % 360f) + 360f) % 360f
        }

        return when {
            text.contains("東北") || text.equals("NE", ignoreCase = true) -> 45f
            text.contains("東南") || text.equals("SE", ignoreCase = true) -> 135f
            text.contains("西南") || text.equals("SW", ignoreCase = true) -> 225f
            text.contains("西北") || text.equals("NW", ignoreCase = true) -> 315f
            text.contains("北") || text.equals("N", ignoreCase = true) -> 0f
            text.contains("東") || text.equals("E", ignoreCase = true) -> 90f
            text.contains("南") || text.equals("S", ignoreCase = true) -> 180f
            text.contains("西") || text.equals("W", ignoreCase = true) -> 270f
            else -> null
        }
    }
}
