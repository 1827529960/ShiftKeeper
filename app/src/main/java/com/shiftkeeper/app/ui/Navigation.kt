package com.shiftkeeper.app.ui

import androidx.compose.runtime.mutableStateListOf

/**
 * 应用导航。
 *
 * 用一个简单的栈实现多级菜单：
 *
 * ```
 * 首页（二级）
 *  └─ 设置（二级）
 *      ├─ 操作说明（三级）
 *      ├─ 常驻后台说明（三级）
 *      │   └─ 品牌详情（四级）
 *      └─ 班次时间编辑（三级）
 * ```
 */
sealed interface Screen {

    /** 首页 */
    data object Home : Screen

    /** 设置页 */
    data object Settings : Screen

    /** 操作说明 */
    data object Help : Screen

    /** 管理员页（仅管理员可见） */
    data object Admin : Screen

    /** 常驻后台说明（三级） */
    data object BackgroundGuide : Screen

    /** 某个品牌的详细设置方法（四级） */
    data class BrandDetail(val brandKey: String) : Screen

    /** 班次时间编辑（三级） */
    data class ShiftTimeEditor(val shiftId: String) : Screen
}

/**
 * 导航栈。
 *
 * 只保留状态，不做复杂的状态管理 —— 够用且好维护。
 */
class NavStack(initial: Screen = Screen.Home) {

    /** 用 mutableStateOf 包裹，改动才能触发重组 */
    private val stack = mutableStateListOf<Screen>(initial)

    /** 当前页面 */
    val current: Screen get() = stack.last()

    /** 栈深度，>1 表示可以返回 */
    val canBack: Boolean get() = stack.size > 1

    /** 压入新页面 */
    fun push(screen: Screen) {
        // 同一页面不重复压栈
        if (stack.lastOrNull() == screen) return
        stack.add(screen)
    }

    /**
     * 返回上一页。
     *
     * @return true 表示成功返回，false 表示已到根页面
     */
    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.size - 1)
        return true
    }

    /** 回到根页面 */
    fun popToRoot() {
        while (stack.size > 1) stack.removeAt(stack.size - 1)
    }

    /** 清空到指定页面 */
    fun resetTo(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }
}
