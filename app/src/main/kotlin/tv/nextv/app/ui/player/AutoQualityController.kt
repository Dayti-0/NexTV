package tv.nextv.app.ui.player

import android.content.res.Resources
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import tv.nextv.app.AppContainer
import tv.nextv.app.R
import tv.nextv.app.data.db.ChannelEntity
import tv.nextv.app.data.db.providerId
import tv.nextv.core.model.ContentKind
import tv.nextv.core.model.StreamQuality
import tv.nextv.core.model.StreamSupport
import tv.nextv.core.stream.QualityOption
import tv.nextv.core.stream.QualitySwitcher
import tv.nextv.core.stream.QualityTarget

/**
 * Qualité automatique d'une chaîne proposée en plusieurs versions (SD, HD, FHD, 4K) : version de
 * départ (réglages, dernière qui a fonctionné), passage à une version inférieure sur erreur,
 * blocage ou images perdues, retour à une meilleure quand le débit le permet. Playlists réunies : la même qualité chez l'autre
 * fournisseur passe avant une qualité inférieure.
 */
internal class AutoQualityController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<PlayerUiState>,
    private val session: PlaybackSession,
    private val resources: Resources,
    private val host: Host,
) {
    /** Ce que la qualité automatique demande à l'écran du lecteur. */
    interface Host {
        /** Lit cette autre version de la chaîne, avec [notice] (« Qualité réduite : HD »…). */
        suspend fun playVariant(variant: ChannelEntity, notice: String?)
    }

    private var switcher: QualitySwitcher? = null

    /** Qualité que l'appareil n'a pas su décoder (images perdues), retenue d'une chaîne à l'autre. */
    private var decoderCeilingRank: Int? = null

    private var workingQualityJob: Job? = null

    /** Versions de la chaîne en cours (vide : une seule version). */
    private var options: List<QualityOption> = emptyList()

    /** Prochaine ouverture sans la qualité retenue : la qualité visée vient d'être changée. */
    private var skipRemembered = false

    /** Versions du son de la chaîne en cours (chaînes rassemblées : normal, Dolby Digital, double audio), vide : une seule. */
    var soundVersions: List<Int> = emptyList()
        private set

    /** Qualités proposées par la chaîne en cours (voir [qualityKey]), la meilleure d'abord ; vide : une seule version. */
    var qualityVersions: List<String> = emptyList()
        private set

    /** Qualité choisie à la main pour la chaîne en cours (options du lecteur), `null` : qualité automatique. */
    var lockedQuality: String? = null
        private set

    /** La chaîne en cours a plusieurs versions (qualités). */
    val hasVersions: Boolean get() = options.size > 1

    /** Version de départ choisie pour la chaîne en cours (`null` : une seule version). */
    val currentChannelId: Long? get() = switcher?.current?.channelId

    /**
     * Versions de la chaîne [primary] et version de départ : la dernière qualité qui a fonctionné,
     * dans la limite de la qualité visée (réglages).
     *
     * @return version par laquelle commencer.
     */
    suspend fun prepare(requested: ChannelEntity, primary: ChannelEntity, isLive: Boolean): Long {
        val start = channelStart(container, requested, primary, isLive, useRemembered = !skipRemembered)
        val options = start.options
        skipRemembered = false
        openFailures.clear()
        stillVersions.clear()
        brokenJob?.cancel()
        soundVersions = start.sounds
        lockedQuality = start.lockedQuality
        this.options = if (options.size > 1) options else emptyList()
        qualityVersions = this.options.sortedByDescending { StreamQuality.rankOf(it.quality) }.map { qualityKey(it.quality) }.distinct()
            .takeIf { it.size > 1 }.orEmpty()
        val startId = start.startId
        broken = start.broken
        switcher = if (options.size > 1) {
            // Qualité choisie à la main, ou qualité automatique coupée : la qualité ne change pas, seul le fournisseur peut changer.
            (if (start.autoQuality) null else betweenProviders(options, startId)) ?: QualitySwitcher(
                options,
                startId,
                enabled = start.autoQuality,
                clock = System::currentTimeMillis,
                decoderCeilingRank = decoderCeilingRank,
                maxRank = start.qualityTarget.maxRank(options),
                broken = start.broken,
            )
        } else {
            null
        }
        return startId
    }

    /** Versions de la chaîne en cours notées en panne à son ouverture. */
    private var broken: Set<Long> = emptySet()

    /**
     * Playlists réunies : passage d'un fournisseur à l'autre sans changer la qualité de la version [startId]. `null` : un seul
     * fournisseur a cette qualité.
     */
    private fun betweenProviders(options: List<QualityOption>, startId: Long): QualitySwitcher? {
        val quality = options.firstOrNull { it.channelId == startId }?.quality
        val same = options.filter { it.quality == quality }
        if (same.distinctBy { it.provider }.size < 2) return null
        return QualitySwitcher(same, startId, clock = System::currentTimeMillis, broken = broken)
    }

    /** Lecture sans choix de version (replay) : pas de qualité automatique. */
    fun reset() {
        switcher = null
        options = emptyList()
        soundVersions = emptyList()
        qualityVersions = emptyList()
        lockedQuality = null
    }

    /**
     * Qualité choisie à la main pour la chaîne en cours ([key], `null` : automatique), gardée jusqu'à la fermeture de
     * l'application. Vrai si la chaîne doit être rouverte : la version en cours ([playing]) n'est pas celle demandée, ou
     * la qualité automatique revient. Sinon la version en cours reste, sans plus jamais changer de qualité.
     */
    fun lock(primary: ChannelEntity, key: String?, playing: ChannelEntity?): Boolean {
        val lockKey = container.lockedQualityKey(primary.sourceId, primary.itemKey)
        if (key == null) container.lockedQualities.remove(lockKey) else container.lockedQualities[lockKey] = key
        val wasLocked = lockedQuality != null
        lockedQuality = key
        if (key == null) return wasLocked
        val sameVersion = playing != null && qualityKey(StreamQuality.entries.firstOrNull { it.name == playing.quality }) == key
        if (!sameVersion) return true
        // Même version : plus de qualité automatique pour elle (l'autre fournisseur reste essayé si elle s'arrête).
        switcher = betweenProviders(options, playing.id)?.also { it.onReady() }
        workingQualityJob?.cancel()
        return false
    }

    /**
     * Qualité visée changée pendant la lecture (menu Options) : vrai si la chaîne en cours a une
     * version qui y correspond mieux que [playingId]. Sa prochaine ouverture part alors de la
     * qualité visée, sans la dernière qualité qui a fonctionné.
     */
    fun changesVersion(target: QualityTarget, playingId: Long?): Boolean {
        if (options.size <= 1) return false
        val best = options.maxBy { StreamQuality.rankOf(it.quality) }.channelId
        if (target.start(options, best) == playingId) return false
        skipRemembered = true
        return true
    }

    /**
     * Versions de la chaîne en cours qui n'ont pas pu s'ouvrir (avant d'avoir joué). Notées en panne seulement si une
     * autre version joue ensuite sur le même serveur ([confirmBroken]) : sinon c'était le serveur ou la connexion.
     */
    private val openFailures = mutableListOf<ChannelEntity>()
    private var brokenJob: Job? = null

    /** La version [variant] n'a pas pu s'ouvrir. */
    fun noteOpenFailure(variant: ChannelEntity?) {
        if (variant == null || variant.kind != ContentKind.LIVE.name || variant.variantKey.isEmpty()) return
        if (openFailures.none { it.id == variant.id }) openFailures += variant
        noteTrouble(variant)
    }

    /** Playlists réunies : le fournisseur de [variant] n'a pas pu l'ouvrir (voir [tv.nextv.core.stream.ProviderTroubles]). */
    private fun noteTrouble(variant: ChannelEntity?) {
        if (variant != null && variant.originId != 0L) container.providerTroubles.failed(variant.providerId, variant.variantKey)
    }

    /**
     * Versions de la chaîne en cours qui ont montré une image d'attente fixe au lieu de la chaîne
     * ([tv.nextv.core.stream.StillPicture]) : notées en panne seulement quand une autre version de la même chaîne montre
     * ensuite une image qui bouge ([onPictureMoves]) ; si toutes montrent la même image fixe, c'est la chaîne qui est
     * arrêtée, rien n'est noté.
     */
    private val stillVersions = mutableListOf<ChannelEntity>()

    /** La version [variant] montre une image fixe depuis son ouverture. */
    fun noteStill(variant: ChannelEntity?) {
        if (variant == null || variant.kind != ContentKind.LIVE.name || variant.variantKey.isEmpty()) return
        if (stillVersions.none { it.id == variant.id }) stillVersions += variant
    }

    /** Versions de la chaîne en cours qui ont montré un écran d'attente depuis son ouverture. */
    val waitingVersions: Int get() = stillVersions.size

    /**
     * Écran d'attente à la place de la chaîne : autre version, si elle existe. @return vrai si elle est lancée.
     * @param sameQuality seulement la même qualité chez un autre fournisseur (playlists réunies) : la chaîne d'un match y est essayée
     *   avant de passer à la suivante.
     */
    fun onWaitingScreen(sameQuality: Boolean = false): Boolean {
        val decision = switcher?.onWaitingScreen(sameQuality)
        if (decision !is QualitySwitcher.Decision.Switch) return false
        switchTo(decision, R.string.player_quality_waiting, R.string.player_provider_waiting)
        return true
    }

    /**
     * Version qui ne s'ouvre pas : la même qualité chez un autre fournisseur, s'il en reste une à essayer (playlists réunies).
     * @return vrai si elle est lancée.
     */
    fun onProviderFailure(): Boolean {
        val decision = switcher?.onProviderFailure()
        if (decision !is QualitySwitcher.Decision.Switch) return false
        noteOpenFailure(session.playing)
        switchTo(decision)
        return true
    }

    /**
     * Toutes les versions montrent un écran d'attente : la chaîne elle-même est arrêtée, rien à noter. Retour à la première,
     * pour qu'elle reprenne dans sa qualité.
     */
    fun returnToFirstVersion() {
        val first = stillVersions.firstOrNull()
        stillVersions.clear()
        val decision = first?.let { switcher?.returnTo(it.id) }
        if (decision is QualitySwitcher.Decision.Switch) switchTo(decision, noticeRes = null)
    }

    /** L'image de [variant] bouge : les versions de la même chaîne restées sur une image fixe sont notées en panne. */
    fun onPictureMoves(variant: ChannelEntity?) {
        if (variant == null) return
        val failed = stillVersions.filter { it.variantKey == variant.variantKey && it.id != variant.id && it.streamUrl != variant.streamUrl }
        stillVersions.clear()
        if (failed.isEmpty()) return
        container.logger.info(TAG, "Versions sur une image d'attente notées en panne : ${failed.joinToString { it.quality ?: "?" }} (${variant.quality} joue)")
        scope.launch {
            container.settings.markBrokenVersions(
                variant.sourceId, failed.map(::brokenVersionKey), broken = true, forMillis = EVENING_MILLIS,
            )
        }
    }

    /** Passage à un autre serveur : les échecs venaient sans doute du serveur, pas des versions. */
    fun forgetOpenFailures() {
        openFailures.clear()
        brokenJob?.cancel()
    }

    /**
     * Version [variant] qui joue quelques secondes sans erreur : les versions de la chaîne qui ne s'étaient pas ouvertes
     * juste avant sont notées en panne (la chaîne ne commencera plus par elles), et [variant] n'est plus en panne si elle
     * l'était (choisie à la main, ou essayée en dernier recours).
     */
    private fun confirmBroken(variant: ChannelEntity) {
        brokenJob?.cancel()
        if (variant.kind != ContentKind.LIVE.name || variant.variantKey.isEmpty()) return
        brokenJob = scope.launch {
            delay(BROKEN_CONFIRM_MILLIS)
            // Encore en chargement : laissé un peu plus (démarrage lent), sans rien noter si elle ne joue toujours pas.
            var waited = 0L
            while (state.value.buffering && waited < BROKEN_CONFIRM_MILLIS) {
                delay(1_000)
                waited += 1_000
            }
            if (session.playing?.id != variant.id || state.value.error != null || state.value.buffering) return@launch
            container.providerTroubles.played(variant.providerId)
            val failed = openFailures.filter { it.id != variant.id && it.streamUrl != variant.streamUrl }
            openFailures.clear()
            if (failed.isNotEmpty()) {
                container.logger.info(TAG, "Versions en panne notées : ${failed.joinToString { it.quality ?: "?" }} (${variant.quality} joue)")
                // Autre fournisseur : c'est peut-être tout son serveur qui est en panne, pas cette version.
                val (own, elsewhere) = failed.partition { it.providerId == variant.providerId }
                container.settings.markBrokenVersions(variant.sourceId, own.map(::brokenVersionKey), broken = true)
                container.settings.markBrokenVersions(variant.sourceId, elsewhere.map(::brokenVersionKey), broken = true, forMillis = EVENING_MILLIS)
            }
            container.settings.markBrokenVersions(variant.sourceId, listOf(brokenVersionKey(variant)), broken = false)
        }
    }

    /** Version qui joue sans erreur une minute durant : la chaîne commencera par elle la prochaine fois. */
    fun rememberWhenStable(variant: ChannelEntity) {
        confirmBroken(variant)
        workingQualityJob?.cancel()
        val quality = variant.quality
        if (switcher == null || lockedQuality != null || quality == null || variant.kind != ContentKind.LIVE.name || variant.variantKey.isEmpty()) return
        workingQualityJob = scope.launch {
            delay(WORKING_QUALITY_MILLIS)
            if (session.playing?.id == variant.id && state.value.error == null) {
                container.settings.rememberWorkingQuality(variant.sourceId, variant.variantKey, quality)
            }
        }
    }

    fun onBufferingStarted() {
        switcher?.onBufferingStarted()
    }

    fun onReady() {
        switcher?.onReady()
    }

    /** Pause, retour en arrière, retour au direct, saut : le chargement qui suit ne compte pas comme une coupure. */
    fun onUserRestart() {
        switcher?.onUserRestart()
    }

    /**
     * Surveillance de la lecture : [dropped] images perdues depuis le dernier passage (l'appareil ne
     * suit pas cette qualité), puis débit mesuré (blocage, ou retour à une meilleure qualité).
     */
    fun check(dropped: Int) {
        // L'appareil ne suit pas cette qualité (4K sur une petite box…) : version inférieure si elle existe.
        if (dropped > 0) {
            val decision = switcher?.onDroppedFrames(dropped)
            if (decision is QualitySwitcher.Decision.Switch) {
                decoderCeilingRank = switcher?.decoderCeilingRank
                switchTo(decision)
                return
            }
        }
        val estimate = state.value.bandwidthMbps?.let { (it * 1_000_000).toLong() }
        val opening = switcher?.hasPlayed == false
        val decision = switcher?.evaluate(estimate)
        if (decision !is QualitySwitcher.Decision.Switch) return
        if (opening && decision.reason == QualitySwitcher.Reason.BUFFERING) noteTrouble(session.playing)
        switchTo(decision)
    }

    /** Lecture impossible : autre version de la même chaîne, de qualité inférieure, si elle existe. @return vrai si elle est lancée. */
    fun onError(): Boolean {
        val decision = switcher?.onError()
        if (decision !is QualitySwitcher.Decision.Switch) return false
        switchTo(decision)
        return true
    }

    private fun switchTo(
        decision: QualitySwitcher.Decision.Switch,
        noticeRes: Int? = when (decision.reason) {
            QualitySwitcher.Reason.UPGRADE -> R.string.player_quality_up
            QualitySwitcher.Reason.DECODER -> R.string.player_quality_decoder
            QualitySwitcher.Reason.ERROR, QualitySwitcher.Reason.BUFFERING -> R.string.player_quality_down
        },
        /** Message quand la version suivante vient d'un autre fournisseur (playlists réunies) ; `null` : [noticeRes]. */
        providerRes: Int? = when (decision.reason) {
            QualitySwitcher.Reason.ERROR -> R.string.player_provider_down
            QualitySwitcher.Reason.BUFFERING -> R.string.player_provider_slow
            QualitySwitcher.Reason.UPGRADE, QualitySwitcher.Reason.DECODER -> null
        },
    ) {
        val notice = noticeRes?.let {
            resources.getString(it, decision.option.quality?.label ?: resources.getString(R.string.player_quality_unknown))
        }
        val left = session.playing
        container.logger.info(TAG, "Qualité ${decision.reason} → ${decision.option.quality}")
        scope.launch {
            val variant = container.channelDao.get(decision.option.channelId) ?: return@launch
            val elsewhere = if (noticeRes == null || providerRes == null) null else providerNotice(providerRes, left, variant)
            host.playVariant(variant, elsewhere ?: notice)
        }
    }

    /** « King ne répond pas : lecture par Atlas » ; `null` si [next] vient du même fournisseur que la version quittée. */
    private suspend fun providerNotice(res: Int, left: ChannelEntity?, next: ChannelEntity): String? {
        if (left == null || left.providerId == next.providerId) return null
        val from = container.sourceRepository.getSource(left.providerId)?.name ?: return null
        val to = container.sourceRepository.getSource(next.providerId)?.name ?: return null
        // Qualité dite seulement si elle change aussi.
        val quality = StreamQuality.entries.firstOrNull { it.name == next.quality }?.label?.takeIf { next.quality != left.quality }
        return resources.getString(res, from, if (quality == null) to else resources.getString(R.string.player_provider_quality, to, quality))
    }

    private companion object {
        const val TAG = "Player"
        const val WORKING_QUALITY_MILLIS = 60_000L
        const val BROKEN_CONFIRM_MILLIS = 8_000L

        /**
         * « Momentanément indisponible », ou serveur d'un des fournisseurs réunis en panne : la version n'est écartée que pour la
         * soirée, pas une semaine comme une version morte.
         */
        const val EVENING_MILLIS = 12 * 60 * 60_000L
    }
}

