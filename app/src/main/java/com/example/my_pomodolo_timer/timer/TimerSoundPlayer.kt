package com.example.my_pomodolo_timer.timer

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** タイマーが鳴らす音の種類。 */
enum class TimerSound {
    /** 作業終了5秒前からの毎秒カウントダウン(短いピッ) */
    COUNTDOWN,
    /** 作業終了(→休憩)。下降する2音 */
    WORK_END,
    /** 休憩終了=作業開始(→作業)。澄んだ高音「ピーン」 */
    BREAK_END,
    /** 全ステップ完了。上昇アルペジオ */
    FINISHED,
}

/**
 * AudioTrackで正弦波を合成してタイマー音を鳴らす。
 *
 * - USAGE_ALARM で再生するため、着信サイレント(マナーモード)でもアラーム音量に従って鳴る。
 *   音量0なら無音になるだけでクラッシュはせず、画面フラッシュが視覚的に補う。
 * - PCMは音種ごとに一度だけ生成してキャッシュし、発音の遅延を抑える(システム音より応答が速い)。
 * - 使い終わったら必ず [release] を呼び、再生停止とスコープ終了を行うこと。
 */
class TimerSoundPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pcmCache = HashMap<TimerSound, ShortArray>()
    private val lock = Any()
    private var job: Job? = null
    private var currentTrack: AudioTrack? = null

    /** 指定した音を鳴らす。前の音が鳴っていれば止めて鳴らし直す。 */
    fun play(sound: TimerSound) {
        stop()
        val samples = synchronized(pcmCache) { pcmCache.getOrPut(sound) { render(sound) } }
        job = scope.launch {
            val track = runCatching { buildTrack(samples.size) }.getOrNull() ?: return@launch
            // キャンセル確認・登録・再生開始をロック下で一体化する。分離すると、登録後 play() 前に
            // stop() が割り込み、pause() 後にワーカーが play() してしまう(背面化後に短く発音する)
            val started = synchronized(lock) {
                if (!isActive) {
                    runCatching { track.release() }
                    false
                } else {
                    currentTrack = track
                    runCatching {
                        track.write(samples, 0, samples.size)
                        track.play()
                    }
                    true
                }
            }
            if (!started) return@launch
            try {
                // 再生し終わるまで待つ(キャンセルされたらfinallyで停止・解放)
                delay(samples.size * 1000L / SAMPLE_RATE + TAIL_MILLIS)
            } finally {
                // 停止・解放はロック下で一度だけ行い、stop()との二重解放やuse-after-releaseを防ぐ
                synchronized(lock) {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                    if (currentTrack === track) currentTrack = null
                }
            }
        }
    }

    /** 鳴っている音を止める。再生中なら即座に無音化し、解放は再生コルーチンのfinallyに任せる。 */
    fun stop() {
        job?.cancel()
        job = null
        synchronized(lock) {
            currentTrack?.let { runCatching { it.pause() } }
        }
    }

    /** 破棄時に呼ぶ。再生を止め、スコープを終了する。 */
    fun release() {
        stop()
        scope.cancel()
    }

    private fun buildTrack(sampleCount: Int): AudioTrack =
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(sampleCount * BYTES_PER_SAMPLE)
            .build()

    /** 音種ごとのPCMを組み立てる。 */
    private fun render(sound: TimerSound): ShortArray = when (sound) {
        TimerSound.COUNTDOWN -> tone(880.0, 120)
        TimerSound.WORK_END -> tone(784.0, 160) + silence(40) + tone(523.0, 240)
        TimerSound.BREAK_END -> tone(1175.0, 550, fadeOut = true)
        TimerSound.FINISHED ->
            tone(523.0, 140) + tone(659.0, 140) + tone(784.0, 140) + tone(1047.0, 420, fadeOut = true)
    }

    /** 正弦波1音を生成。クリック音を防ぐため短いアタック/リリース包絡を付ける。 */
    private fun tone(freqHz: Double, durationMs: Int, fadeOut: Boolean = false): ShortArray {
        val count = SAMPLE_RATE * durationMs / 1000
        val attack = min(SAMPLE_RATE * 5 / 1000, count / 2)
        val release = min(SAMPLE_RATE * 25 / 1000, count / 2)
        val out = ShortArray(count)
        for (i in 0 until count) {
            val sample = sin(2.0 * PI * freqHz * i / SAMPLE_RATE)
            val envelope = when {
                i < attack -> i.toDouble() / attack
                fadeOut -> (count - i).toDouble() / (count - attack)
                i >= count - release -> (count - i).toDouble() / release
                else -> 1.0
            }
            out[i] = (sample * envelope * AMPLITUDE * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun silence(durationMs: Int): ShortArray = ShortArray(SAMPLE_RATE * durationMs / 1000)

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val BYTES_PER_SAMPLE = 2
        private const val AMPLITUDE = 0.6
        private const val TAIL_MILLIS = 60L
    }
}
