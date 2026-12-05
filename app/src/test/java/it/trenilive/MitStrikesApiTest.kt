package it.trenilive

import it.trenilive.api.parseRailStrikes
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class MitStrikesApiTest {
    private val feed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel><title>Scioperi</title>
          <item>
            <title>Data inizio: 10/12/2026 - Sciopero ferroviario</title>
            <description><![CDATA[Modalità: Intera giornata<br/>Data fine: 11/12/2026<br/>Settore: Ferroviario<br/>Regione: Lombardia<br/>Provincia: Tutte<br/>Categoria interessata: Macchinisti<br/>Sindacati: USB]]></description>
          </item>
          <item>
            <title>Data inizio: 08/12/2026 - Sciopero trasporto pubblico</title>
            <description><![CDATA[Modalità: Orario 9-12<br/>Data fine: 08/12/2026<br/>Settore: Trasporto pubblico locale<br/>Regione: Piemonte<br/>Provincia: Torino]]></description>
          </item>
          <item>
            <title>Data inizio: 01/12/2026 - Sciopero ferroviario scaduto</title>
            <description><![CDATA[Modalità: Intera giornata<br/>Data fine: 02/12/2026<br/>Settore: Ferroviario<br/>Regione: Lazio<br/>Provincia: Roma]]></description>
          </item>
        </channel></rss>
    """.trimIndent()

    @Test
    fun keepsOnlyActiveRailStrikes() {
        val strikes = parseRailStrikes(feed, LocalDate.of(2026, 12, 5))

        assertEquals(1, strikes.size)
        val strike = strikes.single()
        assertEquals(LocalDate.of(2026, 12, 10), strike.startDate)
        assertEquals(LocalDate.of(2026, 12, 11), strike.endDate)
        assertEquals("Intera giornata", strike.mode)
        assertEquals("Lombardia", strike.scope)
        assertEquals("Macchinisti", strike.staff)
        assertEquals("USB", strike.unions)
    }
}
