package it.trenilive.ui

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.domain.Station
import it.trenilive.domain.StationEta
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainStatus
import it.trenilive.domain.etaAt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** One favourite train: its live status, or the error that prevented loading it. */
private data class Monitored(val ref: TrainRef, val status: Result<TrainStatus>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorScreen(
    repo: TreniRepository,
    trains: List<TrainRef>,
    stations: List<Station>,
    tracked: List<TrainRef>,
    onTrackChange: (TrainRef, Boolean) -> Unit,
    onRemoveTrain: (TrainRef) -> Unit,
    onOpenTrain: (TrainRef) -> Unit,
) {
    var target by remember { mutableStateOf<Station?>(null) }
    var onlyDelayed by remember { mutableStateOf(false) }
    val refresher = rememberRefresher()
    AutoRefresh { refresher.refresh() }
    var pendingRemove by remember { mutableStateOf<Monitored?>(null) }

    pendingRemove?.let { monitored ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(stringResource(R.string.monitor_remove_title)) },
            text = { Text(stringResource(R.string.monitor_remove_text, monitored.ref.number)) },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveTrain(monitored.ref)
                    pendingRemove = null
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    val loaded = rememberLoad(trains, refresher = refresher) {
        coroutineScope {
            trains.map { ref -> async { Monitored(ref, runCatching { repo.trainStatus(ref) }) } }.map { it.await() }
        }
    }
    // A target that was un-favourited must not keep filtering the list.
    val chosen = target?.takeIf { stations.contains(it) }

    PullToRefreshBox(
        isRefreshing = refresher.busy && refresher.pulled && loaded !is Load.Loading,
        onRefresh = { refresher.pull() },
        modifier = Modifier.fillMaxSize(),
    ) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        ScreenHeader(
            stringResource(R.string.monitor_title),
            onRefresh = { refresher.refresh() },
            refreshing = refresher.busy,
        )
        Text(
            stringResource(R.string.monitor_intro),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (trains.isEmpty()) {
            Text(stringResource(R.string.monitor_empty), modifier = Modifier.padding(top = 16.dp))
            return@Column
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = onlyDelayed,
                onClick = { onlyDelayed = !onlyDelayed },
                label = { Text(stringResource(R.string.monitor_only_delayed)) },
            )
        }
        if (stations.isEmpty()) {
            Text(
                stringResource(R.string.monitor_no_station),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(vertical = 8.dp),
            ) {
                items(stations) { s ->
                    FilterChip(
                        selected = s == chosen,
                        onClick = { target = if (s == chosen) null else s },
                        label = { Text(s.name) },
                    )
                }
            }
        }

        when (val l = loaded) {
            Load.Loading -> CenteredProgress()
            is Load.Failed -> ErrorText(l.message)
            is Load.Ok -> {
                val rows = l.value
                    .map { m -> m to m.status.getOrNull()?.let { s -> chosen?.let { s.etaAt(it) } } }
                    .filter { (m, eta) ->
                        !onlyDelayed || (eta?.delayMin ?: m.status.getOrNull()?.delayMin ?: 0) > 0
                    }
                    .sortedWith(
                        if (chosen != null) {
                            compareBy<Pair<Monitored, StationEta?>> { it.second?.expectedMillis ?: Long.MAX_VALUE }
                        } else {
                            compareByDescending<Pair<Monitored, StationEta?>> {
                                it.first.status.getOrNull()?.delayMin ?: Int.MIN_VALUE
                            }
                        },
                    )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(rows) { (monitored, eta) ->
                        MonitorCard(
                            monitored,
                            chosen,
                            eta,
                            onClick = { onOpenTrain(monitored.ref) },
                            onLongClick = { pendingRemove = monitored },
                            onRemove = { onRemoveTrain(monitored.ref) },
                            isTracked = monitored.ref in tracked,
                            onToggleTrack = { onTrackChange(monitored.ref, monitored.ref !in tracked) },
                        )
                    }
                }
            }
        }
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MonitorCard(
    monitored: Monitored,
    target: Station?,
    eta: StationEta?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRemove: () -> Unit,
    isTracked: Boolean,
    onToggleTrack: () -> Unit,
) {
    val status = monitored.status.getOrNull()
    Card(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (status != null) (status.fullName ?: "${status.category} ${status.number}") else stringResource(R.string.train_title, monitored.ref.number),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                )
                DelayChip(status?.delayMin, arrived = status?.arrived == true)
                TrackButton(tracked = isTracked, onClick = onToggleTrack)
                StarButton(on = true, onClick = onRemove)
            }
            if (status == null) {
                Text(
                    stringResource(R.string.monitor_failed, monitored.ref.number),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                return@Column
            }
            formatDate(monitored.ref.departureMillis)?.let { date ->
                Text(date, style = MaterialTheme.typography.bodySmall)
            }
            if (status.cancelled) {
                Text(
                    stringResource(R.string.train_cancelled),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            status.lastStation?.let { last ->
                Text(
                    stringResource(R.string.monitor_last, last),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (target != null) {
                Text(
                    when {
                        eta == null -> stringResource(R.string.monitor_not_on_route, target.name)
                        eta.passed -> stringResource(R.string.monitor_arrived_at, target.name)
                        else -> stringResource(R.string.monitor_expected, target.name, formatTime(eta.expectedMillis))
                    },
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
