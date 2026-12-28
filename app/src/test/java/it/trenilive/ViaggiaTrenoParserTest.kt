package it.trenilive

import it.trenilive.api.operatorFor
import it.trenilive.api.parseBoard
import it.trenilive.api.parseItaloStations
import it.trenilive.api.parseItaloTrain
import it.trenilive.api.parseNews
import it.trenilive.api.parseStationLocation
import it.trenilive.api.parseStations
import it.trenilive.api.parseTrainAutocomplete
import it.trenilive.api.parseTrainSearch
import it.trenilive.api.parseTrainStatus
import it.trenilive.domain.GeoPoint
import it.trenilive.domain.stopStates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ViaggiaTrenoParserTest {

    @Test
    fun parsesStationAutocompleteLines() {
        val stations = parseStations("MILANO CENTRALE|S01700\nMILANO LAMBRATE|S01645\n\nnoise\n")
        assertEquals(listOf("S01700", "S01645"), stations.map { it.code })
        assertEquals("MILANO CENTRALE", stations.first().name)
    }

    @Test
    fun parsesTrainSearchObjectFromJson() {
        val results = parseTrainSearch(
            """{"numeroTreno":25526,"codLocOrig":"S01700","descLocOrig":"MILANO CENTRALE",
               "dataPartenza":"2026-12-03","millisDataPartenza":"1796252400000","corsa":"x"}""",
        )
        val r = results.single()
        assertEquals("25526", r.number)
        assertEquals("MILANO CENTRALE", r.origin)
        assertEquals("S01700", r.originCode)
        assertEquals("03/12/26", r.date)
        assertEquals(1796252400000L, r.departureDateMillis)
    }

    @Test
    fun parsesTrainSearchArrayAndBlankBody() {
        val array = """[{"numeroTreno":1,"codLocOrig":"S01700","millisDataPartenza":"1"},
            {"numeroTreno":1,"codLocOrig":"S01645","millisDataPartenza":"2"}]"""
        assertEquals(2, parseTrainSearch(array).size)
        assertTrue(parseTrainSearch("").isEmpty())
        assertTrue(parseTrainSearch("   ").isEmpty())
    }

    @Test
    fun parsesNewsNewestFirstDropsOldAndBlankAndDecodesText() {
        val now = LocalDate.of(2026, 8, 10).atStartOfDay(ZoneId.of("Europe/Rome")).toInstant().toEpochMilli()
        val news = parseNews(
            """<ul id="accordionGenericInfomob">
              <li><a href="#" class="headingNewsAccordion">VECCHIA</a><div class="textComponent">
                <h4>01.01.2020</h4><div class="info-text"><p>x</p></div></div></li>
              <li><a href="#" id="x" class="headingNewsAccordion inEvidenza">SCIOPERO</a>
                <div class="textComponent"><h4>09.08.2026</h4>
                <div class="info-text  inEvidenza"><p><b>Treni &amp; bus &#39;fermi&#39;</b></p>
                <p>Dettagli: <a href="https://example.org/news?a=1&amp;b=2">sito</a> e <a href="https://example.org/news?a=1&amp;b=2">sito</a></p></div></div></li>              <li><a href="#" class="headingNewsAccordion">  </a><div class="textComponent">
                <h4>08.08.2026</h4><div class="info-text"><p>y</p></div></div></li>
            </ul>""",
            now,
        )
        assertEquals(listOf("SCIOPERO"), news.map { it.title })
        assertEquals("Treni & bus 'fermi' Dettagli: sito e sito", news.single().text)
        assertEquals(listOf("https://example.org/news?a=1&b=2"), news.single().links.map { it.url })
        assertEquals(LocalDate.of(2026, 8, 9).atStartOfDay(ZoneId.of("Europe/Rome")).toInstant().toEpochMilli(), news.single().dateMillis)
        assertTrue(parseNews("", now).isEmpty())
    }

    @Test
    fun boardKeepsNullDelayAndTrimsCategory() {
        val board = parseBoard(
            """
            [
              {"numeroTreno":9650,"categoriaDescrizione":" REG","codiceCliente":63,
               "destinazione":"MILANO CADORNA","codOrigine":"S01700",
               "dataPartenzaTreno":1,"orarioPartenza":2,"ritardo":null,
               "binarioEffettivoPartenzaDescrizione":"3"},
              {"numeroTreno":9651,"categoriaDescrizione":" FR","codiceCliente":2,
               "destinazione":"ROMA TERMINI","codOrigine":"S01700",
               "dataPartenzaTreno":1,"orarioPartenza":2,"ritardo":12}
            ]
            """.trimIndent(),
        )
        assertEquals("REG", board[0].category)
        assertEquals("Trenord", board[0].operator)
        assertNull(board[0].delayMin)
        assertEquals("3", board[0].platform)
        assertEquals(12, board[1].delayMin)
        assertEquals("Trenitalia", board[1].operator)
    }

    @Test
    fun unknownOperatorCodeIsAltro() {
        assertEquals("Altro", operatorFor(999))
        assertEquals("Altro", operatorFor(null))
    }

    @Test
    fun trainStatusOrdersSuppressedStopsInRouteOrder() {
        val status = parseTrainStatus(
            """
            {"numeroTreno":9651,"categoriaDescrizione":" FR","codiceCliente":2,
             "origine":"A","destinazione":"C","ritardo":7,"arrivato":false,
             "fermate":[
               {"stazione":"A","id":"S1","progressivo":0,"programmata":1,"effettiva":1,"ritardo":0,"tipoFermata":"P"},
               {"stazione":"C","id":"S3","progressivo":2,"programmata":3,"ritardo":7,"tipoFermata":"A"}
             ],
             "fermateSoppresse":[
               {"stazione":"B","id":"S2","progressivo":1,"programmata":2,"tipoFermata":"F"}
             ]}
            """.trimIndent(),
        )
        assertEquals(listOf("A", "B", "C"), status.stops.map { it.station })
        assertTrue(status.stops[1].suppressed)
        assertEquals(7, status.delayMin)
        assertEquals("FR", status.category)
    }

    @Test
    fun trainStatusReadsNotDepartedAndFullName() {
        val notYet = parseTrainStatus("""{"numeroTreno":9281,"categoria":"EC","compNumeroTreno":"EC FR 9281","nonPartito":true,"arrivato":false,"fermate":[]}""")
        val running = parseTrainStatus("""{"numeroTreno":9281,"categoria":"EC","compNumeroTreno":"EC FR 9281","nonPartito":false,"arrivato":false,"fermate":[]}""")
        assertTrue(notYet.notDeparted)
        assertTrue(!running.notDeparted)
        assertEquals("EC FR 9281", notYet.fullName)
    }

    @Test
    fun trainAutocompleteListsEveryRunOfTheNumber() {
        val runs = parseTrainAutocomplete(
            "2014 - LAVENO MOMBELLO LAGO - 04/12/26|2014-S01747-1796338800000\n" +
                "2014 - MILANO CENTRALE - 04/12/26|2014-S01700-1796338800000\n",
        )
        assertEquals(2, runs.size)
        assertEquals("MILANO CENTRALE", runs[1].origin)
        assertEquals("S01700", runs[1].originCode)
        assertEquals(1796338800000L, runs[1].departureDateMillis)
    }

    @Test
    fun stopFallsBackToTheTheoreticalTimesOfTheAndamentoJson() {
        val status = parseTrainStatus(
            """{"numeroTreno":2014,"fermate":[{"stazione":"LAVENO MOMBELLO LAGO","id":"S01747","arrivo_teorico":null,"partenza_teorica":1796338800000}]}""",
        )
        assertNull(status.stops.first().arrivalScheduledMillis)
        assertEquals(1796338800000L, status.stops.first().departureScheduledMillis)
    }

    @Test
    fun trainStatusFlagsCancelledRunsFromSubtitle() {
        val cancelled = parseTrainStatus("""{"numeroTreno":1955,"subTitle":"Treno cancellato","fermate":[]}""")
        val diverted = parseTrainStatus("""{"numeroTreno":1955,"subTitle":"Percorso deviato con fermate straordinarie","fermate":[]}""")
        assertTrue(cancelled.cancelled)
        assertTrue(!diverted.cancelled)
    }

    @Test
    fun partialCancellationIsNotAWholeTrainCancel() {
        val partial = parseTrainStatus(
            """{"numeroTreno":22953,"subTitle":"Treno cancellato da BREIL SUR ROYA a VENTIMIGLIA. Arriva a BREIL SUR ROYA","fermate":[]}""",
        )
        assertTrue(!partial.cancelled)
        assertEquals("Treno cancellato da BREIL SUR ROYA a VENTIMIGLIA. Arriva a BREIL SUR ROYA", partial.partialCancellation)
    }

    @Test
    fun partialCancellationMarksStopsAfterTheCutAsSuppressed() {
        val status = parseTrainStatus(
            """
            {"numeroTreno":22953,"subTitle":"Treno cancellato da BREIL SUR ROYA a VENTIMIGLIA. Arriva a BREIL SUR ROYA",
             "fermate":[
               {"stazione":"CUNEO","id":"S1","progressivo":0,"programmata":1,"tipoFermata":"P"},
               {"stazione":"BREIL SUR ROYA","id":"S2","progressivo":1,"programmata":2,"tipoFermata":"F"},
               {"stazione":"OLIVETTA SAN MICHELE","id":"S3","progressivo":2,"programmata":3,"tipoFermata":"F"},
               {"stazione":"VENTIMIGLIA","id":"S4","progressivo":3,"programmata":4,"tipoFermata":"A"}
             ],"fermateSoppresse":[]}
            """.trimIndent(),
        )
        assertEquals(listOf(false, false, true, true), status.stops.map { it.suppressed })
        assertEquals(1..3, status.cancelledSection)
    }

    @Test
    fun cancelledSectionAfterEarlyArrivalIsNotMarkedPassed() {
        val status = parseTrainStatus(
            """
            {"numeroTreno":26406,"arrivato":true,"stazioneUltimoRilevamento":"CARMAGNOLA","provvedimento":2,
             "subTitle":"Treno cancellato da CARMAGNOLA a ALBA. Arriva a CARMAGNOLA",
             "fermate":[
               {"stazione":"CIRIE'","progressivo":1,"effettiva":1},
               {"stazione":"CARMAGNOLA","progressivo":2,"effettiva":2},
               {"stazione":"BRA","progressivo":3},
               {"stazione":"ALBA","progressivo":4}
             ]}
            """.trimIndent(),
        )
        val states = status.stopStates()
        assertEquals(1..3, status.cancelledSection)
        assertEquals(listOf(true, true, false, false), states.map { it.passed })
        assertEquals(listOf(false, false, true, true), states.map { it.cancelled })
    }

    @Test
    fun stopKeepsScheduledAndActualPlatforms() {
        val status = parseTrainStatus(
            """
            {"numeroTreno":1,"codiceCliente":2,"fermate":[
              {"stazione":"MILANO CENTRALE","id":"S01700","progressivo":0,"programmata":1,"effettiva":1,
               "tipoFermata":"P","binarioProgrammatoPartenzaDescrizione":"1",
               "binarioEffettivoPartenzaDescrizione":"2"}
            ]}
            """.trimIndent(),
        )
        val stop = status.stops.single()
        assertEquals("1", stop.platformScheduled)
        assertEquals("2", stop.platformActual)
    }

    @Test
    fun stopKeepsArrivalAndDepartureTimesSeparately() {
        val status = parseTrainStatus(
            """
            {"numeroTreno":1,"codiceCliente":2,"fermate":[
              {"stazione":"ROMA TIBURTINA","id":"S1","progressivo":0,"programmata":1,"effettiva":2,
               "tipoFermata":"P","orarioArrivo":10,"arrivoReale":11,"orarioPartenza":20,"partenzaReale":21}
            ]}
            """.trimIndent(),
        )
        val stop = status.stops.single()
        assertEquals(10L, stop.arrivalScheduledMillis)
        assertEquals(11L, stop.arrivalActualMillis)
        assertEquals(20L, stop.departureScheduledMillis)
        assertEquals(21L, stop.departureActualMillis)
    }

    @Test
    fun parsesArrivalsUsingOriginAndArrivalFields() {
        val board = parseBoard(
            """[{"numeroTreno":"5100","categoriaDescrizione":"REG","origine":"MILANO CENTRALE",
                "codOrigine":"S01700","dataPartenzaTreno":1796252400000,"orarioArrivo":1796256000000,
                "ritardo":3,"binarioEffettivoArrivoDescrizione":"4","codiceCliente":63}]""",
            arrival = true,
        ).single()
        assertTrue(board.arrival)
        assertEquals("MILANO CENTRALE", board.counterpart)
        assertEquals(1796256000000L, board.scheduledMillis)
        assertEquals("4", board.platform)
    }

    @Test
    fun marksDepartedBoardEntriesAsDone() {
        val board = parseBoard(
            """[{"numeroTreno":"3240","nonPartito":false,"orarioPartenza":1796252400000,"codiceCliente":1},
                {"numeroTreno":"3235","nonPartito":true,"orarioPartenza":1796256000000,"codiceCliente":1}]""",
        )
        assertTrue(board[0].done)
        assertEquals(false, board[1].done)
    }

    @Test
    fun marksCancelledBoardEntriesFromProvvedimento() {
        val board = parseBoard(
            """[{"numeroTreno":"2123","categoriaDescrizione":"REG","provvedimento":1,"codiceCliente":63},
                {"numeroTreno":"2124","categoriaDescrizione":"REG","provvedimento":0,"codiceCliente":63}]""",
        )
        assertTrue(board[0].cancelled)
        assertEquals(false, board[1].cancelled)
    }

    @Test
    fun parsesItaloTrainStopsAndDelay() {
        val status = parseItaloTrain(
            """{"IsEmpty":false,"TrainSchedule":{"TrainNumber":9959,
                "DepartureStationDescription":"Torino Porta Nuova","ArrivalStationDescription":"Napoli Centrale",
                "StazionePartenza":{"LocationCode":"TO","LocationDescription":"Torino Porta Nuova","StationNumber":1,
                    "EstimatedDepartureTime":"10:00","ActualDepartureTime":"10:04"},
                "StazioniFerme":[{"LocationCode":"MI","LocationDescription":"Milano Centrale","StationNumber":2,
                    "EstimatedArrivalTime":"11:30","ActualArrivalTime":"11:34","ActualArrivalPlatform":"5"}],
                "StazioniNonFerme":[],
                "Distruption":{"DelayAmount":4}}}""",
            day = java.util.Date(0),
        )!!
        assertEquals("Italo", status.operator)
        assertEquals(4, status.delayMin)
        assertEquals("TORINO PORTA NUOVA", status.origin)
        assertTrue(status.arrived)
        assertEquals(listOf("ITALO:TO", "ITALO:MI"), status.stops.map { it.code })
        assertEquals(4, status.stops.last().delayMin)
    }

    @Test
    fun italoUnknownTrainReturnsNull() {
        assertNull(parseItaloTrain("""{"IsEmpty":true}"""))
    }

    @Test
    fun parsesItaloStationsKeepingOnlyItaloStops() {
        val stations = parseItaloStations(
            """{"stations":[
                {"stationCode":"A","name":"Roma Termini","isItaloStation":true,"isItabusStation":false,"isMAC":false},
                {"stationCode":"B","name":"Bus Stop","isItaloStation":true,"isItabusStation":true,"isMAC":false},
                {"stationCode":"C","name":"Other","isItaloStation":false,"isItabusStation":false,"isMAC":false}]}""",
        )
        assertEquals(listOf("A"), stations.map { it.code })
    }

    @Test
    fun parsesItaloStationCoordinatesAsStrings() {
        val station = parseItaloStations(
            """{"stations":[{"stationCode":"A","name":"Roma Termini","isItaloStation":true,
                "latitude":"41.9006","longitude":"12.5019"}]}""",
        ).single()
        assertEquals(GeoPoint(41.9006, 12.5019), station.location)
    }

    @Test
    fun parsesViaggiaTrenoStationLocation() {
        assertEquals(
            GeoPoint(44.550231, 7.717971),
            parseStationLocation("""{"codiceStazione":"S00606","lat":44.550231,"lon":7.717971}"""),
        )
        assertNull(parseStationLocation("""{"codiceStazione":"S00606","lat":null,"lon":null}"""))
    }
}
