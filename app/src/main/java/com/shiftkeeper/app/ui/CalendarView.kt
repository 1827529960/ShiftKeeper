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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.shiftkeeper.app.core.AppConfig
import com.shiftkeeper.app.core.HolidayData
import com.shiftkeeper.app.core.LunarCalendar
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
    /** 当前选中的日期；为 null 表示跟随今天 */
    selectedDate: LocalDate? = null,
    /** 日期被点选时的回调 */
    onSelectDate: (LocalDate) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    val currentMonth: YearMonth = remember(today) { YearMonth.from(today) }

    // 以当前月为中心，前后各留足够月份供左右滑动
    val pageCount = 25
    val pagerState = rememberPagerState(
        initialPage = CENTER_PAGE,
        pageCount = { pageCount }
    )
    val scope = rememberCoroutineScope()
    // Compose 1.7+ 中 currentPage 是 @Composable Int，直接读取即可订阅变化
    val currentPage: Int = pagerState.currentPage

    Column(modifier.fillMaxWidth()) {
        // 顶部：月份标题 + 回到本月
        Row(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val shown: YearMonth =
                currentMonth.plusMonths((currentPage - CENTER_PAGE).toLong())
            Text(
                "${shown.year}年${shown.monthValue}月",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "${shown.lengthOfMonth()}天",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.weight(1f))
            if (currentPage != CENTER_PAGE) {
                TextButton(onClick = {
                    scope.launch { pagerState.animateScrollToPage(CENTER_PAGE) }
                }) { Text("回到本月") }
            }
        }

        // 日历主体：左右滑动切换月份
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val ym: YearMonth =
                currentMonth.plusMonths((page - CENTER_PAGE).toLong())
            MonthBlock(
                ym = ym,
                today = today,
                config = config,
                selectedDate = selectedDate,
                onSelectDate = onSelectDate
            )
        }
    }
}

/** Pager 中当前月所在的位置 */
private const val CENTER_PAGE = 12

@Composable
private fun MonthBlock(
    ym: YearMonth,
    today: LocalDate,
    config: AppConfig,
    selectedDate: LocalDate?,
    onSelectDate: (LocalDate) -> Unit
) {
    // 只展开当月，避免为整个滑动区间预先计算
    val byDate = remember(config, ym) {
        val from = ym.atDay(1)
        ScheduleEngine.expand(config, from, ym.atEndOfMonth())
            .associateBy { it.date }
    }

    Column(Modifier.fillMaxWidth()) {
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
                            isToday = date == today,
                            isSelected = date == selectedDate,
                            onClick = { onSelectDate(date) }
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
    isToday: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val kind = assignment?.kind ?: ShiftKind.REST
    val color = shiftColor(kind)
    val isRest = kind == ShiftKind.REST

    // 农历与节假日
    val lunar = remember(date) { LunarCalendar.from(date) }
    val holiday = remember(date) { HolidayData.holidayOf(date) }
    val traditional = remember(date) { LunarCalendar.traditionalFestival(date) }
    val isMakeup = holiday?.kind == HolidayData.Kind.MAKEUP_WORKDAY

    // 节假日优先显示节日名，其次农历日名
    val subText = when {
        holiday != null && !isMakeup -> holiday.name
        traditional != null -> traditional
        else -> lunar?.dayText ?: ""
    }
    val subColor = when {
        isMakeup -> Color(0xFFE53935)              // 调休上班：红
        holiday != null -> Color(0xFFE53935)       // 法定假日：红
        traditional != null -> Color(0xFFD81B60)   // 传统节日：粉红
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }
    val isFestival = subColor != MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    Column(
        Modifier
            .weight(1f)
            .aspectRatio(0.72f)
            .padding(1.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .background(
                when {
                    // 选中态优先于今天与节假日底色
                    isSelected -> MaterialTheme.colorScheme.secondaryContainer
                    isToday -> MaterialTheme.colorScheme.primaryContainer
                    holiday != null && !isMakeup ->
                        Color(0xFFE53935).copy(alpha = 0.08f)
                    else -> Color.Transparent
                }
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "${date.dayOfMonth}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isToday || isSelected) FontWeight.Bold else FontWeight.Normal,
            color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
            else if (isToday) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(1.dp))
        // 农历日名 / 节日名
        Text(
            subText,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 8.sp,
            lineHeight = 9.sp,
            color = subColor,
            fontWeight = if (isFestival) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        // 班次色块
        Box(
            Modifier
                .size(width = 20.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    if (isRest) color.copy(alpha = 0.35f) else color
                )
        )
        Spacer(Modifier.height(1.dp))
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
/** 班次配色统一走 ShiftPalette，改一处全局生效 */
private fun shiftColor(kind: ShiftKind): Color = ShiftPalette.of(kind)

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