/**
 * Versions d'une chaîne (vide : une seule) et celle par laquelle l'ouvrir, avec les réglages qui l'ont choisie.
 * [sounds] : versions du son proposées (son des versions, voir QualityParser), vide quand il n'y en a qu'une.
 */
internal class ChannelStart(
    val options: List<QualityOption>,
    val startId: Long,
    val autoQuality: Boolean,
    val qualityTarget: QualityTarget,
    val sounds: List<Int> = emptyList(),
    /** Qualité choisie à la main pour la chaîne (voir AppContainer.lockedQualities), `null` : automatique. */
    val lockedQuality: String? = null,
    /** Versions notées en panne (voir SettingsRepository.brokenVersions) : ni départ, ni remontée vers elles. */
    val broken: Set<Long> = emptySet(),
)

/** Nom d'une qualité de version dans les choix du lecteur : celui de StreamQuality, "" pour une version sans mention. */
internal fun qualityKey(quality: StreamQuality?): String = quality?.name.orEmpty()

/**
 * Clé d'une version d'une chaîne pour la noter en panne : la chaîne et le numéro du flux (dernière partie de l'adresse,
 * « live/u/p/123.ts » → « 123 »), le même sur tous les serveurs du fournisseur et après une relecture de la playlist.
 */
internal fun brokenVersionKey(variant: ChannelEntity): String = brokenVersionKey(variant.variantKey, variant.streamUrl, variant.originId)

