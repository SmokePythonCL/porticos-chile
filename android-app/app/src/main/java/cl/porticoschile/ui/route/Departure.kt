package cl.porticoschile.ui.route

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cl.porticoschile.data.CHILE
import cl.porticoschile.ui.HOUR
import cl.porticoschile.ui.TripCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.forLanguageTag("es-CL"))

fun dayName(date: LocalDate, today: LocalDate = LocalDate.now(CHILE)): String = when (date) {
    today -> "Hoy"
    today.plusDays(1) -> "Mañana"
    // Java abrevia "mar." y "dic."
    else -> date.format(DAY).replace(".", "").replaceFirstChar { it.uppercase() } + if (date.year != today.year) " ${date.year}" else ""
}

/** Muestra cuándo se sale y permite cambiarlo. [departure] null: ahora. */
@Composable
fun DepartureChip(departure: LocalDateTime?, onChange: (LocalDateTime?) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    FilterChip(
        selected = departure != null,
        onClick = { open = true },
        label = { Text(if (departure == null) "Salir ahora" else "Salir: ${dayName(departure.toLocalDate())}, ${departure.format(HOUR)}") },
        leadingIcon = { Icon(Icons.Default.Schedule, null) },
        modifier = modifier,
    )
    if (open) DepartureDialog(departure, onDismiss = { open = false }, onPick = { open = false; onChange(it) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DepartureDialog(departure: LocalDateTime?, onDismiss: () -> Unit, onPick: (LocalDateTime?) -> Unit) {
    val start = remember { departure ?: LocalDateTime.now(CHILE) }
    var date by rememberSaveable { mutableStateOf(start.toLocalDate()) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    val time = rememberTimePickerState(start.hour, start.minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cuándo sales") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
                OutlinedButton({ pickingDate = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.DateRange, "Cambiar el día")
                    Text(" ${dayName(date)}")
                }
                TimePicker(time)
            }
        },
        confirmButton = { TextButton({ onPick(date.atTime(time.hour, time.minute)) }) { Text("Calcular") } },
        dismissButton = {
            if (departure != null) TextButton({ onPick(null) }) { Text("Salir ahora") }
            TextButton(onDismiss) { Text("Cancelar") }
        },
    )
    if (pickingDate) DateDialog(date, onDismiss = { pickingDate = false }, onPick = { date = it; pickingDate = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val context = LocalContext.current
    val days = remember { LocalDate.now(CHILE).let { it..maxOf(it, TripCalculator.lastDay(context)) } }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date.coerceIn(days).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = days.start.year..days.endInclusive.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.toUtcDate() in days
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton({ onPick(state.selectedDateMillis?.toUtcDate() ?: date) }) { Text("Elegir") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    ) { DatePicker(state, Modifier.verticalScroll(rememberScrollState()), showModeToggle = false) }
}

/** El calendario entrega la medianoche UTC del día elegido. */
private fun Long.toUtcDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
