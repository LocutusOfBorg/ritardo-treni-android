package it.trenilive.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.api.partialCancellationEnd
import it.trenilive.domain.BoardEntry
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ARENAWAYS_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainType
import it.trenilive.domain.trainTypeOf
import it.trenilive.api.arenawaysStationRoutes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StationBoardScreen(
    repo: TreniRepository,
    station: Station,
    isFavourite: Boolean,
    onToggleFavourite: () -> Unit,
    monitoredTrains: List<TrainRef>,
    onMonitorTrain: (TrainRef) -> Unit,
    arrivals: Boolean,
    onArrivalsChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenTrain: (TrainRef) -> Unit,
) {
    val refresher = rememberRefresher()
    AutoRefresh { refresher.refresh() }
    var typeFilter by remember { mutableStateOf<TrainType?>(null) }
    var hideCancelled by remember { mutableStateOf(false) }
    var hidePassed by remember { mutableStateOf(false) }
    var pendingMonitor by remember { mutableStateOf<BoardEntry?>(null) }
    var showLegend by remember { mutableStateOf(false) }
    val board = rememberLoad(station.code, arrivals, refresher = refresher) { repo.stationBoard(station, arrivals) }

    if (showLegend) {
        AlertDialog(
            onDismissRequest = { showLegend = false },
            title = { Text(stringResource(R.string.board_legend_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(if (arrivals) R.string.board_legend_arrivals else R.string.board_legend_departures))
                    Text(stringResource(R.string.board_legend_delay, stringResource(R.string.not_available)))
                    Text(stringResource(R.string.board_legend_destination))
                }
            },
            confirmButton = {
                TextButton(onClick = { showLegend = false }) { Text(stringResource(R.string.board_legend_close)) }
            },
        )
    }

    pendingMonitor?.let { entry ->
        val ref = refOf(entry)
        AlertDialog(
            onDismissRequest = { pendingMonitor = null },
            title = { Text(stringResource(R.string.board_monitor_title)) },
            text = { Text(stringResource(R.string.board_monitor_text, entry.trainNumber)) },
            confirmButton = {
                TextButton(onClick = {
                    if (ref != null) onMonitorTrain(ref)
                    pendingMonitor = null
                }) { Text(stringResource(R.string.board_monitor_confirm)) }
            },
            dismissButton = { TextButton(onClick = { pendingMonitor = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    PullToRefreshBox(
        isRefreshing = refresher.busy && refresher.pulled && board !is Load.Loading,
        onRefresh = { refresher.pull() },
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(
                station.name,
                onBack = onBack,
                onRefresh = { refresher.refresh() },
                refreshing = refresher.busy,
                isFavourite = isFavourite,
                onToggleFavourite = onToggleFavourite,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                SectionButton(
                    text = stringResource(R.string.departures),
                    selected = !arrivals,
                    modifier = Modifier.weight(1f),
                    onClick = { onArrivalsChange(false) },
                )
                SectionButton(
                    text = stringResource(R.string.arrivals),
                    selected = arrivals,
                    modifier = Modifier.weight(1f),
                    onClick = { onArrivalsChange(true) },
                )
                IconButton(onClick = { showLegend = true }) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = stringResource(R.string.board_legend_title),
                    )
                }
            }
            if (arenawaysStationRoutes(station).isNotEmpty()) {
                Text(
                    stringResource(R.string.arenaways_board_partial),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            when (val b = board) {
                Load.Loading -> CenteredProgress()
                is Load.Failed -> ErrorText(b.message)
                is Load.Ok -> if (b.value.isEmpty()) {
                    val empty = if (arrivals) R.string.no_arrivals else R.string.no_departures
                    Text(stringResource(empty), modifier = Modifier.padding(top = 16.dp))
                } else {
                    val shown = b.value.filter {
                        (typeFilter == null || trainTypeOf(it.category, it.operator) == typeFilter) &&
                            !(hideCancelled && it.cancelled) &&
                            !(hidePassed && hasPassedAtBoardStation(it))
                    }
                    TypeFilterRow(
                        selected = typeFilter,
                        onSelect = { typeFilter = it },
                        hideCancelled = hideCancelled,
                        onToggleHideCancelled = { hideCancelled = !hideCancelled },
                        hidePassed = hidePassed,
                        passedLabel = if (arrivals) R.string.hide_arrived else R.string.hide_departed,
                        onToggleHidePassed = { hidePassed = !hidePassed },
                    )
                    if (shown.isEmpty()) {
                        Text(stringResource(R.string.no_matching_type), modifier = Modifier.padding(top = 16.dp))
                    }
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        items(shown) { entry ->
                            DepartureCard(
                                entry,
                                stationName = station.name,
                                monitored = refOf(entry)?.let { it in monitoredTrains } == true,
                                onToggleMonitor = { refOf(entry)?.let(onMonitorTrain) },
                                onClick = { refOf(entry)?.let(onOpenTrain) },
                                onLongClick = {
                                    val ref = refOf(entry)
                                    if (ref != null && ref !in monitoredTrains) pendingMonitor = entry
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The train reference a board row opens and monitors, or null when its origin is unknown. */
internal fun refOf(entry: BoardEntry): TrainRef? {
    val origin = entry.originCode ?: return null
    return when {
        origin == ARENAWAYS_ORIGIN -> TrainRef(entry.trainNumber, origin, 0L)
        origin == ITALO_ORIGIN -> TrainRef(
            entry.trainNumber,
            entry.italoBoardStationCode?.let { ITALO_STATION_PREFIX + it } ?: origin,
            0L,
        )
        else -> entry.departureDateMillis?.let { TrainRef(entry.trainNumber, origin, it) }
    }
}

internal fun hasPassedAtBoardStation(entry: BoardEntry): Boolean {
    if (entry.cancelled) return false
    if (entry.arrival) return entry.done
    return entry.stop?.departureActualMillis != null
}

@Composable
private fun TypeFilterRow(
    selected: TrainType?,
    onSelect: (TrainType?) -> Unit,
    hideCancelled: Boolean,
    onToggleHideCancelled: () -> Unit,
    hidePassed: Boolean,
    @StringRes passedLabel: Int,
    onToggleHidePassed: () -> Unit,
) {
    val options = listOf(
        null to R.string.type_all,
        TrainType.REGIONAL to R.string.type_regional,
        TrainType.INTERCITY to R.string.type_intercity,
        TrainType.HIGH_SPEED to R.string.type_high_speed,
        TrainType.ITALO to R.string.type_italo,
        TrainType.OTHER to R.string.type_other,
    )
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(top = 8.dp),
    ) {
        items(options) { (type, label) ->
            FilterChip(
                selected = type == selected,
                onClick = { onSelect(type) },
                label = { Text(stringResource(label)) },
            )
        }
        item {
            FilterChip(
                selected = hideCancelled,
                onClick = onToggleHideCancelled,
                label = { Text(stringResource(R.string.hide_cancelled)) },
            )
        }
        item {
            FilterChip(
                selected = hidePassed,
                onClick = onToggleHidePassed,
                label = { Text(stringResource(passedLabel)) },
            )
        }
    }
}

@Composable
private fun SectionButton(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(
            text,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** One side of a station visit. Before the actual time exists, the expected time is the scheduled time plus the delay. */
private class StationTimes(val scheduled: Long?, val actual: Long?, delayMillis: Long) {
    val expected: Long? = if (actual != null) scheduled else scheduled?.plus(delayMillis)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DepartureCard(
    entry: BoardEntry,
    stationName: String,
    monitored: Boolean,
    onToggleMonitor: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scheduled = entry.scheduledMillis
    // A partially cancelled run does not arrive at the station where its cancelled section ends.
    val suppressedHere = entry.arrival &&
        entry.partialCancellation?.let { partialCancellationEnd(it) }?.equals(stationName, ignoreCase = true) == true
    Card(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(
            containerColor = if (hasPassedAtBoardStation(entry)) PassedStopColor else UpcomingStopColor,
            contentColor = Color.Black,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(formatTime(entry.scheduledMillis), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (!entry.cancelled) {
                    val delayMillis = (entry.delayMin ?: 0) * 60_000L
                    val stop = entry.stop
                    // The row shows its own side from the board; the other side comes from the train's stop here.
                    val departure = if (entry.arrival) {
                        StationTimes(stop?.departureScheduledMillis, stop?.departureActualMillis, delayMillis)
                    } else {
                        StationTimes(scheduled, stop?.departureActualMillis, delayMillis)
                    }
                    val arrival = if (entry.arrival) {
                        StationTimes(scheduled, stop?.arrivalActualMillis, delayMillis)
                    } else {
                        StationTimes(stop?.arrivalScheduledMillis, stop?.arrivalActualMillis, delayMillis)
                    }
                    Text(stringResource(R.string.stop_departure_expected, formatTime(departure.expected)), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.stop_departure_actual, formatTime(departure.actual)), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.stop_arrival_expected, formatTime(arrival.expected)), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.stop_arrival_actual, formatTime(arrival.actual)), style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "${entry.category} ${entry.trainNumber} · ${entry.operator}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                // Each train's own origin and destination, whichever side this station is on.
                val origin = entry.origin ?: if (entry.arrival) entry.counterpart else null
                val destination = entry.destination ?: if (!entry.arrival) entry.counterpart else null
                Text(
                    stringResource(R.string.from_station, origin ?: "-"),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    stringResource(R.string.to_station, destination ?: "-"),
                    style = MaterialTheme.typography.bodySmall,
                )
                entry.partialCancellation?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Color(0xFF8A0000))
                }
                if (entry.platformExpected != null || entry.platformActual != null) {
                    Text(
                        stringResource(
                            R.string.platforms_expected_actual,
                            entry.platformExpected ?: "--",
                            entry.platformActual ?: "--",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (entry.cancelled) {
                    Text(
                        stringResource(R.string.train_cancelled),
                        color = Color(0xFF8A0000),
                        fontWeight = FontWeight.Bold,
                    )
                } else if (suppressedHere) {
                    Text(
                        stringResource(R.string.stop_cancelled),
                        color = Color(0xFF8A0000),
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    DelayChip(
                        entry.delayMin,
                        arrived = entry.arrival && entry.done,
                        contentColor = if (entry.delayMin == null || entry.delayMin in 1..14) Color.Black else Color.White,
                    )
                }
                StarButton(on = monitored, onClick = onToggleMonitor, tint = Color.Black)
            }
        }
    }
}
