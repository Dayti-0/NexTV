package tv.nextv.core.mma

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.nextv.core.catalog.LiveVariants

/** Chaînes DAZN françaises proposées pour une soirée, avec les écritures de plusieurs playlists. */
class BroadcasterChannelsTest {

    private data class Channel(val name: String, val group: String? = null, val french: Boolean = false)

    private val event = MmaExtraEvents.at(0).single { it.id == "extra-paul-doumbe" }

    private fun find(vararg channels: Channel, event: MmaEvent = this.event) =
        BroadcasterChannels.find(channels.toList(), event, { it.name }, { it.group }, { it.french })

    private fun order(vararg channels: Channel): List<String> = find(*channels).channels.map { it.name }

    @Test
    fun theBroadcasterIsItsNameAlone() {
        assertEquals("DAZN", event.broadcasterName)
        assertEquals(null, event.copy(broadcaster = null).broadcasterName)
        assertEquals(emptyList<Channel>(), find(Channel("|FR| DAZN 1"), event = event.copy(broadcaster = null)).channels)
    }

    @Test
    fun ppvChannelsComeFirstAndForeignOnesAreLeftOut() {
        // Noms de la playlist King (24/12/2026).
        val france = "LIGUE 1+ FRANCE | DAZN| MAGNUS TV | FANSEAT FRANCE"
        val league = "FR LALIGA | SERIE A (DAZN | DISNEY+)"
        val names = order(
            Channel("|LIGUE 1| DAZN LE MAG DIMANCHE SOIR HD (PAS DE MATCH)", france, true),
            Channel("|FR| LIGUE 1+ LA CHAINE FHD", france, true),
            Channel("|FR| DAZN PPV 1 FHD", france, true),
            Channel("|FR| DAZN PPV 10 FHD", france, true),
            Channel("|FR| DAZN PPV 2 FHD", france, true),
            Channel("|FR| DAZN LALIGA 1 FHD (LIVE MATCH ONLY)", league, true),
            Channel("|FR| DAZN 1 SERIE A FHD (LIVE MATCH ONLY)", league, true),
            Channel("|FR| DAZN LALIGA 2 FHD (LIVE MATCH ONLY)", league, true),
            Channel("|FR| DAZN RINGSIDE HD", "PLUTO TV (FRANCE)", true),
            Channel("|BE| DAZN PROLEAGUE EVENT 5 FHD (LIVE EVENT ONLY)", "DAZN BELGIQUE ( UNIQUEMENT LIVE )"),
            Channel("|DE| DAZN 1 FHD", "ALLEMANDES (Deutsch)"),
            Channel("|ES| DAZN 3 FHD (LIVE EVENT ONLY)", "ESPAGNOLES (España)"),
            Channel("|UK| DAZN 1 FHD (LIVE ONLY)", "UK PREMIER LEAGUE+ | DAZN | PREMIERSHIP | OTHERS|"),
            Channel("|IT| Dazn 1 HD ( JUVENTUS)", "DAZN ITALIA SERIE A / SERIE B ( SOLO DIRETTO )"),
        )
        assertEquals(
            listOf(
                "|FR| DAZN PPV 1 FHD", "|FR| DAZN PPV 2 FHD", "|FR| DAZN PPV 10 FHD",
                "|FR| DAZN LALIGA 1 FHD (LIVE MATCH ONLY)", "|FR| DAZN 1 SERIE A FHD (LIVE MATCH ONLY)", "|FR| DAZN LALIGA 2 FHD (LIVE MATCH ONLY)",
                "|LIGUE 1| DAZN LE MAG DIMANCHE SOIR HD (PAS DE MATCH)", "|FR| DAZN RINGSIDE HD",
            ),
            names,
        )
    }

