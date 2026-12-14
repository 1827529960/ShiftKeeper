package com.shiftkeeper.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.VersionSpec

/**
 * 操作说明手册。
 *
 * 界面上的按钮不再堆说明文字，细节全部收在这里，
 * 需要时从「设置 → 关于 → 操作说明」进入。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("操作说明") },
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
        LazyColumn(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    "倒班助手 v${VersionSpec.VERSION_NAME} · 操作说明",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            item {
                HelpCard("一、开始使用（三步）") {
                    Step(
                        "1",
                        "创建排班周期",
                        "设置 → 排班周期 → 新建周期。填名称、定天数，" +
                                "逐格点选每天的班次，保存。"
                    )
                    Step(
                        "2",
                        "设定周期第一天",
                        "在排班周期卡片里把「周期第一天」设成实际班表的首日。" +
                                "应用据此推算之后所有日期的班次。"
                    )
                    Step(
                        "3",
                        "设置提醒",
                        "设置 → 提醒。打开「启用」，设定提前多少分钟通知。"
                    )
                }
            }

            item {
                HelpCard("二、班次与倒班方式") {
                    Text(
                        "内置六个班次，其中四个可轮班、两个固定：",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Bullet("白班、中班、前夜、后夜 —— 上班班次，时间都能改")
                    Bullet("检修 —— 固定 8:00-17:00，不参与倒班计算")
                    Bullet("休息 —— 固定，不参与倒班计算")
                    Spacer(Modifier.height(10.dp))
                    Text("三种倒班方式（点选即套用默认时间）", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(4.dp))
                    Bullet("两班倒：白班 08:00-20:00 · 前夜 20:00-08:00")
                    Bullet("三班倒：白班 08:00-16:00 · 中班 16:00-24:00 · 后夜 00:00-08:00")
                    Bullet("四班倒：白班 08:00-14:00 · 中班 14:00-20:00 · 前夜 20:00-02:00 · 后夜 02:00-08:00")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "套用预设后仍可单独调整每个班次的时间。" +
                                "在「设置 → 班次 → 各班次时间」里点班次名称即可修改。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            item {
                HelpCard("三、周期怎么建、怎么改") {
                    Text(
                        "新建周期：设置 → 排班周期 → 新建周期。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Bullet("填周期名称，如「两班两倒」")
                    Bullet("填周期天数（1-366 天）")
                    Bullet("选一个班次，点下方格子逐个排入")
                    Bullet("勾「应用到全部格子」可一键铺满，再单独调整个别天")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "修改周期：在周期列表点「修改」，改动后点「保存修改」。" +
                                "也可以创建多个周期随时切换，或点「删除」移除。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            item {
                HelpCard("四、日历与班次查询") {
                    Bullet("左右滑动切换上/下个月，点「回到本月」快速归位")
                    Bullet("点任意一天，上方卡片会切换成那天的班次与日期")
                    Bullet("日期格上显示农历；法定节假日红色高亮，调休上班日也会标红")
                    Bullet("再次查看当前状态时，点回今天所在的那一格即可")
                }
            }

            item {
                HelpCard("五、提醒与闹钟") {
                    Text("提醒只有一种，跟着排班走：", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Bullet("上班前响铃：到点会播放铃声并发出通知")
                    Bullet("下班不提醒：只在上班前提醒一次，班中与下班都不打扰")
                    Bullet("提前量：可设提前多少分钟通知，默认 60 分钟")
                    Bullet("只提醒上班班次：休息日不打扰；检修属于上班班次，会提醒")
                    Bullet("通知栏常驻提醒：在通知栏显示「下次提醒」，息屏也能准点响")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "关于常驻后台",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "手机息屏或长时间不打开应用时，系统可能会清理后台进程，" +
                                "导致提醒延迟甚至不响。为避免这个，应用会：",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(4.dp))
                    Bullet("在通知栏常驻一条「下次提醒」，同时让进程保持存活")
                    Bullet("把最近一次提醒按系统闹钟方式排定，状态栏会出现闹钟图标")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "这是 Android 的平台限制：第三方应用无法把闹钟写进系统自带闹钟应用" +
                                "（那需要系统签名级权限），也无法阻止系统清理后台。" +
                                "常驻通知是能做到的最接近的做法。若通知栏里看不到常驻提醒，" +
                                "请在系统设置中允许本应用后台运行或自启动。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                HelpCard("六、我的信息") {
                    Text(
                        "首次安装或版本更新后，应用会询问两件事：您怎么称呼、当前职位。" +
                                "称呼会显示在首页，职位用于值班统计。",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Bullet("随时可在「设置 → 我的信息」里改名称、改密码、退出登录")
                    Bullet("设置一次密码后就一直保持登录，不会每次打开都要输入")
                    Bullet("职位由管理员在服务端维护，应用自动获取")
                    Bullet("换场站时点「设置 → 数据与隐私 → 清除所有本地数据」即可重新开始")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "忘记密码怎么办",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "本应用不保存明文密码，忘记后无法自行找回。" +
                                "请联系管理员在服务端重置你的密码，拿到新密码后在解锁框输入即可，" +
                                "登录后请尽快改成自己的密码。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                HelpCard("七、更新与反馈") {
                    Bullet("每天自动检查一次新版本，有更新才提示")
                    Bullet("也可在「设置 → 更新与反馈」手动点「检查更新」")
                    Bullet("发现问题点「发邮件反馈」，诊断信息与最近 3 天日志会自动填好")
                    Bullet("没有邮件应用时，点「复制日志」把内容复制到剪贴板，手动发到微信等")
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "关于内测",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "版本号有两种：\n" +
                                "· 正式版（如 0.0.2.0）—— 所有人都会收到更新\n" +
                                "· 内测版（如 0.0.2.1、0.0.1.11）—— 只有在" +
                                "「更新与反馈」里勾选了「加入内测」的人才会收到\n\n" +
                                "所以如果你一直收不到某个版本，可以在" +
                                "「更新与反馈 → 加入内测」里打开，之后每个版本都会提醒你。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                HelpCard("八、广告相关") {
                    Bullet("广告由友盟平台直接下发，与排班服务端无关")
                    Bullet("没有广告时先看「设置 → 复制日志」里的 Ad: 记录，")
                    Bullet("那里会写明具体原因（如 1006 拿不到设备标识、1009 无库存）")
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "想加测试设备？按这几步走：",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "运营调整了广告位？在 设置 → 自定义广告位 里填新的 ID 即可，" +
                                "留空则用默认的。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "1. 先在系统里打开「广告标识」：小米是 设置 → 隐私与安全 → " +
                                "广告服务 → 广告标识管理，把「倒班助手」打开。\n" +
                                "2. 重启应用，点「复制日志」，开头「设备标识」一节里" +
                                "oaid 与 android_id 就有值了\n" +
                                "3. 把 oaid 填进友盟后台的测试设备\n" +
                                "4. 剩下的是平台侧的事：找友盟运营确认广告位库存与投放配置",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                HelpCard("九、常见问题") {
                    Qa(
                        "日历空白，没有班次？",
                        "多半是没建周期或没设周期第一天。回设置里检查这两项。"
                    )
                    Qa(
                        "提醒没响？",
                        "检查系统的通知权限与电池优化设置；" +
                                "部分国产 ROM 需要手动允许应用后台运行或自启动。"
                    )
                    Qa(
                        "班次时间改了但日历没变？",
                        "改的是班次定义，日历按周期的格子排布。" +
                                "还要在周期里把对应格子换成这个班次才会生效。"
                    )
                    Qa(
                        "农历显示不准？",
                        "内置的农历换算覆盖 1900-2100 年，已逐日核对。" +
                                "若发现某天有误，请发反馈告诉我们。"
                    )
                    Qa(
                        "怎么完全重来？",
                        "设置 → 数据与隐私 → 清除所有本地数据，" +
                                "或用「一键重置」只重置排班与提醒。"
                    )
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

/**
 * 说明卡片。
 */
@Composable
private fun HelpCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            content()
        }
    }
}

/**
 * 编号步骤。
 */
@Composable
private fun Step(num: String, title: String, desc: String) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            num,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 8.dp)
        )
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

/**
 * 要点条目。
 */
@Composable
private fun Bullet(text: String) {
    Text(
        "· $text",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp)
    )
}

/**
 * 问答条目。
 */
@Composable
private fun Qa(question: String, answer: String) {
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(
            "Q：$question",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
        Text(
            "A：$answer",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
