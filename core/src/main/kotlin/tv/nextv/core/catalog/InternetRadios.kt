package tv.nextv.core.catalog

import tv.nextv.core.model.Channel
import tv.nextv.core.model.ContentKind
import tv.nextv.core.stream.StreamUrlInspector
import java.text.Normalizer

/**
 * Radios ajoutées par l'appli aux chaînes en direct de la playlist :
 * - les **Web radios** ([all]), dans leur propre catégorie « Web radios » : radios sans publicité (service public, radios
 *   financées par leurs auditeurs, associatives ou de passionnés), rangées par genre. Elles servent aussi de musique pendant
 *   les pubs (réglage « Pendant les pubs ») ;
 * - les **grandes radios françaises** ([french]) absentes de la playlist, rangées avec ses radios (catégorie « Radios »).
 *
 * Chaque radio a son logo (logos officiels de Wikipédia ou des sites des radios) ; les radios de la playlist sans image
 * reçoivent le leur par [logoFor]. Flux vérifiés le 17/11/2026 (reggae) et le 18/11/2026 (le reste).
 */
object InternetRadios {

    /** Catégorie des Web radios ; [ChannelLineup] en fait la rubrique « Web radios », après les radios de la playlist. */
    const val GROUP = "Web radios"

    /** Ancien nom de la catégorie (0.2.176 à 0.2.178) : chaînes enregistrées avant la relecture de la playlist. */
    const val FORMER_GROUP = "Radios Internet"

    /** Catégorie des radios françaises ajoutées ; [ChannelLineup] les range avec les radios de la playlist. */
    const val FRENCH_GROUP = "Radios françaises"

    /**
     * Service qui donne le morceau en cours d'une radio dont le flux ne l'annonce pas (sinon : reconnaissance à l'écoute).
     */
    sealed interface TitleSource {
        /** Radio France (`api.radiofrance.fr/livemeta/pull/<station>`). */
        data class RadioFrance(val station: Int) : TitleSource

        /** Skyrock (`skyrock.fm/api/v3/player/onair/national`). */
        data object Skyrock : TitleSource

        /** Radio Nova et ses webradios (`nova.fr/radios-data/www.nova.fr/all.json`), reconnues à l'adresse de leur flux. */
        data class Nova(val stream: String) : TitleSource

        /** Les Indés Radios (Jazz Radio, M Radio, Générations…) : `https://<site>/lite/update_onair`, radio [radioId]. */
        data class Indes(val site: String, val radioId: String = "1") : TitleSource

        /** Europe 2, RFM (groupe Lagardère) : `https://<site>/cetait-quoi-ce-titre/history?idplayer=1&limit=1`. */
        data class Lagardere(val site: String) : TitleSource

        /** Radios hébergées par Radioking (Reggae.fr…) : `api.radioking.io/widgets/api/v1/radio/<id>/track/current`. */
        data class Radioking(val radioId: Int) : TitleSource

        /** Émission en cours d'une radio du groupe RTL (radio parlée : RTL) : `https://<site>/ws/live/live`. */
        data class RtlProgram(val site: String) : TitleSource
    }

    /**
     * @property key identifiant stable (réglage « radio pendant les pubs »).
     * @property genre genre affiché sous le nom (animations des radios, choix de la radio des pubs) ; il donne aussi les
     * couleurs de l'animation.
     * @property titles service qui donne le morceau en cours (leurs flux ne l'annoncent pas), `null` : reconnaissance.
     */
    data class Radio(
        val key: String,
        val name: String,
        val genre: String,
        val url: String,
        val logo: String? = null,
        val titles: TitleSource? = null,
    )

    private const val FIP_LOGO = "https://thumb.wikimedia.org/wikipedia/commons/thumb/1/16/FIP_logo_2021.svg/330px-FIP_logo_2021.svg.png"
    private const val MOUV_LOGO = "https://charte.radiofrance.fr/images/mouv/mouv-avatar.png"
    private const val NOVA_LOGO = "https://thumb.wikimedia.org/wikipedia/commons/thumb/b/ba/Radio_Nova_2024.svg/330px-Radio_Nova_2024.svg.png"
    private const val GROSSE_RADIO_LOGO = "https://upload.wikimedia.org/wikipedia/fr/3/31/Logo_GrosseRadio_300dpi.png"

