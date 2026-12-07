import XCTest
@testable import NixCore


final class EpgImporterTest: XCTestCase {

    // 2024-01-01T12:00:00Z
    private let now: Int64 = 1_704_110_400_000
    private lazy var importer = EpgImporter(clock: { [now] in now })

    private let channels = [EpgChannelRef(channelId: 1, tvgId: "TF1.fr", tvgName: nil, name: "TF1"),
        EpgChannelRef(channelId: 2, tvgId: nil, tvgName: "France 2", name: "F2 HD"),
        EpgChannelRef(channelId: 3, tvgId: "absent.fr", tvgName: nil, name: "Arté"),
        EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "Inconnue")]

    private let xml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="tf1.fr"><display-name>TF1</display-name><icon src="http://logo/tf1.png"/></channel>
          <channel id="france2.fr"><display-name lang="fr">France 2</display-name></channel>
          <channel id="arte.fr"><display-name>ARTE</display-name></channel>
          <channel id="m6.fr"><display-name>M6</display-name></channel>
          <programme start="20240101110000 +0000" stop="20240101130000 +0000" channel="tf1.fr">
            <title lang="fr">Journal &amp; météo</title><desc>Infos <b>du</b> jour</desc><category>News</category><category>Météo</category><category>news</category>
            <icon src="https://images.example/journal.jpg"/>
          </programme>
          <programme start="20240101130000 +0000" stop="20240101140000 +0000" channel="TF1.FR"><title>Film</title></programme>
          <programme start="20240101120000 +0100" channel="france2.fr"><title>Sans fin 1</title></programme>
          <programme start="20240101140000 +0100" channel="france2.fr"><title>Sans fin 2</title></programme>
          <programme start="20240101120000 +0000" stop="20240101130000 +0000" channel="arte.fr"><title>Doc</title></programme>
          <programme start="20240101120000 +0000" stop="20240101130000 +0000" channel="m6.fr"><title>Non associé</title></programme>
          <programme start="20231201120000 +0000" stop="20231201130000 +0000" channel="tf1.fr"><title>Trop ancien</title></programme>
          <programme start="20250101120000 +0000" stop="20250101130000 +0000" channel="tf1.fr"><title>Trop lointain</title></programme>
          <programme start="invalide" channel="tf1.fr"><title>Horaire illisible</title></programme>
        </tv>
        """

    private func run(_ content: String, excluded: Set<String> = []) throws -> (EpgImportResult, [Programme]) {
        let result = try importer.importGuide(data: Data(content.utf8), channels: channels, excludedEpgIds: excluded)
        return (result, result.programmes)
    }

    func test_provider_prefixes_quality_marks_and_plus_signs_do_not_prevent_the_match() {
        let guide = [XmltvChannel("Ligue1Plus.fr", ["Ligue 1+"]),
            XmltvChannel("Ligue1Plus5.fr", ["Ligue 1+ 5"]),
            XmltvChannel("CanalPlusFoot.fr", ["Canal+ Foot"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "FR| LIGUE 1+ 5 FHD"),
            EpgChannelRef(channelId: 2, tvgId: "", tvgName: nil, name: "|FR| LIGUE 1+ HD"),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "FR: Canal Plus Foot"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "FR| LIGUE 1+ 6 FHD")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual([1: "ligue1plus5.fr", 2: "ligue1plus.fr", 3: "canalplusfoot.fr"], mapping)
    }

    func test_a_guide_id_copied_by_mistake_by_the_provider_is_ignored_a_renamed_or_abbreviated_channel_keeps_it() {
        let guide = [XmltvChannel("RMCSport1.fr", ["RMC Sport 1"]),
            XmltvChannel("RMCSport2.fr", ["RMC Sport 2"]),
            XmltvChannel("RTSUn.ch", ["RTS 1"]),
            XmltvChannel("CanalZ.be", ["CANALZ"]),
            XmltvChannel("IDF1.fr", ["20 Minutes TV"]),
            XmltvChannel("CStarHitsFrance.fr", ["CStar Hits France"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: "RMCSport2.fr", tvgName: "|FR| RMC ALERTE SECOURS FHD", name: "|FR| RMC ALERTE SECOURS FHD"),
            EpgChannelRef(channelId: 2, tvgId: "RMCSport1.fr", tvgName: nil, name: "|LIGUE 1| DAZN LE MAG DIMANCHE SOIR HD (PAS DE MATCH)"),
            EpgChannelRef(channelId: 3, tvgId: "RMCSport1.fr", tvgName: nil, name: "|FR| RMC SPORT 1 FHD BKP"),
            EpgChannelRef(channelId: 4, tvgId: "RTSUn.ch", tvgName: nil, name: "|CH| RTS Un HD"),
            EpgChannelRef(channelId: 5, tvgId: "CanalZ.be", tvgName: nil, name: "|BE| CANAL Z FHD"),
            EpgChannelRef(channelId: 6, tvgId: "IDF1.fr", tvgName: nil, name: "|FR| IDF 1 HD"),
            EpgChannelRef(channelId: 7, tvgId: "CStarHitsFrance.fr", tvgName: nil, name: "|FR| EUROPE 2 POP TV SD")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual(
            [3: "rmcsport1.fr", 4: "rtsun.ch", 5: "canalz.be", 6: "idf1.fr", 7: "cstarhitsfrance.fr"],
            mapping
        )
    }

    /**
     * Iron TV : identifiants de guide d'autres chaînes (« FR: Game One » avec celui de Tech&Co, « 01TV.fr » ; le « One » ne
     * vaut pas le « 01 ») ignorés, et chaînes écrites sans leur « + » (« Infosport », « Teletoon ») reliées par leur nom.
     */
    func test_Iron_TV_wrong_guide_ids_are_ignored_and_names_without_their_plus_are_found() {
        let guide = [XmltvChannel("01TV.fr", ["TECH & CO"]),
            XmltvChannel("InfosportPlus.fr", ["Infosport+"]),
            XmltvChannel("TeleToonPlus.fr", ["TéléToon+"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: "01TV.fr", tvgName: "FR:Game.One.HD", name: "FR: Game One HD"),
            EpgChannelRef(channelId: 2, tvgId: "Studio_Comedy.fr", tvgName: "FR:Infosport.SD", name: "FR: Infosport SD"),
            EpgChannelRef(channelId: 3, tvgId: "TeleTOON.fr", tvgName: "FR:Teletoon.HD", name: "FR: Teletoon HD")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual([2: "infosportplus.fr", 3: "teletoonplus.fr"], mapping)
    }

    /** Atlas : chaîne de Samsung TV Plus (identifiant « FR1400002XF ») au nom d'une chaîne Pluto TV : seulement le guide
     *  de Samsung TV Plus, par son identifiant ; la chaîne Pluto TV garde le sien. */
    func test_samsung_tv_plus_channels_are_only_linked_by_their_id() {
        let pluto = [XmltvChannel("662a622b5e2370000800f392", ["Faites entrer l'accusé"])]
        let samsung = [XmltvChannel("FR1400002XF", ["Faites entrer l'accusé"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: "FR1400002XF", tvgName: "742. Faites entrer l'accusé", name: "Faites entrer l'accusé"),
            EpgChannelRef(channelId: 2, tvgId: "662a622b5e2370000800f392", tvgName: nil, name: "Faites entrer l'accusé")]

        let importer = EpgImporter()
        // Guides dans l'ordre de l'appli : Pluto TV, puis Samsung TV Plus pour les chaînes encore sans programme.
        XCTAssertEqual([2: "662a622b5e2370000800f392"], importer.match(channels, pluto, []))
        XCTAssertEqual([1: "fr1400002xf"], importer.match(Array(channels.prefix(1)), samsung, []))
    }

    /** Radio du même nom qu'une chaîne de télé (« RTL ») : aucun guide, même avec un identifiant. */
    func test_radios_never_take_a_television_guide() {
        let guide = [XmltvChannel("RTL.de", ["RTL"]), XmltvChannel("M6.fr", ["M6"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "RTL", radio: true),
            EpgChannelRef(channelId: 2, tvgId: "RTL.de", tvgName: nil, name: "|FR| RTL", radio: true),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "M6")]

        let importer = EpgImporter()
        XCTAssertEqual([3: "m6.fr"], importer.match(channels, guide, []))
        // Sans guide (identifiants de la playlist seuls) : pareil.
        XCTAssertEqual([:], importer.match(Array(channels.prefix(2)), [], []))
    }

    func test_a_channel_from_another_country_never_takes_the_French_programme_of_the_same_name() {
        let guide = [XmltvChannel("DAZN.fr", ["DAZN 1"]),
            XmltvChannel("beINSPORTS1.fr", ["beIN SPORTS 1"]),
            XmltvChannel("ZDF.de", ["ZDF"]),
            XmltvChannel("AB3.fr", ["AB3"]),
            XmltvChannel("LaUne.be", ["La Une"]),
            XmltvChannel("MaChaineSport.fr", ["Ma Chaine Sport"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "|DE| DAZN 1 HD"),
            EpgChannelRef(channelId: 2, tvgId: "beinsports1.fr", tvgName: nil, name: "|AR| BEIN SPORTS 1 HD"),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "|DE| ZDF HD"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "|PL| DAZN 1"),
            // Belgique : ses chaînes et les françaises qu'elle reprend.
            EpgChannelRef(channelId: 5, tvgId: nil, tvgName: nil, name: "|BE| AB3 FHD"),
            EpgChannelRef(channelId: 6, tvgId: nil, tvgName: nil, name: "|BE| LA UNE HD"),
            EpgChannelRef(channelId: 7, tvgId: nil, tvgName: nil, name: "|FR| DAZN 1 HD"),
            EpgChannelRef(channelId: 8, tvgId: nil, tvgName: nil, name: "|INT| DAZN 1"),
            // « MA » sans séparateur : un mot du nom, pas le Maroc.
            EpgChannelRef(channelId: 9, tvgId: nil, tvgName: nil, name: "MA CHAINE SPORT HD")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual(
            [3: "zdf.de", 5: "ab3.fr", 6: "laune.be", 7: "dazn.fr", 8: "dazn.fr", 9: "machainesport.fr"],
            mapping
        )
    }

    func test_other_names_used_by_the_playlist_for_guide_channels() {
        let guide = [XmltvChannel("ProvenceAzur.fr", ["BFM MARSEILLE PROVENCE"]),
            XmltvChannel("AzurTV.fr", ["BFM NICE COTE D'AZUR"]),
            XmltvChannel("CinePlusFamiz.fr", ["Ciné+ Family"]),
            XmltvChannel("CinePlusPremier.fr", ["OCS"]),
            XmltvChannel("NatGeoWild.fr", ["NatGeoWild"]),
            XmltvChannel("Guyane1.fr", ["Guyane 1ère"]),
            XmltvChannel("RMCSport4.fr", ["RMCSport4.fr"]),
            XmltvChannel("Melody.fr", ["MELODY TV"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "|FR| BFM MARSEILLE HD"),
            EpgChannelRef(channelId: 2, tvgId: nil, tvgName: nil, name: "|FR| BFM NICE FHD"),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "|FR| CINE FAMILY FHD+ (Resolution Exclusive)"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "|FR| CINE OCS HD"),
            EpgChannelRef(channelId: 5, tvgId: nil, tvgName: nil, name: "|FR| NATIONAL GEO WILD FHD+"),
            EpgChannelRef(channelId: 6, tvgId: nil, tvgName: nil, name: "|FR| GUYANE PREMIERE HD"),
            EpgChannelRef(channelId: 7, tvgId: nil, tvgName: nil, name: "|FR| RMC SPORT LIVE 4 FHD"),
            EpgChannelRef(channelId: 8, tvgId: nil, tvgName: nil, name: "|FR| TELE MELODY HD")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual(
            [1: "provenceazur.fr", 2: "azurtv.fr", 3: "cineplusfamiz.fr", 4: "cinepluspremier.fr", 5: "natgeowild.fr", 6: "guyane1.fr", 7: "rmcsport4.fr", 8: "melody.fr"],
            mapping
        )
    }

    func test_numbers_with_leading_zeros_extra_mentions_and_word_order_are_tolerated() {
        let guide = [XmltvChannel("Ligue1Plus.fr", ["Ligue 1+"]),
            XmltvChannel("Ligue1Plus5.fr", ["Ligue 1+ 5"]),
            XmltvChannel("DAZN.fr", ["DAZN 1"]),
            XmltvChannel("Arte.fr", ["Arte"]),
            XmltvChannel("beINSPORTS1.fr", ["beIN SPORTS 1"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "FR| LIGUE 1+ 05"),
            EpgChannelRef(channelId: 2, tvgId: nil, tvgName: nil, name: "FR| LIGUE 1+ MATCH 5 FHD"),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "FR| DAZN 1 LIVE"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "FR| BEIN SPORT 1"),
            // Mots qui changent la chaîne : pas d'association hasardeuse.
            EpgChannelRef(channelId: 5, tvgId: nil, tvgName: nil, name: "ARTE CONCERT"),
            EpgChannelRef(channelId: 6, tvgId: nil, tvgName: nil, name: "FR| LIGUE 1+ 6"),
            EpgChannelRef(channelId: 7, tvgId: "", tvgName: nil, name: "Ligue1Plus5")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual(
            [1: "ligue1plus5.fr", 2: "ligue1plus5.fr", 3: "dazn.fr", 4: "beinsports1.fr", 7: "ligue1plus5.fr"],
            mapping
        )
    }

    func test_channels_named_differently_by_the_provider_are_linked_to_the_guide() {
        let guide = [XmltvChannel("TV5Monde.fr", ["TV5 Monde"]),
            XmltvChannel("TV5MondeInfo.fr", ["TV5 Monde Info"]),
            XmltvChannel("LEquipe21.fr", ["La chaine l’Équipe"]),
            XmltvChannel("FranceInfo.fr", ["franceinfo:"]),
            XmltvChannel("Europe1TV.fr", ["Europe 1 TV"]),
            XmltvChannel("BSmartTV.fr", ["BSmartTV"]),
            XmltvChannel("CanalPlusCinema.ch", ["Canal+ Cinema"]),
            XmltvChannel("CanalPlusCinema.fr", ["Canal+ Cinema"]),
            XmltvChannel("ScienceEtVieTV.fr", ["Science et Vie TV"]),
            XmltvChannel("Turbo2424.fr", ["Turbo 24/24"]),
            XmltvChannel("NationalGeographic.fr", ["National Geographic"]),
            XmltvChannel("PLANETEJustice.fr", ["Planète+ Crime Investigation"]),
            XmltvChannel("DiscoveryChannel.fr", ["Discovery Channel"]),
            XmltvChannel("LaUne.be", ["La Une"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "FR| TV5 NEWS"),
            EpgChannelRef(channelId: 2, tvgId: nil, tvgName: nil, name: "FR| L'EQUIPE FHD"),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "FR| FRANCE INFO TV"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "FR| EUROPE 1"),
            EpgChannelRef(channelId: 5, tvgId: nil, tvgName: nil, name: "FR| B SMART"),
            // Même nom en France et en Suisse : la chaîne française.
            EpgChannelRef(channelId: 6, tvgId: nil, tvgName: nil, name: "FR| CANAL+ CINEMA(S) FHD"),
            EpgChannelRef(channelId: 7, tvgId: nil, tvgName: nil, name: "FR| SCIENCE & VIE TV"),
            EpgChannelRef(channelId: 8, tvgId: nil, tvgName: nil, name: "FR| TURBO"),
            EpgChannelRef(channelId: 9, tvgId: nil, tvgName: nil, name: "FR| NAT GEO HD"),
            EpgChannelRef(channelId: 10, tvgId: nil, tvgName: nil, name: "FR| PLANETE+ CI"),
            EpgChannelRef(channelId: 11, tvgId: nil, tvgName: nil, name: "FR| DISCOVERY FHD"),
            EpgChannelRef(channelId: 12, tvgId: nil, tvgName: nil, name: "BE| RTBF LA UNE"),
            EpgChannelRef(channelId: 13, tvgId: nil, tvgName: nil, name: "FR| TV5 MONDE FBS")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual(
            [1: "tv5mondeinfo.fr", 2: "lequipe21.fr", 3: "franceinfo.fr", 4: "europe1tv.fr", 5: "bsmarttv.fr", 6: "canalpluscinema.fr", 7: "scienceetvietv.fr", 8: "turbo2424.fr", 9: "nationalgeographic.fr", 10: "planetejustice.fr", 11: "discoverychannel.fr", 12: "laune.be", 13: "tv5monde.fr"],
            mapping
        )
    }

    func test_france_3_regional_editions_are_linked_whatever_their_spelling() {
        let guide = [XmltvChannel("France3.fr", ["France 3"]),
            XmltvChannel("France3BasseNormandie.fr", ["France 3 Basse-Normandie"]),
            XmltvChannel("France3HauteNormandie.fr", ["France 3 Haute-Normandie"]),
            XmltvChannel("France3LanguedocRoussillon.fr", ["France 3 Languedoc-Roussillon"]),
            XmltvChannel("France3ChampagneArdenne.fr", ["France 3 Champagne-Ardenne"]),
            XmltvChannel("France3NordPasDeCalais.fr", ["France 3 Nord-Pas-de-Calais"]),
            XmltvChannel("France3PoitouCharentes.fr", ["France 3 Poitou-Charentes"]),
            XmltvChannel("France3ProvenceAlpes.fr", ["France 3 Provence-Alpes"]),
            XmltvChannel("France3RhoneAlpes.fr", ["France 3 Rhône-Alpes"]),
            XmltvChannel("France3Alpes.fr", ["France 3 Alpes"]),
            // Écrit seulement par son identifiant.
            XmltvChannel("France3ParisIleDeFrance.fr", []),
            XmltvChannel("France3PaysDeLaLoire.fr", ["France 3 Pays de la Loire"]),
            XmltvChannel("France2.fr", ["France 2"])]
        // Les noms des photos, sans programme jusque-là.
        let names = [("FR| FRANCE 3 BNORMANDIE HD", "france3bassenormandie.fr"),
            ("FR| FRANCE 3 HAUTE-NORMANDIE FHD", "france3hautenormandie.fr"),
            ("FR| FRANCE 3 LANGUE-DOC HD", "france3languedocroussillon.fr"),
            ("FR| FRANCE 3 LANGUEDOC-ROUSILLON FHD", "france3languedocroussillon.fr"),
            ("FR| FRANCE 3 CHAMP ARDENNE HD", "france3champagneardenne.fr"),
            ("FR| FRANCE 3 NORD PDC HD", "france3nordpasdecalais.fr"),
            ("FR| FRANCE 3 POITOUCHAR HD", "france3poitoucharentes.fr"),
            ("FR| FRANCE 3 POTOU-CHARENTES FHD", "france3poitoucharentes.fr"),
            ("FR| FRANCE 3 PROV ALPES HD", "france3provencealpes.fr"),
            ("FR| FRANCE 3 RHONES-ALPES FHD", "france3rhonealpes.fr"),
            ("FR| FRANCE 3 ALPES FHD", "france3alpes.fr"),
            ("FR| FRANCE 3 PARIS IDF HD", "france3parisiledefrance.fr"),
            ("FR| FRANCE 3 Pays de Loire FHD", "france3paysdelaloire.fr"),
            // Antenne absente du guide : le programme national, le même hors décrochages.
            ("FR| FRANCE 3 PICARDIE FHD", "france3.fr"),
            ("FR| FRANCE 3 FHD", "france3.fr"),
            ("FR| FRANCE 2 FHD", "france2.fr")]
        let channels = names.enumerated().map { EpgChannelRef(channelId: $0.offset, tvgId: nil, tvgName: nil, name: $0.element.0) }

        let mapping = EpgImporter().match(channels, guide, [])

        for (index, entry) in names.enumerated() { XCTAssertEqual(entry.1, mapping[index], entry.0) }
    }

    func test_le_figaro_tv_ile_de_france_is_linked_under_its_names() {
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "FR| LE FIGARO TV IDF HD"),
            EpgChannelRef(channelId: 2, tvgId: nil, tvgName: nil, name: "FR| LE FIGARO IDF FHD")]
        let importer = EpgImporter()
        // Guide à jour, ou resté à l'ancien nom de la chaîne.
        for guide in [XmltvChannel("LeFigaroTVIDF.fr", ["Le Figaro TV Île-de-France"]), XmltvChannel("BFMParis.fr", ["BFM Paris Île-de-France"])] {
            let other = XmltvChannel("BFMTV.fr", ["BFM TV"])
            XCTAssertEqual([1: guide.id.lowercased(), 2: guide.id.lowercased()], importer.match(channels, [other, guide], []), guide.id)
        }
    }

    func test_a_name_that_only_looks_like_a_guide_channel_is_left_without_guide() {
        let guide = [XmltvChannel("InfoTV.af", ["InfoTV"]),
            XmltvChannel("Arte.fr", ["Arte"]),
            XmltvChannel("France2.fr", ["France 2"]),
            XmltvChannel("France24.fr", ["France 24"]),
            XmltvChannel("Europe1TV.fr", ["Europe 1 TV"]),
            XmltvChannel("TV5Monde.fr", ["TV5 Monde"]),
            XmltvChannel("EvasionCanada.ca", ["Evasion Channel"]),
            XmltvChannel("EvasionAfrique.af", ["Evasion TV"])]
        let channels = [// « La chaîne info » (LCI) : pas « Info TV ».
            EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "FR| LA CHAINE INFO"),
            EpgChannelRef(channelId: 2, tvgId: nil, tvgName: nil, name: "FR| ARTE CONCERT"),
            // Les numéros ne se collent pas : « 2 » puis « 4K » n'est pas « 24 ».
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "FR| FRANCE 2 4K"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "FR| EUROPE 2"),
            EpgChannelRef(channelId: 5, tvgId: nil, tvgName: nil, name: "FR| TV5 MONDE CINEMA"),
            // Deux chaînes étrangères du même nom, aucune française : dans le doute, rien.
            EpgChannelRef(channelId: 6, tvgId: nil, tvgName: nil, name: "FR| EVASION")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual([3: "france2.fr"], mapping)
    }

    func test_ligue_1_match_channels_of_a_provider_are_linked_to_the_numbered_guide_channels() {
        let guide = [XmltvChannel("Ligue1Plus.fr", ["Ligue 1+"]),
            XmltvChannel("Ligue1Plus4.fr", ["Ligue 1+ 4"]),
            XmltvChannel("Ligue1Plus5.fr", ["Ligue 1+ 5"])]
        let channels = [EpgChannelRef(channelId: 1, tvgId: nil, tvgName: nil, name: "LIGUE 1+| MATCH 5 (2 AUDIOS)"),
            EpgChannelRef(channelId: 2, tvgId: nil, tvgName: nil, name: "LIGUE 1+| MATCH 4 FR (1 AUDIO StadiumFX)"),
            EpgChannelRef(channelId: 3, tvgId: nil, tvgName: nil, name: "FR| LIGUE 1+ LA CHAINE 4K"),
            EpgChannelRef(channelId: 4, tvgId: nil, tvgName: nil, name: "LIGUE 1+| MATCH 8 (FHD)"),
            // Affiche du dimanche soir : sur la chaîne principale.
            EpgChannelRef(channelId: 5, tvgId: nil, tvgName: nil, name: "LIGUE 1+| MATCH DU DIMANCHE SOIR (HD)"),
            // Pas une chaîne du guide : laissés sans guide.
            EpgChannelRef(channelId: 6, tvgId: nil, tvgName: nil, name: "LIGUE 1+| MULTIPLEX"),
            EpgChannelRef(channelId: 7, tvgId: nil, tvgName: nil, name: "LIGUE 1+| MATCH DU JOUR")]

        let mapping = EpgImporter().match(channels, guide, [])

        XCTAssertEqual([1: "ligue1plus5.fr", 2: "ligue1plus4.fr", 3: "ligue1plus.fr", 5: "ligue1plus.fr"], mapping)
    }

    func test_matches_channels_by_id_then_by_name_and_filters_programmes() throws {
        let (result, programmes) = try run(xml)

        XCTAssertEqual([1: "tf1.fr", 2: "france2.fr", 3: "arte.fr"], result.mapping)
        XCTAssertEqual(Set(["Journal & météo", "Film", "Sans fin 1", "Doc"]), Set(programmes.map { $0.title }))
        XCTAssertEqual(4, result.programmeCount)
        XCTAssertEqual(1, result.skippedProgrammes)

        let news = programmes.first { $0.title == "Journal & météo" }!
        XCTAssertEqual("Infos du jour", news.description)
        XCTAssertEqual("News, Météo", news.category)
        XCTAssertEqual("tf1.fr", news.epgChannelId)
        // Image du programme, quand le guide en donne une.
        XCTAssertEqual("https://images.example/journal.jpg", news.imageUrl)
        XCTAssertEqual(nil, programmes.first { $0.title == "Film" }!.imageUrl)
    }

    func test_missing_stop_times_come_from_the_next_programme_and_are_never_invented() throws {
        let (_, programmes) = try run(xml)

        let first = programmes.first { $0.title == "Sans fin 1" }!
        XCTAssertEqual(now - 3_600_000, first.startMillis)
        XCTAssertEqual(now + 3_600_000, first.stopMillis) // début de « Sans fin 2 »
        // « Sans fin 2 » n'a ni fin ni programme suivant : ignoré plutôt que doté d'une durée fictive.
        XCTAssertTrue(!programmes.contains { $0.title == "Sans fin 2" })
    }

    func test_channels_already_covered_by_a_previous_guide_are_skipped() throws {
        let (result, programmes) = try run(xml, excluded: ["tf1.fr"])

        XCTAssertNil(result.mapping[1])
        XCTAssertTrue(!programmes.contains { $0.epgChannelId == "tf1.fr" })
    }

    func test_guide_without_channel_declarations_falls_back_to_tvg_ids() throws {
        let (result, programmes) = try run(
            #"<tv><programme start="20240101120000" stop="20240101130000" channel="TF1.fr"><title>X</title></programme></tv>"#
        )

        XCTAssertEqual([1: "tf1.fr"], result.mapping)
        XCTAssertEqual(1, programmes.count)
    }

    func test_non_xmltv_documents_are_rejected() throws {
        XCTAssertThrowsError(try run("<html><body>Not found</body></html>")) { error in
            XCTAssertEqual(XmltvError.invalid, error as? XmltvError)
        }
    }

    func test_xmltv_time_parsing() {
        XCTAssertEqual(now, XmltvTime.parse("20240101120000 +0000"))
        XCTAssertEqual(now, XmltvTime.parse("20240101130000 +0100"))
        XCTAssertEqual(now, XmltvTime.parse("20240101063000-0530"))
        XCTAssertEqual(now, XmltvTime.parse("202401011200"))
        XCTAssertEqual(now, XmltvTime.parse("20240101120000 Z"))
        XCTAssertEqual(now, XmltvTime.parse("20240101130000 +01:00"))
        XCTAssertEqual(now, XmltvTime.parse(" 20240101120000 utc "))
        XCTAssertEqual(now, XmltvTime.parse("20240101120000GMT"))
        XCTAssertNil(XmltvTime.parse("2024010"))
        XCTAssertNil(XmltvTime.parse("202401011200000"))
        XCTAssertNil(XmltvTime.parse("20240101120000 +01"))
        XCTAssertNil(XmltvTime.parse("20240101120000 +0100 x"))
        XCTAssertEqual(951_825_600_000, XmltvTime.parse("20000229120000 +0000")) // année bissextile
        XCTAssertNil(XmltvTime.parse("20241301120000"))
        XCTAssertNil(XmltvTime.parse("hier"))
        XCTAssertNil(XmltvTime.parse(nil))
    }

    func test_name_normalization_ignores_accents_case_and_punctuation() {
        XCTAssertEqual("artehd", EpgImporter.normalizeName("  Arté  H.D "))
        XCTAssertEqual(EpgImporter.normalizeName("France 2"), EpgImporter.normalizeName("FRANCE-2"))
    }

    func test_production_year_is_read_from_the_date_element() {
        let xml = """
            <tv>
              <programme start="20240101120000 +0000" stop="20240101130000 +0000" channel="a"><title>Film</title><date>1999</date></programme>
              <programme start="20240101130000 +0000" stop="20240101140000 +0000" channel="a"><title>Doc</title><date>20230514</date></programme>
              <programme start="20240101140000 +0000" stop="20240101150000 +0000" channel="a"><title>Sans date</title><date>bientôt</date></programme>
            </tv>
            """
        var years: [Int?] = []
        try! XmltvReader().read(data: Data(xml.utf8)) { item in
            if case .programme(let programme) = item { years.append(programme.year) }
        }
        XCTAssertEqual([1999, 2023, nil], years)
    }

    func test_unknown_genres_are_not_kept() {
        let xml = """
            <tv>
              <programme start="20240101120000 +0000" stop="20240101130000 +0000" channel="a"><title>Enquêtes</title><category>Inconnu</category></programme>
              <programme start="20240101130000 +0000" stop="20240101140000 +0000" channel="a"><title>Doc</title><category>Unknown</category><category>Documentaire</category></programme>
            </tv>
            """
        var genres: [String?] = []
        try! XmltvReader().read(data: Data(xml.utf8)) { item in
            if case .programme(let programme) = item { genres.append(programme.category) }
        }
        XCTAssertEqual([nil, "Documentaire"], genres)
    }
}
