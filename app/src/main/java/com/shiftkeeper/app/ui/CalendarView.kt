package com.shiftkeeper.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.ScheduleEngine
import com.shiftkeeper.app.core.ShiftAssignment
import com.shiftkeeper.app.core.ShiftKind
import java.time.LocalDate
import java.time.YearMonth

/**
 * 按自然月分组的日历视图。
 *
 * 每个日期格子显示：日号 + 对应班次颜色。
 * 白班=蓝、夜班=紫、检修=青、休息=灰。
 */
@Composable
fun CalendarView(
    config: AppConfig,
    months: Int = 3,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    val startMonth = remember(today) { YearMonth.from(today) }
    val assignments = remember(config, startMonth, months) {
        val from = startMonth.atDay(1)
        ScheduleEngine.expand(config, from, from.plusMonths(months.toLong()).minusDays(1))
    }
    val byDate = remember(assignments) { assignments.associateBy { it.date } }

    Column(modifier.fillMaxWidth()) {
        repeat(months) { i ->
            val ym = startMonth.plusMonths(i.toLong())
            MonthBlock(ym = ym, today = today, byDate = byDate)
            if (i < months - 1) Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun MonthBlock(
    ym: YearMonth,
    today: LocalDate,
    byDate: Map<String, ShiftAssignment>
) {
    Column(Modifier.fillMaxWidth()) {
        // 月份标题
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${ym.year}年${ym.monthValue}月",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "${ym.lengthOfMonth()}天",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 星期表头
        Row(Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { d ->
                Text(
                    d,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))

        // 日期格子
        val firstDayOffset = ym.atDay(1).dayOfWeek.value - 1  // 周一为一周之首
        val totalCells = ((firstDayOffset + ym.lengthOfMonth() + 6) / 7) * 7
        var cellIndex = 0
        while (cellIndex < totalCells) {
            Row(Modifier.fillMaxWidth()) {
                repeat(7) {
                    val dayNum = cellIndex - firstDayOffset + 1
                    if (dayNum in 1..ym.lengthOfMonth()) {
                        val date = ym.atDay(dayNum)
                        DayCell(
                            date = date,
                            assignment = byDate[date.toString()],
                            isToday = date == today
                        )
                    } else {
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(0.82f)
                        )
                    }
                    cellIndex++
                }
            }
        }
    }
}

@Composable
private fun RowScope.DayCell(
    date: LocalDate,
    assignment: ShiftAssignment?,
    isToday: Boolean
) {
    val kind = assignment?.kind ?: ShiftKind.REST
    val color = shiftColor(kind)
    val isRest = kind == ShiftKind.REST

    Column(
        Modifier
            .weight(1f)
            .aspectRatio(0.82f)
            .padding(1.5.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isToday) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "${date.dayOfMonth}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isToday) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(3.dp))
        // 班次色块
        Box(
            Modifier
                .size(width = 22.dp, height = 5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(
                    if (isRest) color.copy(alpha = 0.35f) else color
                )
        )
        Spacer(Modifier.height(2.dp))
        Text(
            assignment?.shiftName ?: "",
            style = MaterialTheme.typography.labelSmall,
            fontSize = 9.sp,
            color = if (isRest) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            else color,
            maxLines = 1
        )
    }
}

/** 班次 → 颜色 */
private fun shiftColor(kind: ShiftKind): Color = when (kind) {
    ShiftKind.DAY -> Color(0xFF1E88E5)        // 白班：蓝
    ShiftKind.NIGHT -> Color(0xFF5E35B1)       // 夜班：紫
    ShiftKind.MAINTENANCE -> Color(0xFF00897B) // 检修：青
    ShiftKind.REST -> Color(0xFF9E9E9E)        // 休息：灰
}

/** 图例：说明各颜色对应班次 */
@Composable
fun ShiftLegend(modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        listOf(
            ShiftKind.DAY to "白班",
            ShiftKind.NIGHT to "夜班",
            ShiftKind.MAINTENANCE to "检修",
            ShiftKind.REST to "休息"
        ).forEach { (kind, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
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