    /** Web radios sans pub, par genre (rock et metal retirés le 18/11/2026 : pas du goût de l'utilisateur). */
    val all: List<Radio> = listOf(
        // Rap et hip-hop
        Radio("mouv", "Mouv'", "Rap", "https://icecast.radiofrance.fr/mouv-hifi.aac", MOUV_LOGO, titles = TitleSource.RadioFrance(6)),
        Radio("fip_hiphop", "FIP Hip-Hop", "Hip-hop", "https://icecast.radiofrance.fr/fiphiphop-hifi.aac", FIP_LOGO),
        Radio("west_coast", "West Coast G-Funk", "Hip-hop", "https://r.bgp.rodeo/listen/west_coast/radio.mp3"),
        Radio("sensi_hiphop", "Sensi Hip Hop", "Hip-hop", "https://sensihiphop.radioca.st/stream", "https://sensimedia.net/images/covers/logo.jpg"),
        // Groove, funk, soul
        Radio("fip_groove", "FIP Groove", "Groove, funk, soul", "https://icecast.radiofrance.fr/fipgroove-hifi.aac", FIP_LOGO, titles = TitleSource.RadioFrance(66)),
        Radio("dublab", "Dublab", "Groove, beats", "https://dublab.out.airtime.pro/dublab_a", "https://dublab.com/assets/icons/apple-touch-icon-180x180.png"),
        // Ska
        Radio("tonic_ska", "Tonic Ska Radio", "Ska", "https://eu10.fastcast4u.com/tonicska"),
        Radio(
            "boot_boy", "Boot Boy Radio", "Ska, rocksteady, soul", "https://streaming04.liveboxstream.uk/proxy/dwain?mp=/stream",
            "https://bootboyradio.net/wp-content/uploads/2021/02/cropped-900logosquare-192x192.jpg",
        ),
        // Reggae
        Radio("fip_reggae", "FIP Reggae", "Reggae", "https://icecast.radiofrance.fr/fipreggae-hifi.aac", FIP_LOGO, titles = TitleSource.RadioFrance(71)),
        Radio("soma_reggae", "SomaFM Heavyweight Reggae", "Reggae", "https://ice1.somafm.com/reggae-128-mp3", "https://somafm.com/img3/reggae400.jpg"),
        Radio("grosse_reggae", "La Grosse Radio Reggae", "Reggae", "https://hd.lagrosseradio.info/lagrosseradio-reggae-192.mp3", GROSSE_RADIO_LOGO),
        Radio(
            "reggae_fr", "Reggae.fr Webradio", "Reggae", "https://listen.radioking.com/radio/50473/stream/87415", "https://www.reggae.fr/apple-touch-icon.png",
            titles = TitleSource.Radioking(50473),
        ),
        Radio(
            "alpha_boys", "Alpha Boys School Radio", "Reggae, ska", "https://alphaboys-live.streamguys1.com/alphaboys.mp3",
            "https://static.wixstatic.com/media/a09246_cd77033704f5403988933c7f658ce6ad~mv2.png/v1/fill/w_300,h_300,lg_1,usm_0.66_1.00_0.01/a09246_cd77033704f5403988933c7f658ce6ad~mv2.png",
        ),
        // Électro, jazz, monde
        Radio("fip_electro", "FIP Electro", "Électro", "https://icecast.radiofrance.fr/fipelectro-hifi.aac", FIP_LOGO, titles = TitleSource.RadioFrance(74)),
        Radio("fip_jazz", "FIP Jazz", "Jazz", "https://icecast.radiofrance.fr/fipjazz-hifi.aac", FIP_LOGO, titles = TitleSource.RadioFrance(65)),
        Radio("fip_world", "FIP Monde", "Musiques du monde", "https://icecast.radiofrance.fr/fipworld-hifi.aac", FIP_LOGO, titles = TitleSource.RadioFrance(69)),
    )

