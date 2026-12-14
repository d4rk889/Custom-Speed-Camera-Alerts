package com.speedshield.tts.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocation
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.speedshield.tts.engine.RadarUiState
import com.speedshield.tts.model.CameraType
import com.speedshield.tts.model.SpeedCamera
import com.speedshield.tts.ui.theme.AmberWarn
import com.speedshield.tts.ui.theme.CyanAccent
import com.speedshield.tts.ui.theme.EmeraldSafe
import com.speedshield.tts.ui.theme.NavyDark
import com.speedshield.tts.ui.theme.RedDanger
import com.speedshield.tts.ui.theme.SlateCard
import com.speedshield.tts.ui.theme.TextSecondary

@Composable
fun CameraDatabaseScreen(
    cameras: List<SpeedCamera>,
    radarState: RadarUiState,
    feedback: DbFeedbackState,
    onSyncNpa: () -> Unit,
    onImportFile: (Uri, Boolean) -> Unit,
    onExportFile: (Uri) -> Unit,
    onAddManualCamera: (Double, Double, Int, String, String, CameraType) -> Unit,
    onPreviewCameraVoice: (SpeedCamera) -> Unit,
    onDeleteCamera: (String) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var mergeOnImport by remember { mutableStateOf(true) }
    var showAddDialog by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onImportFile(uri, mergeOnImport)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            onExportFile(uri)
        }
    }

    val npaCount = remember(cameras) { cameras.count { it.source == "NPA" } }
    val customCount = remember(cameras) { cameras.count { it.source != "NPA" } }

    val filteredCameras = remember(cameras, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            cameras.take(150)
        } else {
            cameras.filter {
                it.road.contains(q, ignoreCase = true) ||
                    it.directionText.contains(q, ignoreCase = true) ||
                    it.speedLimit.toString() == q ||
                    it.type.displayName.contains(q, ignoreCase = true)
            }.take(150)
        }
    }

    if (showAddDialog) {
        AddCustomCameraDialog(
            initialLat = radarState.latitude ?: 25.0478,
            initialLon = radarState.longitude ?: 121.5170,
            onDismiss = { showAddDialog = false },
            onConfirm = { lat, lon, limit, road, dir ->
                onAddManualCamera(lat, lon, limit, road, dir, CameraType.FIXED_SPEED)
                showAddDialog = false
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 統計與警政署一鍵同步卡片
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateCard),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("測速照相點位資料庫", fontWeight = FontWeight.Bold, fontSize = 18.sp)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatBadge(label = "總點位數", value = cameras.size.toString(), color = CyanAccent)
                        StatBadge(label = "警政署固定桿", value = npaCount.toString(), color = EmeraldSafe)
                        StatBadge(label = "自訂匯入點位", value = customCount.toString(), color = AmberWarn)
                    }

                    Button(
                        onClick = onSyncNpa,
                        enabled = !feedback.isLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (feedback.isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = NavyDark
                            )
                        } else {
                            Icon(Icons.Default.CloudDownload, contentDescription = null)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text("一鍵同步內政部警政署最新固定桿", fontWeight = FontWeight.Bold)
                    }

                    // 匯入 / 匯出 / 手動新增
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("匯入時保留舊自訂點位 (合併)", fontSize = 13.sp, color = TextSecondary)
                        Switch(checked = mergeOnImport, onCheckedChange = { mergeOnImport = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                importLauncher.launch(
                                    arrayOf("text/*", "application/json", "text/csv", "text/comma-separated-values", "*/*")
                                )
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("匯入 CSV/JSON", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = { exportLauncher.launch("speed_cameras_backup.json") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("匯出 JSON", fontSize = 12.sp)
                        }
                    }

                    OutlinedButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AddLocation, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("新增目前位置 / 自訂座標測速點")
                    }

                    feedback.message?.let { msg ->
                        Surface(
                            color = if (feedback.isError) RedDanger.copy(alpha = 0.2f) else EmeraldSafe.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                color = if (feedback.isError) Color(0xFFFCA5A5) else EmeraldSafe,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // 搜尋框
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                label = { Text("搜尋縣市、路段名稱或速限 (前 150 筆預覽)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 點位列表
        items(filteredCameras, key = { it.id }) { cam ->
            CameraListItem(
                camera = cam,
                onPreviewVoice = { onPreviewCameraVoice(cam) },
                onDelete = { onDeleteCamera(cam.id) }
            )
        }

        item {
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun StatBadge(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Black, color = color)
        Text(label, fontSize = 11.sp, color = TextSecondary)
    }
}

@Composable
private fun CameraListItem(
    camera: SpeedCamera,
    onPreviewVoice: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = RedDanger,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(46.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = if (camera.speedLimit > 0) camera.speedLimit.toString() else "執法",
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 16.sp
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = camera.road,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${camera.type.displayName} ｜ ${camera.directionText} ｜ 來源: ${camera.source}",
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            IconButton(onClick = onPreviewVoice) {
                Icon(Icons.Default.VolumeUp, contentDescription = "試聽此點位播報", tint = CyanAccent)
            }

            if (camera.source != "NPA") {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "刪除自訂點位", tint = RedDanger)
                }
            }
        }
    }
}

@Composable
private fun AddCustomCameraDialog(
    initialLat: Double,
    initialLon: Double,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double, Int, String, String) -> Unit
) {
    var latText by remember { mutableStateOf(initialLat.toString()) }
    var lonText by remember { mutableStateOf(initialLon.toString()) }
    var limitText by remember { mutableStateOf("60") }
    var roadText by remember { mutableStateOf("") }
    var dirText by remember { mutableStateOf("雙向") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增自訂測速照相點") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = roadText,
                    onValueChange = { roadText = it },
                    label = { Text("路段說明 (例：台1線省道南下)") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = limitText,
                        onValueChange = { limitText = it },
                        label = { Text("速限 km/h") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = dirText,
                        onValueChange = { dirText = it },
                        label = { Text("行向 (如 往南/雙向)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("緯度 Latitude") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it },
                    label = { Text("經度 Longitude") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lat = latText.toDoubleOrNull() ?: initialLat
                    val lon = lonText.toDoubleOrNull() ?: initialLon
                    val limit = limitText.toIntOrNull() ?: 60
                    onConfirm(lat, lon, limit, roadText, dirText)
                }
            ) {
                Text("新增點位")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
