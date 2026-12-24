package tv.nextv.core.catalog

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.nextv.core.catalog.ChannelLineup.Section
import tv.nextv.core.io.CompositeContentOpener
import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.source.FakeDocumentOpener
import tv.nextv.core.source.M3uPlaylistLoader

class ChannelLineupTest {

    private fun key(name: String) = LiveVariants.key(QualityParser.parse(name).variantKey)

    @Test
    fun `spellings of one name from one quality to another are one key`() {
        assertEquals(key("|FR| TELETOON +1 SD"), key("|FR| TELETOON+ 1 HD"))
        assertEquals(key("|FR| DISNEY CHANNEL+1 HD"), key("|FR| DISNEY CHANNEL +1 FHD"))
        assertEquals(key("|FR| CHASSE & PÊCHE SD"), key("|FR| CHASSE ET PECHE HD"))
        assertEquals(key("|FR| SEASON SD"), key("|FR| SEASONS HD"))
        assertEquals(key("|FR| DISCOVERY INVESTIGATIONS SD"), key("|FR| DISCOVERY INVESTIGATION HD"))
        assertEquals(key("|FR| PLANETE + SD"), key("|FR| PLANETE+ FHD"))
        assertEquals(key("CANAL PLUS"), key("CANAL+"))
        assertEquals(key("|FR| CANAL+ CINEMA.(S) HD"), key("|FR| CANAL+ CINEMAS FHD"))
        assertEquals(key("LIGUE 1+ MATCH 05"), key("LIGUE 1+ MATCH 5"))
        assertEquals(key("|FR| E! ENTERTAINMENT SD"), key("|FR| E! HD"))
        assertEquals(key("|FR| STANGRAY CLASSICA HD"), key("|FR| STINGRAY CLASSICA HD"))
        // Clés déjà enregistrées (favoris) inchangées.
        assertEquals("fr canal+", key("|FR| CANAL+ FHD"))
        assertEquals("fr tf1", key("|FR| TF1 FHD"))
        assertEquals("fr paris premiere", key("|FR| PARIS PREMIERE FHD"))
        assertEquals("fr france 3 paris ile de france", key("|FR| FRANCE 3 PARIS IDF HD"))
        // Chaînes différentes.
        assertNotEquals(key("|FR| DISNEY+ 1 (LIVE ONLY) FHD"), key("|FR| DISNEY CHANNEL +1 FHD"))
        assertNotEquals(key("|FR| FRANCE 2 FHD"), key("|FR| FRANCE 24 FHD"))
        assertNotEquals(key("|FR| BEIN SPORTS 1 FHD"), key("|FR| BEIN SPORTS 2 FHD"))
        assertNotEquals(key("|FR| TELETOON+ FHD"), key("|FR| TELETOON +1 FHD"))
    }

    @Test
    fun `separators of the playlist are recognised`() {
        listOf(
            "▀▄ FR ▀▄▀▄  REGIONALES ▄▀▄▀▄▀", "▀▄ FR ▀▄▀▄  CANAL+ ▄▀▄▀▄", "------▼|FR|-SPORTS-|FR|▼------",
            "▼|FR|BASKET LIGUE NATIONAL LIVE UNIQUEMENT|FR|▼", "|AR| ▀▄▀▄▀ [ BAHREIN ] ▀▄▀▄▀", "##### FRANCE #####", "★★★ SPORT ★★★",
        ).forEach { assertTrue(it, ChannelLineup.isSeparator(it)) }
        listOf(
            "|FR| TF1 HD", "|FR| CANAL+ CINEMA.(S) FHD+ (Resolution Exclusive)", "|FR| TURBO 24/24 SD", "|FR| E! HD", "|FR| A+ FHD",
            "|LIGUE 1+| MATCH 1 FHD+ (MULTI AUDIO StadiumFX)", "|FR| GLORY FIGHT FIGHT FIGHT !!! (PPV KICKBOXING PREMIUM)",
        ).forEach { assertFalse(it, ChannelLineup.isSeparator(it)) }
    }

    @Test
    fun `sections of channels by their name`() {
        assertEquals(ChannelLineup.Placement(Section.TNT, 30), ChannelLineup.placementOf("|FR| FRANCE 3 FHD"))
        assertEquals(ChannelLineup.Placement(Section.TNT, 31), ChannelLineup.placementOf("|FR| FRANCE 3 ALPES HD"))
        assertEquals(ChannelLineup.Placement(Section.TNT, 210), ChannelLineup.placementOf("|FR| LA CHAINE L'EQUIPE FHD"))
        assertEquals(ChannelLineup.Placement(Section.TNT, 250), ChannelLineup.placementOf("|FR| RMC LIFE FHD"))
        assertEquals(Section.CANAL, ChannelLineup.placementOf("|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL").section)
        assertEquals(Section.CINEMA, ChannelLineup.placementOf("|FR| CINE FRISSON FHD (DOUBLE AUDIO)").section)
        assertEquals(Section.SERIES, ChannelLineup.placementOf("|FR| ZONE INTERDITE 24/24 HD").section)
        assertEquals(Section.SPORT, ChannelLineup.placementOf("|FR| EQUIDIA LIVE FHD").section)
        assertEquals(Section.MUSIQUE, ChannelLineup.placementOf("|FR| MEZZO LIVE HD").section)
        assertEquals(Section.INFO, ChannelLineup.placementOf("|FR| EURONEWS").section)
        assertEquals(Section.REGIONAL, ChannelLineup.placementOf("|FR| BFM MARSEILLE FHD").section)
        assertEquals(Section.OUTREMER, ChannelLineup.placementOf("|FR| CANAL+ CARAIBES HD").section)
        listOf("|FR| CANAL+ LIVE 1 FHD", "|FR| DAZN PPV 3 FHD", "|FR| FANSEAT 1 (LIVE UNIQUEMENT) FHD", "|FR| F1TV ONBOARD 4 Lewis HAMILTON HD")
            .forEach { assertEquals(it, Section.EVENTS, ChannelLineup.placementOf(it).section) }
        // Autres pays : pas de rubrique, l'ordre de la playlist.
        listOf("|BE| LA UNE HD", "|PL| CANAL+ SPORT FHD", "|INT| NHK WORLD JAPAN FHD", "|C+AF| CANAL+ CINEMA")
            .forEach { assertEquals(it, Section.OTHER, ChannelLineup.placementOf(it).section) }
    }

