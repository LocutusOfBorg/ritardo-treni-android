package it.trenilive.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import it.trenilive.R
import it.trenilive.data.AppPrefs
import it.trenilive.domain.TrainStop
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The state of an asynchronous network call shown in the UI. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/**
 * Loads [block] for the identity [keys]; changing a key resets to [Load.Loading].
 * Changing [refresh] reloads in place, keeping the data on screen until the new result arrives.
 */
@Composable
fun <T> rememberLoad(vararg keys: Any?, refresh: Int = 0, block: suspend () -> T): Load<T> {
    var load by remember(*keys) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(*keys, refresh) {
        load = try {
            Load.Ok(block())
        } catch (e: Exception) {
            Load.Failed(e.message.orEmpty())
        }
    }
    return load
}

/** Refresh interval in minutes for live screens; 0 means off. Provided by the app root from [AppPrefs]. */
val LocalRefreshMinutes = compositionLocalOf { AppPrefs.DEFAULT_REFRESH_MINUTES }

/** Calls [onTick] every configured interval while the screen is shown. */
@Composable
fun AutoRefresh(onTick: () -> Unit) {
    val minutes = LocalRefreshMinutes.current
    val latestTick by rememberUpdatedState(onTick)
    LaunchedEffect(minutes) {
        if (minutes <= 0) return@LaunchedEffect
        while (true) {
            delay(minutes * 60_000L)
            latestTick()
        }
    }
}

fun delayColor(delayMin: Int?): Color = when {
    delayMin == null -> Color(0xFF757575)
    delayMin <= 0 -> Color(0xFF2E7D32)
    delayMin < 6 -> Color(0xFFF9A825)
    delayMin < 15 -> Color(0xFFEF6C00)
    else -> Color(0xFFC62828)
}

@Composable
fun delayText(delayMin: Int?): String = when {
    delayMin == null -> stringResource(R.string.not_available)
    delayMin <= 0 -> stringResource(R.string.delay_on_time)
    else -> stringResource(R.string.delay_minutes, delayMin)
}

private val timeFormat = SimpleDateFormat("HH:mm", Locale.ITALY).apply {
    timeZone = TimeZone.getTimeZone("Europe/Rome")
}

/** Background of stops not yet reached. Dark text keeps them readable in both themes. */
val UpcomingStopContainer = Color(0xFFC8E6C9)
val UpcomingStopContent = Color(0xFF1B3A1E)

fun formatTime(millis: Long?): String = millis?.let { timeFormat.format(Date(it)) } ?: "--:--"

/**
 * Time and platform lines for one stop. Arrival and departure are shown separately when ViaggiaTreno or Italo
 * provides them; otherwise the single scheduled/actual time is shown.
 */
@Composable
fun StopDetails(stop: TrainStop) {
    if (stop.suppressed) {
        Text(stringResource(R.string.stop_cancelled), style = MaterialTheme.typography.bodySmall)
        return
    }
    val hasArrival = stop.arrivalScheduledMillis != null || stop.arrivalActualMillis != null
    val hasDeparture = stop.departureScheduledMillis != null || stop.departureActualMillis != null
    if (hasArrival) {
        Text(
            stringResource(
                R.string.stop_arrival,
                formatTime(stop.arrivalActualMillis ?: stop.arrivalScheduledMillis),
                formatTime(stop.arrivalScheduledMillis),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (hasDeparture) {
        Text(
            stringResource(
                R.string.stop_departure,
                formatTime(stop.departureActualMillis ?: stop.departureScheduledMillis),
                formatTime(stop.departureScheduledMillis),
            ),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (!hasArrival && !hasDeparture) {
        Text(
            when (stop.actualMillis) {
                null -> stringResource(R.string.stop_scheduled, formatTime(stop.scheduledMillis))
                else -> stringResource(
                    R.string.stop_actual_scheduled,
                    formatTime(stop.actualMillis),
                    formatTime(stop.scheduledMillis),
                )
            },
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Text(
        stringResource(
            R.string.platforms_expected_actual,
            stop.platformScheduled ?: stringResource(R.string.not_available),
            stop.platformActual ?: stringResource(R.string.not_available),
        ),
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
fun DelayChip(delayMin: Int?, modifier: Modifier = Modifier) {
    Surface(
        color = delayColor(delayMin),
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            text = delayText(delayMin),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    isFavourite: Boolean = false,
    onToggleFavourite: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.back))
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = if (onBack == null) 16.dp else 0.dp),
            )
        }
        Row {
            if (onToggleFavourite != null) {
                IconButton(onClick = onToggleFavourite) {
                    Text(
                        if (isFavourite) "★" else "☆",
                        fontSize = 24.sp,
                        color = if (isFavourite) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (onRefresh != null) {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                }
            }
        }
    }
}

