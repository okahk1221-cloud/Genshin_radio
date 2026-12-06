package com.genshin.ambient

import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Android 13以上の通知権限リクエスト（メディアコントローラー表示用）
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        setContent {
            val darkColors = darkColorScheme(
                primary = Color(0xFFD4AF37),
                secondary = Color(0xFF64B5F6),
                background = Color(0xFF10131C),
                surface = Color(0xFF1B2030),
                onPrimary = Color(0xFF10131C),
                onBackground = Color(0xFFECEFF4),
                onSurface = Color(0xFFECEFF4)
            )
            MaterialTheme(colorScheme = darkColors) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MainAppScreen()
                }
            }
        }
    }
}

@Composable
fun MainAppScreen() {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }

    // Media3 Controller接続
    var controller by remember { mutableStateOf<MediaController?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentTitle by remember { mutableStateOf("曲を追加して再生してください") }
    var shuffleEnabled by remember { mutableStateOf(true) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_ALL) }

    DisposableEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val mc = future.get()
            controller = mc
            isPlaying = mc.isPlaying
            shuffleEnabled = mc.shuffleModeEnabled
            repeatMode = mc.repeatMode
            currentTitle = mc.mediaMetadata.title?.toString() ?: "待機中"

            mc.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    currentTitle = mediaMetadata.title?.toString() ?: "待機中"
                }
                override fun onShuffleModeEnabledChanged(enabled: Boolean) { shuffleEnabled = enabled }
                override fun onRepeatModeChanged(mode: Int) { repeatMode = mode }
            })
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            MediaController.releaseFuture(future)
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF151926)) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.PlayArrow, null) },
                    label = { Text("プレイヤー") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.QueueMusic, null) },
                    label = { Text("リスト") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.Settings, null) },
                    label = { Text("設定") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (selectedTab) {
                0 -> PlayerTab(
                    controller = controller,
                    isPlaying = isPlaying,
                    currentTitle = currentTitle,
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode
                )
                1 -> PlaylistTab()
                2 -> SettingsTab()
            }
        }
    }
}

