package com.shiftkeeper.app.core

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.util.Log

/**
 * 班次提醒的铃声播放。
 *
 * 上班提醒要求「播放音乐」——除了发通知，还要真的出声。
 *
 * 实现：用系统默认铃声（RingtoneManager）播放，比内置音频资源更符合用户
 * 习惯，也不会占用安装包体积。播放一次完整铃声后自动停止。
 */
object ShiftRingtone {

    private const val TAG = "ShiftRingtone"

    /** 应用内日志：用户报「有通知但没声音」时，这条链路必须能查 */
    @Volatile
    private var appLogger: AppLogger? = null

    fun attachLogger(logger: AppLogger) {
        appLogger = logger
    }

    private fun note(message: String) {
        Log.i(TAG, message)
        appLogger?.log("Ringtone", message)
    }

    /** 当前正在播放的播放器 */
    private var player: MediaPlayer? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val autoStop = Runnable { stop() }

    /** 兜底用的提示音发生器（系统没有铃声文件时用） */
    private var tone: ToneGenerator? = null

    /**
     * 播放一次铃声。
     *
     * 优先用系统默认闹钟铃声；设备上没有铃声文件时，
     * 退回 ToneGenerator 生成提示音，保证「一定有声音」。
     *
     * @param context 上下文
     * @param looping 是否循环播放（用户点掉通知后继续提醒）
     */
    fun play(context: Context, looping: Boolean = false) {
        stop()
        val uri: Uri? = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        if (uri == null) {
            playFallbackTone()
            return
        }

        try {
            val mp = MediaPlayer()
            mp.setDataSource(context, uri)
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            if (looping) {
                mp.isLooping = true
            }
            mp.setOnCompletionListener {
                it.release()
                if (player === it) player = null
            }
            mp.prepare()
            mp.start()
            player = mp
            // 兜底：最多循环响 3 分钟自动停（防止无人情况下无限响）
            handler.removeCallbacks(autoStop)
            handler.postDelayed(autoStop, 180_000)
            note("开始播放铃声 uri=$uri")
        } catch (e: Exception) {
            note("播放铃声失败，改用提示音：${e.message}")
            playFallbackTone()
        }
    }

    /**
     * 兜底提示音。
     *
     * 某些设备（尤其是模拟器与定制系统）没有系统铃声文件，
     * 这时用 ToneGenerator 生成一段循环的提示音，
     * 保证上班提醒一定出声。
     */
    private fun playFallbackTone() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_ALARM, 100)
            tg.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1500)
            tone = tg
            note("使用提示音兜底")
        } catch (e: Exception) {
            note("提示音也失败：${e.message}")
        }
    }

    /** 停止播放 */
    fun stop() {
        handler.removeCallbacks(autoStop)
        try {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (e: Exception) {
        }
        player = null
        try {
            tone?.stopTone()
            tone?.release()
        } catch (e: Exception) {
        }
        tone = null
    }
}
