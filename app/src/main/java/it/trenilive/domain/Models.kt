package it.trenilive.domain

import java.text.Normalizer
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** Origin code used for Italo trains, which come from Italo's own API rather than ViaggiaTreno. */
const val ITALO_ORIGIN = "ITALO"

/** Prefixes Italo station codes so they are not mistaken for ViaggiaTreno codes. */
const val ITALO_STATION_PREFIX = "ITALO:"

const val ARENAWAYS_ORIGIN = "ARENAWAYS"

@Serializable
data class Station(val name: String, val code: String)

data class GeoPoint(val lat: Double, val lon: Double) {
    /** Rough bounding box of Italy. Points outside it are bad data, such as 0,0, and would stretch the map. */
    fun isInItaly(): Boolean = lat in 35.0..48.5 && lon in 6.0..19.0
}

/** One row of a station board. Times are epoch milliseconds. */
data class BoardEntry(
    val trainNumber: String,
    val category: String,
    val operator: String,
    /** Destination for departures, origin for arrivals. */
    val counterpart: String?,
    val arrival: Boolean,
    val originCode: String?,
    val departureDateMillis: Long?,
    val scheduledMillis: Long?,
    val delayMin: Int?,
    val platform: String?,
    /** Scheduled platform (binario atteso) for departures. */
    val platformExpected: String? = null,
    /** Actual platform (binario reale) for departures. */
    val platformActual: String? = null,
    val done: Boolean = false,
    /** True when ViaggiaTreno's `provvedimento` is 1, which matches "Treno cancellato" on the train status. */
    val cancelled: Boolean = false,
    /** ViaggiaTreno's notice when only part of the run is cancelled, e.g. "Treno cancellato da A a B". */
    val partialCancellation: String? = null,
    /** The train's own stop at this station, which gives the other side's times (arrival on Partenze, departure on Arrivi). */
    val stop: TrainStop? = null,
    /** Italo's route from the board ("Percorso"), used as the stop list when the train feed is empty. */
    val route: List<TrainStop> = emptyList(),
    /** The train's first station ("da"). Null when the feed does not give it. */
    val origin: String? = null,
    /** The train's last station ("per"). Null when the feed does not give it. */
    val destination: String? = null,
    /** Italo station whose board supplied this entry, when known. */
    val italoBoardStationCode: String? = null,
)

/** Italo board-backed references use [ITALO_STATION_PREFIX] followed by the board station code. */
@Serializable
data class TrainRef(val number: String, val originCode: String, val departureMillis: Long)

/** A train the user opened, kept in the Recent list. */
@Serializable
data class RecentTrain(val ref: TrainRef)

/** A network notice from ViaggiaTreno's "Trenitalia informa" feed. */
data class NewsItem(val title: String, val dateMillis: Long?, val text: String, val links: List<NewsLink> = emptyList())

data class NewsLink(val label: String, val url: String)

/** A rail strike from the Ministry of Infrastructure's calendar. [mode] and [unions] are shown as published (Italian). */
data class StrikeNotice(
    val startDate: LocalDate,
    val endDate: LocalDate,
    val mode: String,
    val scope: String,
    val staff: String,
    val unions: String,
)

data class TrainSearchResult(
    val number: String,
    val origin: String,
    val date: String,
    val originCode: String,
    val departureDateMillis: Long,
)

data class TrainStop(
    val station: String,
    val code: String?,
    val kind: String,
    val scheduledMillis: Long?,
    val actualMillis: Long?,
    val delayMin: Int?,
    val platformScheduled: String?,
    val platformActual: String?,
    val suppressed: Boolean,
    val arrivalScheduledMillis: Long? = null,
    val arrivalActualMillis: Long? = null,
    val departureScheduledMillis: Long? = null,
    val departureActualMillis: Long? = null,
)

data class TrainStatus(
    val number: String,
    val category: String,
    val operator: String,
    val origin: String?,
    val destination: String?,
    val delayMin: Int?,
    val lastStation: String?,
    val lastDetectionMillis: Long?,
    val arrived: Boolean,
    val stops: List<TrainStop>,
    /** True when ViaggiaTreno's `nonPartito` says the train has not left its origin yet. */
    val notDeparted: Boolean = false,
    /** Full name from ViaggiaTreno's `compNumeroTreno`, e.g. "EC FR 9281". Null when not provided. */
    val fullName: String? = null,
    /** True when ViaggiaTreno's `subTitle` says the run was cancelled ("Treno cancellato"). */
    val cancelled: Boolean = false,
    /** ViaggiaTreno's notice when only part of the run is cancelled, e.g. "Treno cancellato da A a B". */
    val partialCancellation: String? = null,
    /** Indices of the start and end stops of a known cancelled section, inclusive. */
    val cancelledSection: IntRange? = null,
    /** Scheduled time at the station the status was read from (Italo board fallback only). */
    val scheduledMillis: Long? = null,
    val platform: String? = null,
    /** A station board supplies forecasts, not a confirmed train position. */
    val boardForecast: Boolean = false,
    /** The board did not provide the intermediate route. */
    val boardRouteUnavailable: Boolean = false,
)

