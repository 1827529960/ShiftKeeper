package com.shiftkeeper.app.ui.home

import android.app.Activity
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.BuiltInConfig
import com.shiftkeeper.app.core.ReminderStatus
import com.shiftkeeper.app.core.ScheduleEngine
import com.shiftkeeper.app.ui.CalendarView
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDateTime

/**
 * 首页。
 *
 * 顶部卡片展示「今天」或用户选中的日期，下方日历可点选切换。
 * **下拉可刷新**：立即去服务端拉一次最新排班（握手 + 同步）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    config: AppConfig,
    modifier: Modifier = Modifier,
    /** 下拉刷新：上层执行同步，挂起到同步结束 */
    onRefresh: suspend () -> Unit = {}
) {
    val refreshScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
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

    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            refreshScope.launch {
                try {
                    onRefresh()
                } finally {
                    refreshing = false
                }
            }
        },
        modifier = modifier.fillMaxSize()
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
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
}
