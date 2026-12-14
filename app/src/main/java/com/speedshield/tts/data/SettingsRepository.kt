package com.speedshield.tts.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "speed_shield_settings")

data class AppSettings(
    val ttsEnginePackage: String = "",
    val ttsVoiceName: String = "",
    val speechRate: Float = 1.05f,
    val speechPitch: Float = 1.0f,
    val muteVoice: Boolean = false,
    // 預警距離與容許值
    val urbanWarnMeters: Int = 450,
    val highwayWarnMeters: Int = 750,
    val finalWarnMeters: Int = 200,
    val overspeedToleranceKmh: Int = 3,
    val headingFilterEnabled: Boolean = true,
    val overspeedBeepEnabled: Boolean = true,
    val passChimeEnabled: Boolean = true,
    val floatingHudEnabled: Boolean = true,
    // 自訂播報台詞模板
    val templateApproach: String = DEFAULT_TEMPLATE_APPROACH,
    val templateCloser: String = DEFAULT_TEMPLATE_CLOSER,
    val templateOverspeed: String = DEFAULT_TEMPLATE_OVERSPEED,
    val templatePassed: String = DEFAULT_TEMPLATE_PASSED,
    val templateNoLimit: String = DEFAULT_TEMPLATE_NO_LIMIT
) {
    companion object {
        const val DEFAULT_TEMPLATE_APPROACH = "前方 {distance} 公尺有{type}，速限 {limit} 公里"
        const val DEFAULT_TEMPLATE_CLOSER = "距離測速點 {distance} 公尺，速限 {limit}，目前時速 {speed}"
        const val DEFAULT_TEMPLATE_OVERSPEED = "注意超速！目前時速 {speed} 公里，限速 {limit}"
        const val DEFAULT_TEMPLATE_PASSED = "已通過測速點"
        const val DEFAULT_TEMPLATE_NO_LIMIT = "前方 {distance} 公尺有{type}，請注意行車安全"
    }
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val TTS_ENGINE = stringPreferencesKey("tts_engine_package")
        val TTS_VOICE = stringPreferencesKey("tts_voice_name")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("speech_pitch")
        val MUTE_VOICE = booleanPreferencesKey("mute_voice")

        val URBAN_WARN_M = intPreferencesKey("urban_warn_meters")
        val HIGHWAY_WARN_M = intPreferencesKey("highway_warn_meters")
        val FINAL_WARN_M = intPreferencesKey("final_warn_meters")
        val OVERSPEED_TOLERANCE = intPreferencesKey("overspeed_tolerance_kmh")
        val HEADING_FILTER = booleanPreferencesKey("heading_filter_enabled")
        val OVERSPEED_BEEP = booleanPreferencesKey("overspeed_beep_enabled")
        val PASS_CHIME = booleanPreferencesKey("pass_chime_enabled")
        val FLOATING_HUD = booleanPreferencesKey("floating_hud_enabled")

        val TPL_APPROACH = stringPreferencesKey("tpl_approach")
        val TPL_CLOSER = stringPreferencesKey("tpl_closer")
        val TPL_OVERSPEED = stringPreferencesKey("tpl_overspeed")
        val TPL_PASSED = stringPreferencesKey("tpl_passed")
        val TPL_NO_LIMIT = stringPreferencesKey("tpl_no_limit")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            ttsEnginePackage = prefs[Keys.TTS_ENGINE] ?: "",
            ttsVoiceName = prefs[Keys.TTS_VOICE] ?: "",
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.05f,
            speechPitch = prefs[Keys.SPEECH_PITCH] ?: 1.0f,
            muteVoice = prefs[Keys.MUTE_VOICE] ?: false,
            urbanWarnMeters = prefs[Keys.URBAN_WARN_M] ?: 450,
            highwayWarnMeters = prefs[Keys.HIGHWAY_WARN_M] ?: 750,
            finalWarnMeters = prefs[Keys.FINAL_WARN_M] ?: 200,
            overspeedToleranceKmh = prefs[Keys.OVERSPEED_TOLERANCE] ?: 3,
            headingFilterEnabled = prefs[Keys.HEADING_FILTER] ?: true,
            overspeedBeepEnabled = prefs[Keys.OVERSPEED_BEEP] ?: true,
            passChimeEnabled = prefs[Keys.PASS_CHIME] ?: true,
            floatingHudEnabled = prefs[Keys.FLOATING_HUD] ?: true,
            templateApproach = prefs[Keys.TPL_APPROACH] ?: AppSettings.DEFAULT_TEMPLATE_APPROACH,
            templateCloser = prefs[Keys.TPL_CLOSER] ?: AppSettings.DEFAULT_TEMPLATE_CLOSER,
            templateOverspeed = prefs[Keys.TPL_OVERSPEED] ?: AppSettings.DEFAULT_TEMPLATE_OVERSPEED,
            templatePassed = prefs[Keys.TPL_PASSED] ?: AppSettings.DEFAULT_TEMPLATE_PASSED,
            templateNoLimit = prefs[Keys.TPL_NO_LIMIT] ?: AppSettings.DEFAULT_TEMPLATE_NO_LIMIT
        )
    }

    suspend fun updateTtsConfig(
        enginePackage: String? = null,
        voiceName: String? = null,
        rate: Float? = null,
        pitch: Float? = null,
        mute: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            enginePackage?.let { prefs[Keys.TTS_ENGINE] = it }
            voiceName?.let { prefs[Keys.TTS_VOICE] = it }
            rate?.let { prefs[Keys.SPEECH_RATE] = it.coerceIn(0.4f, 2.5f) }
            pitch?.let { prefs[Keys.SPEECH_PITCH] = it.coerceIn(0.5f, 2.0f) }
            mute?.let { prefs[Keys.MUTE_VOICE] = it }
        }
    }

    suspend fun updateRadarConfig(
        urbanWarnMeters: Int? = null,
        highwayWarnMeters: Int? = null,
        finalWarnMeters: Int? = null,
        overspeedToleranceKmh: Int? = null,
        headingFilterEnabled: Boolean? = null,
        overspeedBeepEnabled: Boolean? = null,
        passChimeEnabled: Boolean? = null,
        floatingHudEnabled: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            urbanWarnMeters?.let { prefs[Keys.URBAN_WARN_M] = it.coerceIn(200, 1200) }
            highwayWarnMeters?.let { prefs[Keys.HIGHWAY_WARN_M] = it.coerceIn(400, 2000) }
            finalWarnMeters?.let { prefs[Keys.FINAL_WARN_M] = it.coerceIn(80, 500) }
            overspeedToleranceKmh?.let { prefs[Keys.OVERSPEED_TOLERANCE] = it.coerceIn(0, 20) }
            headingFilterEnabled?.let { prefs[Keys.HEADING_FILTER] = it }
            overspeedBeepEnabled?.let { prefs[Keys.OVERSPEED_BEEP] = it }
            passChimeEnabled?.let { prefs[Keys.PASS_CHIME] = it }
            floatingHudEnabled?.let { prefs[Keys.FLOATING_HUD] = it }
        }
    }

    suspend fun updateTemplates(
        approach: String,
        closer: String,
        overspeed: String,
        passed: String,
        noLimit: String
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TPL_APPROACH] = approach
            prefs[Keys.TPL_CLOSER] = closer
            prefs[Keys.TPL_OVERSPEED] = overspeed
            prefs[Keys.TPL_PASSED] = passed
            prefs[Keys.TPL_NO_LIMIT] = noLimit
        }
    }

    suspend fun resetTemplates() {
        updateTemplates(
            approach = AppSettings.DEFAULT_TEMPLATE_APPROACH,
            closer = AppSettings.DEFAULT_TEMPLATE_CLOSER,
            overspeed = AppSettings.DEFAULT_TEMPLATE_OVERSPEED,
            passed = AppSettings.DEFAULT_TEMPLATE_PASSED,
            noLimit = AppSettings.DEFAULT_TEMPLATE_NO_LIMIT
        )
    }
}