/** @param originId playlists réunies : fournisseur de la version (deux fournisseurs peuvent donner le même numéro à deux flux). */
internal fun brokenVersionKey(variantKey: String, streamUrl: String, originId: Long = 0): String {
    val path = streamUrl.substringBefore('?').substringBefore('#').trimEnd('/')
    val stream = path.substringAfterLast('/').substringBeforeLast('.').ifEmpty { path }
    return if (originId == 0L) "$variantKey|$stream" else "$variantKey|$originId:$stream"
}

/**
 * Version par laquelle ouvrir la chaîne [requested] (sa meilleure version : [primary]) : la dernière qualité qui a
 * fonctionné ([useRemembered]), dans la limite de la qualité visée, sans la 4K si l'écran ou le décodeur ne la suivent
 * pas, et parmi les versions du son choisi pour la chaîne (chaînes rassemblées, options du lecteur). La même pour
 * l'aperçu de l'accueil et le plein écran : sinon le plein écran ne peut pas reprendre le flux de l'aperçu (autre
 * adresse), il le rouvre.
 */
internal suspend fun channelStart(
    container: AppContainer,
    requested: ChannelEntity,
    primary: ChannelEntity,
    isLive: Boolean,
    useRemembered: Boolean = true,
): ChannelStart {
    val settings = container.settings
    val autoQuality = settings.autoQuality.first()
    val variants = if (isLive && primary.variantKey.isNotEmpty()) container.channelDao.variants(primary.sourceId, primary.variantKey) else emptyList()
    // 4K écartée quand l'écran ou le décodeur ne la suivent pas (image saccadée), ou masquée dans les réglages.
    val uhdAllowed = !settings.hideUhd.first() && container.playerFactory.supportsUhd
    val usable = variants.filter { it.streamSupport != StreamSupport.UNSUPPORTED.name }
        .let { all -> if (uhdAllowed) all else all.filter { it.quality != StreamQuality.UHD.name }.ifEmpty { all } }
    // Chaînes rassemblées : versions du son normal, Dolby Digital ou double audio. Une fois l'une choisie pour la
    // chaîne, seules ses versions sont lues (la qualité automatique ne passe pas à un autre son).
    val sounds = usable.map { it.audio }.distinct().sorted().takeIf { it.size > 1 }.orEmpty()
    val chosenSound = if (sounds.isEmpty()) null else settings.channelSound(primary.sourceId, primary.itemKey)?.takeIf { it in sounds }
    val chosen = usable.filter { chosenSound == null || it.audio == chosenSound }
    val options = chosen.map { QualityOption(it.id, StreamQuality.entries.firstOrNull { q -> q.name == it.quality }, provider = it.originId) }
    // Versions qui ne s'ouvrent pas (notées les fois précédentes) : la chaîne ne commence plus par elles.
    val broken = if (chosen.size > 1) {
        val keys = settings.brokenVersions(primary.sourceId)
        chosen.filter { brokenVersionKey(primary.variantKey, it.streamUrl, it.originId) in keys }.map { it.id }.toSet()
            .takeIf { it.size < chosen.size }.orEmpty()
    } else {
        emptySet()
    }

    // Playlists réunies : la même qualité chez un autre fournisseur, si celui de la version [id] n'ouvre plus rien en ce moment, ou
    // si elle est notée en panne.
    fun atWorkingProvider(id: Long): Long {
        val start = options.firstOrNull { it.channelId == id }?.takeIf { it.provider != 0L } ?: return id
        val troubles = container.providerTroubles
        if (id !in broken && !troubles.down(start.provider)) return id
        return options.firstOrNull {
            it.quality == start.quality && it.provider != start.provider && it.channelId !in broken && !troubles.down(it.provider)
        }?.channelId ?: id
    }
    // Qualité choisie à la main dans les options du lecteur (jusqu'à la fermeture de l'application) : cette version,
    // sans qualité automatique ni qualité visée.
    val qualityTarget = settings.qualityTarget.first()
    if (options.size > 1) {
        val locked = container.lockedQualities[container.lockedQualityKey(primary.sourceId, primary.itemKey)]
        val lockedOptions = locked?.let { key -> options.filter { qualityKey(it.quality) == key } }.orEmpty()
        if (locked != null && lockedOptions.isNotEmpty()) {
            val startId = lockedOptions.firstOrNull { it.channelId == requested.id }?.channelId ?: lockedOptions.first().channelId
            return ChannelStart(options, atWorkingProvider(startId), autoQuality = false, qualityTarget, sounds, lockedQuality = locked, broken = if (options.any { it.provider != 0L }) broken else emptySet())
        }
    }
    // Chaîne ouverte sur sa meilleure version : départ par la qualité qui a fonctionné la dernière fois.
    val remembered = if (autoQuality && requested.isPrimary && options.size > 1 && useRemembered) {
        settings.workingQuality(primary.sourceId, primary.variantKey)?.let { name -> StreamQuality.entries.firstOrNull { it.name == name } }
    } else {
        null
    }
    val rememberedStart = remembered?.let { quality ->
        val rank = StreamQuality.rankOf(quality)
        options.sortedByDescending { StreamQuality.rankOf(it.quality) }.firstOrNull { StreamQuality.rankOf(it.quality) <= rank }?.channelId
    }
    val preferredId = rememberedStart
        ?: if (options.any { it.channelId == requested.id }) requested.id else options.firstOrNull()?.channelId ?: requested.id
    // Qualité visée (réglages) : au plus HD, ou SD pour économiser la connexion.
    val targetId = if (options.size > 1) qualityTarget.start(options, preferredId) else preferredId
    // Version en panne : la meilleure qui marche à cette qualité ou en dessous (sinon au-dessus), dans l'ordre de la playlist.
    val startId = if (targetId in broken) {
        val rank = StreamQuality.rankOf(options.first { it.channelId == targetId }.quality)
        val working = options.filter { it.channelId !in broken }.sortedByDescending { StreamQuality.rankOf(it.quality) }
        (working.firstOrNull { StreamQuality.rankOf(it.quality) <= rank } ?: working.lastOrNull())?.channelId ?: targetId
    } else {
        targetId
    }
    return ChannelStart(options, atWorkingProvider(startId), autoQuality, qualityTarget, sounds, broken = broken)
}
