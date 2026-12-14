package com.speedshield.tts.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.tts.TtsStatusState
import com.speedshield.tts.ui.theme.CyanAccent
import com.speedshield.tts.ui.theme.EmeraldSafe
import com.speedshield.tts.ui.theme.SlateCard
import com.speedshield.tts.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TtsSettingsScreen(
    settings: AppSettings,
    ttsStatus: TtsStatusState,
    onSelectEngine: (String) -> Unit,
    onSelectVoice: (String) -> Unit,
    onUpdateRatePitch: (Float, Float) -> Unit,
    onRescanEngines: () -> Unit,
    onPreviewTemplate: (String) -> Unit,
    onSaveTemplates: (String, String, String, String, String) -> Unit,
    onResetTemplates: () -> Unit,
    onUpdateRadarPrefs: (
        urbanWarn: Int?,
        highwayWarn: Int?,
        finalWarn: Int?,
        tolerance: Int?,
        headingFilter: Boolean?,
        overspeedBeep: Boolean?,
        passChime: Boolean?
    ) -> Unit
) {
    val context = LocalContext.current

    var engineExpanded by remember { mutableStateOf(false) }
    var voiceExpanded by remember { mutableStateOf(false) }

    var rateSlider by remember(settings.speechRate) { mutableFloatStateOf(settings.speechRate) }
    var pitchSlider by remember(settings.speechPitch) { mutableFloatStateOf(settings.speechPitch) }

    var tplApproach by remember(settings.templateApproach) { mutableStateOf(settings.templateApproach) }
    var tplCloser by remember(settings.templateCloser) { mutableStateOf(settings.templateCloser) }
    var tplOverspeed by remember(settings.templateOverspeed) { mutableStateOf(settings.templateOverspeed) }
    var tplPassed by remember(settings.templatePassed) { mutableStateOf(settings.templatePassed) }
    var tplNoLimit by remember(settings.templateNoLimit) { mutableStateOf(settings.templateNoLimit) }

    LaunchedEffect(settings) {
        tplApproach = settings.templateApproach
        tplCloser = settings.templateCloser
        tplOverspeed = settings.templateOverspeed
        tplPassed = settings.templatePassed
        tplNoLimit = settings.templateNoLimit
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. 第三方系統 TTS 引擎與音色選擇區
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.RecordVoiceOver, contentDescription = null, tint = CyanAccent)
                        Spacer(Modifier.width(8.dp))
                        Text("系統與第三方 TTS 引擎", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    }
                    TextButton(onClick = onRescanEngines) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("重新掃描")
                    }
                }

                Text(
                    text = ttsStatus.statusMessage,
                    fontSize = 12.sp,
                    color = if (ttsStatus.isReady) EmeraldSafe else TextSecondary
                )

                // 引擎下拉選單
                val currentEngineLabel = if (settings.ttsEnginePackage.isBlank()) {
                    "跟隨手機系統預設引擎 (${ttsStatus.activeEnginePackage.ifBlank { "預設" }})"
                } else {
                    ttsStatus.availableEngines.firstOrNull { it.packageName == settings.ttsEnginePackage }?.label
                        ?: settings.ttsEnginePackage
                }

                ExposedDropdownMenuBox(
                    expanded = engineExpanded,
                    onExpandedChange = { engineExpanded = !engineExpanded }
                ) {
                    OutlinedTextField(
                        value = currentEngineLabel,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("選擇發音 TTS 引擎 (支援 MultiTTS / Sherpa / 自製引擎)") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = engineExpanded) },
                        modifier = Modifier
                            .menuAnchor()
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = engineExpanded,
                        onDismissRequest = { engineExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("跟隨手機系統預設 TTS 引擎") },
                            onClick = {
                                onSelectEngine("")
                                engineExpanded = false
                            }
                        )
                        ttsStatus.availableEngines.forEach { engineOpt ->
                            DropdownMenuItem(
                                text = { Text(engineOpt.label) },
                                onClick = {
                                    onSelectEngine(engineOpt.packageName)
                                    engineExpanded = false
                                }
                            )
                        }
                    }
                }

                // 音色 (Voice) 下拉選單
                if (ttsStatus.availableVoices.isNotEmpty()) {
                    val currentVoiceLabel = if (settings.ttsVoiceName.isBlank()) {
                        "使用該引擎預設音色"
                    } else {
                        ttsStatus.availableVoices.firstOrNull { it.name == settings.ttsVoiceName }?.displayLabel
                            ?: settings.ttsVoiceName
                    }

                    ExposedDropdownMenuBox(
                        expanded = voiceExpanded,
                        onExpandedChange = { voiceExpanded = !voiceExpanded }
                    ) {
                        OutlinedTextField(
                            value = currentVoiceLabel,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("選擇語音音色 (Voice)") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = voiceExpanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = voiceExpanded,
                            onDismissRequest = { voiceExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("使用該引擎預設音色") },
                                onClick = {
                                    onSelectVoice("")
                                    voiceExpanded = false
                                }
                            )
                            ttsStatus.availableVoices.take(60).forEach { voiceOpt ->
                                DropdownMenuItem(
                                    text = { Text(voiceOpt.displayLabel) },
                                    onClick = {
                                        onSelectVoice(voiceOpt.name)
                                        voiceExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // 快捷開啟系統 TTS 設定 / 開啟第三方 TTS App 切換模型
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { openSystemTtsSettings(context) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("系統 TTS 設定", fontSize = 12.sp)
                    }

                    val targetPkg = settings.ttsEnginePackage.ifBlank { ttsStatus.activeEnginePackage }
                    if (targetPkg.isNotBlank()) {
                        OutlinedButton(
                            onClick = { launchEngineApp(context, targetPkg) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("開啟引擎 App", fontSize = 12.sp)
                        }
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                // 語速與音調調整
                Text(
                    text = "語速：${String.format(Locale.US, "%.2f", rateSlider)}x",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = rateSlider,
                    onValueChange = { rateSlider = it },
                    onValueChangeFinished = { onUpdateRatePitch(rateSlider, pitchSlider) },
                    valueRange = 0.5f..2.0f
                )

                Text(
                    text = "音調：${String.format(Locale.US, "%.2f", pitchSlider)}x",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Slider(
                    value = pitchSlider,
                    onValueChange = { pitchSlider = it },
                    onValueChangeFinished = { onUpdateRatePitch(rateSlider, pitchSlider) },
                    valueRange = 0.5f..1.8f
                )

                Button(
                    onClick = { onPreviewTemplate(tplApproach) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.VolumeUp, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("立即試聽目前 TTS 發音")
                }
            }
        }

        // 2. 自訂播報台詞模板區
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("自訂播報台詞模板", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    text = "可在台詞中自由插入以下動態變數：",
                    fontSize = 12.sp,
                    color = TextSecondary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "{distance} 距離",
                        "{limit} 速限",
                        "{speed} 目前時速",
                        "{type} 照相類型",
                        "{road} 路段",
                        "{direction} 行向"
                    ).forEach { tag ->
                        AssistChip(
                            onClick = {},
                            label = { Text(tag, fontSize = 11.sp) }
                        )
                    }
                }

                TemplateInputBlock(
                    label = "初次接近預警 (例：450~750m)",
                    value = tplApproach,
                    onValueChange = { tplApproach = it },
                    onPreview = { onPreviewTemplate(tplApproach) }
                )

                TemplateInputBlock(
                    label = "最後倒數提醒 (例：200m)",
                    value = tplCloser,
                    onValueChange = { tplCloser = it },
                    onPreview = { onPreviewTemplate(tplCloser) }
                )

                TemplateInputBlock(
                    label = "超速警告台詞",
                    value = tplOverspeed,
                    onValueChange = { tplOverspeed = it },
                    onPreview = { onPreviewTemplate(tplOverspeed) }
                )

                TemplateInputBlock(
                    label = "通過測速點台詞 (留空則只播通過音效)",
                    value = tplPassed,
                    onValueChange = { tplPassed = it },
                    onPreview = { if (tplPassed.isNotBlank()) onPreviewTemplate(tplPassed) }
                )

                TemplateInputBlock(
                    label = "無速限科技執法提醒",
                    value = tplNoLimit,
                    onValueChange = { tplNoLimit = it },
                    onPreview = { onPreviewTemplate(tplNoLimit) }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            onSaveTemplates(tplApproach, tplCloser, tplOverspeed, tplPassed, tplNoLimit)
                            Toast.makeText(context, "已儲存自訂播報台詞！", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1.2f)
                    ) {
                        Text("儲存全部台詞", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            onResetTemplates()
                            Toast.makeText(context, "已還原預設台詞", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("還原預設")
                    }
                }
            }
        }

        // 3. 神盾預警距離與防誤報參數設定
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("測速預警距離與防誤報設定", fontWeight = FontWeight.Bold, fontSize = 17.sp)

                var urbanSlider by remember(settings.urbanWarnMeters) {
                    mutableFloatStateOf(settings.urbanWarnMeters.toFloat())
                }
                Text("一般平面道路預警距離：${urbanSlider.roundToInt()} 公尺", fontSize = 13.sp)
                Slider(
                    value = urbanSlider,
                    onValueChange = { urbanSlider = it },
                    onValueChangeFinished = {
                        onUpdateRadarPrefs(urbanSlider.roundToInt(), null, null, null, null, null, null)
                    },
                    valueRange = 250f..900f
                )

                var highwaySlider by remember(settings.highwayWarnMeters) {
                    mutableFloatStateOf(settings.highwayWarnMeters.toFloat())
                }
                Text("高速 / 快速道路 (速限≥80) 預警距離：${highwaySlider.roundToInt()} 公尺", fontSize = 13.sp)
                Slider(
                    value = highwaySlider,
                    onValueChange = { highwaySlider = it },
                    onValueChangeFinished = {
                        onUpdateRadarPrefs(null, highwaySlider.roundToInt(), null, null, null, null, null)
                    },
                    valueRange = 500f..1500f
                )

                var toleranceSlider by remember(settings.overspeedToleranceKmh) {
                    mutableFloatStateOf(settings.overspeedToleranceKmh.toFloat())
                }
                Text("超速警告容許緩衝：+${toleranceSlider.roundToInt()} km/h", fontSize = 13.sp)
                Slider(
                    value = toleranceSlider,
                    onValueChange = { toleranceSlider = it },
                    onValueChangeFinished = {
                        onUpdateRadarPrefs(null, null, null, toleranceSlider.roundToInt(), null, null, null)
                    },
                    valueRange = 0f..15f
                )

                SwitchPreferenceRow(
                    title = "行車方位角過濾 (防對向與平行車道誤報)",
                    checked = settings.headingFilterEnabled,
                    onCheckedChange = { onUpdateRadarPrefs(null, null, null, null, it, null, null) }
                )

                SwitchPreferenceRow(
                    title = "超速雷達警示音 (嗶-嗶雙短音)",
                    checked = settings.overspeedBeepEnabled,
                    onCheckedChange = { onUpdateRadarPrefs(null, null, null, null, null, it, null) }
                )

                SwitchPreferenceRow(
                    title = "通過測速桿解除提示音",
                    checked = settings.passChimeEnabled,
                    onCheckedChange = { onUpdateRadarPrefs(null, null, null, null, null, null, it) }
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun TemplateInputBlock(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    onPreview: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, fontSize = 12.sp, color = TextSecondary)
            FilledTonalButton(
                onClick = onPreview,
                modifier = Modifier.height(30.dp)
            ) {
                Text("試聽", fontSize = 11.sp)
            }
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            maxLines = 2
        )
    }
}

@Composable
private fun SwitchPreferenceRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun openSystemTtsSettings(context: Context) {
    runCatching {
        val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "無法直接開啟系統 TTS 設定，請至手機「設定 -> 協助工具/語言 -> 文字轉語音」", Toast.LENGTH_LONG).show()
    }
}

private fun launchEngineApp(context: Context, packageName: String) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
    if (launchIntent != null) {
        context.startActivity(launchIntent)
    } else {
        openSystemTtsSettings(context)
    }
}
