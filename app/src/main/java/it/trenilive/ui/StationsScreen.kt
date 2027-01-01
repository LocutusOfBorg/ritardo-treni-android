package it.trenilive.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.StationCatalogue
import it.trenilive.data.currentLocation
import it.trenilive.data.hasLocationHardware
import it.trenilive.data.hasLocationPermission
import it.trenilive.data.lastKnownLocation
import it.trenilive.domain.NearbyStation
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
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
    onOpenMap: () -> Unit,
) {
    val trimmed = query.trim()
    val isTrainNumber = trimmed.isNotEmpty() && trimmed.all { it.isDigit() }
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
            repo.searchStations(trimmed, catalogue.namesByCode())
        }
    }
    val trainResults = rememberTrainSearch(repo, trimmed)

    fun findNearby() {
        scope.launch {
            locating = true
            nearbyMessage = null
            val point = withTimeoutOrNull(LOCATION_TIMEOUT_MS) { currentLocation(context) } ?: lastKnownLocation(context)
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
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                modifier = Modifier.weight(1f).padding(bottom = 8.dp),
            ) { Text(stringResource(R.string.nearby_button)) }
            OutlinedButton(
                onClick = onOpenMap,
                modifier = Modifier.weight(1f).padding(bottom = 8.dp),
            ) { Text(stringResource(R.string.stations_map_button)) }
        }
        if (isTrainNumber) {
            when (val t = trainResults) {
                Load.Loading -> CenteredProgress()
                is Load.Failed -> ErrorText(t.message)
                is Load.Ok -> if (t.value.isEmpty()) {
                    ItaloStationFallback(trimmed, repo, onOpenTrain)
                } else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