    @Test
    fun aChannelWithoutAnyCountryIsKept() {
        // « DAZN EVENT 1 » sur une autre playlist de l'utilisateur : ni « FR » dans le nom, ni pays dans la catégorie.
        assertEquals(
            listOf("DAZN EVENT 1", "DAZN EVENT 2 HD", "FR: DAZN 1 HD", "DAZN 2"),
            order(
                Channel("DAZN 2", "SPORTS"),
                Channel("FR: DAZN 1 HD", "SPORTS", true),
                Channel("DAZN EVENT 2 HD", "SPORTS EVENTS"),
                Channel("DAZN EVENT 1", "SPORTS EVENTS"),
                Channel("DAZN EVENT 3", "DAZN SPAIN ( LIVE ONLY )"),
                Channel("DAZN DE 4", "SPORTS EVENTS"),
                Channel("DAZN 5 (UK)", "SPORTS EVENTS"),
            ),
        )
    }

    @Test
    fun gluedNumbersOfIronAreRead() {
        // Noms de la playlist Iron (liste du 24/12/2026), tels qu'elle les écrit et tels que l'appli les garde (readableName).
        for (readable in listOf(false, true)) {
            fun written(name: String) = if (readable) LiveVariants.readableName(name) else name
            val events = (1..8).map { Channel(written("FR:DAZN.Events$it.HD"), "SPORTS LIVE FR", true) }
            val ordinary = (1..9).map { Channel(written("FR:DAZN$it.HD"), "DAZN DISNEY+", true) }
            val others = listOf(
                Channel(written("FR:La.Liga.Fr.HD"), "DAZN DISNEY+", true), Channel(written("FR:Disny+1.HD"), "DAZN DISNEY+", true),
                Channel(written("ES:DAZN.1"), "SPAIN"), Channel(written("ES:DAZN.F1"), "SPAIN"), Channel(written("ES:Dazn.LaLiga"), "SPAIN"),
                Channel(written("IT:DAZN.ZONA"), "ITALY"), Channel(written("DE:DAZN2"), "GERMANY"),
            )
            assertEquals((events + ordinary).map { it.name }, order(*(others + ordinary.reversed() + events.reversed()).toTypedArray()))
        }
    }

    @Test
    fun aCategoryOfTheBroadcasterIsEnoughForItsEventChannels() {
        assertEquals(
            listOf("EVENT 1 HD", "PPV 2"),
            order(Channel("PPV 2", "FR DAZN"), Channel("EVENT 1 HD", "DAZN PPV FRANCE"), Channel("LIGUE1+ 2", "FR DAZN"), Channel("EVENT 4", "FR SPORTS"), Channel("EVENT 5", "DAZN UK")),
        )
        // Catégorie mêlée : seules les chaînes au nom du diffuseur.
        assertEquals(listOf("DAZN 1"), order(Channel("EVENT 1", "FR DAZN DISNEY+"), Channel("DAZN 1", "FR DAZN DISNEY+")))
    }

    @Test
    fun aChannelNamingTheFightWinsOverAllOthers() {
        // Atlas : le programme du moment écrit dans le nom, dans une catégorie « DAZN FRANCE ».
        val group = "DAZN FRANCE"
        assertEquals(
            listOf("DAZN FR 07| Jake Paul vs. Cédric Doumbè | Boxing (2026-12-24 20:00:00)", "DAZN PPV 1 FHD", "DAZN FR 03| No Event"),
            order(
                Channel("DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-07 18:30:00)", group),
                Channel("DAZN FR 03| No Event", group),
                Channel("DAZN PPV 1 FHD", group),
                Channel("DAZN FR 07| Jake Paul vs. Cédric Doumbè | Boxing (2026-12-24 20:00:00)", group),
            ),
        )
    }

