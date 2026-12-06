package com.genshin.ambient

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Bluetooth切断防止用：耳に聞こえない超極小信号（-84dB / 25Hz）を静的ループ再生
 */
class BluetoothKeepAliveEngine {
    private var audioTrack: AudioTrack? = null
    private var running = false

    fun setEnabled(enabled: Boolean) {
        if (enabled && !running) start()
        else if (!enabled && running) stop()
    }

    private fun start() {
        try {
            val sampleRate = 44100
            val numSamples = sampleRate // 1秒ループ
            val pcm = ShortArray(numSamples) { i ->
                // 振幅2（最大32767に対して約-84dB）の極小サイン波
                (sin(2.0 * PI * 25.0 * i / sampleRate) * 2.0).toInt().toShort()
            }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.play()
            audioTrack = track
            running = true
        } catch (_: Exception) {
            running = false
        }
    }

    fun stop() {
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
        running = false
    }
}

/**
 * 内蔵雨音ミックスエンジン（柔らかなピンク/ブラウンノイズをシームレスループ再生）
 */
class RainSoundEngine {
    private var audioTrack: AudioTrack? = null
    private var isPlaying = false
    private var currentVolume = 0.35f

    fun setPlaying(play: Boolean) {
        if (play && !isPlaying) start()
        else if (!play && isPlaying) stop()
    }

    fun setVolume(volume: Float) {
        currentVolume = volume.coerceIn(0f, 1f)
        audioTrack?.setVolume(currentVolume)
    }

    private fun start() {
        try {
            val sampleRate = 22050
            val seconds = 6
            val numSamples = sampleRate * seconds
            val raw = FloatArray(numSamples)

            // 柔らかな雨音（ローパス＋ピンクノイズ合成）
            var b0 = 0f; var b1 = 0f; var b2 = 0f
            var smooth = 0f
            for (i in 0 until numSamples) {
                val white = Random.nextFloat() * 2f - 1f
                b0 = 0.99765f * b0 + white * 0.0990460f
                b1 = 0.96300f * b1 + white * 0.2965164f
                b2 = 0.57000f * b2 + white * 1.0526913f
                val pink = (b0 + b1 + b2 + white * 0.1848f) * 0.08f
                smooth = smooth * 0.65f + pink * 0.35f
                raw[i] = smooth
            }

            // ループ境界を滑らかにクロスフェード（0.5秒）
            val fadeSamples = sampleRate / 2
            for (i in 0 until fadeSamples) {
                val ratio = i.toFloat() / fadeSamples
                val endIdx = numSamples - fadeSamples + i
                raw[i] = raw[i] * ratio + raw[endIdx] * (1f - ratio)
            }

            val pcm = ShortArray(numSamples - fadeSamples) { i ->
                (raw[i].coerceIn(-1f, 1f) * 28000f).toInt().toShort()
            }

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.setVolume(currentVolume)
            track.play()
            audioTrack = track
            isPlaying = true
        } catch (_: Exception) {
            isPlaying = false
        }
    }

    fun stop() {
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
        isPlaying = false
    }
}
