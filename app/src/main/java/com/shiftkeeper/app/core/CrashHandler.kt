package com.shiftkeeper.app.core

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃捕获。
 *
 * 用途：有些崩溃只在特定设备/系统版本上出现（例如 Android 17 真机），
 * 模拟器复现不了。装上这个捕获后，崩溃堆栈会落到本地文件，
 * 用户在「设置 → 复制日志」里就能把堆栈发出来定位。
 *
 * 设计要点：
 * - 写独立文件 `crash.log`，不依赖 AppLogger —— 崩溃时 AppLogger 可能还没初始化完；
 * - 所有写入都包 try-catch，捕获器本身绝不能抛异常，否则会掩盖原始崩溃；
 * - 捕获后仍把异常交回系统默认处理器，让系统照常弹出「应用已停止」提示；
 * - 记录最近一次崩溃的时间与摘要，App 下次启动时能提示用户导出。
 */
object CrashHandler {

    private const val FILE_NAME = "crash.log"
    private const val TAG = "CrashHandler"

    /** 保留的崩溃条数 */
    private const val MAX_CRASHES = 10

    @Volatile
    private var installed = false

    /**
     * 安装全局异常捕获。应在 Application.onCreate 的最早期调用。
     */
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                record(app, thread, throwable)
            } catch (e: Throwable) {
                // 捕获器自己出问题也不能影响原始崩溃
                try {
                    Log.e(TAG, "写入崩溃日志失败", e)
                } catch (ignored: Throwable) {
                }
            }
            // 交回系统默认处理，保留系统原本的崩溃提示与进程结束行为
            try {
                if (previous != null) {
                    previous.uncaughtException(thread, throwable)
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid())
                }
            } catch (e: Throwable) {
            }
        }
    }

    /** 把一次崩溃追加进文件 */
    private fun record(context: Context, thread: Thread, throwable: Throwable) {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        val file = File(dir, FILE_NAME)

        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())

        val block = buildString {
            appendLine("========== 崩溃记录 $ts ==========")
            appendLine("线程：${thread.name}")
            appendLine("异常：${throwable.javaClass.name}")
            appendLine("信息：${throwable.message}")
            appendLine("堆栈：")
            append(sw.toString())
            appendLine()
        }

        // 保留最近 MAX_CRASHES 条，避免文件无限增长
        val existing = try {
            if (file.exists()) file.readText() else ""
        } catch (e: Throwable) {
            ""
        }
        val blocks = existing.split("========== 崩溃记录 ")
            .filter { it.isNotBlank() }
        val kept = (blocks + block).takeLast(MAX_CRASHES)
        file.writeText(kept.joinToString("========== 崩溃记录 ") { it })
    }

    /**
     * 读取已记录的崩溃摘要，用于在 App 里提示用户导出。
     */
    fun summary(context: Context): String {
        return try {
            val file = File(File(context.filesDir, "logs"), FILE_NAME)
            if (!file.exists()) "" else {
                val text = file.readText()
                val count = text.split("========== 崩溃记录 ").count { it.isNotBlank() }
                val last = text.split("========== 崩溃记录 ")
                    .filter { it.isNotBlank() }
                    .lastOrNull()
                    ?.lines()
                    ?.firstOrNull { it.startsWith("异常：") }
                    ?.removePrefix("异常：")
                    ?.trim()
                    .orEmpty()
                if (count == 0) "" else "已记录 $count 次崩溃，最近一次：$last"
            }
        } catch (e: Throwable) {
            ""
        }
    }
}
