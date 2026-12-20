package com.shiftkeeper.app.ui

import android.app.Activity
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.shiftkeeper.app.core.ShiftRingtone

/**
 * 班次提醒全屏闹钟页（锁屏亮屏）。
 *
 * 到点由班次提醒通知的 fullScreenIntent 拉起：息屏/锁屏时直接亮屏显示
 * 「班次提醒 · 白班 · 04:05 开始上班」大界面 + 循环响铃震动，
 * 用户点「我醒了（停止响铃）」才停——真正能把人喊醒接班。
 *
 * 注意：只由 PendingIntent 拉起（exported=false），无需权限。
 */
class AlarmAlertActivity : Activity() {

    private var notifyId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 锁屏上显示并点亮屏幕（Android 8.1+），外加窗口标志兜底
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
        )
        // 提醒期间即使手机是静音键，也按闹钟音量响
        @Suppress("DEPRECATION")
        volumeControlStream = AudioManager.STREAM_ALARM

        val date = intent?.getStringExtra("date") ?: ""
        notifyId = date.hashCode()
        val shift = intent?.getStringExtra("shift")?.takeIf { it.isNotBlank() } ?: "上班"
        val startMin = intent?.getIntExtra("startMin", 0) ?: 0
        val timeText = String.format("%02d:%02d", startMin / 60, startMin % 60)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.parseColor("#101828"))
            setPadding(60, 260, 60, 60)
        }
        root.addView(TextView(this).apply {
            text = "班次提醒"
            textSize = 32f
            setTextColor(Color.parseColor("#FFD54A"))
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = shift
            textSize = 72f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 36, 0, 0)
        })
        root.addView(TextView(this).apply {
            text = "$timeText 开始上班"
            textSize = 34f
            setTextColor(Color.parseColor("#B9C6DA"))
            gravity = Gravity.CENTER
            setPadding(0, 18, 0, 0)
        })
        if (date.isNotBlank()) {
            root.addView(TextView(this).apply {
                text = date
                textSize = 20f
                setTextColor(Color.parseColor("#7D8DA6"))
                gravity = Gravity.CENTER
                setPadding(0, 8, 0, 0)
            })
        }
        root.addView(Button(this).apply {
            text = "我醒了（停止响铃）"
            textSize = 22f
            setTextColor(Color.parseColor("#101828"))
            setBackgroundColor(Color.parseColor("#FFD54A"))
            setOnClickListener { dismissAlarm() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 100 })

        setContentView(root)
    }

    /** 用户确认：停铃 + 关闭本页（提醒通知随打开 App 自动消失） */
    private fun dismissAlarm() {
        ShiftRingtone.stop()
        try {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            if (notifyId != 0) nm?.cancel(notifyId)
        } catch (_: Exception) {
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 返回键也算用户确认（停铃）
        dismissAlarm()
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            true    // 静音键不改变提醒流程
        } else super.onKeyDown(keyCode, event)
    }
}
