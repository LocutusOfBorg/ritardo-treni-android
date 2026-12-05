package it.trenilive.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import it.trenilive.domain.RecentTrain
import it.trenilive.domain.Station
import it.trenilive.domain.TrainRef
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.Locale

/** A context whose resources use the language chosen in the app, so activities and services agree. */
fun Context.withAppLanguage(): Context {
    val locale = Locale.forLanguageTag(AppPrefs(this).language())
    val config = Configuration(resources.configuration).apply { setLocale(locale) }
    return createConfigurationContext(config)
}

/** Stores the chosen language and the recently opened trains. */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("trenilive", Context.MODE_PRIVATE)
    private val trackedListeners = mutableSetOf<() -> Unit>()
    // SharedPreferences keeps only a weak reference, so the listener is held in a field.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_TRACKED_TRAINS) trackedListeners.toList().forEach { it() }
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
    }

    /** "en", "it", "fr", "es" or "de". Without a saved choice, the device language is used when supported, else English. */
    fun language(): String = prefs.getString(KEY_LANGUAGE, null)
        ?: Locale.getDefault().language.takeIf { it in SUPPORTED }
        ?: "en"

    fun setLanguage(tag: String) {
        prefs.edit().putString(KEY_LANGUAGE, tag).apply()
    }

    fun recentTrains(): List<RecentTrain> = prefs.getString(KEY_RECENTS, null)
        ?.let { runCatching { JSON.decodeFromString(LIST, it) }.getOrNull() }
        .orEmpty()

    fun saveRecentTrains(trains: List<RecentTrain>) {
        prefs.edit().putString(KEY_RECENTS, JSON.encodeToString(LIST, trains)).apply()
    }

    fun recentStations(): List<Station> = prefs.getString(KEY_RECENT_STATIONS, null)
        ?.let { runCatching { JSON.decodeFromString(STATION_LIST, it) }.getOrNull() }
        .orEmpty()

    fun saveRecentStations(stations: List<Station>) {
        prefs.edit().putString(KEY_RECENT_STATIONS, JSON.encodeToString(STATION_LIST, stations)).apply()
    }

    fun favouriteStations(): List<Station> = prefs.getString(KEY_FAV_STATIONS, null)
        ?.let { runCatching { JSON.decodeFromString(STATION_LIST, it) }.getOrNull() }
        .orEmpty()

    fun saveFavouriteStations(stations: List<Station>) {
        prefs.edit().putString(KEY_FAV_STATIONS, JSON.encodeToString(STATION_LIST, stations)).apply()
    }

    fun favouriteTrains(): List<TrainRef> = prefs.getString(KEY_FAV_TRAINS, null)
        ?.let { runCatching { JSON.decodeFromString(TRAIN_REF_LIST, it) }.getOrNull() }
        .orEmpty()

    fun saveFavouriteTrains(trains: List<TrainRef>) {
        prefs.edit().putString(KEY_FAV_TRAINS, JSON.encodeToString(TRAIN_REF_LIST, trains)).apply()
    }

    /** Trains that get their own ongoing notification. Always a subset of the favourite trains. */
    fun trackedTrains(): List<TrainRef> = prefs.getString(KEY_TRACKED_TRAINS, null)
        ?.let { runCatching { JSON.decodeFromString(TRAIN_REF_LIST, it) }.getOrNull() }
        .orEmpty()

    fun saveTrackedTrains(trains: List<TrainRef>) {
        prefs.edit().putString(KEY_TRACKED_TRAINS, JSON.encodeToString(TRAIN_REF_LIST, trains)).apply()
    }

    /** Calls [listener] after the tracked list changes, from any writer in this process. */
    fun onTrackedTrainsChanged(listener: () -> Unit) {
        trackedListeners += listener
    }

    fun removeTrackedTrainsListener(listener: () -> Unit) {
        trackedListeners -= listener
    }

    /** Minutes between automatic refreshes of live screens; 0 turns them off. */
    fun refreshMinutes(): Int = prefs.getInt(KEY_REFRESH_MINUTES, DEFAULT_REFRESH_MINUTES)

    fun setRefreshMinutes(minutes: Int) {
        prefs.edit().putInt(KEY_REFRESH_MINUTES, minutes).apply()
    }

    companion object {
        const val DEFAULT_REFRESH_MINUTES = 2
        val REFRESH_OPTIONS = listOf(0, 1, 2, 5)

        private const val KEY_REFRESH_MINUTES = "refresh_minutes"
        private const val KEY_TRACKED_TRAINS = "tracked_trains"
        private const val KEY_LANGUAGE = "language"
        const val KEY_RECENTS = "recent_trains"
        const val KEY_RECENT_STATIONS = "recent_stations"
        const val KEY_FAV_STATIONS = "favourite_stations"
        const val KEY_FAV_TRAINS = "favourite_trains"
        val TRAIN_REF_LIST = ListSerializer(TrainRef.serializer())
        val SUPPORTED = setOf("en", "it", "fr", "es", "de")
        val JSON = Json { ignoreUnknownKeys = true }
        val LIST = ListSerializer(RecentTrain.serializer())
        val STATION_LIST = ListSerializer(Station.serializer())
    }
}