    /** Réglage « Chaînes françaises seulement » : les chaînes des autres pays, même rangées dans une catégorie « FR ». */
    @Test
    fun foreignChannelsAreNotFrench() {
        val channels = load(
            "FR TV HD (France)" to "|FR| TF1 HD",
            "FR TV FULL HD|4K (France)" to "|INT| NHK WORLD JAPAN FHD",
            "PLUTO TV (FRANCE)" to "|FR| PLUTO TV FILMS",
            "Sport" to "beIN Sports 1",
            "BELGES (FR-SPORTS-FLAMAND)" to "|BE| LA UNE HD",
            "SUISSES (SWITZERLAND)" to "|CH| RTS Un HD",
            "SUISSES (SWITZERLAND)" to "|FR| MYSPORTS 1 HD",
            "ARABES" to "|AR| MBC 1 HD",
        )
        assertEquals(
            listOf(true, false, true, true, false, false, true, false),
            channels.sortedBy { it.position }.map { it.french },
        )
    }

    /** Playlist rangée comme celle d'un fournisseur courant (vrais noms), lue par le vrai chargeur. */
    private fun load(vararg entries: Pair<String, String>): List<Channel> = load(internetRadios = false, *entries)

    private fun load(internetRadios: Boolean, vararg entries: Pair<String, String>): List<Channel> {
        val text = buildString {
            appendLine("#EXTM3U")
            entries.forEachIndexed { index, (group, name) ->
                appendLine("#EXTINF:-1 group-title=\"$group\",$name")
                appendLine("http://example.com/live/u/p/$index.ts")
            }
        }
        val opener = CompositeContentOpener(listOf(FakeDocumentOpener(mapOf("doc" to text.toByteArray()))))
        return runBlocking {
            M3uPlaylistLoader(opener, internetRadios = internetRadios)
                .load(PlaylistSource(name = "P", location = SourceLocation.LocalDocument("doc", "p.m3u")), null).channels
        }
    }

    /** Une ligne par chaîne (sa meilleure version), sans séparateurs ni éditions régionales, dans l'ordre rangé. */
    private fun lineup(channels: List<Channel>): List<String> = channels
        .filter { it.kind == ContentKind.LIVE && !LiveVariants.isSeparatorKey(it.variantKey) && FranceRegions.regionOf(it.name) == null }
        .groupBy { it.variantKey }.values
        .map { versions -> versions.minWith(compareByDescending<Channel> { StreamQuality.rankOf(it.quality) }.thenBy { it.position }) }
        .sortedBy { it.lineup }
        .map { it.title.removePrefix("FR| ").removePrefix("LIGUE 1+| ").removePrefix("BE| ") }

    /** Chaînes de [other] dans une liste réunie dont [main] est la playlist principale : ses clés, après ses places. */
    private fun joined(main: List<Channel>, other: List<Channel>): List<Channel> {
        val keys = ChannelLineup.keysIn(main, other)
        return other.map { it.copy(position = it.position + 1_000, variantKey = keys[it.variantKey] ?: it.variantKey) }
    }

    /** Deux playlists réunies : noms des lignes de chaque chaîne. */
    private fun versionsTogether(main: List<Channel>, other: List<Channel>): Collection<Set<String>> =
        (main + joined(main, other)).filter { it.kind == ContentKind.LIVE }.groupBy { it.variantKey }.values.map { list -> list.map { it.name }.toSet() }

    @Test
    fun `two playlists together show each channel once, in the order of the first`() {
        val king = load(
            "FR TV FULL HD|4K" to "|FR| TF1 FHD", "FR TV HD" to "|FR| TF1 HD", "FR TV FULL HD|4K" to "|FR| M6 FHD",
            "FR TV FULL HD|4K" to "|FR| BFM TV FHD", "FR SPORT FULL HD" to "|FR| DAZN 1 FHD", "BELGIQUE" to "|BE| LA UNE HD",
        )
        val atlas = load(
            "FRANCE HD" to "M6 HD", "FRANCE HD" to "TF1 FHD", "FRANCE HD" to "FRANCE 2 FHD", "FRANCE HD" to "BFMTV HD",
            "FRANCE FHD" to "FR | TF1 [H265]", "DAZN FRANCE" to "DAZN 1 HD", "DAZN FRANCE" to "DAZN EVENT 1",
        )
        // Aucune chaîne deux fois : les versions d'Atlas sont celles des chaînes de King.
        assertEquals(
            setOf(
                setOf("|FR| TF1 FHD", "|FR| TF1 HD", "TF1 FHD", "FR | TF1 [H265]"), setOf("|FR| M6 FHD", "M6 HD"), setOf("|FR| BFM TV FHD", "BFMTV HD"),
                setOf("|FR| DAZN 1 FHD", "DAZN 1 HD"), setOf("FRANCE 2 FHD"), setOf("DAZN EVENT 1"), setOf("|BE| LA UNE HD"),
            ),
            versionsTogether(king, atlas).toSet(),
        )
        // France 2, que King n'a pas, est à sa place habituelle ; les chaînes de King gardent leur ordre, leur nom et leur rubrique.
        val together = ChannelLineup.arrangeTogether(listOf(king, joined(king, atlas)))
        val order = (king + joined(king, atlas)).sortedBy { together.getValue(it.position).lineup }.map { it.variantKey }.distinct()
        assertEquals(listOf("fr tf1", "france 2", "fr m6"), order.filter { it in setOf("fr tf1", "france 2", "fr m6") })
        val alone = ChannelLineup.arrange(king)
        assertEquals(king.map { it.position }.sortedBy { alone.getValue(it).lineup }, king.map { it.position }.sortedBy { together.getValue(it).lineup })
        for (channel in king) {
            val place = together.getValue(channel.position)
            assertEquals(alone.getValue(channel.position), place.copy(lineup = alone.getValue(channel.position).lineup))
        }
    }