    /**
     * Grandes radios françaises, ajoutées à la catégorie « Radios » quand la playlist ne les a pas déjà (NRJ, RTL, RFM,
     * RMC, Skyrock, Nostalgie, Europe 1 et 2… y sont). Flux officiels des radios.
     */
    val french: List<Radio> = listOf(
        Radio("rtl2", "RTL2", "Pop-rock", "https://icecast.rtl2.fr/rtl2-1-44-128", "https://www.rtl2.fr/apple-touch-icon.png"),
        Radio("fun", "Fun Radio", "Dance, hits", "https://icecast.funradio.fr/fun-1-44-128", "https://www.funradio.fr/apple-touch-icon.png"),
        Radio(
            "cherie", "Chérie FM", "Pop, love songs", "https://streaming.nrjaudio.fm/oubqggj25zuw",
            "https://upload.wikimedia.org/wikipedia/commons/e/ec/Ch%C3%A9rie_FM_logo_2012.png",
        ),
        Radio(
            "rire", "Rire & Chansons", "Humour", "https://streaming.nrjaudio.fm/ousguym4z85f",
            "https://players.nrjaudio.fm/live-metadata/player/img/player-files/rire/logos/640x640/RIRE-WR-Sketches.jpg",
        ),
        Radio(
            "generations", "Générations", "Rap, R&B", "https://generationfm.ice.infomaniak.ch/generationfm-high.mp3",
            "https://generations.fr/apple-touch-icon-120x120.png", titles = TitleSource.Indes("generations.fr"),
        ),
        Radio(
            "nova", "Radio Nova", "Groove, électro", "https://novazz.ice.infomaniak.ch/novazz-128.mp3", NOVA_LOGO,
            titles = TitleSource.Nova("https://novazz.ice.infomaniak.ch/novazz-128.mp3"),
        ),
        // Webradios de Nova qui collent aux goûts de l'utilisateur (hip-hop, reggae, soul).
        Radio(
            "nova_hiphop", "Nova Hip-Hop", "Hip-hop", "https://nova-odn.ice.infomaniak.ch/nova-odn-128.mp3", NOVA_LOGO,
            titles = TitleSource.Nova("https://nova-odn.ice.infomaniak.ch/nova-odn-128.mp3"),
        ),
        Radio(
            "nova_reggae", "Nova Reggae", "Reggae", "https://nova-reggae.ice.infomaniak.ch/nova-reggae-128.mp3", NOVA_LOGO,
            titles = TitleSource.Nova("https://nova-reggae.ice.infomaniak.ch/nova-reggae-128.mp3"),
        ),
        Radio(
            "nova_soul", "Nova Soul", "Soul, funk", "https://nova-soul.ice.infomaniak.ch/nova-soul-128.mp3", NOVA_LOGO,
            titles = TitleSource.Nova("https://nova-soul.ice.infomaniak.ch/nova-soul-128.mp3"),
        ),
        Radio(
            "fg", "Radio FG", "Électro, house", "http://radiofg.impek.com/fg",
            "https://thumb.wikimedia.org/wikipedia/fr/thumb/1/10/Logo_radio-fg-2019.svg/330px-Logo_radio-fg-2019.svg.png",
        ),
        Radio(
            "latina", "Latina", "Musiques latines", "https://start-latina.ice.infomaniak.ch/start-latina-high.mp3",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/f/fd/Logo_Latina.png/330px-Logo_Latina.png",
        ),
        Radio(
            "mradio", "M Radio", "Chanson française", "https://mfm.ice.infomaniak.ch/mfm-128.mp3", "https://mradio.fr/apple-touch-icon-120x120.png",
            titles = TitleSource.Indes("mradio.fr"),
        ),
        Radio(
            "alouette", "Alouette", "Pop, hits", "https://alouette.ice.infomaniak.ch/alouette-high.mp3",
            "https://thumb.wikimedia.org/wikipedia/fr/thumb/a/a4/Logo_station_Alouette.jpeg/330px-Logo_station_Alouette.jpeg",
        ),
        Radio(
            "jazz", "Jazz Radio", "Jazz", "https://jazzradio.ice.infomaniak.ch/jazzradio-high.aac", "https://www.jazzradio.fr/apple-touch-icon-120x120.png",
            titles = TitleSource.Indes("www.jazzradio.fr"),
        ),
        Radio(
            "tsf", "TSF Jazz", "Jazz", "https://tsfjazz.ice.infomaniak.ch/tsfjazz-high.mp3",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/c/cd/TSFJazz-2017.jpg/330px-TSFJazz-2017.jpg",
        ),
        Radio("fip", "FIP", "Éclectique", "https://icecast.radiofrance.fr/fip-hifi.aac", FIP_LOGO, titles = TitleSource.RadioFrance(7)),
        Radio(
            "inter", "France Inter", "Info, culture", "https://icecast.radiofrance.fr/franceinter-hifi.aac",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/a0/France_Inter_logo_2021.svg/330px-France_Inter_logo_2021.svg.png",
            titles = TitleSource.RadioFrance(1),
        ),
        Radio(
            "franceinfo", "franceinfo", "Info", "https://icecast.radiofrance.fr/franceinfo-hifi.aac",
            "https://www.francetvinfo.fr/assets/common/images/pwa/ios/120-0cfbd6d4.png", titles = TitleSource.RadioFrance(2),
        ),
        Radio(
            "culture", "France Culture", "Culture", "https://icecast.radiofrance.fr/franceculture-hifi.aac",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/d/d6/France_Culture_logo_2021.svg/330px-France_Culture_logo_2021.svg.png",
            titles = TitleSource.RadioFrance(5),
        ),
        Radio(
            "musique", "France Musique", "Classique", "https://icecast.radiofrance.fr/francemusique-hifi.aac",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/6/6c/France_Musique_logo_2021.svg/330px-France_Musique_logo_2021.svg.png",
            titles = TitleSource.RadioFrance(4),
        ),
        Radio(
            "classique", "Radio Classique", "Classique", "https://radioclassique.ice.infomaniak.ch/radioclassique-high.mp3",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/8/8f/Logo_Radio_Classique.svg/330px-Logo_Radio_Classique.svg.png",
        ),
        Radio(
            "sud", "Sud Radio", "Info, débats", "https://live.sudradio.fr/sudradio-mp3-128",
            "https://thumb.wikimedia.org/wikipedia/commons/thumb/0/03/Logo_Sud_Radio_2014.svg/330px-Logo_Sud_Radio_2014.svg.png",
        ),
        Radio("bfm_business", "BFM Business", "Économie", "https://audio.bfmtv.com/bfmbusiness_128.mp3", "https://www.bfmtv.com/android-icon-192x192.png"),
    )

