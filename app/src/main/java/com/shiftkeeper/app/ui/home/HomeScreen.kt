package com.shiftkeeper.app.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.core.ReminderStatus
import com.shiftkeeper.app.core.ScheduleEngine
import com.shiftkeeper.app.ui.FeedAdCard
import com.shiftkeeper.app.ui.CalendarView
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 首页。
 *
 * 顶部卡片展示「今天」或用户选中的日期，下方日历可点选切换。
 */
@Composable
fun HomeScreen(
    config: AppConfig,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    val now = remember { LocalDateTime.now() }

    // 用户在日历上选中的日期；null 表示跟随今天
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }

    val todayShift = remember(config, today) { ScheduleEngine.assignmentAt(config, today) }
    val onDuty = remember(config, now) { ScheduleEngine.isOnDutyNow(config, now) }

    // 选中了就用那天的班次，否则显示下一班
    val shiftReminder = remember(config, selectedDate, now) {
        if (selectedDate != null) {
            ReminderStatus.ofDate(config, selectedDate!!, now)
        } else {
            ReminderStatus.nextOf(config, now)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            CycleBanner(config)
        }

        // 还没有周期时，引导用户先去创建一个
        if (config.cycles.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    )
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "还没有排班周期",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "到「设置 → 排班周期 → 新建周期」创建你的排班规则，" +
                                    "保存后这里就会显示排班日历。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            TodayCard(todayShift, onDuty, now)
        }

        item {
            ShiftCard(
                reminder = shiftReminder,
                isSelection = selectedDate != null,
                now = now
            )
        }

        // 信息流广告位：广告位写死，默认开启
        item {
            FeedAdCard(
                slotId = BuiltInConfig.AD_SLOT_FEED,
                enabled = config.privacyAccepted
            )
        }

        item {
            ShiftLegend(Modifier.padding(top = 4.dp))
        }

        // 排班日历（左右滑动切换月份，点选日期联动上方卡片）
        item {
            CalendarView(
                config = config,
                selectedDate = selectedDate,
                onSelectDate = { selectedDate = it },
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
