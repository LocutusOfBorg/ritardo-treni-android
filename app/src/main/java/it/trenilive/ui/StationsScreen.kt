package it.trenilive.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.annotation.StringRes
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.StationCatalogue
import it.trenilive.data.currentLocation
import it.trenilive.data.hasLocationHardware
import it.trenilive.data.hasLocationPermission
import it.trenilive.domain.BoardEntry
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.NearbyStation
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainSearchResult
import it.trenilive.domain.TrainType
import it.trenilive.domain.trainTypeOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val NEARBY_LIMIT = 10
private const val LOCATION_TIMEOUT_MS = 15_000L

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StationSearchScreen(
    repo: TreniRepository,
    query: String,
    onQueryChange: (String) -> Unit,
    recentStations: List<Station>,
    favouriteStations: List<Station>,
    onPick: (Station) -> Unit,
    onRemoveRecent: (Station) -> Unit,
    onRemoveFavourite: (Station) -> Unit,
    onClearRecent: () -> Unit,
    onOpenTrain: (TrainRef) -> Unit,
) {
    val trimmed = query.trim()
    val isTrainNumber = trimmed.length >= 3 && trimmed.all { it.isDigit() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val catalogue = remember { StationCatalogue(context) }
    var pendingRemove by remember { mutableStateOf<Station?>(null) }
    var pendingUnfavourite by remember { mutableStateOf<Station?>(null) }
    var nearby by remember { mutableStateOf<List<NearbyStation>?>(null) }
    var nearbyMessage by remember { mutableStateOf<Int?>(null) }
    var locating by remember { mutableStateOf(false) }
    val results = rememberLoad(trimmed) {
        if (trimmed.length < 2 || isTrainNumber || trimmed.all { it.isDigit() }) {
            emptyList<Station>()
        } else {
            delay(300)
            repo.searchStations(trimmed)
        }
    }
    val trainResults = rememberLoad(trimmed) {
        if (!isTrainNumber) {
            emptyList<TrainSearchResult>()
        } else {
            delay(300)
            repo.findTrain(trimmed)
        }
    }

    fun findNearby() {
        scope.launch {
            locating = true
            nearbyMessage = null
            val point = withTimeoutOrNull(LOCATION_TIMEOUT_MS) { currentLocation(context) }
            if (point == null) {
                nearby = null
                nearbyMessage = R.string.location_unavailable
            } else {
                nearby = catalogue.nearest(point, NEARBY_LIMIT)
            }
            locating = false
        }
    }

    val locationPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) findNearby() else nearbyMessage = R.string.location_denied
    }

    pendingRemove?.let { station ->
        ConfirmRemoveDialog(
            title = stringResource(R.string.remove_recent_title),
            text = stringResource(R.string.remove_recent_text, station.name),
            onConfirm = {
                onRemoveRecent(station)
                pendingRemove = null
            },
            onDismiss = { pendingRemove = null },
        )
    }

    pendingUnfavourite?.let { station ->
        ConfirmRemoveDialog(
            title = stringResource(R.string.remove_favourite_title),
            text = stringResource(R.string.remove_favourite_text, station.name),
            onConfirm = {
                onRemoveFavourite(station)
                pendingUnfavourite = null
            },
            onDismiss = { pendingUnfavourite = null },
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ScreenHeader(stringResource(R.string.stations_title))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(R.string.station_search_hint)) },
            singleLine = true,
            colors = searchFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.stations_intro),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )
        if (hasLocationHardware(context)) OutlinedButton(
            onClick = {
                if (hasLocationPermission(context)) {
                    findNearby()
                } else {
                    locationPermissions.launch(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                    )
                }
            },
            enabled = !locating,
            modifier = Modifier.padding(bottom = 8.dp),
        ) { Text(stringResource(R.string.nearby_button)) }
        if (isTrainNumber) {
            when (val t = trainResults) {
                Load.Loading -> CenteredProgress()
                is Load.Failed -> ErrorText(t.message)
                is Load.Ok -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(t.value) { result -> TrainResultCard(result, onOpenTrain) }
                }
            }
        } else when (val r = results) {
            Load.Loading -> CenteredProgress()
            is Load.Failed -> ErrorText(r.message)
            is Load.Ok -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (trimmed.isEmpty()) {
                    if (locating) item { CenteredProgress() }
                    nearbyMessage?.let { message -> item { ErrorText(stringResource(message)) } }
                    nearby?.let { list ->
                        item {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.nearby_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { nearby = null }) { Text(stringResource(R.string.nearby_close)) }
                            }
                        }
                        items(list) { n ->
                            Card(Modifier.fillMaxWidth().clickable { onPick(n.station) }) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(n.station.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            stringResource(R.string.station_code, n.station.code),
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    Text(
                                        "%.1f km".format(n.km),
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    }
                }
                if (trimmed.isEmpty() && favouriteStations.isNotEmpty()) {
                    item {
                        Text(
                            stringResource(R.string.favourites_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    items(favouriteStations) { s ->
                        Card(
                            Modifier.fillMaxWidth().combinedClickable(
                                onClick = { onPick(s) },
                                onLongClick = { pendingUnfavourite = s },
                            ),
                        ) {
                            Text(s.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp))
                        }
                    }
                }
                val recentOnly = recentStations.filterNot { it in favouriteStations }
                if (trimmed.isEmpty() && recentOnly.isNotEmpty()) {
                    item {
                        RecentHeader(
                            title = stringResource(R.string.recent_stations),
                            onClear = onClearRecent,
                        )
                    }
                    items(recentOnly) { s ->
                        Card(
                            Modifier.fillMaxWidth().combinedClickable(
                                onClick = { onPick(s) },
                                onLongClick = { pendingRemove = s },
                            ),
                        ) {
                            Text(s.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(16.dp))
                        }
                    }
                }
                items(r.value) { s ->
                    Card(Modifier.fillMaxWidth().clickable { onPick(s) }) {
                        Column(Modifier.padding(16.dp)) {
                            Text(s.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.station_code, s.code),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ConfirmRemoveDialog(title: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.remove)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun RecentHeader(title: String, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.recent_hint), style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onClear) { Text(stringResource(R.string.clear_history)) }
    }
}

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
    val board = rememberLoad(station.code, arrivals, refresher = refresher) { repo.stationBoard(station, arrivals) }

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
                        !(hidePassed && it.done)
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
private fun refOf(entry: BoardEntry): TrainRef? {
    val origin = entry.originCode ?: return null
    return when {
        origin == ITALO_ORIGIN -> TrainRef(entry.trainNumber, origin, 0L)
        else -> entry.departureDateMillis?.let { TrainRef(entry.trainNumber, origin, it) }
    }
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
    val estimatedMillis = scheduled?.let { it + (entry.delayMin ?: 0) * 60_000L }
    // A cancelled train never runs, so it is not "passed" and keeps the upcoming colour.
    val passed = !entry.cancelled && entry.done && estimatedMillis != null && estimatedMillis <= System.currentTimeMillis()
    Card(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(
            containerColor = if (passed) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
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
                    val ownActual = if (passed) estimatedMillis else null
                    val stop = entry.stop
                    // The row shows its own side from the board; the other side comes from the train's stop here.
                    val departure = if (entry.arrival) {
                        StationTimes(stop?.departureScheduledMillis, stop?.departureActualMillis, delayMillis)
                    } else {
                        StationTimes(scheduled, ownActual, delayMillis)
                    }
                    val arrival = if (entry.arrival) {
                        StationTimes(scheduled, ownActual, delayMillis)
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
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    DelayChip(entry.delayMin, arrived = entry.arrival && entry.done)
                }
                Text(
                    if (monitored) "★" else "☆",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 4.dp).clickable(onClick = onToggleMonitor),
                )
            }
        }
    }
}

@Composable
fun CenteredProgress() {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
    }
}

@Composable
fun ErrorText(message: String) {
    Text(
        stringResource(R.string.load_error, message.ifEmpty { stringResource(R.string.network_error) }),
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 16.dp),
    )
}
