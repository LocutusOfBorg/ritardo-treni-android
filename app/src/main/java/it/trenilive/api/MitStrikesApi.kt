package it.trenilive.api

import it.trenilive.domain.StrikeNotice
import java.io.StringReader
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** Rail strikes from the Ministry of Infrastructure's public calendar (RSS, in Italian, CC-BY-4.0). */
class MitStrikesApi(private val client: OkHttpClient = OkHttpClient()) {

    suspend fun strikes(today: LocalDate = LocalDate.now()): List<StrikeNotice> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(FEED_URL).build()
        val xml = client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "MIT scioperi HTTP ${response.code}" }
            response.body?.string().orEmpty()
        }
        parseRailStrikes(xml, today)
    }

    private companion object {
        const val FEED_URL = "https://scioperi.mit.gov.it/mit2/public/scioperi/rss"
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val START_DATE = Regex("Data inizio: (\\d{2}/\\d{2}/\\d{4})")
private val LINE_BREAK = Regex("<br\\s*/?>")
private val TAG = Regex("<[^>]+>")

/** Keeps the rail ("Ferroviario") strikes that have not ended by [today], soonest first. */
fun parseRailStrikes(xml: String, today: LocalDate): List<StrikeNotice> {
    val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(InputSource(StringReader(xml)))
    val items = document.getElementsByTagName("item")
    return (0 until items.length).mapNotNull { index ->
        val item = items.item(index) as Element
        val start = START_DATE.find(item.childText("title"))?.groupValues?.get(1)?.let(::parseDate)
            ?: return@mapNotNull null
        val fields = item.childText("description").split(LINE_BREAK)
            .mapNotNull { line -> line.replace(TAG, "").split(":", limit = 2).takeIf { it.size == 2 } }
            .associate { (key, value) -> key.trim().lowercase() to value.trim() }
        val end = fields["data fine"]?.let(::parseDate) ?: return@mapNotNull null
        if (fields["settore"] != "Ferroviario" || end.isBefore(today)) return@mapNotNull null
        StrikeNotice(
            startDate = start,
            endDate = end,
            mode = fields["modalità"].orEmpty(),
            scope = scope(fields["regione"], fields["provincia"]),
            staff = fields["categoria interessata"].orEmpty(),
            unions = fields["sindacati"].orEmpty(),
        )
    }.sortedBy { it.startDate }
}

private fun Element.childText(tag: String): String =
    getElementsByTagName(tag).item(0)?.textContent.orEmpty()

private fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text, DATE_FORMAT) }.getOrNull()

private fun scope(region: String?, province: String?): String = when {
    region.isNullOrBlank() -> ""
    province.isNullOrBlank() || province == "Tutte" -> region
    else -> "$region - $province"
}
