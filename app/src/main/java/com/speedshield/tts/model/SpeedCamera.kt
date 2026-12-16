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
     * 若為 null 代表雙向或依 directionText 解析
     */
    val bearing: Float? = null,
    val directionText: String = "雙向",
    val road: String = "",
    val source: String = "NPA"
) {
    /**
     * 解析此測速點允許觸發的行進方位角清單：
     * - 單向點位：回傳單一角度，如 [0f]（南向北 / 往北）
     * - 具軸向之雙向點位：回傳正反兩向角度，如 [0f, 180f]（南北雙向、或有指定 bearing 且標示雙向）
     * - 無特定軸向之純「雙向」：回傳 null（代表正反任意軸向皆不在此層阻擋）
     */
    fun resolveAllowedBearings(): List<Float>? {
        val isBidirectionalText = DirectionParser.isBidirectionalText(directionText)
        if (bearing != null) {
            val normalized = DirectionParser.normalizeDegrees(bearing)
            return if (isBidirectionalText) {
                val opposite = DirectionParser.normalizeDegrees(normalized + 180f)
                listOf(normalized, opposite).distinct()
            } else {
                listOf(normalized)
            }
        }
        return DirectionParser.parseAllowedBearings(directionText)
    }
}

object DirectionParser {
    private val TRANSITION_REGEX = Regex(
        """(?:由|從)?(東北|東南|西南|西北|北|東|南|西)(?:向|往|至|到)(東北|東南|西南|西北|北|東|南|西)"""
    )

    fun normalizeDegrees(deg: Float): Float = ((deg % 360f) + 360f) % 360f

    fun isBidirectionalText(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return true
        if (text.contains("雙")) return true
        // 若非「南向北 / 東往西」等單向句型，但同時出現對向方位詞（如「南北向」、「東西向」），視為雙向
        if (TRANSITION_REGEX.containsMatchIn(text)) return false
        return (text.contains("南") && text.contains("北")) ||
            (text.contains("東") && text.contains("西"))
    }

    /**
     * 將中文「拍攝方向 / 行向」解析為允許的行車方位角清單。
     * - 「南向北」、「由南往北」、「往北」、「北向」 -> [0f]
     * - 「南北向」、「南北雙向」 -> [0f, 180f]
     * - 「東西向」、「東西雙向」 -> [90f, 270f]
     * - 純「雙向」或空白無法判斷軸向 -> null (代表不限制軸向)
     */
    fun parseAllowedBearings(raw: String): List<Float>? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        // 1. 優先解析明確起訖方向，如「南向北」、「由東往西」、「西南向東北」
        TRANSITION_REGEX.find(text)?.let { match ->
            val destDeg = compassTokenToDegrees(match.groupValues[2])
            if (destDeg != null) {
                return if (text.contains("雙")) {
                    listOf(destDeg, normalizeDegrees(destDeg + 180f)).distinct()
                } else {
                    listOf(destDeg)
                }
            }
        }

        // 2. 軸向雙向，如「南北向」、「南北雙向」、「東西向」、「東北西南向」
        if (text.contains("東北") && text.contains("西南")) return listOf(45f, 225f)
        if (text.contains("西北") && text.contains("東南")) return listOf(315f, 135f)
        if (text.contains("南") && text.contains("北")) return listOf(0f, 180f)
        if (text.contains("東") && text.contains("西")) return listOf(90f, 270f)

        // 3. 直接填寫數字角度 (例如 "180" 或 "90.5度")
        val numericText = text.removeSuffix("度").removeSuffix("°").trim()
        numericText.toFloatOrNull()?.let { deg ->
            val norm = normalizeDegrees(deg)
            return if (text.contains("雙")) {
                listOf(norm, normalizeDegrees(norm + 180f)).distinct()
            } else {
                listOf(norm)
            }
        }

        // 4. 純「雙向」且無方位軸資訊
        if (text.contains("雙")) {
            val axisDeg = parseSingleCompassToken(text)
            return if (axisDeg != null) {
                listOf(axisDeg, normalizeDegrees(axisDeg + 180f)).distinct()
            } else {
                null
            }
        }

        // 5. 單一方位詞，如「往北」、「北向」、「北上」、「SE」
        return parseSingleCompassToken(text)?.let { listOf(it) }
    }

    /**
     * 將台灣警政署開放資料常見的中文「拍攝方向 / 行向」自動解析為單一行車方位角 (度)
     * 若為雙向（「雙向」、「南北向」、「東西向」）或無法判斷則回傳 null
     */
    fun parseBearingFromText(raw: String): Float? {
        val allowed = parseAllowedBearings(raw) ?: return null
        return if (allowed.size == 1) allowed.first() else null
    }

    private fun parseSingleCompassToken(text: String): Float? {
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

    private fun compassTokenToDegrees(token: String): Float? {
        return when (token) {
            "北" -> 0f
            "東北" -> 45f
            "東" -> 90f
            "東南" -> 135f
            "南" -> 180f
            "西南" -> 225f
            "西" -> 270f
            "西北" -> 315f
            else -> null
        }
    }
}
