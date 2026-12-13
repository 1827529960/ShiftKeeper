package com.shiftkeeper.app.core

import android.content.Context
import java.time.LocalDate

/**
 * 更新提示策略。
 *
 * 规则：自动检查更新**强制常开**；发现新版本后，
 * **只在当天第一次打开应用时弹窗**，之后当天不再打扰。
 *
 * 这样既保证用户能第一时间知道有更新，也不会反复打断。
 */
object UpdatePromptPolicy {

    /**
     * 判断今天是否应该弹更新提示。
     *
     * @param lastPromptDate 上次弹窗的日期（yyyy-MM-dd）
     * @param today 今天
     * @return true 表示今天还没弹过，可以弹
     */
    fun shouldPrompt(lastPromptDate: String, today: LocalDate = LocalDate.now()): Boolean {
        val todayText = today.toString()
        return lastPromptDate != todayText
    }

    /**
     * 记录今天已弹过窗。
     */
    fun markPrompted(context: Context, today: LocalDate = LocalDate.now()) {
        context.getSharedPreferences("sk_update", Context.MODE_PRIVATE).edit()
            .putString("last_prompt_date", today.toString())
            .apply()
    }

    /**
     * 读取上次弹窗日期。
     */
    fun lastPromptDate(context: Context): String =
        context.getSharedPreferences("sk_update", Context.MODE_PRIVATE)
            .getString("last_prompt_date", "") ?: ""
}