    /** Logos des radios de la playlist qui n'en ont pas (nom ramené par [logoKey]). */
    private val PLAYLIST_LOGOS: Map<String, String> by lazy {
        mapOf(
        "nrj" to "https://cdn.uc.assets.prezly.com/b1be11c1-7593-48e0-b0d3-dfedd93ef5a2/-/preview/512x512/-/format/png/Newsroom%20Icon-NRJ.png",
        "rtl" to "https://www.rtl.fr/apple-touch-icon.png",
        "rfm" to "https://cdn-rfm.lanmedia.fr/apple-touch-icon-120x120.png",
        "rmc" to "https://rmc.bfmtv.com/apple-icon-228x228.png",
        "nostalgie" to "https://players.nrjaudio.fm/live-metadata/player/img/player-files/nosta/logos/640x640/P_Nostalgie_Premium_Logo_2023.png",
        "skyrock" to "https://thumb.wikimedia.org/wikipedia/fr/thumb/a/a4/Logo_Skyrock_FM_%281997%29.svg/330px-Logo_Skyrock_FM_%281997%29.svg.png",
        "europe1" to "https://thumb.wikimedia.org/wikipedia/commons/thumb/a/ae/Europe1_FLAT.png/330px-Europe1_FLAT.png",
        "europe2" to "https://thumb.wikimedia.org/wikipedia/commons/thumb/4/47/Europe_2_noir_2024.png/330px-Europe_2_noir_2024.png",
        "vibration" to "https://thumb.wikimedia.org/wikipedia/commons/thumb/e/e0/Logo_Vibration2018.png/330px-Logo_Vibration2018.png",
        ) + (all + french).mapNotNull { radio -> radio.logo?.let { logoKey(radio.name) to it } } + HOTMIX_LOGOS
    }

