package com.softwaremchaves.entraesai.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.softwaremchaves.entraesai.domain.MonthPeriod
import com.softwaremchaves.entraesai.ui.theme.AppTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DMY = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** Campo de data que só aceita dias do [period] do mês. O DatePicker trabalha em milissegundos UTC. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthDateField(
    date: LocalDate,
    period: MonthPeriod,
    onChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    background: Color = AppTheme.colors.bg,
) {
    val c = AppTheme.colors
    var open by remember { mutableStateOf(false) }
    Text(
        date.format(DMY),
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .border(1.dp, c.line, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = "Escolher data") { open = true }
            .padding(horizontal = 12.dp)
            .wrapContentHeight(),
        fontSize = 16.sp,
        color = c.ink,
    )
    if (open) {
        val toMillis = { d: LocalDate -> d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        val toDate = { ms: Long -> Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate() }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = toMillis(date),
            initialDisplayedMonthMillis = toMillis(date.withDayOfMonth(1)),
            yearRange = period.start.year..period.end.year,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = toDate(utcTimeMillis) in period
                override fun isSelectableYear(year: Int) = year in period.start.year..period.end.year
            },
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(toDate(it)) }
                    open = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton({ open = false }) { Text("Cancelar") } },
        ) {
            DatePicker(state, showModeToggle = false)
        }
    }
}

/** Data padrão de um formulário: hoje, se cair no período do mês; senão o último dia dele. */
fun defaultDateIn(period: MonthPeriod, today: LocalDate = LocalDate.now()): LocalDate =
    if (today in period) today else period.end
