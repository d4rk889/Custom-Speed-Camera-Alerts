package com.speedshield.tts.tts

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

data class TtsEngineOption(
    val packageName: String,
    val label: String
)

data class TtsVoiceOption(
    val name: String,
    val displayLabel: String,
    val localeTag: String
)

data class TtsStatusState(
    val isReady: Boolean = false,
    val activeEnginePackage: String = "",
    val availableEngines: List<TtsEngineOption> = emptyList(),
    val availableVoices: List<TtsVoiceOption> = emptyList(),
    val selectedVoiceName: String = "",
    val statusMessage: String = "正在初始化語音引擎..."
)

class CustomTtsManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var tts: TextToSpeech? = null
    private var currentEnginePkg: String? = null
    private var preferredVoiceName: String = ""
    private var speechRate: Float = 1.05f
    private var speechPitch: Float = 1.0f
    private var isMuted: Boolean = false

    private val _status = MutableStateFlow(
        TtsStatusState(availableEngines = queryInstalledTtsEngines())
    )
    val status: StateFlow<TtsStatusState> = _status.asStateFlow()

    private val navAudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private val audioFocusRequest = AudioFocusRequest.Builder(
        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
    )
        .setAudioAttributes(navAudioAttributes)
        .setAcceptsDelayedFocusGain(false)
        .setOnAudioFocusChangeListener { /* 導航短語音不需額外中斷 */ }
        .build()

    init {
        initEngine("")
    }

    /**
     * 透過 PackageManager 查詢手機內所有支援 TTS_SERVICE 的引擎
     * (例如 Google 語音服務、Samsung TTS、MultiTTS、TTS-Server、Sherpa-ONNX、Edge TTS 等)
     */
    fun queryInstalledTtsEngines(): List<TtsEngineOption> {
        val pm = context.packageManager
        val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
        val services = pm.queryIntentServices(intent, 0)
        val options = services.mapNotNull { resolveInfo ->
            val pkg = resolveInfo.serviceInfo?.packageName ?: return@mapNotNull null
            val appLabel = resolveInfo.serviceInfo.applicationInfo?.loadLabel(pm)?.toString()
                ?: resolveInfo.loadLabel(pm).toString()
            TtsEngineOption(packageName = pkg, label = "$appLabel ($pkg)")
        }.distinctBy { it.packageName }

        return options
    }

    @Synchronized
    fun applySettings(
        enginePackage: String,
        voiceName: String,
        rate: Float,
        pitch: Float,
        mute: Boolean
    ) {
        speechRate = rate.coerceIn(0.4f, 2.5f)
        speechPitch = pitch.coerceIn(0.5f, 2.0f)
        isMuted = mute
        preferredVoiceName = voiceName

        if (currentEnginePkg != enginePackage || tts == null) {
            initEngine(enginePackage)
        } else {
            tts?.let { engine ->
                engine.setSpeechRate(speechRate)
                engine.setPitch(speechPitch)
                applyVoiceIfAvailable(engine, voiceName)
            }
        }
    }

    @Synchronized
    fun initEngine(enginePackage: String) {
        currentEnginePkg = enginePackage
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null

        val refreshedEngines = queryInstalledTtsEngines()
        _status.value = _status.value.copy(
            isReady = false,
            availableEngines = refreshedEngines,
            statusMessage = "正在連線至 TTS 引擎..."
        )

        val listener = TextToSpeech.OnInitListener { initCode ->
            if (initCode == TextToSpeech.SUCCESS) {
                onTtsInitialized()
            } else {
                _status.value = _status.value.copy(
                    isReady = false,
                    statusMessage = "TTS 引擎初始化失敗 (代碼 $initCode)，請確認該 TTS 引擎已在系統設定啟用"
                )
            }
        }

        tts = if (enginePackage.isBlank()) {
            TextToSpeech(context.applicationContext, listener)
        } else {
            TextToSpeech(context.applicationContext, listener, enginePackage)
        }
    }

    private fun onTtsInitialized() {
        val engine = tts ?: return
        engine.setAudioAttributes(navAudioAttributes)
        engine.setSpeechRate(speechRate)
        engine.setPitch(speechPitch)

        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                abandonAudioFocusSafely()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                abandonAudioFocusSafely()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                abandonAudioFocusSafely()
            }
        })

        // 設定預設語系 (優先台灣繁體中文 -> 中文 -> 系統語系)
        runCatching {
            val twResult = engine.setLanguage(Locale.TAIWAN)
            if (twResult == TextToSpeech.LANG_MISSING_DATA || twResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                val zhResult = engine.setLanguage(Locale.CHINESE)
                if (zhResult == TextToSpeech.LANG_MISSING_DATA || zhResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.language = Locale.getDefault()
                }
            }
        }

        // 讀取引擎合併清單與可用音色 (包在 runCatching 以相容各類自製/開源第三方 TTS 包裝器)
        val mergedEngines = buildList<TtsEngineOption> {
            val baseEngines = queryInstalledTtsEngines()
            addAll(baseEngines)
            val seenPackages = baseEngines.map { it.packageName }.toMutableSet()
            runCatching {
                engine.engines?.forEach { info ->
                    val name = info.name ?: return@forEach
                    if (seenPackages.add(name)) {
                        add(TtsEngineOption(name, "${info.label} ($name)"))
                    }
                }
            }
        }

        val voiceList = runCatching {
            engine.voices
                ?.filterNotNull()
                ?.sortedWith(
                    compareByDescending<Voice> { it.locale.language.startsWith("zh") }
                        .thenByDescending { it.locale.country.equals("TW", ignoreCase = true) }
                        .thenBy { it.name }
                )
                ?.map { v ->
                    val qualityTag = if (v.isNetworkConnectionRequired) "雲端" else "離線"
                    TtsVoiceOption(
                        name = v.name,
                        displayLabel = "${v.locale.displayName} - ${v.name} [$qualityTag]",
                        localeTag = v.locale.toLanguageTag()
                    )
                }
                .orEmpty()
        }.getOrDefault(emptyList())

        val activePkg = runCatching { engine.defaultEngine }.getOrNull()
            ?.takeIf { currentEnginePkg.isNullOrBlank() }
            ?: currentEnginePkg.orEmpty()

        applyVoiceIfAvailable(engine, preferredVoiceName)

        _status.value = TtsStatusState(
            isReady = true,
            activeEnginePackage = activePkg,
            availableEngines = mergedEngines,
            availableVoices = voiceList,
            selectedVoiceName = preferredVoiceName,
            statusMessage = "TTS 就緒（共偵測到 ${mergedEngines.size} 個引擎、${voiceList.size} 種音色）"
        )
    }

    private fun applyVoiceIfAvailable(engine: TextToSpeech, voiceName: String) {
        if (voiceName.isBlank()) return
        runCatching {
            val matched = engine.voices?.firstOrNull { it?.name == voiceName }
            if (matched != null) {
                engine.voice = matched
                _status.value = _status.value.copy(selectedVoiceName = matched.name)
            }
        }
    }

    /**
     * 播報文字（自動壓低背景音樂/導航音量，播完自動恢復）
     */
    fun speak(text: String, flushQueue: Boolean = true, forceEvenIfMuted: Boolean = false) {
        if (text.isBlank()) return
        if (isMuted && !forceEvenIfMuted) return

        val engine = tts ?: return
        if (!_status.value.isReady) return

        requestAudioFocusSafely()

        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val utteranceId = "shield-${UUID.randomUUID()}"
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }

        val result = engine.speak(text, queueMode, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            abandonAudioFocusSafely()
        }
    }

    /**
     * 超速雙短音提示 (嗶-嗶)
     */
    fun playOverspeedBeep() {
        if (isMuted) return
        runCatching {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
            toneGen.startTone(ToneGenerator.TONE_PROP_BEEP2, 220)
            mainHandler.postDelayed({ runCatching { toneGen.release() } }, 350L)
        }
    }

    /**
     * 通過測速點提示音 (輕快短音)
     */
    fun playPassChime() {
        if (isMuted) return
        runCatching {
            val toneGen = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 75)
            toneGen.startTone(ToneGenerator.TONE_PROP_ACK, 180)
            mainHandler.postDelayed({ runCatching { toneGen.release() } }, 300L)
        }
    }

    private fun requestAudioFocusSafely() {
        runCatching {
            audioManager.requestAudioFocus(audioFocusRequest)
        }
    }

    private fun abandonAudioFocusSafely() {
        runCatching {
            audioManager.abandonAudioFocusRequest(audioFocusRequest)
        }
    }

    @Synchronized
    fun shutdown() {
        abandonAudioFocusSafely()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }
}
