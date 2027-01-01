package it.trenilive.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.StationCatalogue
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.RecentTrain
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainSearchResult
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.TrainStop
import it.trenilive.domain.lastDetectedIndex
import it.trenilive.domain.stopStates
import kotlinx.coroutines.delay

@Composable
internal fun rememberTrainSearch(repo: TreniRepository, query: String): Load<List<TrainSearchResult>> {
    val trimmed = query.trim()
    return rememberLoad(trimmed) {
        if (trimmed.isEmpty() || !trimmed.all { it.isDigit() }) {
            emptyList()
        } else {
            delay(300)
            repo.findTrain(trimmed)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TrainsScreen(
    repo: TreniRepository,
    query: String,
    onQueryChange: (String) -> Unit,
    recents: List<RecentTrain>,
    favourites: List<TrainRef>,
    onOpenTrain: (TrainRef) -> Unit,
    onRemoveFavourite: (TrainRef) -> Unit,
    onRemoveRecent: (TrainRef) -> Unit,
    onClearRecents: () -> Unit,
) {
    var pendingRemove by remember { mutableStateOf<RecentTrain?>(null) }
    var pendingFavourite by remember { mutableStateOf<TrainRef?>(null) }
    val trimmed = query.trim()
    val invalidQuery = trimmed.isNotEmpty() && !trimmed.all { it.isDigit() }
    val results = rememberTrainSearch(repo, query)
    val context = LocalContext.current
    val catalogue = remember { StationCatalogue(context) }
    val stationNames = rememberLoad { catalogue.namesByCode() }

    pendingRemove?.let { recent ->
        ConfirmRemoveDialog(
            title = stringResource(R.string.remove_recent_title),
            text = stringResource(R.string.remove_recent_text, stringResource(R.string.train_title, recent.ref.number)),
            onConfirm = {
                onRemoveRecent(recent.ref)
                pendingRemove = null
            },
            onDismiss = { pendingRemove = null },
        )
    }
    pendingFavourite?.let { ref ->
        ConfirmRemoveDialog(
            title = stringResource(R.string.remove_favourite_title),
            text = stringResource(R.string.remove_favourite_text, stringResource(R.string.train_title, ref.number)),
            onConfirm = {
                onRemoveFavourite(ref)
                pendingFavourite = null
            },
            onDismiss = { pendingFavourite = null },
        )
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ScreenHeader(stringResource(R.string.trains_title))
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            label = { Text(stringResource(R.string.train_search_hint)) },
            singleLine = true,
            isError = invalidQuery,
            supportingText = if (invalidQuery) {
                { Text(stringResource(R.string.train_search_invalid)) }
            } else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            colors = searchFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.trains_intro),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
        )
        if (trimmed.isNotEmpty()) {
            if (!invalidQuery) {
                when (val state = results) {
                    Load.Loading -> CenteredProgress()
                    is Load.Failed -> ErrorText(state.message)
                    is Load.Ok -> if (state.value.isEmpty()) {
                        ItaloStationFallback(trimmed, repo, onOpenTrain)
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.value) { result -> TrainResultCard(result, onOpenTrain) }
                        }
                    }
                }
            }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (stationNames is Load.Failed) {
                item { ErrorText(stationNames.message) }
            }
            if (favourites.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.favourites_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                items(favourites) { ref ->
                    HistoryTrainCard(repo, ref, stationNames, onClick = { onOpenTrain(ref) }, onLongClick = { pendingFavourite = ref })
                }
            }
            val recentOnly = recents.filterNot { it.ref in favourites }
            if (recentOnly.isNotEmpty()) {
                item {
                    RecentHeader(
                        title = stringResource(R.string.recent_trains),
                        onClear = onClearRecents,
                    )
                }
                items(recentOnly) { recent ->
                    HistoryTrainCard(repo, recent.ref, stationNames, onClick = { onOpenTrain(recent.ref) }, onLongClick = { pendingRemove = recent })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryTrainCard(
    repo: TreniRepository,
    ref: TrainRef,
    stationNames: Load<Map<String, String>>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val isItalo = ref.originCode == ITALO_ORIGIN || ref.originCode.startsWith(ITALO_STATION_PREFIX)
    val onlineOrigin = if (stationNames is Load.Ok && ref.originCode !in stationNames.value && !isItalo) {
        rememberLoad(ref.number, ref.originCode) { repo.findTrainOrigin(ref) }
    } else null
    Card(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.train_title, ref.number),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
            if (stationNames is Load.Ok) {
                val origin = stationNames.value[ref.originCode] ?: (onlineOrigin as? Load.Ok)?.value ?: if (isItalo) {
                    stringResource(R.string.not_available)
                } else {
                    stringResource(R.string.station_code, ref.originCode)
                }
                Text(stringResource(R.string.train_from_origin, origin), style = MaterialTheme.typography.bodySmall)
                if (onlineOrigin is Load.Failed) ErrorText(onlineOrigin.message)
            }
        }
    }
}

@Composable
internal fun ItaloStationFallback(number: String, repo: TreniRepository, onOpenTrain: (TrainRef) -> Unit) {
    var stationQuery by remember(number) { mutableStateOf("") }
    var selected by remember(number) { mutableStateOf<Station?>(null) }
    val context = LocalContext.current
    val catalogue = remember { StationCatalogue(context) }
    val stationText = stationQuery.trim()
    val stations = rememberLoad(stationText, selected) {
        if (selected != null || stationText.length < 2) emptyList() else {
            delay(300)
            repo.searchStations(stationText, catalogue.namesByCode())
        }
    }
    val matches = rememberLoad(number, selected) {
        selected?.let { repo.findItaloTrainAtStation(number, it) }.orEmpty()
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.train_search_station_prompt), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = stationQuery,
            onValueChange = { stationQuery = it; selected = null },
            label = { Text(stringResource(R.string.train_search_station_hint)) },
            singleLine = true,
            colors = searchFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (selected != null) {
            when (val state = matches) {
                Load.Loading -> CenteredProgress()
                is Load.Failed -> ErrorText(state.message)
                is Load.Ok -> if (state.value.isEmpty()) {
                    Text(stringResource(R.string.train_search_station_empty), style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.value) { TrainResultCard(it, onOpenTrain) }
                    }
                }
            }
        } else if (stationText.length >= 2) {
            when (val state = stations) {
                Load.Loading -> CenteredProgress()
                is Load.Failed -> ErrorText(state.message)
                is Load.Ok -> if (state.value.isEmpty()) {
                    Text(stringResource(R.string.train_search_no_stations), style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.value) { station ->
                            Card(Modifier.fillMaxWidth().clickable { selected = station; stationQuery = station.name }) {
                                Text(station.name, modifier = Modifier.padding(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrainResultCard(result: TrainSearchResult, onOpenTrain: (TrainRef) -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable {
            onOpenTrain(TrainRef(result.number, result.originCode, result.departureDateMillis))
        },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                stringResource(R.string.train_title, result.number),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                listOfNotNull(
                    stringResource(R.string.train_from_origin, result.origin.ifEmpty { stringResource(R.string.not_available) }),
                    result.date.takeIf { it.isNotEmpty() },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrainDetailScreen(
    repo: TreniRepository,
    ref: TrainRef,
    isFavourite: Boolean,
    onToggleFavourite: () -> Unit,
    isTracked: Boolean,
    onToggleTracked: () -> Unit,
    onBack: () -> Unit,
    onOpenStation: (Station) -> Unit,
    onOpenMap: () -> Unit,
) {
    val refresher = rememberRefresher()
    AutoRefresh { refresher.refresh() }
    val status = rememberLoad(ref.number, ref.originCode, ref.departureMillis, refresher = refresher) {
        repo.trainStatus(ref)
    }

    PullToRefreshBox(
        isRefreshing = refresher.busy && refresher.pulled && status !is Load.Loading,
        onRefresh = { refresher.pull() },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            ScreenHeader(
                stringResource(R.string.train_title, ref.number),
                onBack = onBack,
                onRefresh = { refresher.refresh() },
                refreshing = refresher.busy,
                isFavourite = isFavourite,
                onToggleFavourite = onToggleFavourite,
                isTracked = isTracked,
                onToggleTracked = onToggleTracked,
                compact = true,
            )
            when (val s = status) {
                Load.Loading -> CenteredProgress()
                is Load.Failed -> ErrorText(s.message)
                is Load.Ok -> TrainStatusContent(s.value, onOpenStation, onOpenMap)
            }
        }
    }
}

@Composable
private fun TrainStatusContent(status: TrainStatus, onOpenStation: (Station) -> Unit, onOpenMap: () -> Unit) {
    val states = status.stopStates()
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "${status.fullName ?: "${status.category} ${status.number}"} · ${status.operator}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text("${status.origin ?: "-"} → ${status.destination ?: "-"}", style = MaterialTheme.typography.bodyMedium)
                    if (status.cancelled) {
                        Text(
                            stringResource(R.string.train_cancelled),
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    status.partialCancellation?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }
                    if (status.boardForecast) {
                        Text(stringResource(R.string.italo_board_forecast), style = MaterialTheme.typography.bodySmall)
                    }
                    if (status.boardRouteUnavailable) {
                        Text(stringResource(R.string.italo_board_route_unavailable), style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(onClick = onOpenMap) { Text(stringResource(R.string.open_map)) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DelayChip(status.delayMin)
                        val stateText = when {
                            status.boardForecast -> R.string.not_available
                            status.notDeparted -> R.string.not_departed
                            status.arrived -> R.string.arrived
                            else -> R.string.in_transit
                        }
                        Text(
                            "  " + stringResource(stateText),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    val scheduled = status.scheduledMillis
                    if (scheduled != null && status.stops.isEmpty()) {
                        val delayed = formatTime(scheduled + (status.delayMin ?: 0) * 60_000L)
                        Text(
                            stringResource(
                                if (status.arrived) R.string.stop_actual_scheduled else R.string.stop_expected_scheduled,
                                delayed,
                                formatTime(scheduled),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    status.platform?.let {
                        Text(stringResource(R.string.platform_label, it), style = MaterialTheme.typography.bodySmall)
                    }
                    val last = status.lastStation
                    if (last != null) {
                        Text(
                            if (status.arrived) {
                                stringResource(R.string.arrived_at_station, last, formatTime(status.lastDetectionMillis))
                            } else {
                                stringResource(R.string.last_detection, last, formatTime(status.lastDetectionMillis))
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (status.arrived) {
                        val arrivedStop = status.stops.getOrNull(status.lastDetectedIndex()) ?: status.stops.lastOrNull()
                        if (arrivedStop != null) {
                            Text(
                                stringResource(
                                    R.string.platforms_expected_actual,
                                    arrivedStop.platformScheduled ?: stringResource(R.string.not_available),
                                    arrivedStop.platformActual ?: stringResource(R.string.not_available),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
        itemsIndexed(status.stops) { index, stop ->
            val code = stop.code
            StopCard(
                stop = stop,
                passed = states[index].passed,
                delayMin = states[index].delayMin,
                cancelled = states[index].cancelled,
                onClick = code?.let { { onOpenStation(Station(stop.station, it)) } },
                notDeparted = status.notDeparted,
            )
        }
    }
}
