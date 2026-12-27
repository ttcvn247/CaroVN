package com.caro.vn.core.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Bộ phát hiệu ứng âm thanh tổng hợp PCM nhẹ, độ trễ thấp (không cần file mp3/wav ngoài):
 * - Tiếng "cạch" gọn gàng khi đặt quân
 * - Tiếng cảnh báo tinh tế khi đối thủ tạo thế 4 quân đe doạ thắng ngay
 * - Tiếng kết thúc ván đấu
 */
class CaroSoundManager {

    private val sampleRate = 22_050
    private val executor = Executors.newSingleThreadExecutor()

    private val placePiecePcm: ShortArray by lazy { synthesizeWoodClick() }
    private val warningPcm: ShortArray by lazy { synthesizeThreatWarning() }
    private val winPcm: ShortArray by lazy { synthesizeWinChime() }

    fun playPlacePiece() {
        playAsync(placePiecePcm)
    }

    fun playThreatWarning() {
        playAsync(warningPcm)
    }

    fun playWin() {
        playAsync(winPcm)
    }

    fun release() {
        executor.shutdownNow()
    }

    private fun playAsync(pcm: ShortArray) {
        if (executor.isShutdown) return
        executor.execute {
            runCatching {
                val minBuffer = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(pcm.size * 2)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuffer)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    val durationMs = (pcm.size * 1000L) / sampleRate + 25L
                    Thread.sleep(durationMs)
                } finally {
                    runCatching { track.stop() }
                    track.release()
                }
            }
        }
    }

    /**
     * Tiếng "cạch" gõ quân cờ lên bàn gỗ: xung ngắn 50ms suy giảm nhanh.
     */
    private fun synthesizeWoodClick(): ShortArray {
        val durationSec = 0.055
        val count = (sampleRate * durationSec).toInt()
        val data = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val env = exp(-t * 95.0)
            val body = sin(2.0 * PI * 420.0 * t) * 0.65
            val tap = sin(2.0 * PI * 1180.0 * t) * exp(-t * 180.0) * 0.45
            val sample = ((body + tap) * env * 0.55 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            data[i] = sample.toShort()
        }
        return data
    }

    /**
     * Tiếng cảnh báo 2 nhịp tinh tế khi AI tạo đe doạ 4 quân sắp thắng.
     */
    private fun synthesizeThreatWarning(): ShortArray {
        val durationSec = 0.28
        val count = (sampleRate * durationSec).toInt()
        val data = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val value = when {
                t < 0.11 -> {
                    val env = exp(-t * 24.0)
                    sin(2.0 * PI * 740.0 * t) * env
                }
                t in 0.14..0.26 -> {
                    val localT = t - 0.14
                    val env = exp(-localT * 22.0)
                    sin(2.0 * PI * 880.0 * localT) * env
                }
                else -> 0.0
            }
            data[i] = (value * 0.42 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return data
    }

    /**
     * Âm báo kết thúc ván nhẹ nhàng (2 nốt tăng dần).
     */
    private fun synthesizeWinChime(): ShortArray {
        val durationSec = 0.34
        val count = (sampleRate * durationSec).toInt()
        val data = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sampleRate
            val value = when {
                t < 0.14 -> {
                    val env = exp(-t * 14.0)
                    sin(2.0 * PI * 587.33 * t) * env
                }
                else -> {
                    val localT = t - 0.14
                    val env = exp(-localT * 10.0)
                    sin(2.0 * PI * 880.0 * localT) * env
                }
            }
            data[i] = (value * 0.42 * Short.MAX_VALUE).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        return data
    }
}
