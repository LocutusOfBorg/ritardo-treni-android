package it.trenilive.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import it.trenilive.service.TrackingService
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.AppPrefs
import it.trenilive.domain.RecentTrain
import it.trenilive.domain.Station
import it.trenilive.domain.NewsItem
import it.trenilive.domain.StrikeNotice
import it.trenilive.domain.TicketSites
import java.time.format.DateTimeFormatter
import it.trenilive.domain.TrainRef

private enum class Tab(val labelRes: Int) {
    STATIONS(R.string.tab_stations),
    TRAINS(R.string.tab_trains),
    MONITOR(R.string.tab_monitor),
    INFO(R.string.tab_info),
}

/** A screen pushed on top of the bottom-tab root. */
private sealed interface Detail {
    data class Board(val station: Station) : Detail
    data class Train(val ref: TrainRef) : Detail
    data class Map(val ref: TrainRef) : Detail
}

private const val MAX_RECENTS = 10

@Composable
fun TreniLiveApp(
    repo: TreniRepository = remember { TreniRepository() },
    openTrain: TrainRef? = null,
    onTrainOpened: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { AppPrefs(context) }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var stationQuery by rememberSaveable { mutableStateOf("") }
    var boardArrivals by rememberSaveable { mutableStateOf(false) }
    val history = remember { mutableStateListOf<Detail>() }
    val recents = remember { mutableStateListOf<RecentTrain>().apply { addAll(prefs.recentTrains()) } }
    val recentStations = remember { mutableStateListOf<Station>().apply { addAll(prefs.recentStations()) } }
    val favouriteStations = remember { mutableStateListOf<Station>().apply { addAll(prefs.favouriteStations()) } }
    val favouriteTrains = remember { mutableStateListOf<TrainRef>().apply { addAll(prefs.favouriteTrains()) } }
    // Trains with their own notification. Always a subset of favouriteTrains.
    val trackedTrains = remember { mutableStateListOf<TrainRef>().apply { addAll(prefs.trackedTrains()) } }
    var pendingTrack by remember { mutableStateOf<TrainRef?>(null) }
    val tab = Tab.entries[tabIndex]
    var refreshMinutes by remember { mutableIntStateOf(prefs.refreshMinutes()) }
    fun toggleFavouriteStation(station: Station) {
        if (!favouriteStations.remove(station)) favouriteStations.add(0, station)
        prefs.saveFavouriteStations(favouriteStations.toList())
    }

    fun setTrackedTrains(trains: List<TrainRef>) {
        val hadTracked = trackedTrains.isNotEmpty()
        trackedTrains.clear()
        trackedTrains.addAll(trains)
        prefs.saveTrackedTrains(trains)
        if (trains.isNotEmpty() || hadTracked) TrackingService.start(context)
    }

    fun toggleFavouriteTrain(ref: TrainRef) {
        val added = !favouriteTrains.remove(ref)
        if (added) favouriteTrains.add(0, ref)
        prefs.saveFavouriteTrains(favouriteTrains.toList())
        if (!added && trackedTrains.contains(ref)) setTrackedTrains(trackedTrains - ref)
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val ref = pendingTrack
        pendingTrack = null
        if (granted && ref != null) setTrackedTrains(trackedTrains + ref)
    }

    /** Turning a train's notification on also makes it a favourite, so the list stays a subset of favourites. */
    fun setTrainTracked(ref: TrainRef, on: Boolean) {
        if (!on) {
            setTrackedTrains(trackedTrains - ref)
            return
        }
        if (!favouriteTrains.contains(ref)) toggleFavouriteTrain(ref)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingTrack = ref
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            setTrackedTrains(trackedTrains + ref)
        }
    }

    // Restores the notifications after the app was closed.
    LaunchedEffect(Unit) {
        if (trackedTrains.isNotEmpty()) TrackingService.start(context)
    }
    // A Stop or a swipe on a notification changes the tracked list, so the bells follow it at once.
    DisposableEffect(Unit) {
        val reload: () -> Unit = {
            trackedTrains.clear()
            trackedTrains.addAll(prefs.trackedTrains())
        }
        prefs.onTrackedTrainsChanged(reload)
        onDispose { prefs.removeTrackedTrainsListener(reload) }
    }

    fun removeRecentTrain(ref: TrainRef) {
        recents.remove(RecentTrain(ref))
        prefs.saveRecentTrains(recents.toList())
    }

    fun clearRecentTrains() {
        recents.clear()
        prefs.saveRecentTrains(emptyList())
    }

    fun clearRecentStations() {
        recentStations.clear()
        prefs.saveRecentStations(emptyList())
    }

    fun removeRecentStation(station: Station) {
        recentStations.remove(station)
        prefs.saveRecentStations(recentStations.toList())
    }

    fun open(detail: Detail) {
        history.add(detail)
        if (detail is Detail.Train) {
            val recent = RecentTrain(detail.ref)
            recents.remove(recent)
            recents.add(0, recent)
            while (recents.size > MAX_RECENTS) recents.removeAt(recents.lastIndex)
            prefs.saveRecentTrains(recents.toList())
        }
    }
    fun back() {
        history.removeLastOrNull()
    }

    LaunchedEffect(openTrain) {
        openTrain?.let {
            open(Detail.Map(it))
            onTrainOpened()
        }
    }

    fun pickStation(station: Station) {
        recentStations.remove(station)
        recentStations.add(0, station)
        while (recentStations.size > MAX_RECENTS) recentStations.removeAt(recentStations.lastIndex)
        prefs.saveRecentStations(recentStations.toList())
        boardArrivals = false
        open(Detail.Board(station))
    }

    BackHandler(enabled = history.isNotEmpty()) { back() }

    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEachIndexed { index, t ->
                    val label = stringResource(t.labelRes)
                    NavigationBarItem(
                        selected = index == tabIndex,
                        onClick = {
                            history.clear()
                            tabIndex = index
                        },
                        icon = { Text(label.first().toString(), fontWeight = FontWeight.Bold) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            CompositionLocalProvider(LocalRefreshMinutes provides refreshMinutes) {
            when (val detail = history.lastOrNull()) {
                is Detail.Train -> TrainDetailScreen(
                    repo,
                    detail.ref,
                    isFavourite = favouriteTrains.contains(detail.ref),
                    onToggleFavourite = { toggleFavouriteTrain(detail.ref) },
                    isTracked = trackedTrains.contains(detail.ref),
                    onToggleTracked = { setTrainTracked(detail.ref, !trackedTrains.contains(detail.ref)) },
                    onBack = ::back,
                    onOpenStation = { open(Detail.Board(it)) },
                    onOpenMap = { open(Detail.Map(detail.ref)) },
                )
                    is Detail.Map -> TrainMapScreen(
                        repo,
                        detail.ref,
                        isFavourite = favouriteTrains.contains(detail.ref),
                        onToggleFavourite = { toggleFavouriteTrain(detail.ref) },
                        isTracked = trackedTrains.contains(detail.ref),
                        onToggleTracked = { setTrainTracked(detail.ref, !trackedTrains.contains(detail.ref)) },
                        onBack = ::back,
                        onOpenStation = { open(Detail.Board(it)) },
                    )
                is Detail.Board -> StationBoardScreen(
                    repo,
                    detail.station,
                    isFavourite = favouriteStations.contains(detail.station),
                    onToggleFavourite = { toggleFavouriteStation(detail.station) },
                    monitoredTrains = favouriteTrains.toList(),
                    onMonitorTrain = ::toggleFavouriteTrain,
                    arrivals = boardArrivals,
                    onArrivalsChange = { boardArrivals = it },
                    onBack = ::back,
                    onOpenTrain = { open(Detail.Train(it)) },
                )
                null -> when (tab) {
                    Tab.STATIONS -> StationSearchScreen(
                        repo,
                        query = stationQuery,
                        onQueryChange = { stationQuery = it },
                        recentStations = recentStations.toList(),
                        favouriteStations = favouriteStations.toList(),
                        onPick = ::pickStation,
                        onRemoveRecent = ::removeRecentStation,
                        onRemoveFavourite = ::toggleFavouriteStation,
                        onClearRecent = ::clearRecentStations,
                        onOpenTrain = { open(Detail.Train(it)) },
                    )
                    Tab.TRAINS -> TrainsScreen(
                        recents = recents.toList(),
                        favourites = favouriteTrains.toList(),
                        onOpenTrain = { open(Detail.Train(it)) },
                        onRemoveFavourite = ::toggleFavouriteTrain,
                        onRemoveRecent = ::removeRecentTrain,
                        onClearRecents = ::clearRecentTrains,
                    )
                    Tab.MONITOR -> MonitorScreen(
                        repo,
                        trains = favouriteTrains.toList(),
                        stations = favouriteStations.toList(),
                        tracked = trackedTrains.toList(),
                        onTrackChange = ::setTrainTracked,
                        onRemoveTrain = ::toggleFavouriteTrain,
                        onOpenTrain = { open(Detail.Train(it)) },
                    )
                    Tab.INFO -> InfoScreen(
                        repo = repo,
                        onLanguageChange = { tag ->
                            prefs.setLanguage(tag)
                            (context as? ComponentActivity)?.recreate()
                        },
                        refreshMinutes = refreshMinutes,
                        onRefreshChange = { minutes ->
                            refreshMinutes = minutes
                            prefs.setRefreshMinutes(minutes)
                        },
                    )
                }
            }
            }
        }
    }
}

