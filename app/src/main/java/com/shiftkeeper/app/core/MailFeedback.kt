package com.shiftkeeper.app.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * 通过系统邮件客户端发送反馈。
 *
 * 不需要任何账号或令牌——用户手机上有什么邮件 App 就用什么。
 * 正文里自动带上应用信息与运行日志。
 */
object MailFeedback {

    private const val TAG = "MailFeedback"

    /** 接收反馈的邮箱 */
    const val RECEIVER = "feedback@example.com"   // 发布前请替换为你的反馈邮箱

    /**
     * 调起邮件客户端并预填反馈内容。
     *
     * @param subject 邮件标题
     * @param body 邮件正文（已包含诊断信息与日志）
     * @return 是否成功调起
     */
    fun send(context: Context, subject: String, body: String): Boolean {
        return try {
            // 用 EXTRA_TEXT/EXTRA_SUBJECT 传正文，比拼进 mailto: URI 稳妥
            // （日志可能上千字符，URI 过长部分邮件客户端会截断）
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:$RECEIVER")
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            Log.i(TAG, "调起邮件 收件人=$RECEIVER 标题=$subject 正文长度=${body.length}")
            context.startActivity(intent)
            true
        } catch (e: Throwable) {
            Log.w(TAG, "调起邮件客户端失败", e)
            false
        }
    }

    /**
     * 检查系统里有没有可用的邮件客户端。
     */
    fun hasMailApp(context: Context): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
        } catch (e: Throwable) {
            false
        }
    }
}
