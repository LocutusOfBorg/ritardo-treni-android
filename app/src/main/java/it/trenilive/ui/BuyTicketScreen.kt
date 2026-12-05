package it.trenilive.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.domain.BoardEntry
import it.trenilive.domain.Station
import it.trenilive.domain.TicketSites
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private const val DAYS_AHEAD = 7
private val CHIP_DATE = DateTimeFormatter.ofPattern("EEE dd/MM")

/**
 * Picks a departure station and a day. Live boards only cover today, so trains are listed for today only;
 * tapping one opens its operator's website, where the fare is chosen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuyTicketScreen(repo: TreniRepository, onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val today = remember { LocalDate.now() }
    var query by rememberSaveable { mutableStateOf("") }
    var station by remember { mutableStateOf<Station?>(null) }
    var dayOffset by rememberSaveable { mutableIntStateOf(0) }
    val trimmed = query.trim()
    val stations = rememberLoad(trimmed) {
        if (trimmed.length < 2) {
            emptyList<Station>()
        } else {
            delay(300)
            repo.searchStations(trimmed)
        }
    }
    val departures = rememberLoad(station?.code, dayOffset) {
        val picked = station
        if (picked == null || dayOffset != 0) emptyList<BoardEntry>() else repo.stationBoard(picked, arrival = false)
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { ScreenHeader(stringResource(R.string.buy_ticket), onBack = onBack) }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    station = null
                },
                label = { Text(stringResource(R.string.buy_ticket_station_hint)) },
                singleLine = true,
                colors = searchFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (station == null) {
            when (val state = stations) {
                Load.Loading -> if (trimmed.length >= 2) item { CenteredProgress() }
                is Load.Failed -> item { ErrorText(state.message) }
                is Load.Ok -> items(state.value) { found ->
                    Card(Modifier.fillMaxWidth().clickable {
                        station = found
                        query = found.name
                    }) {
                        Text(found.name, Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        station?.let { picked ->
            item {
                Text(stringResource(R.string.buy_ticket_day), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    (0 until DAYS_AHEAD).forEach { offset ->
                        FilterChip(
                            selected = offset == dayOffset,
                            onClick = { dayOffset = offset },
                            label = { Text(today.plusDays(offset.toLong()).format(CHIP_DATE), maxLines = 1) },
                        )
                    }
                }
            }
            if (dayOffset == 0) {
                item {
                    Text(
                        stringResource(R.string.buy_ticket_departures, picked.name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                when (val state = departures) {
                    Load.Loading -> item { CenteredProgress() }
                    is Load.Failed -> item { ErrorText(state.message) }
                    is Load.Ok -> if (state.value.isEmpty()) {
                        item { Text(stringResource(R.string.buy_ticket_empty), style = MaterialTheme.typography.bodyMedium) }
                    } else {
                        items(state.value) { entry ->
                            Card(Modifier.fillMaxWidth().clickable { uriHandler.openUri(TicketSites.forOperator(entry.operator)) }) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(
                                        "${formatTime(entry.scheduledMillis)}  ${entry.category} ${entry.trainNumber}" +
                                            (entry.counterpart?.let { " → $it" } ?: ""),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(entry.operator, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            } else {
                item { Text(stringResource(R.string.buy_ticket_future_note), style = MaterialTheme.typography.bodyMedium) }
            }
            item {
                Text(
                    stringResource(R.string.buy_ticket_choose_operator),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    listOf(
                        "Trenitalia" to TicketSites.TRENITALIA,
                        "Italo" to TicketSites.ITALO,
                        "Trenord" to TicketSites.TRENORD,
                    ).forEach { (name, url) ->
                        OutlinedButton(onClick = { uriHandler.openUri(url) }) { Text(name, maxLines = 1) }
                    }
                }
            }
        }
    }
}
