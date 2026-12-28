package it.trenilive.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.AppPrefs
import it.trenilive.domain.NewsItem
import it.trenilive.domain.StrikeNotice
import it.trenilive.domain.TicketSites
import java.time.format.DateTimeFormatter

private val LANGUAGES = listOf(
    "it" to "Italiano",
    "en" to "English",
    "fr" to "Français",
    "es" to "Español",
    "de" to "Deutsch",
)

private const val STRIKE_CALENDAR_URL = "https://scioperi.mit.gov.it/scioperi"
private const val VIAGGIATRENO_URL = "http://www.viaggiatreno.it"
private const val ITALO_IN_VIAGGIO_URL = "https://italoinviaggio.italotreno.com"
private val STRIKE_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")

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
            if (expanded) {
                val uriHandler = LocalUriHandler.current
                item.links.forEach { link ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        link.label,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable { uriHandler.openUri(link.url) },
                    )
                }
            }
        }
    }
}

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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun InfoScreen(
    repo: TreniRepository,
    currentLanguage: String,
    onLanguageChange: (String) -> Unit,
    refreshMinutes: Int,
    onRefreshChange: (Int) -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val appVersion = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    }
    // One refresher per load: each clears its own busy flag when done, so the spinner waits for both.
    val newsRefresher = rememberRefresher()
    val strikesRefresher = rememberRefresher()
    val news = rememberLoad(refresher = newsRefresher) { repo.news() }
    val strikes = rememberLoad(refresher = strikesRefresher) { repo.strikes() }
    val busy = newsRefresher.busy || strikesRefresher.busy
    val pulled = newsRefresher.pulled || strikesRefresher.pulled
    val refreshAll = {
        newsRefresher.refresh()
        strikesRefresher.refresh()
    }
    val pullAll = {
        newsRefresher.pull()
        strikesRefresher.pull()
    }
    val notes = listOf(
        stringResource(R.string.note_trenitalia_title) to stringResource(R.string.note_trenitalia),
        stringResource(R.string.note_trenord_title) to stringResource(R.string.note_trenord),
        stringResource(R.string.note_italo_title) to stringResource(R.string.note_italo),
        stringResource(R.string.note_source_title) to stringResource(R.string.note_source),
        stringResource(R.string.note_disclaimer_title) to stringResource(R.string.note_disclaimer),
    )
    PullToRefreshBox(
        isRefreshing = busy && pulled,
        onRefresh = pullAll,
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            ScreenHeader(stringResource(R.string.info_title), onRefresh = refreshAll, refreshing = busy)
        }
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
            item {
                Text(stringResource(R.string.sources_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                    listOf(
                        "ViaggiaTreno" to VIAGGIATRENO_URL,
                        "Italo In Viaggio" to ITALO_IN_VIAGGIO_URL,
                        "Trenord" to TicketSites.TRENORD,
                        "MIT" to STRIKE_CALENDAR_URL,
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
                            selected = tag == currentLanguage,
                            onClick = { if (tag != currentLanguage) onLanguageChange(tag) },
                            label = { Text(name, maxLines = 1) },
                        )
                    }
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
}