    /** Éditions régionales sans pays chez Atlas, radios de l'appli et du fournisseur : elles s'affichaient deux fois (vraies listes, 24/12/2026). */
    @Test
    fun `a regional edition and a radio are the same in both playlists`() {
        val king = load(
            internetRadios = true,
            "FR TV HD" to "|FR| TF1 HD", "FR REGIONAL" to "|FR| FRANCE 3 ALPES HD", "FR REGIONAL" to "|FR| FRANCE 3 ALSACE HD", "RADIO" to "|FR| SKYROCK FM",
        )
        val atlas = load(
            internetRadios = true,
            "FRANCE HD" to "TF1 HD", "FRANCE HD" to "M6 HD", "FRANCE 3 REGIONS" to "FRANCE 3 ALPES", "FRANCE HD" to "FRANCE INFO HD",
            "FR RADIOS" to "FR | RTL2", "FR RADIOS" to "FR | Skyrock", "FR RADIOS" to "FR | France Info",
        )
        val versions = versionsTogether(king, atlas)
        assertTrue(setOf("|FR| FRANCE 3 ALPES HD", "FRANCE 3 ALPES") in versions)
        assertTrue(setOf("|FR| FRANCE 3 ALSACE HD") in versions)
        assertTrue(setOf("|FR| SKYROCK FM", "FR | Skyrock") in versions)
        assertTrue(versions.any { "FR | RTL2" in it && "RTL2" in it })
        assertTrue(versions.any { "FR | France Info" in it && "franceinfo" in it && "FRANCE INFO HD" !in it })
    }

    @Test
    fun `a radio of one playlist is never the television channel of the other`() {
        val television = load("FR TV HD" to "|FR| RMC HD", "FR TV HD" to "|FR| TF1 HD")
        val radio = load("RADIO" to "RMC", "RADIO" to "NRJ")
        for ((main, other) in listOf(television to radio, radio to television)) {
            assertTrue(versionsTogether(main, other).none { "|FR| RMC HD" in it && "RMC" in it })
        }
    }

    @Test
    fun `channels are listed like on a television`() {
        val channels = load(
            "FR TV SD" to "|FR| TF1 SD", "FR TV HD" to "|FR| TF1 HD", "FR TV FULL HD|4K" to "|FR| TF1 FHD",
            "FR TV FULL HD|4K" to "|FR| TF1 4K HDR UHD (Résolution Exclus)", "FR TV FULL HD|4K" to "|FR| FRANCE 2 FHD",
            "FR TV FULL HD|4K" to "|FR| FRANCE 3 FHD", "FR TV FULL HD|4K" to "|FR| FRANCE 4 FHD", "FR TV FULL HD|4K" to "|FR| FRANCE 5 FHD",
            "FR TV FULL HD|4K" to "|FR| M6 FHD", "FR TV FULL HD|4K" to "|FR| T18 FHD", "FR TV FULL HD|4K" to "|FR| ARTE FHD",
            "FR TV FULL HD|4K" to "|FR| W9 FHD", "FR TV FULL HD|4K" to "|FR| STAR ACADEMY FHD", "FR TV FULL HD|4K" to "|FR| TMC FHD",
            "FR TV FULL HD|4K" to "|FR| TFX FHD", "FR TV FULL HD|4K" to "|FR| NOVO19 FHD", "FR TV HD" to "|FR| TURBO 24/24 HD",
            "FR TV FULL HD|4K" to "|FR| LCP FHD", "FR TV FULL HD|4K" to "|FR| BFM TV FHD", "FR TV HD" to "|FR| BFM BUSINESS FHD/HD",
            "FR TV FULL HD|4K" to "|FR| CNEWS FHD", "FR TV FULL HD|4K" to "|FR| LCI FHD", "FR TV FULL HD|4K" to "|FR| FRANCE INFO FHD",
            "FR TV FULL HD|4K" to "|FR| FRANCE 24 FHD", "FR TV FULL HD|4K" to "|FR| CSTAR FHD", "FR TV FULL HD|4K" to "|FR| TF1 SERIES FILMS FHD",
            "FR TV FULL HD|4K" to "|FR| 6TER FHD", "FR TV FULL HD|4K" to "|FR| RMC STORY FHD", "FR TV FULL HD|4K" to "|FR| RMC LIFE FHD",
            "FR TV FULL HD|4K" to "|FR| PARIS PREMIERE FHD", "FR TV FULL HD|4K" to "|FR| KTO FHD",
            "FR TV FULL HD|4K" to "▀▄ FR ▀▄▀▄  REGIONALES ▄▀▄▀▄▀", "FR TV FULL HD|4K" to "|FR| FRANCE 3 ALPES FHD",
            "FR TV FULL HD|4K" to "|FR| TV8 MONT BLANC FHD", "FR TV FULL HD|4K" to "|FR| BFM MARSEILLE FHD",
            "FR TV HD" to "▀▄ FR ▀▄▀▄▀▄  OUTRE MER ▀▄▀▄", "FR TV HD" to "|FR| CANAL+ CARAIBES HD", "FR TV HD" to "|FR| MARTINIQUE 1ERE HD",
            "FR TV FULL HD|4K" to "▀▄ FR ▀▄▀▄  CANAL+ ▄▀▄▀▄▀", "FR TV FULL HD|4K" to "|FR| CANAL+ FHD (DOUBLE AUDIO)",
            "FR TV FULL HD|4K" to "|FR| CANAL+ BOX OFFICE FHD", "FR TV FULL HD|4K" to "|FR| CANAL+ GRAND ECRAN FHD",
            "FR TV FULL HD|4K" to "|FR| CANAL+ KIDS FHD (DOUBLE AUDIO)", "FR TV FULL HD|4K" to "|FR| CANAL+ CINEMA.(S) FHD (DOUBLE AUDIO)",
            "FR TV CINEMA FHD ( DOLBY DIGITAL)" to "|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL",
            "FR SPORTS (France)" to "|FR| CANAL+ SPORT FHD", "FR SPORTS (France)" to "|FR| CANAL+ FOOT FHD",
            "FR CANAL+ LIVE | HBOX MAX (France)" to "|FR| CANAL+ LIVE 1 FHD", "FR SPORTS (France)" to "|FR| CANAL+ SPORT 360 FHD",
            "FR SPORTS (France)" to "|FR| CANAL+ SPORT 1 HD", "FR SPORTS (France)" to "|FR| CANAL+ SPORT 2 HD",
            "FR SPORTS (France)" to "|FR| CANAL+ SPORT 3 HD", "FR SPORTS (France)" to "|FR| CANAL+ SPORT 4 HD",
            "FR TV FULL HD|4K" to "▀▄ FR ▀▄▀▄  CINEMA  ▄▀▄▀▄▀", "FR TV FULL HD|4K" to "|FR| CINE FAMILY FHD (DOUBLE AUDIO)",
            "FR TV FULL HD|4K" to "|FR| CINE FRISSON FHD (DOUBLE AUDIO)", "FR TV FULL HD|4K" to "|FR| DRIVE IN MOVIE FHD",
            "FR TV FULL HD|4K" to "▀▄ FR ▀▄▀▄  DECOUVERTE ▄▀▄▀▄▀", "FR TV FULL HD|4K" to "|FR| RMC DECOUVERTE FHD",
            "FR TV FULL HD|4K" to "|FR| NATIONAL GEO FHD", "FR TV FULL HD|4K" to "|FR| TOP SANTE FHD",
            "FR TV FULL HD|4K" to "▀▄ FR ▀▄▀▄  JEUNESSE ▄▀▄▀▄▀", "FR TV FULL HD|4K" to "|FR| GULLI FHD",
            "FR TV FULL HD|4K" to "|FR| CANAL J FHD", "FR TV HD" to "▀▄ FR ▀▄▀▄▀▄  JEUNESSE  ▄▀▄▀▄▀", "FR TV HD" to "|FR| DRAGON BALL HD",
            "" to "------▼|FR|-SPORTS-|FR|▼------",
            "LIGUE 1+ FRANCE | DAZN| MAGNUS TV | FANSEAT FRANCE" to "|FR| LIGUE 1+ LA CHAINE FHD",
            "LIGUE 1+ FRANCE | DAZN| MAGNUS TV | FANSEAT FRANCE" to "|LIGUE 1+| MATCH 1 FHD+ (MULTI AUDIO StadiumFX)",
            "FR SPORTS (France)" to "|FR| LA CHAINE L'EQUIPE FHD", "FR SPORTS (France)" to "|FR| BEIN SPORTS 1 FHD",
            "FR SPORTS (France)" to "|FR| ZACK NANI FOOT FHD", "FR SPORTS (France)" to "|FR| EUROSPORT 1 FHD",
            "PLUTO TV (FRANCE)" to "▀▄ PLUTO TV ▀▄ FILMS ▄▀▄", "PLUTO TV (FRANCE)" to "|FR| CINÉ WESTERN BY PLUTO TV HD",
            "PLUTO TV (FRANCE)" to "|FR| EURONEWS HD", "BELGES (FR-SPORTS-FLAMAND)" to "|BE| LA UNE FHD",
        )
        assertEquals(
            listOf(
                // TNT dans l'ordre des numéros.
                "TF1", "FRANCE 2", "FRANCE 3", "FRANCE 4", "FRANCE 5", "M6", "ARTE", "LCP", "W9", "TMC", "TFX", "GULLI", "BFM TV", "CNEWS",
                "LCI", "FRANCE INFO", "CSTAR", "T18", "NOVO19", "TF1 SERIES FILMS", "LA CHAINE L'EQUIPE", "6TER", "RMC STORY",
                "RMC DECOUVERTE", "RMC LIFE",
                // Canal+.
                "CANAL+", "CANAL+ CINEMA.(S)", "CANAL+ SPORT", "CANAL+ FOOT", "CANAL+ SPORT 360", "CANAL+ GRAND ECRAN", "CANAL+ BOX OFFICE",
                "CANAL+ KIDS",
                // Cinéma (connues, puis celles de la rubrique).
                "CINE FRISSON", "CINE FAMILY", "DRIVE IN MOVIE", "CINÉ WESTERN BY PLUTO TV",
                // Séries et divertissement.
                "PARIS PREMIERE", "STAR ACADEMY", "TURBO 24/24",
                // Sport.
                "BEIN SPORTS 1", "EUROSPORT 1", "LIGUE 1+ LA CHAINE", "ZACK NANI FOOT",
                // Découverte, jeunesse, info.
                "NATIONAL GEO", "TOP SANTE", "CANAL J", "DRAGON BALL", "BFM BUSINESS", "FRANCE 24", "EURONEWS",
                // Régions, outre-mer.
                "TV8 MONT BLANC", "BFM MARSEILLE", "CANAL+ CARAIBES", "MARTINIQUE 1ERE",
                // Chaînes « événement ».
                "CANAL+ LIVE 1", "CANAL+ SPORT 1", "CANAL+ SPORT 2", "CANAL+ SPORT 3", "CANAL+ SPORT 4", "MATCH 1 (StadiumFX)",
                // Autres chaînes françaises, puis les autres pays.
                "KTO", "LA UNE",
            ),
            lineup(channels),
        )
    }

