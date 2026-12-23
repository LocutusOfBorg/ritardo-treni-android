package it.trenilive

import it.trenilive.api.parseRailStrikeCalendar
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MitStrikesApiTest {
    private val today = LocalDate.of(2026, 12, 23)

    @Test
    fun parsesUpcomingRailStrikesAndPagination() {
        val html = """
            <table class="table"><tbody>
              <tr data-inizio="10/01/2027" data-fine="11/01/2027"
                  data-settore="Ferroviario" data-stato="In Programma"
                  data-sindacato="FIT-CISL &amp; ORSA" data-categoria="PERSONALE RFI"
                  data-modalita="24 ORE: DALLE 9.00" data-regione=" Lombardia " data-provincia="Milano">
                  <td>10/01/2027</td>
              </tr>
              <tr data-inizio="11/01/2027" data-fine="11/01/2027"
                  data-settore="Aereo" data-stato="In Programma"><td>Aereo</td></tr>
              <tr data-inizio="01/12/2026" data-fine="02/12/2026"
                  data-settore="Ferroviario" data-stato="In Programma"><td>Scaduto</td></tr>
              <tr data-inizio="10/01/2027" data-fine="10/01/2027"
                  data-settore="Ferroviario" data-stato="Revocato"><td>Revocato</td></tr>
            </tbody></table>
            <a href="?page=2" rel="next">Next</a>
        """.trimIndent()

        val page = parseRailStrikeCalendar(html, today)

        assertTrue(page.hasNextPage)
        val strike = page.notices.single()
        assertEquals(LocalDate.of(2027, 1, 10), strike.startDate)
        assertEquals(LocalDate.of(2027, 1, 11), strike.endDate)
        assertEquals("24 ORE: DALLE 9.00", strike.mode)
        assertEquals("Lombardia - Milano", strike.scope)
        assertEquals("PERSONALE RFI", strike.staff)
        assertEquals("FIT-CISL & ORSA", strike.unions)
    }

    @Test
    fun emptyCalendarIsRecognized() {
        val html = """<table class="table"><tbody><tr><td colspan="9">Nessuno sciopero trovato.</td></tr></tbody></table>"""
        val page = parseRailStrikeCalendar(html, today)

        assertTrue(page.notices.isEmpty())
        assertFalse(page.hasNextPage)
    }

    @Test
    fun changedOrInvalidCalendarFailsInsteadOfReportingNoStrikes() {
        assertThrows(IllegalStateException::class.java) {
            parseRailStrikeCalendar("<html>Unavailable</html>", today)
        }
        assertThrows(IllegalStateException::class.java) {
            parseRailStrikeCalendar(
                """<table class="table"><tbody><tr data-settore="Ferroviario" data-stato="In Programma" data-inizio="bad" data-fine="11/01/2027"></tr></tbody></table>""",
                today,
            )
        }
    }
}
