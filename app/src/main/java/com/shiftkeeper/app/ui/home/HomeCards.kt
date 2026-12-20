package com.shiftkeeper.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.HolidayData
import com.shiftkeeper.app.core.LunarCalendar
import com.shiftkeeper.app.core.ReminderStatus
import com.shiftkeeper.app.core.ScheduleEngine
import com.shiftkeeper.app.core.ShiftAssignment
import com.shiftkeeper.app.core.ShiftKind
import com.shiftkeeper.app.ui.ShiftPalette
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 班次配色。
 *
 * 六种班次六种颜色，检修与休息用低饱和度区分于在岗班次。
 */
fun shiftColor(kind: ShiftKind): Color = ShiftPalette.of(kind)

/**
 * 今日卡片。
 */
@Composable
fun TodayCard(
    assignment: ShiftAssignment?,
    onDuty: Boolean,
    now: LocalDateTime
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${now.toLocalDate().monthValue}月${now.toLocalDate().dayOfMonth}日",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (onDuty) {
                    Text(
                        "值班中",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            // 农历与节日
            val lunar = remember(now.toLocalDate()) { LunarCalendar.from(now.toLocalDate()) }
            val festival = remember(now.toLocalDate()) { LunarCalendar.traditionalFestival(now.toLocalDate()) }
            val holiday = remember(now.toLocalDate()) { HolidayData.holidayOf(now.toLocalDate()) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildString {
                        append("农历")
                        append(lunar?.monthText ?: "")
                        append(lunar?.dayText ?: "")
                        if (festival != null) append(" · $festival")
                        if (holiday != null && holiday.kind == HolidayData.Kind.HOLIDAY) {
                            append(" · ${holiday.name}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (festival != null || holiday != null)
                        Color(0xFFD81B60) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                assignment?.shiftName ?: "未排班",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = shiftColor(assignment?.kind ?: ShiftKind.REST)
            )
            if (assignment != null && !assignment.isRest) {
                Text(
                    "${timeText(assignment.startMinute)} - ${timeText(assignment.endMinute)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * 班次卡片：显示选中日期（或下一班）的信息。
 *
 * @param reminder 选中的日期或下一班信息
 * @param isSelection true 表示是用户手动选中的日期
 */
@Composable
fun ShiftCard(
    reminder: ReminderStatus.Reminder?,
    isSelection: Boolean,
    now: LocalDateTime
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelection)
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (isSelection) "当日班次" else "下一班",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))

            if (reminder == null) {
                Text(
                    "没有排班",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            Text(
                reminder.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "${reminder.dateLabel} ${reminder.lunarLabel}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    reminder.timeText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    reminder.countdownText(now),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * 周期横幅：显示当前使用的周期名。
 */
@Composable
fun CycleBanner(config: AppConfig) {
    val cycle = config.currentCycle ?: return
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            cycle.name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "${cycle.cycleLength} 天一轮",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            // 版本（都是 YYYYMMDDXX 规则）：
            //   服务端 = 服务端程序更新到哪一次
            //   排班   = 班次与倒班保存到当天第几次（管理员改一次就 +1）
            if (config.serverVersion.isNotBlank() || config.remoteVersion > 0) {
                Text(
                    buildString {
                        if (config.serverVersion.isNotBlank()) {
                            append("服务端 ").append(config.serverVersion)
                        }
                        if (config.remoteVersion > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("排班 ").append(config.remoteVersion)
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}

/**
 * 图例：说明各颜色对应班次。
 */
@Composable
fun ShiftLegend(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        listOf(
            ShiftKind.DAY to "白班",
            ShiftKind.NIGHT to "夜班",
            ShiftKind.MAINTENANCE to "检修",
            ShiftKind.REST to "休息"
        ).forEach { (kind, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(
                            if (kind == ShiftKind.REST) shiftColor(kind).copy(alpha = 0.35f)
                            else shiftColor(kind)
                        )
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** 分钟数转 HH:mm */
fun timeText(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    return String.format("%02d:%02d", m / 60, m % 60)
}

/** 供日历组件复用的班次判断 */
fun ShiftAssignment?.isRestShift(): Boolean = this?.isRest ?: true

/** 供首页使用：当天是否在班 */
fun isOnDuty(config: AppConfig, now: LocalDateTime): Boolean =
    ScheduleEngine.isOnDutyNow(config, now)

/** 供日历组件复用：今天的日期 */
fun todayDate(): LocalDate = LocalDate.now()