    /** Chaînes rassemblées : une catégorie par thème et le nom propre de chaque chaîne (sans « FR| »). */
    @Test
    fun `merged channels get a theme and a proper name`() {
        val channels = load(
            "FR TV HD" to "|FR| TF1 HD", "FR TV FHD" to "|FR| TF1 FHD", "FR TV FHD" to "|FR| BFM TV FHD",
            "FR TV FHD" to "|FR| PARIS PREMIERE FHD", "FR TV FHD" to "|FR| KTO FHD", "FR TV FHD" to "|FR| FRANCE 3 ALPES FHD",
            "FR TV FHD" to "|FR| BFM MARSEILLE FHD", "FR TV HD" to "|FR| MARTINIQUE 1ERE HD",
            "FR TV FHD" to "▀▄ FR ▀▄▀▄  CANAL+ ▄▀▄▀▄▀", "FR TV FHD" to "|FR| CANAL+ CINEMA.(S) FHD (DOUBLE AUDIO)",
            "FR TV CINEMA FHD ( DOLBY DIGITAL)" to "|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL",
            "FR TV FHD" to "▀▄ FR ▀▄▀▄  CINEMA  ▄▀▄▀▄▀", "FR TV FHD" to "|FR| CINE FRISSON FHD (DOUBLE AUDIO)",
            "FR TV FHD" to "|FR| DRIVE IN MOVIE FHD",
            "FR SPORTS" to "|FR| BEIN SPORTS 1 FHD", "FR SPORTS" to "|FR| CANAL+ LIVE 1 FHD", "FR SPORTS" to "|FR| CANAL+ LIVE 2 FHD",
            "FR SPORTS" to "|FR| CANAL+ LIVE 3 FHD", "FR SPORTS" to "|FR| CANAL+ LIVE 4 FHD",
            "PLUTO TV (FRANCE)" to "|FR| CINÉ WESTERN BY PLUTO TV HD", "PLUTO TV (FRANCE)" to "|FR| PLUTO TV POLAR HD",
            "PLUTO TV (FRANCE)" to "|FR| EURONEWS HD", "BELGES" to "|BE| LA UNE FHD",
        )
        val shown = channels.associate { it.name to (it.theme to it.niceTitle) }
        assertEquals("TNT" to "TF1", shown["|FR| TF1 HD"])
        assertEquals("TNT" to "TF1", shown["|FR| TF1 FHD"])
        assertEquals("TNT" to "BFMTV", shown["|FR| BFM TV FHD"])
        // Versions double audio et Dolby Digital : la même chaîne, dans la même catégorie, sous le même nom.
        assertEquals("Canal+" to "Canal+ Cinéma(s)", shown["|FR| CANAL+ CINEMA.(S) FHD (DOUBLE AUDIO)"])
        assertEquals("Canal+" to "Canal+ Cinéma(s)", shown["|FR| CANAL+ CINEMA.(S) FHD DOLBY DIGITAL"])
        assertEquals("Cinéma" to "Ciné+ Frisson", shown["|FR| CINE FRISSON FHD (DOUBLE AUDIO)"])
        // Chaîne inconnue rangée par la rubrique de la playlist : son nom, sans le pays.
        assertEquals("Cinéma" to "DRIVE IN MOVIE", shown["|FR| DRIVE IN MOVIE FHD"])
        assertEquals("Séries et divertissement" to "Paris Première", shown["|FR| PARIS PREMIERE FHD"])
        // Édition régionale de France 3 (celle de la région choisie reste seule visible) : dans la TNT, après France 3.
        assertEquals("TNT" to "France 3 Alpes", shown["|FR| FRANCE 3 ALPES FHD"])
        assertEquals("Régions" to "BFM Marseille Provence", shown["|FR| BFM MARSEILLE FHD"])
        assertEquals("Outre-mer" to "MARTINIQUE 1ERE", shown["|FR| MARTINIQUE 1ERE HD"])
        assertEquals("Sport" to "beIN Sports 1", shown["|FR| BEIN SPORTS 1 FHD"])
        assertEquals("Matchs en direct" to "CANAL+ LIVE 1", shown["|FR| CANAL+ LIVE 1 FHD"])
        assertEquals("Info" to "Euronews", shown["|FR| EURONEWS HD"])
        // Sans thème, dans une catégorie presque toute rangée par thème : « Autres chaînes ».
        assertEquals("Autres chaînes" to "KTO", shown["|FR| KTO FHD"])
        // Service gratuit (Pluto TV) : ses chaînes sont rangées par thème comme les autres ; chaîne d'un autre pays : sa
        // catégorie reste celle de la playlist.
        assertEquals("Cinéma" to "CINÉ WESTERN BY PLUTO TV", shown["|FR| CINÉ WESTERN BY PLUTO TV HD"])
        assertEquals("Séries et divertissement" to "PLUTO TV POLAR", shown["|FR| PLUTO TV POLAR HD"])
        assertEquals(null to null, shown["|BE| LA UNE FHD"])
        // Séparateurs : ni catégorie ni nom.
        assertEquals(null to null, shown["▀▄ FR ▀▄▀▄  CINEMA  ▄▀▄▀▄▀"])
    }

