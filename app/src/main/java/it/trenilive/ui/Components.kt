package it.trenilive.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
 * Reload trigger shared by a screen's auto-refresh, refresh button and pull-to-refresh.
 * [busy] is true while a reload is running, so the UI can show progress.
 */
class Refresher {
    internal var tick by mutableIntStateOf(0)
    var busy by mutableStateOf(false)
        internal set

    /** True while the running reload was started by a swipe; only then is the pull indicator shown. */
    var pulled by mutableStateOf(false)
        internal set

    fun refresh() {
        tick++
    }

    fun pull() {
        pulled = true
        tick++
    }
}

@Composable
fun rememberRefresher(): Refresher = remember { Refresher() }

/**
 * Loads [block] for the identity [keys]; changing a key resets to [Load.Loading].
 * Each [refresher] refresh reloads in place, keeping the data on screen until the new result arrives.
 */
@Composable
fun <T> rememberLoad(vararg keys: Any?, refresher: Refresher? = null, block: suspend () -> T): Load<T> {
    var load by remember(*keys) { mutableStateOf<Load<T>>(Load.Loading) }
    LaunchedEffect(*keys, refresher?.tick) {
        refresher?.busy = true
        load = try {
            Load.Ok(block())
        } catch (e: CancellationException) {
            // A newer refresh replaced this one; its result will arrive instead, and it clears [Refresher.busy].
            throw e
        } catch (e: Exception) {
            Load.Failed(e.message.orEmpty())
        }
        refresher?.busy = false
        refresher?.pulled = false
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

private val CompactHeaderIconSize = 20.dp

/** The refresh icon turns while [spinning], so the user sees that a reload is running. */
@Composable
private fun RefreshIcon(spinning: Boolean, compact: Boolean = false) {
    val angle by rememberInfiniteTransition(label = "refresh").animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "refreshAngle",
    )
    val sized = if (compact) Modifier.size(CompactHeaderIconSize) else Modifier
    val modifier = if (spinning) sized.rotate(angle) else sized
    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh), modifier = modifier)
}

/** White search fields stand out on the green background, so they read as places to type. */
@Composable
fun searchFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White,
    focusedTextColor = Color(0xFF1B3A1E),
    unfocusedTextColor = Color(0xFF1B3A1E),
    focusedBorderColor = Color(0xFFC8E6C9),
    unfocusedBorderColor = Color(0xFFC8E6C9),
    focusedLabelColor = Color(0xFF2E7D32),
    unfocusedLabelColor = Color(0xFF2E7D32),
    cursorColor = Color(0xFF1B5E20),
)

