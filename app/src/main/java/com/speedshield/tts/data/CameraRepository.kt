package com.speedshield.tts.data

import android.content.Context
import com.speedshield.tts.model.CameraType
import com.speedshield.tts.model.DirectionParser
import com.speedshield.tts.model.SpeedCamera
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class ImportSummary(
    val importedCount: Int,
    val totalCount: Int,
    val message: String
)

class CameraRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val mutex = Mutex()
    private val storageFile = File(context.filesDir, "speed_cameras.json")

    private val _cameras = MutableStateFlow<List<SpeedCamera>>(emptyList())
    val cameras: StateFlow<List<SpeedCamera>> = _cameras.asStateFlow()

    companion object {
        // 內政部開放資料平臺 - 警政署固定式違規照相設備設置地點 API
        private val NPA_API_URLS = listOf(
            "https://od.moi.gov.tw/api/v1/rest/datastore/A01010000C-000674-011",
            "https://od.moi.gov.tw/od/data/api/A01010000C-000674-011?\$format=json"
        )
    }

    suspend fun initialize() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (storageFile.exists()) {
                    runCatching {
                        val content = storageFile.readText(Charsets.UTF_8)
                        _cameras.value = json.decodeFromString<List<SpeedCamera>>(content)
                    }.onFailure {
                        loadBundledDefaultsLocked()
                    }
                } else {
                    loadBundledDefaultsLocked()
                }
            }
        }
    }

    private fun loadBundledDefaultsLocked() {
        val defaultJson = context.assets.open("default_cameras_tw.json")
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }
        val list = json.decodeFromString<List<SpeedCamera>>(defaultJson)
        _cameras.value = list
        storageFile.writeText(json.encodeToString(list), Charsets.UTF_8)
    }

    private fun saveLocked(list: List<SpeedCamera>) {
        _cameras.value = list
        storageFile.writeText(json.encodeToString(list), Charsets.UTF_8)
    }

    /**
     * 一鍵從內政部警政署開放資料 API 更新全台固定式測速照相點位，並保留使用者自訂點位 (source == "CUSTOM")
     */
    suspend fun syncFromTaiwanNpa(): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            var lastError: Throwable? = null
            var parsedList: List<SpeedCamera> = emptyList()

            for (apiUrl in NPA_API_URLS) {
                try {
                    val body = httpGet(apiUrl)
                    val candidates = parseNpaResponse(body)
                    if (candidates.isNotEmpty()) {
                        parsedList = candidates
                        break
                    }
                } catch (e: Throwable) {
                    lastError = e
                }
            }

            if (parsedList.isEmpty()) {
                throw lastError ?: IllegalStateException("無法從警政署開放資料取得有效點位")
            }

            mutex.withLock {
                val customCameras = _cameras.value.filter { it.source == "CUSTOM" }
                val merged = parsedList + customCameras
                saveLocked(merged)
                ImportSummary(
                    importedCount = parsedList.size,
                    totalCount = merged.size,
                    message = "成功同步警政署 ${parsedList.size} 筆固定桿（保留自訂 ${customCameras.size} 筆）"
                )
            }
        }
    }

    /**
     * 匯入自訂 JSON / GeoJSON / CSV 點位檔案內容
     * @param mergeWithExisting true = 合併至現有點位; false = 清除舊自訂點位後匯入 (或覆蓋全部)
     */
    suspend fun importCustomContent(
        rawContent: String,
        mergeWithExisting: Boolean = true,
        replaceAllIncludingNpa: Boolean = false
    ): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = rawContent.trim().removePrefix("\uFEFF")
            require(trimmed.isNotEmpty()) { "檔案內容為空" }

            val imported = if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
                parseFlexibleJson(trimmed)
            } else {
                parseFlexibleCsv(trimmed)
            }

            require(imported.isNotEmpty()) {
                "未解析到任何有效座標點位，請確認包含經緯度與速限欄位"
            }

            mutex.withLock {
                val base = when {
                    replaceAllIncludingNpa -> emptyList()
                    mergeWithExisting -> _cameras.value
                    else -> _cameras.value.filter { it.source != "CUSTOM" }
                }
                val existingIds = base.map { it.id }.toMutableSet()
                val deduplicated = imported.map { cam ->
                    if (cam.id in existingIds) {
                        cam.copy(id = "custom-${UUID.randomUUID().toString().take(8)}")
                    } else {
                        existingIds.add(cam.id)
                        cam
                    }
                }
                val finalList = base + deduplicated
                saveLocked(finalList)
                ImportSummary(
                    importedCount = deduplicated.size,
                    totalCount = finalList.size,
                    message = "已成功匯入 ${deduplicated.size} 筆測速點位（目前共 ${finalList.size} 筆）"
                )
            }
        }
    }

    /**
     * 在目前 GPS 位置快速新增一筆自訂測速點
     */
    suspend fun addCustomCamera(camera: SpeedCamera) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = _cameras.value + camera.copy(source = "CUSTOM")
                saveLocked(updated)
            }
        }
    }

    suspend fun deleteCamera(cameraId: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = _cameras.value.filterNot { it.id == cameraId }
                saveLocked(updated)
            }
        }
    }

    suspend fun resetToBundledDefaults() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                loadBundledDefaultsLocked()
            }
        }
    }

    suspend fun exportAllAsJson(): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            json.encodeToString(_cameras.value)
        }
    }

    private fun httpGet(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/json, text/plain, */*")
            setRequestProperty("User-Agent", "SpeedShieldTTS-Android/1.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP 連線失敗 (狀態碼 $code)")
            }
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseNpaResponse(raw: String): List<SpeedCamera> {
        val root = json.parseToJsonElement(raw)
        val recordsArray: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> {
                root["result"]?.jsonObject?.get("records")?.jsonArray
                    ?: root["records"]?.jsonArray
                    ?: root["data"]?.jsonArray
                    ?: JsonArray(emptyList())
            }
            else -> JsonArray(emptyList())
        }

        val list = mutableListOf<SpeedCamera>()
        recordsArray.forEachIndexed { index, element ->
            if (element !is JsonObject) return@forEachIndexed
            parseJsonObjectRecord(element, defaultSource = "NPA", fallbackIndex = index)?.let {
                list.add(it)
            }
        }
        return list
    }

    private fun parseFlexibleJson(raw: String): List<SpeedCamera> {
        // 1. 先嘗試直接以標準 SpeedCamera 清單反序列化
        runCatching {
            val direct = json.decodeFromString<List<SpeedCamera>>(raw)
            if (direct.isNotEmpty()) {
                return direct.map { it.copy(source = "CUSTOM") }
            }
        }

        // 2. 支援 GeoJSON FeatureCollection 或任意欄位名稱的 JSON Array
        val element: JsonElement = json.parseToJsonElement(raw)
        val result = mutableListOf<SpeedCamera>()

        when (element) {
            is JsonArray -> {
                element.forEachIndexed { idx, item ->
                    if (item is JsonObject) {
                        parseJsonObjectRecord(item, "CUSTOM", idx)?.let(result::add)
                    }
                }
            }
            is JsonObject -> {
                val features = element["features"]?.jsonArray
                if (features != null) {
                    // GeoJSON 格式
                    features.forEachIndexed { idx, feat ->
                        if (feat !is JsonObject) return@forEachIndexed
                        val coords = feat["geometry"]?.jsonObject?.get("coordinates")?.jsonArray
                        val props = feat["properties"]?.jsonObject ?: JsonObject(emptyMap())
                        if (coords != null && coords.size >= 2) {
                            val lon = coords[0].jsonPrimitive.contentOrNull?.toDoubleOrNull()
                            val lat = coords[1].jsonPrimitive.contentOrNull?.toDoubleOrNull()
                            if (lat != null && lon != null) {
                                val limitStr = props.findString("speedLimit", "limit", "maxspeed", "速限") ?: "60"
                                val limit = limitStr.filter { it.isDigit() }.toIntOrNull() ?: 60
                                val dirText = props.findString("directionText", "direction", "Direct", "拍攝方向") ?: "雙向"
                                val road = props.findString("road", "name", "Address", "address", "設置地址") ?: "自訂點位"
                                result.add(
                                    SpeedCamera(
                                        id = "geo-$idx-${UUID.randomUUID().toString().take(6)}",
                                        latitude = lat,
                                        longitude = lon,
                                        speedLimit = limit,
                                        type = parseCameraType(props.findString("type", "類型") ?: road),
                                        bearing = props.findString("bearing", "角度")?.toFloatOrNull()
                                            ?: DirectionParser.parseBearingFromText(dirText),
                                        directionText = dirText,
                                        road = road,
                                        source = "CUSTOM"
                                    )
                                )
                            }
                        }
                    }
                } else {
                    val innerArray = element["records"]?.jsonArray
                        ?: element["cameras"]?.jsonArray
                        ?: element["data"]?.jsonArray
                    innerArray?.forEachIndexed { idx, item ->
                        if (item is JsonObject) {
                            parseJsonObjectRecord(item, "CUSTOM", idx)?.let(result::add)
                        }
                    }
                }
            }
            else -> Unit
        }
        return result
    }

    private fun parseJsonObjectRecord(
        obj: JsonObject,
        defaultSource: String,
        fallbackIndex: Int
    ): SpeedCamera? {
        val rawLat = obj.findString("latitude", "Latitude", "lat", "LAT", "緯度")?.toDoubleOrNull()
        val rawLon = obj.findString("longitude", "Longitude", "lng", "lon", "LON", "經度")?.toDoubleOrNull()
        if (rawLat == null || rawLon == null) return null

        val (lat, lon) = normalizeLatLon(rawLat, rawLon) ?: return null

        val limitRaw = obj.findString("speedLimit", "limit", "Limit", "速限") ?: "0"
        val speedLimit = limitRaw.filter { it.isDigit() }.toIntOrNull() ?: 0

        val city = obj.findString("CityName", "設置縣市").orEmpty()
        val region = obj.findString("RegionName", "設置市區鄉鎮").orEmpty()
        val addr = obj.findString("road", "Address", "address", "設置地址", "地點").orEmpty()
        val fullRoad = listOf(city, region, addr)
            .filter { it.isNotBlank() }
            .joinToString("")
            .ifBlank { "測速照相點 #$fallbackIndex" }

        val dirText = obj.findString("directionText", "Direct", "direction", "拍攝方向", "行向")
            ?.ifBlank { "雙向" } ?: "雙向"
        val explicitBearing = obj.findString("bearing", "方位角")?.toFloatOrNull()
        val bearing = explicitBearing ?: DirectionParser.parseBearingFromText(dirText)

        val typeStr = obj.findString("type", "類型") ?: fullRoad
        val cameraType = parseCameraType(typeStr, speedLimit)

        val id = obj.findString("id")
            ?: "${defaultSource.lowercase()}-$fallbackIndex-${(lat * 10000).toInt()}-${(lon * 10000).toInt()}"

        return SpeedCamera(
            id = id,
            latitude = lat,
            longitude = lon,
            speedLimit = speedLimit,
            type = cameraType,
            bearing = bearing,
            directionText = dirText,
            road = fullRoad,
            source = defaultSource
        )
    }

    /**
     * 支援自訂 CSV 以及內政部警政署官方 CSV 匯入
     */
    private fun parseFlexibleCsv(rawCsv: String): List<SpeedCamera> {
        val lines = rawCsv.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return emptyList()

        val headerCols = splitCsvLine(lines.first()).map { it.trim().lowercase() }
        val hasHeader = headerCols.any {
            it.contains("lat") || it.contains("緯度") || it.contains("經度") || it.contains("limit") || it.contains("速限")
        }

        val latIdx = headerCols.indexOfFirst { it == "lat" || it == "latitude" || it.contains("緯度") }
        val lonIdx = headerCols.indexOfFirst { it == "lng" || it == "lon" || it == "longitude" || it.contains("經度") }
        val limitIdx = headerCols.indexOfFirst { it.contains("limit") || it.contains("速限") }
        val dirIdx = headerCols.indexOfFirst { it.contains("direct") || it.contains("方向") || it.contains("行向") }
        val bearingIdx = headerCols.indexOfFirst { it.contains("bearing") || it.contains("方位") || it.contains("角度") }
        val roadIdx = headerCols.indexOfFirst { it.contains("road") || it.contains("address") || it.contains("地址") || it.contains("地點") }
        val cityIdx = headerCols.indexOfFirst { it.contains("city") || it.contains("縣市") }
        val regionIdx = headerCols.indexOfFirst { it.contains("region") || it.contains("鄉鎮") || it.contains("市區") }
        val typeIdx = headerCols.indexOfFirst { it.contains("type") || it.contains("類型") }

        val dataLines = if (hasHeader) lines.drop(1) else lines
        val results = mutableListOf<SpeedCamera>()

        dataLines.forEachIndexed { idx, line ->
            val cols = splitCsvLine(line)
            if (cols.size < 2) return@forEachIndexed

            val rawLat = (if (latIdx >= 0) cols.getOrNull(latIdx) else cols.getOrNull(0))?.toDoubleOrNull()
            val rawLon = (if (lonIdx >= 0) cols.getOrNull(lonIdx) else cols.getOrNull(1))?.toDoubleOrNull()
            if (rawLat == null || rawLon == null) return@forEachIndexed

            val (lat, lon) = normalizeLatLon(rawLat, rawLon) ?: return@forEachIndexed

            val limitRaw = (if (limitIdx >= 0) cols.getOrNull(limitIdx) else cols.getOrNull(2)).orEmpty()
            val speedLimit = limitRaw.filter { it.isDigit() }.toIntOrNull() ?: 60

            val dirText = (if (dirIdx >= 0) cols.getOrNull(dirIdx) else null)?.ifBlank { "雙向" } ?: "雙向"
            val explicitBearing = (if (bearingIdx >= 0) cols.getOrNull(bearingIdx) else null)?.toFloatOrNull()
            val bearing = explicitBearing ?: DirectionParser.parseBearingFromText(dirText)

            val city = if (cityIdx >= 0) cols.getOrNull(cityIdx).orEmpty() else ""
            val region = if (regionIdx >= 0) cols.getOrNull(regionIdx).orEmpty() else ""
            val addr = if (roadIdx >= 0) cols.getOrNull(roadIdx).orEmpty() else cols.getOrNull(3).orEmpty()
            val fullRoad = listOf(city, region, addr).filter { it.isNotBlank() }.joinToString("")
                .ifBlank { "自訂匯入點位 #${idx + 1}" }

            val typeRaw = if (typeIdx >= 0) cols.getOrNull(typeIdx).orEmpty() else fullRoad

            results.add(
                SpeedCamera(
                    id = "csv-$idx-${UUID.randomUUID().toString().take(6)}",
                    latitude = lat,
                    longitude = lon,
                    speedLimit = speedLimit,
                    type = parseCameraType(typeRaw, speedLimit),
                    bearing = bearing,
                    directionText = dirText,
                    road = fullRoad,
                    source = "CUSTOM"
                )
            )
        }
        return results
    }

    /**
     * 自動修正經緯度顛倒問題（台灣警政署少數歷史資料曾將經度與緯度欄位對調）
     */
    private fun normalizeLatLon(a: Double, b: Double): Pair<Double, Double>? {
        return when {
            a in -90.0..90.0 && b in -180.0..180.0 && !(a > 90.0) -> {
                // 若明顯是台灣座標但經緯顛倒 (例如 lat=121.5, lon=25.0)
                if (a in 118.0..123.5 && b in 21.0..26.8) Pair(b, a) else Pair(a, b)
            }
            b in -90.0..90.0 && a in -180.0..180.0 -> Pair(b, a)
            else -> null
        }
    }

    private fun parseCameraType(raw: String, speedLimit: Int = 60): CameraType {
        CameraType.entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }?.let {
            return it
        }
        return when {
            raw.contains("區間") && raw.contains("終") -> CameraType.INTERVAL_END
            raw.contains("區間") -> CameraType.INTERVAL_START
            raw.contains("科技執法") -> CameraType.TECH_ENFORCEMENT
            raw.contains("闖紅燈") -> CameraType.RED_LIGHT_AND_SPEED
            raw.contains("移動") -> CameraType.MOBILE_HOTSPOT
            speedLimit == 0 -> CameraType.TECH_ENFORCEMENT
            else -> CameraType.FIXED_SPEED
        }
    }

    private fun splitCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(sb.toString().trim())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
        }
        result.add(sb.toString().trim())
        return result
    }

    private fun JsonObject.findString(vararg keys: String): String? {
        for (k in keys) {
            this[k]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
                return it
            }
        }
        val lowerMap = entries.associateBy({ it.key.lowercase() }, { it.value })
        for (k in keys) {
            lowerMap[k.lowercase()]?.jsonPrimitive?.contentOrNull?.trim()
                ?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        return null
    }
}