    /**
     * Noms de la playlist Atlas le soir du combat (24/12/2026) : « DAZN FR 01 », ses préliminaires de l'après-midi, était ouverte
     * à la place de « DAZN FR 10 » et montrait « Cette chaîne est momentanément indisponible ».
     */
    @Test
    fun theMainCardComesBeforeThePreliminaries() {
        val channels = arrayOf(
            Channel("DAZN FR 01|  Cedric Doumbè vs. Jake Paul : combats préliminaires | Paul vs. Doumbe (2026-12-24 14:00:00)", "DAZN FRANCE", true),
            Channel("DAZN FR 02|  US Comoé vs. RC Kadiogo | Ligue 1 - Burkina Faso (2026-12-24 16:30:00)", "DAZN FRANCE", true),
            Channel("DAZN FR 10|  Cedric Doumbè vs. Jake Paul | Paul vs. Doumbe (2026-12-24 20:00:00)", "DAZN FRANCE", true),
            Channel("DAZN FR 13|  Texans @ Eagles | NFL Game Pass (2026-12-25 02:15:00)", "DAZN FRANCE", true),
            Channel("DAZN | LIGUE1+ 3", "DAZN FRANCE", true),
            Channel("DAZN FR+ 2", "DAZN FRANCE", true),
            Channel("DAZN EVENT 2", "SPORT FR", true),
            Channel("DAZN EVENT 1", "SPORT FR", true),
            Channel("PRIME FR 02|  Jake Paul vs. Cédric Doumbé: Prelims (2026-12-24 12:58:00)", "PRIME SPORTS FRANCE", true),
            Channel("LIVE EVENT 01 - 7:30am Paul v Doumbe", "PPV", true),
            Channel("LIVE EVENT 02 - NO EVENT", "PPV", true),
            Channel("DAZN ES 02|  Jake Paul vs. Doumbe | Most Valuable Promotions (2026-12-24 19:00:00)", "SPAIN"),
            Channel("DAZN BE 100|  Jake Paul vs. Doumbe: Pesée | Paul vs. Doumbe (fr) (2026-12-23 14:00:00)", "BELGIUM"),
            Channel("DAZN FR 40|  Jake Paul vs. Doumbe: Conférence de Presse | Paul vs. Doumbe (2026-12-22 14:00:00)", "DAZN FRANCE", true),
            Channel("DAZN FR 41|  Cedric Doumbè vs. Jake Paul (Rediffusion) | Paul vs. Doumbe (2026-12-25 10:00:00)", "DAZN FRANCE", true),
        )
        val found = find(*channels)
        assertEquals(
            listOf("DAZN FR 10", "DAZN FR 01", "PRIME FR 02", "LIVE EVENT 01 - 7:30am Paul v Doumbe", "DAZN EVENT 1", "DAZN EVENT 2", "DAZN FR+ 2"),
            found.channels.map { it.name.substringBefore('|') },
        )
        assertTrue(found.announced)
        // Le lecteur n'essaie tout seul que celles qui annoncent le combat, jamais un match du championnat du Burkina Faso.
        assertEquals(4, found.searched.size)
        assertEquals(found.channels.take(4), found.searched)
        // Seuls les préliminaires sont annoncés : la chaîne du combat n'est pas connue, les événements sont essayés aussi.
        val unknown = find(*channels.filterNot { it.name.startsWith("DAZN FR 10") }.toTypedArray())
        assertFalse(unknown.announced)
        assertEquals("DAZN FR 01", unknown.channels.first().name.substringBefore('|'))
        assertTrue(unknown.searched.any { it.name == "DAZN EVENT 1" })
        assertFalse(unknown.searched.any { "LIGUE1" in it.name })
    }

    @Test
    fun theFightCanBeAnnouncedOutsideTheBroadcaster() {
        assertEquals(
            listOf("FR| PPV 3 : PAUL - DOUMBÉ", "|FR| DAZN PPV 1 FHD"),
            order(
                Channel("|FR| DAZN PPV 1 FHD", "SPORTS", true),
                Channel("FR| PPV 3 : PAUL - DOUMBÉ", "FR EVENTS", true),
                Channel("US| PPV 1 : JAKE PAUL VS CEDRIC DOUMBE", "US PPV"),
                Channel("FR| JAKE PAUL DOCUMENTAIRE", "FR EVENTS", true),
            ),
        )
        assertTrue(BroadcasterChannels.announces(event, "DAZN FR 07| Jake Paul vs. Cédric Doumbè | Boxing (2026-12-24 20:00:00)"))
        assertTrue(BroadcasterChannels.announces(event, "FR| COMBAT DOUMBE"))
        assertFalse(BroadcasterChannels.announces(event, "|FR| DAZN PPV 1 FHD"))
        assertFalse(BroadcasterChannels.announces(event, "DAZN FR 09| Jake Paul vs. Tommy Fury"))
        assertFalse(BroadcasterChannels.announces(event, "FR| RIO DE JANEIRO SAO PAULO"))
    }
}