    /**
     * Radios Hotmix de la playlist (« HOTMIXRADIO HITS », « HOTMIXRADIO Dance ») : image de chaque radio sur le site
     * officiel (hotmixradio.com, relevé le 4/12/2026 : nom affiché | nom du flux « hotmix-<nom>-en-mp3 » → numéro de
     * l'image), retrouvée par l'un ou l'autre nom ; la playlist leur donnait un drapeau.
     */
    private val HOTMIX_LOGOS: Map<String, String> by lazy {
        val images = mapOf(
            "2000|2000" to 159, "2010|2010" to 160, "80|80" to 161, "90|90" to 162, "Acoustic Chill|acoustic" to 163,
            "Afro Beats|afro" to 164, "BBQ|bbq" to 165, "Baby|baby" to 166, "Ibiza Sunset|balear-vibes" to 167,
            "Blues|blues" to 169, "China|china" to 170, "Christmas|christmas" to 171,
            "Classic House|classic-house" to 172, "Classic Rap|classic-rap" to 173, "Classic Rock|classic-rock" to 174,
            "Classic Soul|classic-soul" to 175, "Classical|classical" to 176, "Cocktail Groove|cocktail-groove" to 177,
            "Cocktail Jazz|cocktail-jazz" to 178, "Cocktail Trendy|cocktail-trendy" to 179,
            "Country Hits|country-hits" to 182, "Dance|dance" to 184, "Deep House|deep" to 185,
            "Dinner Groove|dinner-groove" to 186, "Dinner Lounge|dinner-lounge" to 187, "Disco Fever|disco-fever" to 188,
            "Disco Funk|disco-funk" to 189, "Electro Dance|electro-dance" to 190, "Focus|focus" to 191,
            "Frenchy|frenchy" to 192, "Funk|funk" to 193, "Slow Morning|slow-morning" to 194, "Gold 60s-70s|gold" to 196,
            "Greece|greece" to 197, "Happy|happy" to 198, "Hard Rock|hard-rock" to 199, "Rap US|hiphop-us" to 200,
            "Hits|hits" to 201, "India|india" to 202, "Indie|indie" to 203, "Italia|italia" to 204, "Japan|japan" to 205,
            "Jazz|jazz" to 206, "K-Pop|k-pop" to 208, "Latino|latino" to 209, "LoFi|lofi" to 210, "Lounge|lounge" to 211,
            "Love|love" to 212, "Medina|medina" to 213, "Metal|metal" to 214, "Motown|motown" to 215,
            "Rooftop Vibes|rooftop-vibes" to 216, "Miami Drive|new" to 217, "Nu Disco|nu_disco" to 218,
            "Party Dance|party-dance" to 219, "On The Road|on-the-road" to 220, "Piano Bar|piano-bar" to 222,
            "Platinum 80s-00s|platinium" to 223, "Pop Rock|pop-rock" to 224, "R&B|rnb" to 225, "Reggae|reggae" to 226,
            "Rock|rock" to 227, "Salsa|salsa" to 228, "Spain|spain" to 231, "Good Vibes Office|sport-hits" to 232,
            "Sport|sport-plus" to 233, "Sunny|sunny" to 234, "Party|party" to 235, "Zen|zen" to 237,
            "Rap Français|rap" to 239,
            // Anciens noms des radios françaises de Hotmix.
            "Hip Hop" to 200, "Funky" to 193,
        )
        buildMap {
            for ((names, image) in images) {
                val url = "https://checkout.hotmixradio.com/web/image/hotmix.radio/$image/image_large/"
                for (name in names.split('|')) putIfAbsent(HOTMIX_KEY + logoKey(name), url)
            }
        }
    }

    /** Clé [logoKey] des radios Hotmix, suivie du nom de la radio (« hotmixradiohits »). */
    private const val HOTMIX_KEY = "hotmixradio"

    /** Mots qui ne changent pas la radio : « |FR| RFM RADIO », « SkyRock FM », « RADIO NOSTALGIE ». */
    private val RADIO_WORDS = Regex("""\b(radio|fm|hd|fhd|sd)\b""")
    private val PREFIX = Regex("""^\s*[|\[(]?\s*[A-Z]{2,3}\s*[|\])]\s*""")
    private val DIACRITICS = Regex("\\p{Mn}+")
    private val NON_ALPHANUMERIC = Regex("[^a-z0-9]+")

