package com.example.my_pomodolo_timer.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/** タイマーが鳴らす音の種類。 */
enum class TimerSound {
    /** 作業終了5秒前からの毎秒カウントダウン(短いピッ) */
    COUNTDOWN,
    /** 作業終了(0)=休憩へ。澄んだ高音「ピーン」 */
    WORK_END,
    /** 休憩終了=作業開始(→作業)。短い「ピー」 */
    BREAK_END,
    /** 全ステップ完了。上昇アルペジオ */
    FINISHED,
}

/**
 * 正弦波を合成したPCMをWAV化し、SoundPoolで鳴らす。
 *
 * - SoundPoolは短い効果音の低遅延・反復再生に適し、事前読み込み済みのため頭切れ・取りこぼしが起きにくい
 *   (AudioTrackの毎回生成は起動遅延で頭切れ、ストリーミングはAPI31+の開始しきい値で鳴らない問題があった)。
 * - USAGE_ALARM で再生するため、着信サイレント(マナーモード)でもアラーム音量に従って鳴る。
 *   音量0なら無音になるだけでクラッシュはせず、画面フラッシュが視覚的に補う。
 * - 使い終わったら必ず [release] を呼び、SoundPool解放・一時ファイル削除・スコープ終了を行うこと。
 */
class TimerSoundPlayer(context: Context) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    // soundPool・コレクション・released へのアクセスはすべてこのロック下で直列化する
    private val lock = Any()
    private val soundIds = HashMap<TimerSound, Int>()

    /** ロード完了した sampleId。play() はここに載った音だけ鳴らす(未完了/失敗は鳴らさない) */
    private val readyIds = HashSet<Int>()
    private val files = ArrayList<File>()
    private var released = false

    /** 同名ファイルでの新旧インスタンス間の書き込み/削除競合を避けるため、一時ファイル名をインスタンスごとに分ける */
    private val instanceTag = UUID.randomUUID().toString().take(8)

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            synchronized(lock) {
                if (!released && status == 0) readyIds.add(sampleId)
            }
        }
        // PCM生成・WAV書き出し・読み込みはI/Oスレッドで先行実施しておく(発音時には間に合う)
        scope.launch { preload() }
    }

    /** 指定した音を鳴らす。未読み込み・解放後なら何もしない(クラッシュしない)。 */
    fun play(sound: TimerSound) {
        synchronized(lock) {
            if (released) return
            val id = soundIds[sound] ?: return
            if (id !in readyIds) return // ロード未完了/失敗
            runCatching { soundPool.play(id, 1f, 1f, 1, 0, 1f) }
        }
    }

    /** 鳴っている音を止める(背面化時など)。 */
    fun stop() {
        synchronized(lock) {
            if (released) return
            runCatching { soundPool.autoPause() }
        }
    }

    /** 破棄時に呼ぶ。SoundPoolを解放し、一時ファイルを削除し、スコープを終了する。 */
    fun release() {
        val toDelete = synchronized(lock) {
            if (released) return
            released = true
            runCatching { soundPool.release() }
            soundIds.clear()
            readyIds.clear()
            val copy = ArrayList(files)
            files.clear()
            copy
        }
        scope.cancel()
        toDelete.forEach { runCatching { it.delete() } }
    }

    /** 各音をWAVにしてcacheDirへ書き出し、SoundPoolへ読み込む。 */
    private fun preload() {
        for (sound in TimerSound.entries) {
            // ファイル書き出し(I/O)はロードの前にlock外で行い、stop/releaseを待たせない
            val pcm = render(sound)
            val file = File(appContext.cacheDir, "timer_sound_${sound.name}_$instanceTag.wav")
            val written = runCatching { file.writeBytes(pcmToWav(pcm)) }.isSuccess
            if (!written) {
                runCatching { file.delete() } // 部分書き込みファイルを残さない
                continue
            }
            synchronized(lock) {
                if (released) {
                    runCatching { file.delete() }
                    return
                }
                val id = runCatching { soundPool.load(file.absolutePath, 1) }.getOrNull()
                if (id != null && id != 0) {
                    soundIds[sound] = id
                    files.add(file)
                } else {
                    runCatching { file.delete() } // ロード失敗時もファイルを残さない
                }
            }
        }
    }

    /** 音種ごとのPCMを組み立てる。 */
    private fun render(sound: TimerSound): ShortArray = when (sound) {
        // 作業の残り5..1秒: 短いピッ
        TimerSound.COUNTDOWN -> tone(880.0, 120)
        // 作業終了(0)→休憩: ピーン(澄んだ高音・余韻あり)
        TimerSound.WORK_END -> tone(1175.0, 550, fadeOut = true)
        // 休憩終了=作業開始: 短いピー
        TimerSound.BREAK_END -> tone(988.0, 180)
        // 全完了: 上昇アルペジオ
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

    /** 16bitモノラルPCMを最小限のWAV(RIFF)バイト列にする。 */
    private fun pcmToWav(pcm: ShortArray): ByteArray {
        val dataSize = pcm.size * BYTES_PER_SAMPLE
        val byteRate = SAMPLE_RATE * BYTES_PER_SAMPLE // モノラル
        val buffer = ByteBuffer.allocate(WAV_HEADER_SIZE + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
        buffer.putInt(36 + dataSize)
        buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
        buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
        buffer.putInt(16) // fmtチャンク長(PCM)
        buffer.putShort(1.toShort()) // フォーマット=PCM
        buffer.putShort(1.toShort()) // チャンネル=モノラル
        buffer.putInt(SAMPLE_RATE)
        buffer.putInt(byteRate)
        buffer.putShort(BYTES_PER_SAMPLE.toShort()) // ブロックアライン(モノラル16bit=2)
        buffer.putShort(16.toShort()) // ビット深度
        buffer.put("data".toByteArray(Charsets.US_ASCII))
        buffer.putInt(dataSize)
        for (sample in pcm) buffer.putShort(sample)
        return buffer.array()
    }

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val BYTES_PER_SAMPLE = 2
        private const val WAV_HEADER_SIZE = 44
        private const val AMPLITUDE = 0.6
        private const val MAX_STREAMS = 2
    }
}
