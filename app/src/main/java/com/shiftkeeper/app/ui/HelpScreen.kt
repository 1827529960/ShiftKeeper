package com.shiftkeeper.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.VersionSpec

/**
 * 详细使用说明页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("使用说明") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            HelpCard("一、开始使用：三步搞定") {
                Step(1, "创建排班周期", "到「设置 → 排班周期 → 新建周期」，" +
                        "填写周期名称、天数，再逐格点选每天的班次，保存后自动启用。")
                Step(2, "设置周期第一天", "在「设置 → 周期第一天」中，" +
                        "把当前模板的「第一天」设为你的实际班表起始日。" +
                        "这一步最关键——不设置的话排班会从 2024-01-01 开始推算，对不上实际班表。")
                Step(3, "开启提醒", "在「设置 → 班次提醒」中开启提醒并填写提前分钟数，" +
                        "App 会在班次开始前发通知栏提醒。")
            }

            HelpCard("二、排班是怎么算出来的") {
                Text(
                    "每个模板由两部分决定：\n\n" +
                            "1. 班次序列（pattern）：一个完整周期内每天上什么班，" +
                            "例如「上2休2」= 白班、白班、休息、休息。\n\n" +
                            "2. 周期第一天（anchorDate）：你指定的那一天对应序列里的第 1 项。\n\n" +
                            "推算公式：\n" +
                            "  下标 = (目标日期 − 周期第一天) 取模 周期长度\n" +
                            "  班次 = 序列[下标]\n\n" +
                            "所以只要设对周期第一天，任意日期的班次都能自动算出来，" +
                            "而且向前回溯（过去的日期）同样正确。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("三、常见排班怎么排") {
                Text(
                    "• 上2休2：白班 → 白班 → 休息 → 休息，4 天一轮\n\n" +
                            "• 上4休3：白班 → 白班 → 夜班 → 夜班 → 休息 → 休息 → 休息，7 天一轮\n\n" +
                            "• 上20休10：白班 × 20 天 → 休息 × 10 天，30 天一轮\n\n" +
                            "• 上14休7：\n" +
                            "  前 7 天值班：白班 → 夜班 → 休息 → 白班 → 夜班 → 休息 → 白班\n" +
                            "  中 7 天检修\n" +
                            "  后 7 天休息\n" +
                            "  共 21 天一轮\n\n" +
                            "这些都可以直接按上面的顺序逐格点出来，不用照抄模板。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("四、周期怎么建") {
                Text(
                    "点「设置 → 排班周期 → 新建周期」：\n\n" +
                            "• 填写周期名称（如「上6休2」），保存后显示在周期列表里\n" +
                            "• 手动输入周期天数（1 - 366 天）\n" +
                            "• 设置周期第一天\n" +
                            "• 选择一种班次，点下方格子即可排入\n" +
                            "• 勾选「应用到全部格子」可一键铺满\n\n" +
                            "可以创建多个周期，随时切换使用；不想要的可以在列表里删除。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("五、我的闹钟") {
                Text(
                    "除了按排班自动提醒，你还可以自己加闹钟：\n\n" +
                            "• 到「设置 → 我的闹钟 → 新建闹钟」，指定日期、时间、备注\n" +
                            "• 到点会发一条通知，响过 1 小时后自动从列表删除\n" +
                            "• 不想留了随时可以点「删除」\n\n" +
                            "这类提醒用精确闹钟实现，息屏也能准点响。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("六、日历怎么看") {
                Text(
                    "首页下方是按自然月分组的排班日历：\n\n" +
                            "• 每个格子显示日号与当天班次，颜色对应：\n" +
                            "  蓝色=白班，紫色=夜班，青色=检修，灰色=休息\n" +
                            "• 今天用浅蓝底色标出\n" +
                            "• 月份标题显示「2026年12月」这样的年月信息\n" +
                            "• 左右滑动可切换上/下个月，点「回到本月」快速归位\n" +
                            "• 上方有颜色图例说明各颜色对应的班次",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("七、提醒是怎么工作的") {
                Text(
                    "• 使用 Android 精确闹钟，息屏状态也能准点触发\n" +
                            "• 开机后会自动恢复全部闹钟，无需手动开启\n" +
                            "• 修改提醒设置或切换模板后会立即重新排定，不用重启 App\n" +
                            "• 提前分钟数可自由填写（0 - 1440 分钟）\n" +
                            "• 「仅工作班次提醒」开启时，休息日不会打扰你\n\n" +
                            "提示：Android 12 及以上首次使用可能需要在系统设置里授予" +
                            "「闹钟和提醒」权限，否则在深度待机时提醒可能延迟。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("八、更新与反馈") {
                Text(
                    "• 应用每天静默检查一次最新版本，有更新才发通知，没更新完全不打扰\n" +
                            "• 点「立即检查更新」可手动查一次\n" +
                            "• 反馈点「提交问题反馈」即可，应用自动附带设备信息与最近 3 天的\n" +
                            "  运行日志，作为文件提交到内置的 Gitee 仓库\n\n" +
                            "提交反馈需要私人令牌（只查更新不需要）：\n" +
                            "  ① 登录 Gitee → 头像 → 设置 → 私人令牌\n" +
                            "  ② 生成令牌，勾选 projects 权限\n" +
                            "  ③ 复制令牌填入「Gitee 私人令牌」输入框\n\n" +
                            "令牌只保存在你本机，不会上传到任何第三方。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("九、数据与隐私") {
                Text(
                    "• 无需登录，无账号体系\n" +
                            "• 全部数据（排班设置、提醒配置、日志）仅存本机应用私有目录\n" +
                            "• 已关闭系统云备份与设备迁移，换机不会带走数据\n" +
                            "• 卸载应用会一并清除所有数据\n" +
                            "• 设置页提供「一键重置为默认状态」，可随时恢复出厂设置\n" +
                            "• 可在「数据与隐私」中关闭「个性化推荐」",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            HelpCard("十、版本号规则") {
                Text(
                    "版本号格式为 A.B.C.D，全部纯数字：\n\n" +
                            "• A — 大版本更新\n" +
                            "• B — 小版本更新\n" +
                            "• C — Bug 修复\n" +
                            "• D — 测试版序号（仅测试版有，正式发布为 0）\n\n" +
                            "当前版本：v${VersionSpec.VERSION_NAME}\n" +
                            "${VersionSpec.describe(VersionSpec.VERSION_NAME)}\n\n" +
                            "测试阶段从 0.0.0.1 开始递增。",
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HelpCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun Step(num: Int, title: String, desc: String) {
    Row(Modifier.padding(bottom = 10.dp)) {
        Text(
            "$num",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 9.dp, vertical = 3.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