    /**
     * Pluto TV et Rakuten TV : chaque chaîne dans la catégorie de son thème d'après les rubriques de la playlist
     * (« ▀▄ PLUTO TV ▀▄ SPORTS ▄▀▄ »), sauf les programmes connus mal rangés par la playlist ; radios dans « Radios ».
     */
    @Test
    fun `free services and radios are ranged by theme`() {
        val channels = load(
            "PLUTO TV (FRANCE)" to "▀▄ PLUTO TV ▀▄ DOCUMENTAIRE ▄▀▄", "PLUTO TV (FRANCE)" to "|FR| PLUTO TV HISTOIRE HD",
            "PLUTO TV (FRANCE)" to "|FR| LES MARSEILLAIS HD", "PLUTO TV (FRANCE)" to "|FR| MTV CLASSICS HD",
            "PLUTO TV (FRANCE)" to "▀▄ PLUTO TV ▀▄ ENFANTS ▄▀▄", "PLUTO TV (FRANCE)" to "|FR| ONE PIECE HD",
            "PLUTO TV (FRANCE)" to "▀▄ PLUTO TV ▀▄ SPORTS ▄▀▄", "PLUTO TV (FRANCE)" to "|FR| UFC HD",
            "RAKUTEN TV (FRANCE)" to "▀▄ RAKUTEN ▀▄ CINÉMA (ACTION, DRAME, COMÉDIE) ▄▀▄",
            "RAKUTEN TV (FRANCE)" to "|FR| THRILLERS - RAKUTEN TV FHD",
            "RAKUTEN TV (FRANCE)" to "▀▄ RAKUTEN ▀▄ LIFESTYLE & DÉCO ★ ▄▀▄", "RAKUTEN TV (FRANCE)" to "|FR| GUSTO TV FHD",
            "RAKUTEN TV (FRANCE)" to "▀▄ RAKUTEN ▀▄ SPIRITUALITÉ ▄▀▄", "RAKUTEN TV (FRANCE)" to "|FR| DAYSTAR TV FHD",
            "FR TV HD" to "▀▄ FR ▀▄▀▄▀▄  DIVERTISSEMENT  ▄▀▄▀▄▀", "FR TV HD" to "|FR| L'EQUIPE CINEMA FHD",
            "FR TV HD" to "▀▄ FR ▀▄▀▄▀▄  JEUNESSE  ▄▀▄▀▄▀", "FR TV HD" to "|FR| TECH & CO HD",
            "" to "|FR| NRJ", "" to "|FR| RFM RADIO", "" to "|FR| SkyRock FM",
            "SUISSES (SWITZERLAND)" to "|FR| MYSPORTS 1 HD", "FR TV HD" to "|FR| RTA (RADIO TV ANALAMANGA) HD",
        )
        val theme = channels.associate { it.name to it.theme }
        assertEquals("Découverte", theme["|FR| PLUTO TV HISTOIRE HD"])
        assertEquals("Séries et divertissement", theme["|FR| LES MARSEILLAIS HD"])
        assertEquals("Musique", theme["|FR| MTV CLASSICS HD"])
        assertEquals("Jeunesse", theme["|FR| ONE PIECE HD"])
        assertEquals("Sport", theme["|FR| UFC HD"])
        assertEquals("Cinéma", theme["|FR| THRILLERS - RAKUTEN TV FHD"])
        assertEquals("Découverte", theme["|FR| GUSTO TV FHD"])
        assertEquals("Autres chaînes", theme["|FR| DAYSTAR TV FHD"])
        // « Autres chaînes » : masquées par « Contenus français seulement » ; une chaîne rangée par thème reste visible.
        assertEquals(false, channels.single { it.name == "|FR| DAYSTAR TV FHD" }.french)
        assertEquals(true, channels.single { it.name == "|FR| GUSTO TV FHD" }.french)
        // « Cinéma » dans le nom l'emporte sur la rubrique ; Tech&Co est une chaîne d'info.
        assertEquals("Cinéma", theme["|FR| L'EQUIPE CINEMA FHD"])
        assertEquals("Info", theme["|FR| TECH & CO HD"])
        assertEquals("Radios", theme["|FR| NRJ"])
        assertEquals("Radios", theme["|FR| RFM RADIO"])
        assertEquals("Radios", theme["|FR| SkyRock FM"])
        assertEquals("Sport", theme["|FR| MYSPORTS 1 HD"])
        // « Radio » entre parenthèses : une chaîne de télé.
        assertEquals(null, channels.single { it.name == "|FR| RTA (RADIO TV ANALAMANGA) HD" }.theme?.takeIf { it == "Radios" })
    }