    /** Nom ramené à une clé de logo : sans pays, sans « radio » / « FM », sans accents ni séparateurs. */
    fun logoKey(name: String): String {
        val plain = Normalizer.normalize(PREFIX.replace(name, "").lowercase(), Normalizer.Form.NFD).let { DIACRITICS.replace(it, "") }
        return NON_ALPHANUMERIC.replace(RADIO_WORDS.replace(plain, " "), "")
    }

    /** Noms propres des radios connues (clé [logoKey]) : « |FR| EUROPE 1 RADIO » → « Europe 1 ». */
    private val PLAYLIST_NAMES: Map<String, String> by lazy {
        (all + french).associate { logoKey(it.name) to it.name } + mapOf(
            "nrj" to "NRJ",
            "rtl" to "RTL",
            "rfm" to "RFM",
            "rmc" to "RMC",
            "nostalgie" to "Nostalgie",
            "skyrock" to "Skyrock",
            "europe1" to "Europe 1",
            "europe2" to "Europe 2",
            "vibration" to "Vibration",
            "franceinter" to "France Inter",
            "franceinfo" to "franceinfo",
            "franceculture" to "France Culture",
            "francemusique" to "France Musique",
            "sudradio" to "Sud Radio",
        )
    }

    /** Nom propre d'une radio de la playlist d'après son nom, `null` si elle n'est pas connue. */
    fun properName(name: String): String? = PLAYLIST_NAMES[logoKey(name)]

    /** Logo d'une radio de la playlist d'après son nom, `null` si elle n'est pas connue. */
    fun logoFor(name: String): String? = PLAYLIST_LOGOS[logoKey(name).let { key ->
        // « HOTMIX RADIO HITS » (en deux mots : « radio » retiré) comme « HOTMIXRADIO HITS ».
        if (key.startsWith("hotmix") && !key.startsWith(HOTMIX_KEY)) HOTMIX_KEY + key.removePrefix("hotmix") else key
    }]

    /** Radio de l'appli de ce nom (genre, logo, numéro Radio France), `null` sinon. */
    fun byName(name: String?): Radio? = name?.let { n -> (all + french).firstOrNull { it.name == n } }

    /** Services du morceau en cours pour les radios de la playlist (clé [logoKey]). */
    private val PLAYLIST_TITLES: Map<String, TitleSource> = mapOf(
        "skyrock" to TitleSource.Skyrock,
        "europe2" to TitleSource.Lagardere("www.europe2.fr"),
        "rfm" to TitleSource.Lagardere("www.rfm.fr"),
        "rtl" to TitleSource.RtlProgram("www.rtl.fr"),
    )

    /** Service du morceau en cours d'une radio (de l'appli, ou de la playlist par son nom), `null` : aucun connu. */
    fun titlesFor(name: String?): TitleSource? = name?.let { byName(it)?.titles ?: PLAYLIST_TITLES[logoKey(it)] }

    /** Radio de cette liste lue à cette adresse, `null` sinon. */
    fun byUrl(url: String?): Radio? = url?.let { address -> (all + french).firstOrNull { it.url == address } }

    /**
     * Ces radios en chaînes en direct, aux places qui suivent [firstPosition] : les Web radios, puis les radios françaises
     * dont le nom ([logoKey]) n'est pas déjà parmi les chaînes de la playlist ([existingNames]).
     */
    fun channels(firstPosition: Int, existingNames: Collection<String> = emptyList()): List<Channel> {
        val existing = existingNames.mapTo(HashSet(), ::logoKey)
        val radios = all.map { it to GROUP } + french.filter { logoKey(it.name) !in existing }.map { it to FRENCH_GROUP }
        return radios.mapIndexed { index, (radio, group) ->
            Channel(
                position = firstPosition + index,
                name = radio.name,
                stream = StreamUrlInspector.inspect(radio.url, baseUrl = null),
                groupTitle = group,
                logoUrl = radio.logo,
                kind = ContentKind.LIVE,
                title = radio.name,
                variantKey = LiveVariants.key(QualityParser.parse(radio.name).variantKey),
            )
        }
    }
}
