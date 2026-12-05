package it.trenilive

import it.trenilive.domain.TicketSites
import org.junit.Assert.assertEquals
import org.junit.Test

class TicketSitesTest {
    @Test
    fun picksTheOperatorSite() {
        assertEquals(TicketSites.ITALO, TicketSites.forOperator("Italo"))
        assertEquals(TicketSites.TRENORD, TicketSites.forOperator("Trenord"))
        assertEquals(TicketSites.TRENITALIA, TicketSites.forOperator("Trenitalia"))
    }

    @Test
    fun fallsBackToTrenitaliaForUnknownOperators() {
        assertEquals(TicketSites.TRENITALIA, TicketSites.forOperator(""))
    }
}