    /** Web radios de l'appli : à la fin de la playlist, dans leur propre catégorie, juste après les radios de la playlist. */
    @Test
    fun `web radios have their own category after the radios of the playlist`() {
        val channels = load(internetRadios = true, "FR TV HD" to "|FR| TF1 HD", "" to "|FR| NRJ", "BELGES" to "|BE| LA UNE FHD")
        val radios = channels.filter { it.theme == "Radios" }.sortedBy { it.lineup }
        assertEquals(listOf("NRJ") + InternetRadios.french.map { it.name }, radios.map { it.niceTitle })
        val web = channels.filter { it.theme == InternetRadios.GROUP }.sortedBy { it.lineup }
        assertEquals(InternetRadios.all.map { it.name }, web.map { it.niceTitle })
        assertTrue(web.all { it.french && it.kind == ContentKind.LIVE })
        assertTrue(web.first().lineup!! > radios.last().lineup!!)
        assertEquals("SomaFM Heavyweight Reggae", channels.first { it.groupTitle == InternetRadios.GROUP && it.name.startsWith("SomaFM") }.name)
    }

    /**
     * Radios françaises de l'appli : avec les radios de la playlist (« Radios »), sans celles qu'elle a déjà ; les radios
     * de la playlist sans image reçoivent leur logo.
     */
    @Test
    fun `french radios join the radios of the playlist, without doubles, and playlist radios get a logo`() {
        val channels = load(internetRadios = true, "FR TV HD" to "|FR| TF1 HD", "" to "|FR| NRJ", "" to "|FR| FUN RADIO")
        val radios = channels.filter { it.theme == "Radios" }
        assertTrue(radios.any { it.niceTitle == "RTL2" && it.logoUrl != null })
        assertTrue(radios.none { it.groupTitle == InternetRadios.FRENCH_GROUP && it.name == "Fun Radio" })
        assertEquals(InternetRadios.logoFor("NRJ"), channels.single { it.name == "|FR| NRJ" }.logoUrl)
        assertTrue(channels.single { it.name == "|FR| NRJ" }.logoUrl != null)
        // Les Web radios restent à part.
        assertTrue(radios.none { it.groupTitle == InternetRadios.GROUP })
        assertEquals("rfm", InternetRadios.logoKey("|FR| RFM RADIO"))
        assertEquals("skyrock", InternetRadios.logoKey("|FR| SkyRock FM"))
    }

    /** Radios de la playlist : leur nom propre (« EUROPE 1 RADIO » → « Europe 1 »), écriture normale pour les autres. */
    @Test
    fun `playlist radios get their proper name`() {
        val channels = load(
            "" to "|FR| EUROPE 1 RADIO", "" to "|FR| RFM RADIO", "" to "|FR| SkyRock FM",
            "" to "|FR| HOTMIXRADIO HITS RADIO", "" to "|FR| HOTMIXRADIO Dance", "FR TV HD" to "|FR| TF1 HD",
        )
        val names = channels.associate { it.name to it.niceTitle }
        assertEquals("Europe 1", names["|FR| EUROPE 1 RADIO"])
        assertEquals("RFM", names["|FR| RFM RADIO"])
        assertEquals("Skyrock", names["|FR| SkyRock FM"])
        assertEquals("Hotmixradio Hits Radio", names["|FR| HOTMIXRADIO HITS RADIO"])
        assertEquals("Hotmixradio Dance", names["|FR| HOTMIXRADIO Dance"])
        assertEquals("TF1", names["|FR| TF1 HD"])
    }

    /** Radio connue de la playlist avec sa propre image (un drapeau) : le vrai logo la remplace ; une chaîne de télé garde la sienne. */
    @Test
    fun `known playlist radios get their real logo instead of the playlist image`() {
        val text = buildString {
            appendLine("#EXTM3U")
            appendLine("#EXTINF:-1 tvg-logo=\"http://example.com/flag-fr.png\" group-title=\"FR RADIOS\",SkyRock FM")
            appendLine("http://example.com/live/u/p/1.ts")
            appendLine("#EXTINF:-1 tvg-logo=\"http://example.com/tf1.png\" group-title=\"FR TV HD\",|FR| TF1 HD")
            appendLine("http://example.com/live/u/p/2.ts")
        }
        val opener = CompositeContentOpener(listOf(FakeDocumentOpener(mapOf("doc" to text.toByteArray()))))
        val channels = runBlocking {
            M3uPlaylistLoader(opener, internetRadios = true)
                .load(PlaylistSource(name = "P", location = SourceLocation.LocalDocument("doc", "p.m3u")), null).channels
        }
        assertEquals(InternetRadios.logoFor("SkyRock FM"), channels.single { it.name == "SkyRock FM" }.logoUrl)
        assertTrue(InternetRadios.logoFor("SkyRock FM")!!.contains("Skyrock"))
        assertEquals("http://example.com/tf1.png", channels.single { it.name == "|FR| TF1 HD" }.logoUrl)
    }

