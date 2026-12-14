package com.speedshield.tts.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedshield.tts.data.AppSettings
import com.speedshield.tts.engine.GeoMath
import com.speedshield.tts.engine.RadarUiState
import com.speedshield.tts.ui.theme.AmberWarn
import com.speedshield.tts.ui.theme.CyanAccent
import com.speedshield.tts.ui.theme.EmeraldSafe
import com.speedshield.tts.ui.theme.NavyDark
import com.speedshield.tts.ui.theme.RedDanger
import com.speedshield.tts.ui.theme.SlateCard
import com.speedshield.tts.ui.theme.TextSecondary

@Composable
fun DashboardScreen(
    radarState: RadarUiState,
    settings: AppSettings,
    totalCameraCount: Int,
    hasLocationPermission: Boolean,
    hasOverlayPermission: Boolean,
    onRequestLocationPermission: () -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onStartService: () -> Unit,
    onStopService: () -> Unit,
    onToggleSimulation: () -> Unit,
    onToggleMute: () -> Unit,
    onToggleFloatingHud: (Boolean) -> Unit,
    onMinimizeToFloatingHud: () -> Unit
) {
    val activeAlert = radarState.activeAlert
    val isOverspeed = activeAlert?.isOverspeed == true

    val hudBorderColor by animateColorAsState(
        targetValue = when {
            isOverspeed -> RedDanger
            activeAlert != null -> AmberWarn
            radarState.isServiceRunning -> CyanAccent
            else -> Color(0xFF334155)
        },
        label = "hudBorder"
    )

    val hudBgColor by animateColorAsState(
        targetValue = when {
            isOverspeed -> Color(0xFF3B0D11)
            activeAlert != null -> Color(0xFF2B2110)
            else -> SlateCard
        },
        label = "hudBg"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 頂部狀態列：GPS 訊號、行車方位、附近點位數、靜音按鈕
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (radarState.hasGpsFix) EmeraldSafe.copy(alpha = 0.18f) else SlateCard
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (radarState.hasGpsFix) Icons.Default.GpsFixed else Icons.Default.GpsOff,
                            contentDescription = null,
                            tint = if (radarState.hasGpsFix) EmeraldSafe else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = when {
                                radarState.isSimulating -> "模擬行車中"
                                radarState.hasGpsFix -> "GPS 已定位"
                                radarState.isServiceRunning -> "搜尋衛星..."
                                else -> "待機中"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (radarState.hasGpsFix) EmeraldSafe else TextSecondary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = SlateCard
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Explore,
                            contentDescription = null,
                            tint = CyanAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        val compass = GeoMath.formatCompassDirection(radarState.bearing)
                        val deg = radarState.bearing?.toInt()?.let { "${it}°" } ?: ""
                        Text(
                            text = "$compass $deg".trim(),
                            fontSize = 12.sp,
                            color = Color.White
                        )
                    }
                }
            }

            IconButton(onClick = onToggleMute) {
                Icon(
                    imageVector = if (settings.muteVoice) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                    contentDescription = "切換語音靜音",
                    tint = if (settings.muteVoice) RedDanger else CyanAccent
                )
            }
        }

        // 權限提示橫幅 (若尚未授權定位或桌面懸浮窗)
        if (!hasLocationPermission || (settings.floatingHudEnabled && !hasOverlayPermission)) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF2A1F14)),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, AmberWarn.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = AmberWarn)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "完成權限設定以啟用完整神盾功能",
                            fontWeight = FontWeight.Bold,
                            color = AmberWarn
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!hasLocationPermission) {
                            Button(
                                onClick = onRequestLocationPermission,
                                colors = ButtonDefaults.buttonColors(containerColor = AmberWarn, contentColor = NavyDark)
                            ) {
                                Text("授權 GPS 定位", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (!hasOverlayPermission) {
                            OutlinedButton(onClick = onRequestOverlayPermission) {
                                Text("授權桌面懸浮窗")
                            }
                        }
                    }
                }
            }
        }

        // 核心神盾車速與限速標誌大儀表板
        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = hudBgColor),
            modifier = Modifier
                .fillMaxWidth()
                .border(2.5.dp, hudBorderColor, RoundedCornerShape(24.dp))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    // 左側：即時數位時速表
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = radarState.speedKmh.toString(),
                            fontSize = 84.sp,
                            fontWeight = FontWeight.Black,
                            color = if (isOverspeed) RedDanger else Color.White,
                            lineHeight = 86.sp
                        )
                        Text(
                            text = "目前時速 km/h",
                            fontSize = 14.sp,
                            color = TextSecondary,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    // 右側：台灣紅圈白底標準速限號誌
                    SpeedLimitSign(
                        speedLimit = activeAlert?.camera?.speedLimit,
                        isActive = activeAlert != null
                    )
                }

                Spacer(Modifier.height(18.dp))

                // 前方測速照相警示區
                if (activeAlert != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.32f))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                color = if (isOverspeed) RedDanger else AmberWarn,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (isOverspeed) "超速警告！" else activeAlert.camera.type.displayName,
                                    color = if (isOverspeed) Color.White else NavyDark,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }

                            Text(
                                text = "剩餘 ${activeAlert.distanceMeters} 公尺",
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isOverspeed) Color(0xFFFCA5A5) else Color(0xFFFDE047)
                            )
                        }

                        LinearProgressIndicator(
                            progress = { activeAlert.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp)),
                            color = if (isOverspeed) RedDanger else AmberWarn,
                            trackColor = Color.White.copy(alpha = 0.15f)
                        )

                        Text(
                            text = "${activeAlert.camera.road}（${activeAlert.camera.directionText}）",
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.9f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black.copy(alpha = 0.22f))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (radarState.isServiceRunning) "前方無測速照相，請安心駕駛" else "點擊下方按鈕啟動神盾背景測速",
                            fontSize = 14.sp,
                            color = TextSecondary
                        )
                        Text(
                            text = "資料庫 ${totalCameraCount} 點",
                            fontSize = 12.sp,
                            color = CyanAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // 最近一次自訂 TTS 語音字幕顯示卡
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.VolumeUp,
                    contentDescription = null,
                    tint = CyanAccent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "最近一筆 TTS 播報內容",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Text(
                        text = radarState.lastSpokenMessage,
                        fontSize = 14.sp,
                        color = Color.White,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // 主控按鈕：啟動 / 停止背景偵測 + 室內模擬行車測試
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!radarState.isServiceRunning) {
                Button(
                    onClick = {
                        if (hasLocationPermission) onStartService() else onRequestLocationPermission()
                    },
                    modifier = Modifier
                        .weight(1.2f)
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanAccent,
                        contentColor = NavyDark
                    )
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("啟動背景偵測", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onStopService,
                    modifier = Modifier
                        .weight(1.2f)
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RedDanger,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("停止測速偵測", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }

            FilledTonalButton(
                onClick = {
                    if (hasLocationPermission) onToggleSimulation() else onRequestLocationPermission()
                },
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Default.DirectionsCar, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (radarState.isSimulating) "停止模擬" else "模擬測試",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // 神盾招牌：桌面懸浮視窗 HUD 控制卡
        Card(
            colors = CardDefaults.cardColors(containerColor = SlateCard),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.PictureInPictureAlt,
                            contentDescription = null,
                            tint = CyanAccent
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "神盾桌面懸浮窗 (HUD)",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "疊加於 Google Maps 或導航王上方顯示時速與倒數",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    Switch(
                        checked = settings.floatingHudEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && !hasOverlayPermission) {
                                onRequestOverlayPermission()
                            }
                            onToggleFloatingHud(enabled)
                        }
                    )
                }

                if (radarState.isServiceRunning && settings.floatingHudEnabled && hasOverlayPermission) {
                    OutlinedButton(
                        onClick = onMinimizeToFloatingHud,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("退至背景並顯示桌面懸浮窗")
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedLimitSign(
    speedLimit: Int?,
    isActive: Boolean
) {
    val ringColor = if (isActive) RedDanger else Color(0xFF475569)
    val bgColor = if (isActive) Color.White else Color(0xFF1E293B)
    val textColor = if (isActive) Color(0xFF0F172A) else TextSecondary

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(104.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(11.dp, ringColor, CircleShape)
    ) {
        Text(
            text = when {
                speedLimit == null -> "--"
                speedLimit == 0 -> "執法"
                else -> speedLimit.toString()
            },
            fontSize = if (speedLimit != null && speedLimit >= 100) 30.sp else 36.sp,
            fontWeight = FontWeight.Black,
            color = textColor
        )
    }
}