fun delayColor(delayMin: Int?): Color = when {
    delayMin == null -> Color(0xFFA5D6A7)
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

/** Colours of passed and upcoming stops, shared by the map markers and the stop cards. */
val PassedStopColor = Color(0xFFA5D6A7)
val UpcomingStopColor = Color(0xFFCEBDEB)
val CancelledStopColor = Color(0xFFC62828)

/** A stop in a route list, with a dot in the same colour as its map marker. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StopCard(
    stop: TrainStop,
    passed: Boolean,
    delayMin: Int?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)? = null,
    note: String? = null,
    notDeparted: Boolean = false,
    cancelled: Boolean = stop.suppressed,
) {
    Card(
        Modifier.fillMaxWidth().combinedClickable(
            enabled = onClick != null || onLongClick != null,
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick,
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                Modifier.padding(end = 10.dp).size(12.dp)
                    .background(
                        when {
                            cancelled -> CancelledStopColor
                            passed -> PassedStopColor
                            else -> UpcomingStopColor
                        },
                        CircleShape,
                    ),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    stop.station,
                    fontWeight = FontWeight.SemiBold,
                    color = if (cancelled) CancelledStopColor else Color.Unspecified,
                )
                StopDetails(stop, notDeparted, delayMin, cancelled)
                if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
            }
            if (!cancelled) DelayChip(delayMin, modifier = Modifier.width(96.dp))
        }
    }
}

fun formatTime(millis: Long?): String = millis?.let { timeFormat.format(Date(it)) } ?: "--:--"

private val dateFormat = SimpleDateFormat("EEE dd/MM", Locale.getDefault())

/** Departure date of a train run, or null when unknown (Italo trains carry no date). */
fun formatDate(millis: Long?): String? = millis?.takeIf { it > 0 }?.let { dateFormat.format(Date(it)) }

/**
 * Time and platform lines for one stop. Arrival and departure are shown separately when ViaggiaTreno or Italo
 * provides them; otherwise the single scheduled/actual time is shown. Before the train leaves its origin,
 * the departure has no actual time yet, so only the scheduled one is shown.
 */
@Composable
fun StopDetails(stop: TrainStop, notDeparted: Boolean = false, delayMin: Int? = null, cancelled: Boolean = stop.suppressed) {
    if (cancelled) {
        Text(stringResource(R.string.stop_cancelled), style = MaterialTheme.typography.bodySmall)
        return
    }
    val hasArrival = stop.arrivalScheduledMillis != null || stop.arrivalActualMillis != null
    val hasDeparture = stop.departureScheduledMillis != null || stop.departureActualMillis != null
    // Upcoming times are shifted by the current delay, so they show the expected time.
    fun expected(scheduled: Long?): Long? = scheduled?.let { it + (delayMin ?: 0) * 60_000L }
    if (hasArrival) {
        Text(
            stringResource(R.string.stop_arrival_planned, formatTime(stop.arrivalScheduledMillis)),
            style = MaterialTheme.typography.bodySmall,
        )
        if (stop.arrivalActualMillis != null) {
            Text(
                stringResource(R.string.stop_arrival_actual, formatTime(stop.arrivalActualMillis)),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(
                stringResource(R.string.stop_arrival_expected, formatTime(expected(stop.arrivalScheduledMillis))),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (hasDeparture) {
        Text(
            stringResource(R.string.stop_departure_planned, formatTime(stop.departureScheduledMillis)),
            style = MaterialTheme.typography.bodySmall,
        )
        // The real departure is shown only once the train has left; until then it stays pending.
        if (!notDeparted && stop.departureActualMillis != null) {
            Text(
                stringResource(R.string.stop_departure_actual, formatTime(stop.departureActualMillis)),
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            Text(stringResource(R.string.stop_departure_actual_pending), style = MaterialTheme.typography.bodySmall)
        }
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
fun DelayChip(delayMin: Int?, arrived: Boolean = false, modifier: Modifier = Modifier, contentColor: Color = Color.White) {
    val delay = when {
        arrived && delayMin != null && delayMin < 0 -> stringResource(R.string.delay_early, delayMin)
        else -> delayText(delayMin)
    }
    Surface(
        color = delayColor(delayMin),
        shape = MaterialTheme.shapes.small,
        modifier = modifier,
    ) {
        Text(
            text = if (arrived) stringResource(R.string.arrived_with_delay, stringResource(R.string.arrived), delay) else delay,
            color = contentColor,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun TrackButton(tracked: Boolean, onClick: () -> Unit, compact: Boolean = false) {
    IconButton(onClick = onClick) {
        Icon(
            Icons.Default.Notifications,
            contentDescription = stringResource(if (tracked) R.string.track_remove else R.string.track_add),
            tint = if (tracked) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = if (compact) Modifier.size(CompactHeaderIconSize) else Modifier,
        )
    }
}

/** The one star used for favourites everywhere: yellow when on, grey outline when off. */
@Composable
fun StarButton(on: Boolean, onClick: () -> Unit, tint: Color? = null, compact: Boolean = false) {
    IconButton(onClick = onClick) {
        val color = tint ?: if (on) Color(0xFFFFB300) else MaterialTheme.colorScheme.onSurfaceVariant
        if (compact) {
            Icon(
                imageVector = if (on) Icons.Filled.Star else Icons.Outlined.Star,
                contentDescription = stringResource(if (on) R.string.favourite_remove else R.string.favourite_add),
                tint = color,
                modifier = Modifier.size(CompactHeaderIconSize),
            )
        } else {
            Text(if (on) "★" else "☆", fontSize = 24.sp, color = color)
        }
    }
}

@Composable
fun ScreenHeader(
    title: String,
    onBack: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    refreshing: Boolean = false,
    isFavourite: Boolean = false,
    onToggleFavourite: (() -> Unit)? = null,
    isTracked: Boolean = false,
    onToggleTracked: (() -> Unit)? = null,
    actionsBelowTitle: Boolean = false,
    compact: Boolean = false,
) {
    val actions: @Composable () -> Unit = {
        Row {
            if (onToggleTracked != null) TrackButton(tracked = isTracked, onClick = onToggleTracked, compact = compact)
            if (onToggleFavourite != null) StarButton(on = isFavourite, onClick = onToggleFavourite, compact = compact)
            if (onRefresh != null) {
                IconButton(onClick = onRefresh) {
                    RefreshIcon(spinning = refreshing, compact = compact)
                }
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (compact) 0.dp else 8.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            modifier = if (compact) Modifier.size(CompactHeaderIconSize) else Modifier,
                        )
                    }
                }
                Text(
                    text = title,
                    style = if (compact) MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                        else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = if (actionsBelowTitle || compact) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = if (onBack == null) 16.dp else 0.dp),
                )
            }
            if (!actionsBelowTitle) actions()
        }
        if (actionsBelowTitle) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { actions() }
        }
    }
}