    /** Radios Hotmix de la playlist (drapeau en guise d'image) : l'image de la radio sur le site de Hotmix. */
    @Test
    fun `hotmix radios get the image of their radio`() {
        val text = buildString {
            appendLine("#EXTM3U")
            listOf("|FR| HOTMIXRADIO HITS RADIO", "|FR| HOTMIXRADIO Dance", "HOTMIX RADIO 80", "|FR| HOTMIXRADIO HIP HOP", "|FR| HOTMIXRADIO INCONNUE")
                .forEachIndexed { index, name ->
                    appendLine("#EXTINF:-1 tvg-logo=\"http://example.com/flag-fr.png\" group-title=\"FR MUSIQUE\",$name")
                    appendLine("http://example.com/live/u/p/$index.ts")
                }
        }
        val opener = CompositeContentOpener(listOf(FakeDocumentOpener(mapOf("doc" to text.toByteArray()))))
        val logos = runBlocking {
            M3uPlaylistLoader(opener, internetRadios = true)
                .load(PlaylistSource(name = "P", location = SourceLocation.LocalDocument("doc", "p.m3u")), null).channels
        }.associate { it.name to it.logoUrl }
        fun image(number: Int) = "https://checkout.hotmixradio.com/web/image/hotmix.radio/$number/image_large/"
        assertEquals(image(201), logos["|FR| HOTMIXRADIO HITS RADIO"])
        assertEquals(image(184), logos["|FR| HOTMIXRADIO Dance"])
        assertEquals(image(161), logos["HOTMIX RADIO 80"])
        assertEquals(image(200), logos["|FR| HOTMIXRADIO HIP HOP"])
        // Radio inconnue du site : l'image de la playlist reste.
        assertEquals("http://example.com/flag-fr.png", logos["|FR| HOTMIXRADIO INCONNUE"])
        assertEquals(image(239), InternetRadios.logoFor("HOTMIXRADIO RAP FRANÇAIS"))
        assertEquals(image(196), InternetRadios.logoFor("HOTMIXRADIO GOLD"))
    }

    @Test
    fun `a playlist without country prefix is ranged by the names of its channels`() {
        val channels = load(
            "Généralistes" to "M6 HD", "Généralistes" to "Canal+ HD", "Généralistes" to "France 2 HD", "Généralistes" to "TF1 HD",
            "Généralistes" to "Paris Première HD", "Sport" to "beIN Sports 1 HD", "Jeunesse" to "Une chaîne pour enfants",
        )
        assertEquals(listOf("TF1", "France 2", "M6", "Canal+", "Paris Première", "beIN Sports 1", "Une chaîne pour enfants"), lineup(channels))
    }

    /** Playlist Iron TV : noms à points, fautes de frappe, écritures qui changent d'une qualité à l'autre, outre-mer « CR: ». */
    @Test
    fun `an Iron TV playlist is arranged like the others`() {
        val channels = load(
            "FRANCE SD" to "FR: BFMTV SD", "FRANCE NEWS" to "FR: BFM TV HD", "FRANCE NEWS" to "FR: BFM TV FHD",
            "FRANCE SD" to "FR: Cinéfrisson SD", "FRANCE HD" to "FR: Cine+Frisson HD", "FRANCE HD" to "FR: Cine+Frisson FHD",
            "FRANCE SD" to "FR: M6 SD", "WORLD CUP 2026" to "M6 HD", "FRANCE SD" to "FR: TF1 F S SD", "FRANCE HD" to "FR:Canal.Cinema.QHD",
            "SPORTS FR" to "FR: Equipe21 SD", "FRANCE HD" to "FR: Planet Ci HD", "LIGUE 1 FR" to "FR: Lige1+2 HD", "LIGUE 1 FR" to "FR: Lige1+3 HD", "LIGUE 1 FR" to "FR: Lige1+4 HD", "LIGUE 1 FR" to "FR: Lige1+5 HD",
            "CANAL+ CARAIBE" to "CR: Martinique 1Ere", "CANAL+ CARAIBE" to "CR: TF1-5h", "FRANCE VIP" to "FR: Molotov Blood",
            "CROATIA" to "HR: HRT 1", "FRANCE HD" to "FR: Canal+360 HD", "FRANCE HD" to "FR: beINSport1 HD", "FRANCE HD" to "FR: beINSport4 HD",
            "FRANCE HD" to "FR: beINSport5 HD", "FRANCE HD" to "FR: beINSport6 HD", "FRANCE HD" to "FR: beINSport7 HD",
        )
        fun of(name: String) = channels.single { it.name == name }
        assertEquals(1, setOf(of("FR: BFMTV SD"), of("FR: BFM TV HD"), of("FR: BFM TV FHD")).map { it.variantKey }.toSet().size)
        assertEquals(of("FR: Cine+Frisson HD").variantKey, of("FR: Cinéfrisson SD").variantKey)
        assertEquals(of("FR: M6 SD").variantKey, of("M6 HD").variantKey)
        assertEquals("TF1 Séries Films", of("FR: TF1 Series Films SD").niceTitle)
        assertEquals("Canal+ Cinéma(s)", of("FR: Canal+ Cinema QHD").niceTitle)
        assertEquals(StreamQuality.HD, of("FR: Canal+ Cinema QHD").quality)
        assertEquals("L'Équipe", of("FR: L'Equipe SD").niceTitle)
        assertEquals("Planète+ Crime Investigation", of("FR: Planete Ci HD").niceTitle)
        assertEquals("Matchs en direct", of("FR: Ligue 1+ 2 HD").theme)
        assertEquals("Canal+ Sport 360", of("FR: Canal+ Sport 360 HD").niceTitle)
        assertEquals("Matchs en direct", of("FR: beIN Sports 4 HD").theme)
        assertEquals("beIN Sports 1", of("FR: beIN Sports 1 HD").niceTitle)
        with(of("CR: Martinique 1Ere")) {
            assertEquals("Outre-mer", theme)
            assertEquals("Martinique 1Ere", niceTitle)
            assertTrue(french)
        }
        assertEquals("Outre-mer", of("CR: TF1-5h").theme)
        // Chaîne française sans thème d'une catégorie gardée telle quelle : toujours française.
        assertTrue(of("FR: Molotov Blood").french)
        assertFalse(of("HR: HRT 1").french)
        val order = listOf("TF1 Séries Films", "L'Équipe", "Canal+ Cinéma(s)", "Ciné+ Frisson", "Planète+ Crime Investigation")
        assertEquals(order, channels.sortedBy { it.lineup }.mapNotNull { it.niceTitle }.distinct().filter { it in order })
    }

