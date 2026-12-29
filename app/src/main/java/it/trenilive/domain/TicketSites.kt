package it.trenilive.domain

/** Public booking websites of the operators, opened in the browser. */
object TicketSites {
    const val TRENITALIA = "https://www.trenitalia.com/it.html"
    const val ITALO = "https://www.italotreno.com/it"
    const val TRENORD = "https://www.trenord.it/"
    const val ARENAWAYS = "https://arenaways.it/"

    /** Trenitalia is the default because ViaggiaTreno covers its trains and most regional ones. */
    fun forOperator(operator: String): String = when {
        operator.contains("italo", ignoreCase = true) -> ITALO
        operator.contains("trenord", ignoreCase = true) -> TRENORD
        operator.contains("arenaways", ignoreCase = true) -> ARENAWAYS
        else -> TRENITALIA
    }
}