@Composable
fun PlayerTab(
    controller: MediaController?,
    isPlaying: Boolean,
    currentTitle: String,
    shuffleEnabled: Boolean,
    repeatMode: Int
) {
    val slot by ServiceBridge.currentSlot.collectAsState()
    val weather by ServiceBridge.currentWeather.collectAsState()
    val rainEnabled by ServiceBridge.rainMixEnabled.collectAsState()
    val rainVolume by ServiceBridge.rainVolume.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // ステータスカード（時間帯・札幌の天気）
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("現在の環境（札幌）", fontSize = 12.sp, color = Color.Gray)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${slot.label}  ・  ${weather.label}",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { ServiceBridge.serviceRef?.refreshWeatherAndReload() }) {
                    Icon(Icons.Default.Refresh, contentDescription = "天気更新")
                }
            }
        }

        // 再生中の曲名
        Spacer(Modifier.height(8.dp))
        Text(
            text = currentTitle,
            fontSize = 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        // メイン操作ボタン（大きく押しやすく）
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            IconButton(
                onClick = { controller?.seekToPrevious() },
                modifier = Modifier.size(60.dp)
            ) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "前の曲", modifier = Modifier.size(44.dp))
            }

            Button(
                onClick = {
                    val mc = controller ?: return@Button
                    if (mc.isPlaying) {
                        mc.pause()
                    } else {
                        if (mc.mediaItemCount == 0) {
                            ServiceBridge.serviceRef?.reloadPlaylist(autoPlay = true)
                        } else {
                            mc.play()
                        }
                    }
                },
                shape = CircleShape,
                modifier = Modifier.size(84.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "再生/一時停止",
                    modifier = Modifier.size(48.dp)
                )
            }

            IconButton(
                onClick = { controller?.seekToNext() },
                modifier = Modifier.size(60.dp)
            ) {
                Icon(Icons.Default.SkipNext, contentDescription = "次の曲", modifier = Modifier.size(44.dp))
            }
        }

        // シャッフル・リピート切替
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FilledTonalButton(
                onClick = { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
            ) {
                Icon(Icons.Default.Shuffle, null)
                Spacer(Modifier.width(6.dp))
                Text(if (shuffleEnabled) "シャッフル ON" else "シャッフル OFF")
            }

            FilledTonalButton(
                onClick = {
                    controller?.let {
                        it.repeatMode = if (it.repeatMode == Player.REPEAT_MODE_ONE) {
                            Player.REPEAT_MODE_ALL
                        } else {
                            Player.REPEAT_MODE_ONE
                        }
                    }
                }
            ) {
                Icon(
                    if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat,
                    null
                )
                Spacer(Modifier.width(6.dp))
                Text(if (repeatMode == Player.REPEAT_MODE_ONE) "1曲リピート" else "全曲リピート")
            }
        }

        // 雨音ミックスカード
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.WaterDrop, null, tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                        Text("雨音ミックスを重ねる", fontWeight = FontWeight.Medium)
                    }
                    Switch(
                        checked = rainEnabled,
                        onCheckedChange = { ServiceBridge.serviceRef?.setRainMix(it) }
                    )
                }
                if (rainEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text("雨音の音量: ${(rainVolume * 100).toInt()}%", fontSize = 12.sp, color = Color.Gray)
                    Slider(
                        value = rainVolume,
                        onValueChange = { ServiceBridge.serviceRef?.setRainVolume(it) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaylistTab() {
    val context = LocalContext.current
    var tracks by remember { mutableStateOf(AppStorage.loadTracks(context)) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val newItems = uris.map { uri ->
            // 再起動してもMP3の読み込み権限が切れないように永続化
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}

            val title = queryDisplayName(context, uri)
            TrackItem(uri = uri.toString(), title = title)
        }
        val updated = tracks + newItems.filter { n -> tracks.none { it.uri == n.uri } }
        tracks = updated
        AppStorage.saveTracks(context, updated)
        ServiceBridge.serviceRef?.onTracksChanged()
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("登録済みBGM (${tracks.size}曲)", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Button(onClick = { picker.launch(arrayOf("audio/*")) }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(4.dp))
                Text("MP3を追加")
            }
        }
        Text(
            "※タグを何も選ばない場合は「指定なし（いつでも再生対象）」になります",
            fontSize = 12.sp,
            color = Color.Gray,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(tracks, key = { it.uri }) { track ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                track.title,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                val updated = tracks.filterNot { it.uri == track.uri }
                                tracks = updated
                                AppStorage.saveTracks(context, updated)
                                ServiceBridge.serviceRef?.onTracksChanged()
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "削除", tint = Color(0xFFEF5350))
                            }
                        }

                        // 時間帯タグ
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(TimeSlot.MORNING, TimeSlot.DAY, TimeSlot.EVENING, TimeSlot.NIGHT).forEach { slot ->
                                val selected = slot in track.timeSlots
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val nextSlots = if (selected) track.timeSlots - slot else track.timeSlots + slot
                                        val updated = tracks.map {
                                            if (it.uri == track.uri) it.copy(timeSlots = nextSlots) else it
                                        }
                                        tracks = updated
                                        AppStorage.saveTracks(context, updated)
                                        ServiceBridge.serviceRef?.onTracksChanged()
                                    },
                                    label = { Text(slot.label, fontSize = 12.sp) }
                                )
                            }
                        }

                        // 天気タグ
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WeatherType.entries.forEach { w ->
                                val selected = w in track.weathers
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val nextW = if (selected) track.weathers - w else track.weathers + w
                                        val updated = tracks.map {
                                            if (it.uri == track.uri) it.copy(weathers = nextW) else it
                                        }
                                        tracks = updated
                                        AppStorage.saveTracks(context, updated)
                                        ServiceBridge.serviceRef?.onTracksChanged()
                                    },
                                    label = { Text(w.label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsTab() {
    val context = LocalContext.current
    var config by remember { mutableStateOf(AppStorage.loadConfig(context)) }

    fun saveAndApply(newCfg: ScheduleConfig) {
        config = newCfg
        AppStorage.saveConfig(context, newCfg)
        ServiceBridge.serviceRef?.onConfigChanged()
    }

    fun openTimePicker(currentMin: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(
            context,
            { _, h, m -> onPicked(h * 60 + m) },
            (currentMin / 60) % 24,
            currentMin % 60,
            true
        ).show()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("時間帯スケジュール設定", fontSize = 18.sp, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(12.dp)) {
                TimeRow("朝 の開始時刻", config.morningMin) {
                    openTimePicker(config.morningMin) { saveAndApply(config.copy(morningMin = it)) }
                }
                HorizontalDivider(color = Color.DarkGray)
                TimeRow("昼 の開始時刻", config.dayMin) {
                    openTimePicker(config.dayMin) { saveAndApply(config.copy(dayMin = it)) }
                }
                HorizontalDivider(color = Color.DarkGray)
                TimeRow("夕方 の開始時刻", config.eveningMin) {
                    openTimePicker(config.eveningMin) { saveAndApply(config.copy(eveningMin = it)) }
                }
                HorizontalDivider(color = Color.DarkGray)
                TimeRow("夜 の開始時刻", config.nightMin) {
                    openTimePicker(config.nightMin) { saveAndApply(config.copy(nightMin = it)) }
                }
                HorizontalDivider(color = Color.DarkGray)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("夜間自動停止を有効にする")
                    Switch(
                        checked = config.autoStopEnabled,
                        onCheckedChange = { saveAndApply(config.copy(autoStopEnabled = it)) }
                    )
                }
                if (config.autoStopEnabled) {
                    TimeRow("自動停止の開始時刻", config.stopMin) {
                        openTimePicker(config.stopMin) { saveAndApply(config.copy(stopMin = it)) }
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Text("環境音・Bluetooth設定", fontSize = 18.sp, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("雨の日は自動で雨音を混ぜる")
                        Text("札幌の天気が雨のとき自動で雨音ON", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = config.rainAutoOnWeather,
                        onCheckedChange = { saveAndApply(config.copy(rainAutoOnWeather = it)) }
                    )
                }

                HorizontalDivider(color = Color.DarkGray)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bluetooth切断防止（キープアライブ）")
                        Text("無音時も極小信号を流しNest Miniの切断を防止", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = config.btKeepAlive,
                        onCheckedChange = { saveAndApply(config.copy(btKeepAlive = it)) }
                    )
                }
            }
        }
    }
}

@Composable
fun TimeRow(label: String, minutes: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label)
        OutlinedButton(onClick = onClick) {
            Text(formatMinutes(minutes), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) {
            return cursor.getString(idx).substringBeforeLast(".")
        }
    }
    return uri.lastPathSegment ?: "名称未設定トラック"
}