    /**
     * Playlist Atlas : une catégorie par qualité sans pays dans les noms (« FRANCE HD », « FRANCE H265 », « 4K UHD »),
     * « ⓈⓊⓅⒺⓇⒽⒹ », nom de la catégorie devant celui de la chaîne (« NEWS | », « KIDS-FR | »), radios de la catégorie
     * « Radio » aux noms des chaînes de télé, éditions « ICI » de France 3, chaînes de matchs au programme daté.
     */
    @Test
    fun `an Atlas playlist is arranged like the others`() {
        val channels = load(
            "FRANCE HD" to "TF1 HD", "FRANCE FHD" to "TF1 FHD", "FRANCE SD" to "TF1 SD", "FRANCE H265" to "TF1 ⓈⓊⓅⒺⓇⒽⒹ",
            "FRANCE H265" to "FR | TF1 [H265]", "4K UHD" to "4K | TF1", "4K UHD" to "4K | [DE] RTL",
            "FRANCE HD" to "BFM TV HD", "NEWS" to "NEWS | BFM TV", "NEWS" to "NEWS | CNN", "NEWS" to "NEWS | AL ARABIYA",
            "NEWS" to "NEWS | TRT WORLD",
            "FRANCE HD" to "GULLI HD", "KIDS" to "KIDS-FR | GULLI", "KIDS" to "KIDS-AR | JEEM",
            "FRANCE HD" to "FRANCE INFO HD", "FRANCE HD" to "ICI Alsace", "FRANCE HD" to "NRJ HITS HD",
            "FRANCE HD" to "NATIONAL GEOGRAPHIC HD", "FRANCE HD" to "Une chaîne inconnue", "FRANCE HD" to "USHUAIA TV HD",
            "FRANCE HD" to "742. Faites entrer l'accusé", "FRANCE HD" to "Crime - Rakuten TV",
            "Radio" to "FR | France Info", "Radio" to "FR | Ici Alsace", "Radio" to "NRJ HITS", "Radio" to "ES | Cadena SER",
            "DAZN FRANCE" to "DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-07 18:30:00)",
            "DAZN FRANCE" to "DAZN | LIGUE1+ 2", "DAZN FRANCE" to "DAZN | LIGUE1+ 3", "DAZN FRANCE" to "DAZN | LIGUE1+ 4",
            "DAZN FRANCE" to "DAZN | LIGUE1+ 5", "AUSTRALIA & NEW ZEALAND" to "AFL 01 | No Event",
        )
        fun of(name: String) = channels.single { it.name == name }
        // Toutes les qualités de TF1, dans toutes les catégories : une seule chaîne, française, dans la TNT.
        val tf1 = listOf("TF1 HD", "TF1 FHD", "TF1 SD", "TF1 ⓈⓊⓅⒺⓇⒽⒹ", "FR | TF1 [H265]", "4K | TF1").map(::of)
        assertEquals(1, tf1.map { it.variantKey }.toSet().size)
        assertTrue(tf1.all { it.french && it.theme == "TNT" && it.niceTitle == "TF1" })
        assertEquals(StreamQuality.FHD, of("TF1 ⓈⓊⓅⒺⓇⒽⒹ").quality)
        assertFalse(of("4K | [DE] RTL").french)
        // « NEWS | », « KIDS-FR | » : le nom de la catégorie est retiré, la chaîne retrouvée ; une catégorie surtout étrangère
        // (« NEWS ») n'est pas française.
        assertEquals(of("BFM TV HD").variantKey, of("BFM TV").variantKey)
        assertFalse(of("CNN").french)
        assertEquals(of("GULLI HD").variantKey, of("FR | GULLI").variantKey)
        assertFalse(of("AR | JEEM").french)
        // Radios de la catégorie « Radio » : jamais la chaîne de télé du même nom.
        assertNotEquals(of("FRANCE INFO HD").variantKey, of("FR | France Info").variantKey)
        assertEquals("TNT", of("FRANCE INFO HD").theme)
        assertEquals("Radios", of("FR | France Info").theme)
        assertNotEquals(of("NRJ HITS HD").variantKey, of("NRJ HITS").variantKey)
        assertEquals("Radios", of("NRJ HITS").theme)
        assertFalse(of("ES | Cadena SER").french)
        // « ICI Alsace » : France 3 Alsace parmi les télés, la radio ICI Alsace (ex-France Bleu) parmi les radios.
        assertEquals("TNT" to "France 3 Alsace", of("ICI Alsace").theme to of("ICI Alsace").niceTitle)
        assertEquals("Radios", of("FR | Ici Alsace").theme)
        assertNotEquals(of("ICI Alsace").variantKey, of("FR | Ici Alsace").variantKey)
        // Chaîne inconnue entre deux chaînes du même thème : ce thème.
        assertEquals("Découverte", of("Une chaîne inconnue").theme)
        assertTrue(of("Une chaîne inconnue").french)
        // Numéro de Samsung TV Plus retiré ; « Crime - Rakuten TV » n'est pas une chaîne du pays « CRIME ».
        assertEquals("Découverte" to "Faites entrer l'accusé", of("Faites entrer l'accusé").theme to of("Faites entrer l'accusé").niceTitle)
        with(of("Crime - Rakuten TV")) {
            assertEquals("Cinéma", theme)
            assertTrue(french)
        }
        // Chaîne de matchs : la même clé chaque jour (son créneau), le programme dans son nom.
        with(of("DAZN FR 14|  Venise vs. Sassuolo | Serie A Enilive (2026-12-07 18:30:00)")) {
            assertEquals("dazn fr 14", variantKey)
            assertEquals("Matchs en direct", theme)
            assertEquals("DAZN FR 14 · Venise vs. Sassuolo · Serie A Enilive (07/12 18:30)", niceTitle)
            assertTrue(french)
        }
        assertEquals("afl 1", of("AFL 01 | No Event").variantKey)
        assertEquals("Matchs en direct", of("LIGUE1+ 2").theme)
    }
}