/** Filter groups for train types. */
enum class TrainType { REGIONAL, INTERCITY, HIGH_SPEED, ITALO, OTHER }

/** Groups a ViaggiaTreno category (REG, IC, EC, FR...) or an Italo train into a [TrainType]. */
fun trainTypeOf(category: String, operator: String): TrainType {
    val c = category.trim().uppercase().replace(Regex("\\s+"), " ")
    return when {
        operator == "Italo" -> TrainType.ITALO
        c in HIGH_SPEED_CATEGORIES -> TrainType.HIGH_SPEED
        c in INTERCITY_CATEGORIES -> TrainType.INTERCITY
        c.startsWith("REG") || c in REGIONAL_CATEGORIES -> TrainType.REGIONAL
        else -> TrainType.OTHER
    }
}

private val HIGH_SPEED_CATEGORIES = setOf("FR", "FA", "FB", "AV", "EC FR", "FRECCIA ROSSA", "FRECCIA BIANCA")
private val INTERCITY_CATEGORIES = setOf("IC", "EC", "ICN", "EN", "INTERCITY", "INTERCITY NOTTE")
private val REGIONAL_CATEGORIES = setOf("RV", "R", "RE", "LEC", "S")

/** Whether a stop is already passed, and the delay to show for it. */
data class StopState(val passed: Boolean, val delayMin: Int?, val cancelled: Boolean = false)

/**
 * Index of the stop where the train was last detected, or -1. ViaggiaTreno spells some station names
 * differently between fields (for example an apostrophe or an accent), so names are compared loosely.
 */
fun TrainStatus.lastDetectedIndex(): Int {
    val last = lastStation?.let(::comparableName) ?: return -1
    return stops.indexOfLast { comparableName(it.station) == last }
}

internal fun comparableName(name: String): String =
    Normalizer.normalize(name, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").filter { it.isLetterOrDigit() }.uppercase()

/**
 * Upcoming stops carry no real delay yet (the API reports 0), so they inherit the delay
 * at the last checkpoint, falling back to the train's overall delay.
 */
fun TrainStatus.stopStates(now: Long = System.currentTimeMillis()): List<StopState> {
    val lastIndex = lastDetectedIndex()
    val lastReachedIndex = maxOf(lastIndex, stops.indexOfLast { !it.suppressed && it.actualMillis != null })
    val checkpointDelay = stops.getOrNull(lastIndex)?.delayMin ?: delayMin
    // Without a known position (Italo), a stop counts as passed once its scheduled time plus delay is past.
    val byTime = lastStation == null && !boardForecast
    return stops.mapIndexed { index, stop ->
        val timePassed = byTime && stop.scheduledMillis != null &&
            stop.scheduledMillis + (checkpointDelay ?: 0) * 60_000L <= now
        val cancelledStop = cancelled || stop.suppressed
        val passed = !cancelledStop && (
            (arrived && (lastIndex < 0 || index <= lastIndex)) || index <= lastReachedIndex || timePassed
        )
        StopState(passed, if (passed) stop.delayMin else checkpointDelay, cancelledStop)
    }
}

/** When a train is expected at a given station, with the delay that applies there. */
data class StationEta(val passed: Boolean, val delayMin: Int?, val expectedMillis: Long?)

/** Null when the train does not stop at [station]. */
fun TrainStatus.etaAt(station: Station): StationEta? {
    val index = stops.indexOfFirst { stop ->
        (stop.code != null && stop.code == station.code) || stop.station.equals(station.name, ignoreCase = true)
    }
    if (index < 0) return null
    val stop = stops[index]
    val state = stopStates()[index]
    val expected = stop.actualMillis
        ?: stop.scheduledMillis?.let { it + (state.delayMin ?: 0) * 60_000L }
    return StationEta(state.passed, state.delayMin, expected)
}