private val LANGUAGES = listOf(
    "it" to "Italiano",
    "en" to "English",
    "fr" to "Français",
    "es" to "Español",
    "de" to "Deutsch",
)

@Composable
private fun NewsCard(item: NewsItem) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
        Column(Modifier.padding(16.dp)) {
            formatDate(item.dateMillis)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (expanded && item.text.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(item.text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private const val STRIKE_CALENDAR_URL = "https://scioperi.mit.gov.it/mit2/public/scioperi"

@Composable
private fun StrikeCard(strike: StrikeNotice) {
    val dates = if (strike.startDate == strike.endDate) {
        strike.startDate.format(STRIKE_DATE)
    } else {
        stringResource(R.string.strike_dates, strike.startDate.format(STRIKE_DATE), strike.endDate.format(STRIKE_DATE))
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(dates, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (strike.mode.isNotEmpty()) {
                Text(stringResource(R.string.strike_mode, strike.mode), style = MaterialTheme.typography.bodyMedium)
            }
            if (strike.scope.isNotEmpty()) {
                Text(stringResource(R.string.strike_scope, strike.scope), style = MaterialTheme.typography.bodyMedium)
            }
            if (strike.staff.isNotEmpty()) {
                Text(stringResource(R.string.strike_staff, strike.staff), style = MaterialTheme.typography.bodyMedium)
            }
            if (strike.unions.isNotEmpty()) {
                Text(stringResource(R.string.strike_unions, strike.unions), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

private val STRIKE_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoScreen(
    repo: TreniRepository,
    onLanguageChange: (String) -> Unit,
    refreshMinutes: Int,
    onRefreshChange: (Int) -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val current = AppPrefs(context).language()
    val appVersion = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }
    val news = rememberLoad { repo.news() }
    val strikes = rememberLoad { repo.strikes() }
    val notes = listOf(
        stringResource(R.string.note_trenitalia_title) to stringResource(R.string.note_trenitalia),
        stringResource(R.string.note_trenord_title) to stringResource(R.string.note_trenord),
        stringResource(R.string.note_italo_title) to stringResource(R.string.note_italo),
        stringResource(R.string.note_source_title) to stringResource(R.string.note_source),
    )
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { ScreenHeader(stringResource(R.string.info_title)) }
        item {
            Text(stringResource(R.string.buy_tickets_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
        item {
            Text(stringResource(R.string.language_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                LANGUAGES.forEach { (tag, name) ->
                    FilterChip(
                        selected = tag == current,
                        onClick = { if (tag != current) onLanguageChange(tag) },
                        label = { Text(name, maxLines = 1) },
                    )
                }
            }
        }
        item {
            Text(stringResource(R.string.refresh_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                AppPrefs.REFRESH_OPTIONS.forEach { minutes ->
                    FilterChip(
                        selected = minutes == refreshMinutes,
                        onClick = { onRefreshChange(minutes) },
                        label = {
                            Text(
                                if (minutes == 0) stringResource(R.string.refresh_off)
                                else stringResource(R.string.refresh_minutes, minutes),
                                maxLines = 1,
                            )
                        },
                    )
                }
            }
        }
        item {
            Text(stringResource(R.string.news_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        when (val state = news) {
            Load.Loading -> item { CenteredProgress() }
            is Load.Failed -> item { ErrorText(state.message) }
            is Load.Ok -> if (state.value.isEmpty()) {
                item { Text(stringResource(R.string.news_empty), style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(state.value) { NewsCard(it) }
            }
        }
        item {
            Text(stringResource(R.string.strikes_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        when (val state = strikes) {
            Load.Loading -> item { CenteredProgress() }
            is Load.Failed -> item { ErrorText(state.message) }
            is Load.Ok -> if (state.value.isEmpty()) {
                item { Text(stringResource(R.string.strikes_empty), style = MaterialTheme.typography.bodyMedium) }
            } else {
                items(state.value) { StrikeCard(it) }
            }
        }
        item {
            OutlinedButton(onClick = { uriHandler.openUri(STRIKE_CALENDAR_URL) }) {
                Text(stringResource(R.string.strikes_open_source), maxLines = 1)
            }
        }
        items(notes) { note ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text(note.first, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(note.second, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        item {
            Text(
                stringResource(R.string.made_by),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                stringResource(R.string.app_version, appVersion),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            )
        }
    }
}
