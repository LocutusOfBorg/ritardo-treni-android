package it.trenilive.api

import it.trenilive.domain.StrikeNotice
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup

/** Rail strikes from the Ministry of Infrastructure's public calendar. */
class MitStrikesApi(private val client: OkHttpClient = OkHttpClient()) {

    suspend fun strikes(today: LocalDate = LocalDate.now()): List<StrikeNotice> = withContext(Dispatchers.IO) {
        val strikes = mutableListOf<StrikeNotice>()
        var page = 1
        do {
            check(page <= 100) { "MIT scioperi: too many calendar pages" }
            val request = Request.Builder().url("$CALENDAR_URL?settore=4&per_page=100&page=$page").build()
            val html = client.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "MIT scioperi HTTP ${response.code}" }
                checkNotNull(response.body) { "MIT scioperi: empty response" }.string()
            }
            val result = parseRailStrikeCalendar(html, today)
            strikes += result.notices
            page++
        } while (result.hasNextPage)
        strikes.sortedBy { it.startDate }
    }

    private companion object {
        const val CALENDAR_URL = "https://scioperi.mit.gov.it/scioperi"
    }
}

internal data class StrikeCalendarPage(val notices: List<StrikeNotice>, val hasNextPage: Boolean)

/** Keeps scheduled railway strikes that have not ended by [today]. */
internal fun parseRailStrikeCalendar(html: String, today: LocalDate): StrikeCalendarPage {
    val document = Jsoup.parse(html)
    val table = checkNotNull(document.selectFirst("table.table tbody")) { "MIT scioperi: calendar table missing" }
    val notices = table.children().filter { it.tagName() == "tr" }.mapNotNull { row ->
        if (!row.hasAttr("data-settore")) {
            check(row.selectFirst("td[colspan]")?.text()?.contains("Nessuno sciopero", ignoreCase = true) == true) {
                "MIT scioperi: unrecognized calendar row"
            }
            return@mapNotNull null
        }
        if (!row.attr("data-settore").trim().equals("Ferroviario", ignoreCase = true) ||
            !row.attr("data-stato").trim().equals("In Programma", ignoreCase = true)
        ) return@mapNotNull null
        val start = checkNotNull(parseDate(row.attr("data-inizio"))) { "MIT scioperi: invalid start date" }
        val end = checkNotNull(parseDate(row.attr("data-fine"))) { "MIT scioperi: invalid end date" }
        if (end.isBefore(today)) return@mapNotNull null
        StrikeNotice(
            startDate = start,
            endDate = end,
            mode = row.attr("data-modalita").trim(),
            scope = scope(row.attr("data-regione").trim(), row.attr("data-provincia").trim()),
            staff = row.attr("data-categoria").trim(),
            unions = row.attr("data-sindacato").trim(),
        )
    }
    return StrikeCalendarPage(notices, document.selectFirst("a[rel=next]") != null)
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy")

private fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text, DATE_FORMAT) }.getOrNull()

private fun scope(region: String?, province: String?): String = when {
    region.isNullOrBlank() -> ""
    province.isNullOrBlank() || province == "Tutte" -> region
    else -> "$region - $province"
}
