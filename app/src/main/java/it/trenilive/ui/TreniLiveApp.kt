package it.trenilive.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.ContextCompat
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.AppPrefs
import it.trenilive.domain.ITALO_ORIGIN
import it.trenilive.domain.ITALO_STATION_PREFIX
import it.trenilive.domain.RecentTrain
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import it.trenilive.service.TrackingService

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
    data object StationsMap : Detail
}

private const val MAX_RECENTS = 10

/** Replaces an unambiguous legacy Italo entry with its more useful station-backed reference. */
internal fun mergeLegacyItaloRecents(recents: List<RecentTrain>): List<RecentTrain> {
    val stationRefs = recents.map { it.ref }
        .filter { it.originCode.startsWith(ITALO_STATION_PREFIX) && it.originCode.length > ITALO_STATION_PREFIX.length }
        .groupBy { it.number to it.departureMillis }
    return recents.map { recent ->
        if (recent.ref.originCode != ITALO_ORIGIN) return@map recent
        val matches = stationRefs[recent.ref.number to recent.ref.departureMillis].orEmpty().distinct()
        if (matches.size == 1) RecentTrain(matches.single()) else recent
    }.distinct()
}

internal fun recordRecentTrain(recents: List<RecentTrain>, ref: TrainRef): List<RecentTrain> =
    mergeLegacyItaloRecents(listOf(RecentTrain(ref)) + recents).take(MAX_RECENTS)

/** Moves [item] to the front of the list and keeps at most [MAX_RECENTS] entries. */
private fun <T> MutableList<T>.addRecent(item: T) {
    remove(item)
    add(0, item)
    while (size > MAX_RECENTS) removeAt(lastIndex)
}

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
    var trainQuery by rememberSaveable { mutableStateOf("") }
    var boardArrivals by rememberSaveable { mutableStateOf(false) }
    val history = remember { mutableStateListOf<Detail>() }
    val recents = remember {
        val saved = prefs.recentTrains()
        val merged = mergeLegacyItaloRecents(saved)
        if (merged != saved) prefs.saveRecentTrains(merged)
        mutableStateListOf<RecentTrain>().apply { addAll(merged) }
    }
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

    /** Moves a favourite to another run of the same train, keeping its place. If that run is already a favourite, [old] is just removed. */
    fun replaceFavouriteTrain(old: TrainRef, new: TrainRef) {
        val index = favouriteTrains.indexOf(old)
        if (index < 0) return
        if (favouriteTrains.contains(new)) {
            toggleFavouriteTrain(old)
            return
        }
        favouriteTrains[index] = new
        prefs.saveFavouriteTrains(favouriteTrains.toList())
        if (trackedTrains.contains(old)) setTrackedTrains(trackedTrains.map { if (it == old) new else it })
    }

    fun useTodayForAllFavouriteTrains() {
        val now = System.currentTimeMillis()
        val favourites = monitorTrainsOnToday(favouriteTrains.toList(), now)
        val tracked = monitorTrainsOnToday(trackedTrains.toList(), now)
        if (favourites != favouriteTrains) {
            favouriteTrains.clear()
            favouriteTrains.addAll(favourites)
            prefs.saveFavouriteTrains(favourites)
        }
        if (tracked != trackedTrains) setTrackedTrains(tracked)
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
            val updated = recordRecentTrain(recents, detail.ref)
            recents.clear()
            recents.addAll(updated)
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
        recentStations.addRecent(station)
        prefs.saveRecentStations(recentStations.toList())
        boardArrivals = false
        open(Detail.Board(station))
    }

    BackHandler(enabled = history.isNotEmpty()) { back() }

    Scaffold(
        modifier = Modifier.imePadding(),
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
        Column(Modifier.padding(padding).consumeWindowInsets(padding).fillMaxSize()) {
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
                Detail.StationsMap -> StationsMapScreen(
                    onBack = ::back,
                    onPick = ::pickStation,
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
                        onOpenMap = { open(Detail.StationsMap) },
                    )
                    Tab.TRAINS -> TrainsScreen(
                        repo = repo,
                        query = trainQuery,
                        onQueryChange = { trainQuery = it },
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
                        tracked = trackedTrains.toList(),
                        onTrackChange = ::setTrainTracked,
                        onRemoveTrain = ::toggleFavouriteTrain,
                        onReplaceTrain = ::replaceFavouriteTrain,
                        onUseTodayForAll = ::useTodayForAllFavouriteTrains,
                        onOpenTrain = { open(Detail.Train(it)) },
                    )
                    Tab.INFO -> InfoScreen(
                        repo = repo,
                        currentLanguage = prefs.language(),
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

