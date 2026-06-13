package com.example.my_pomodolo_timer.timer

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper

/**
 * ステップ切替・完了時に端末の標準音を数秒だけ鳴らして自動停止する。
 *
 * - USAGE_ALARM(アラーム用途)で再生するため、着信サイレント(マナーモード)でもアラーム音量に従って鳴る。
 *   作業の区切りを確実に知らせる狙い。アラーム音量が0なら無音になるだけでクラッシュはせず、画面フラッシュが視覚的に補う。
 * - 標準アラーム音→通知音→着信音の順で利用可能なものを使う。
 * - 使い終わったら必ず [release] を呼び、再生の停止とリソース解放を行うこと。
 */
class AlarmPlayer(context: Context) {

    // Ringtoneがプロセス全体で生きられるようapplicationContextを保持する
    private val appContext: Context = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stop() }
    private var ringtone: Ringtone? = null

    /** 標準音を鳴らし、[PLAY_DURATION_MS]後に自動停止する。連続して呼ばれた場合は鳴り直す。 */
    fun play() {
        stop()
        val tone = resolveRingtone() ?: return
        tone.audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        ringtone = tone
        runCatching { tone.play() }
        handler.postDelayed(stopRunnable, PLAY_DURATION_MS)
    }

    /** 再生中の音を止める。鳴っていなければ何もしない。 */
    fun stop() {
        handler.removeCallbacks(stopRunnable)
        // isPlayingに頼らず無条件で停止する(再生立ち上がり直後はisPlayingがfalseを返すことがあり、停止漏れを招く)
        ringtone?.let { tone -> runCatching { tone.stop() } }
        ringtone = null
    }

    /** 破棄時に呼ぶ。再生を止めてリソースを解放する。 */
    fun release() = stop()

    /** アラーム→通知→着信の順に、利用可能な標準音を解決する。 */
    private fun resolveRingtone(): Ringtone? {
        val types = intArrayOf(
            RingtoneManager.TYPE_ALARM,
            RingtoneManager.TYPE_NOTIFICATION,
            RingtoneManager.TYPE_RINGTONE,
        )
        for (type in types) {
            val uri = RingtoneManager.getActualDefaultRingtoneUri(appContext, type)
                ?: RingtoneManager.getDefaultUri(type)
                ?: continue
            val tone = runCatching { RingtoneManager.getRingtone(appContext, uri) }.getOrNull()
            if (tone != null) return tone
        }
        return null
    }

    companion object {
        private const val PLAY_DURATION_MS = 3000L
    }
}
