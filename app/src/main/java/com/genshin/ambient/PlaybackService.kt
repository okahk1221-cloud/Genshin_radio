package com.genshin.ambient

import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object ServiceBridge {
    private val _currentSlot = MutableStateFlow(TimeSlot.DAY)
    val currentSlot = _currentSlot.asStateFlow()

    private val _currentWeather = MutableStateFlow(WeatherType.CLOUDY)
    val currentWeather = _currentWeather.asStateFlow()

    private val _rainMixEnabled = MutableStateFlow(false)
    val rainMixEnabled = _rainMixEnabled.asStateFlow()

    private val _rainVolume = MutableStateFlow(0.35f)
    val rainVolume = _rainVolume.asStateFlow()

    var serviceRef: PlaybackService? = null

    fun updateSlot(slot: TimeSlot) { _currentSlot.value = slot }
    fun updateWeather(weather: WeatherType) { _currentWeather.value = weather }
    fun updateRainState(enabled: Boolean) { _rainMixEnabled.value = enabled }
    fun updateRainVol(vol: Float) { _rainVolume.value = vol }
}

class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val keepAliveEngine = BluetoothKeepAliveEngine()
    private val rainEngine = RainSoundEngine()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var lastSlot: TimeSlot? = null
    private var lastWeather: WeatherType = WeatherType.CLOUDY
    private var manualRainOverride: Boolean? = null

    override fun onCreate() {
        super.onCreate()
        ServiceBridge.serviceRef = this

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttrs, true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        // デフォルトはシャッフル連続再生
        player.shuffleModeEnabled = true
        player.repeatMode = Player.REPEAT_MODE_ALL

        mediaSession = MediaSession.Builder(this, player).build()

        val config = AppStorage.loadConfig(this)
        keepAliveEngine.setEnabled(config.btKeepAlive)

        // 初回天気取得とプレイリスト構築
        serviceScope.launch {
            refreshWeatherAndReload(autoPlayIfActive = false)
        }

        // 1分ごとの時間帯チェック
        serviceScope.launch {
            while (isActive) {
                delay(60_000L)
                checkScheduleTick()
            }
        }

        // 1時間ごとの天気更新
        serviceScope.launch {
            while (isActive) {
                delay(3_600_000L)
                refreshWeatherAndReload(autoPlayIfActive = player.isPlaying)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    fun refreshWeatherAndReload(autoPlayIfActive: Boolean = player.isPlaying) {
        serviceScope.launch {
            val weather = WeatherFetcher.fetchSapporoWeather()
            lastWeather = weather
            ServiceBridge.updateWeather(weather)
            applyRainAutoRule()
            reloadPlaylist(autoPlay = autoPlayIfActive)
        }
    }

    fun onConfigChanged() {
        val config = AppStorage.loadConfig(this)
        keepAliveEngine.setEnabled(config.btKeepAlive)
        applyRainAutoRule()
        checkScheduleTick(forceReload = true)
    }

    fun onTracksChanged() {
        reloadPlaylist(autoPlay = player.isPlaying)
    }

    fun setRainMix(enabled: Boolean) {
        manualRainOverride = enabled
        rainEngine.setPlaying(enabled)
        ServiceBridge.updateRainState(enabled)
    }

    fun setRainVolume(volume: Float) {
        rainEngine.setVolume(volume)
        ServiceBridge.updateRainVol(volume)
    }

    private fun applyRainAutoRule() {
        val config = AppStorage.loadConfig(this)
        if (manualRainOverride != null) return
        val shouldPlayRain = config.rainAutoOnWeather && lastWeather == WeatherType.RAIN && lastSlot != TimeSlot.SLEEP
        rainEngine.setPlaying(shouldPlayRain)
        ServiceBridge.updateRainState(shouldPlayRain)
    }

    private fun checkScheduleTick(forceReload: Boolean = false) {
        val config = AppStorage.loadConfig(this)
        val newSlot = getCurrentTimeSlot(config)
        ServiceBridge.updateSlot(newSlot)

        if (newSlot != lastSlot || forceReload) {
            val wasSleep = (lastSlot == TimeSlot.SLEEP)
            lastSlot = newSlot

            if (newSlot == TimeSlot.SLEEP) {
                player.pause()
                if (manualRainOverride == null) {
                    rainEngine.setPlaying(false)
                    ServiceBridge.updateRainState(false)
                }
            } else {
                applyRainAutoRule()
                // 朝になって停止時間から復帰した、または再生中だった場合は自動再生
                reloadPlaylist(autoPlay = wasSleep || player.isPlaying)
            }
        }
    }

    fun reloadPlaylist(autoPlay: Boolean) {
        val config = AppStorage.loadConfig(this)
        val slot = getCurrentTimeSlot(config)
        lastSlot = slot
        ServiceBridge.updateSlot(slot)

        val allTracks = AppStorage.loadTracks(this)
        if (allTracks.isEmpty()) {
            player.clearMediaItems()
            return
        }

        // 1. 時間帯＆天気の両方に一致（未選択＝指定なし扱い）
        var matched = allTracks.filter { track ->
            val timeOk = track.timeSlots.isEmpty() || slot in track.timeSlots
            val weatherOk = track.weathers.isEmpty() || lastWeather in track.weathers
            timeOk && weatherOk
        }
        // 2. 該当0曲なら時間帯のみでフォールバック
        if (matched.isEmpty()) {
            matched = allTracks.filter { it.timeSlots.isEmpty() || slot in it.timeSlots }
        }
        // 3. それでも0曲なら全曲対象にして無音を防ぐ
        if (matched.isEmpty()) {
            matched = allTracks
        }

        val items = matched.map { t ->
            MediaItem.Builder()
                .setUri(Uri.parse(t.uri))
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(t.title)
                        .setArtist("Genshin Ambient (${slot.label} / ${lastWeather.label})")
                        .build()
                )
                .build()
        }

        player.setMediaItems(items)
        player.prepare()
        if (autoPlay && slot != TimeSlot.SLEEP) {
            player.play()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        keepAliveEngine.stop()
        rainEngine.stop()
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        ServiceBridge.serviceRef = null
        super.onDestroy()
    }
}
