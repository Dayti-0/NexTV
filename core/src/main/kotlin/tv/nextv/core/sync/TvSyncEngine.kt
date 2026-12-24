package tv.nextv.core.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import tv.nextv.core.log.Logger
import java.io.IOException
import java.security.KeyPair
import java.security.SecureRandom

/**
 * Page de dépôt commune (filebin) : fichiers lus et écrits par nom. Toutes les méthodes lèvent [IOException] sans
 * réseau, et [write] lève [SyncBinClosedException] sur une page fermée.
 */
interface SyncRelay {
    /** Fichiers de la page, nom → empreinte du contenu ; vide si la page n'existe pas (ou plus). */
    suspend fun list(bin: String): Map<String, String>

    /** Contenu d'un fichier ; `null` s'il n'existe pas. */
    suspend fun read(bin: String, name: String): ByteArray?

    suspend fun write(bin: String, name: String, bytes: ByteArray)

    suspend fun deleteFile(bin: String, name: String)

    suspend fun deleteBin(bin: String)
}

/** Page supprimée ou expirée : filebin refuse d'y écrire de nouveau (réponse 405). */
class SyncBinClosedException : IOException("Page fermée par filebin")

/** Éléments de la télé (favoris, réglages…) lus et modifiés sous les clés de [SyncKeys]. */
interface SyncLocal {
    suspend fun snapshot(): SyncSnapshot

    /**
     * Rend la télé conforme à [target] (valeurs en vigueur du document partagé) : seuls les éléments qui diffèrent de
     * [current] sont écrits. Une playlist d'une portée de [ignoredScopes] (retirée sur cette télé) n'est pas ajoutée.
     */
    suspend fun apply(target: Map<String, String>, current: SyncSnapshot, ignoredScopes: Set<String>): SyncApplied
}

/** Ce qu'une synchronisation a changé sur la télé. */
data class SyncApplied(val changes: Int = 0, val playlistsAdded: Int = 0, val activatedPlaylist: Long? = null) {
    operator fun plus(other: SyncApplied) =
        SyncApplied(changes + other.changes, playlistsAdded + other.playlistsAdded, activatedPlaylist ?: other.activatedPlaylist)
}

/** État gardé sur la télé entre deux synchronisations (et deux lancements). */
data class SyncState(
    val deviceId: String,
    val group: SyncGroup? = null,
    /** Numéro de la page du groupe en usage ([pageOf]) : on passe à la suivante quand filebin a fermé la page. */
    val generation: Int = 0,
    val document: SyncDocument = SyncDocument(),
    /** État de la télé laissé par la synchronisation précédente : ce qui a changé depuis vient d'ici. */
    val base: SyncSnapshot = SyncSnapshot(),
    /** Portées des playlists retirées de cette télé : jamais rajoutées par les autres. */
    val ignoredScopes: Set<String> = emptySet(),
    /** Télé qui vient de rejoindre le groupe, pas encore synchronisée. */
    val joining: Boolean = false,
    val uploadedDigest: String? = null,
    val uploadedAt: Long = 0,
    /** Autres télés du groupe, d'après leurs derniers dépôts. */
    val peers: List<SyncDevice> = emptyList(),
    val lastSyncAt: Long = 0,
    /**
     * Ancienne invitation permanente (jusqu'à 3.0.54) : dernier dépôt et page ([SyncPairing.legacyInviteBin]), et si elle
     * a été effacée de filebin ([legacyInviteRemoved]).
     */
    val inviteAt: Long = 0,
    val inviteGeneration: Int = 0,
    val legacyInviteRemoved: Boolean = false,
)

/** Lecture et écriture de [SyncState] sur l'appareil (appels bloquants, faits hors du fil principal). */
interface SyncStateStore {
    fun load(): SyncState?

    fun save(state: SyncState)
}

/** État affiché dans les réglages. */
data class SyncStatus(
    val linked: Boolean = false,
    val peers: List<SyncDevice> = emptyList(),
    val lastSyncAt: Long = 0,
    /** Dernier essai raté (pas d'Internet, filebin injoignable), 0 si le dernier a réussi. */
    val failedAt: Long = 0,
    val running: Boolean = false,
)

/** Code affiché sur la télé : tiré au hasard, valable jusqu'à [expiresAt] (horloge de l'appareil), pour une seule télé. */
data class SyncInvite(val code: String, val expiresAt: Long = Long.MAX_VALUE)

/** Télé qui a saisi le code et demande à rejoindre le groupe : à accepter ou refuser sur la télé qui l'affiche. */
data class PairRequest(val id: String, val name: String, val check: String)

sealed interface JoinResult {
    data class Joined(val from: String, val applied: SyncApplied, val synced: Boolean) : JoinResult

    /** Aucun code en cours sous ce numéro (faute de frappe, code expiré ou déjà utilisé). */
    data object UnknownCode : JoinResult

    /** La télé qui affichait le code a refusé la demande. */
    data object Refused : JoinResult

    /** Pas de réponse avant la fin du code, ou code fermé sur l'autre télé. */
    data object Expired : JoinResult

    data object AlreadyLinked : JoinResult

    data object Offline : JoinResult
}

/**
 * Synchronisation des télés reliées. Chaque télé dépose son document complet (chiffré) sur la page commune du
 * groupe, sous `tv-<identifiant>.bin`, et fusionne ceux des autres : les favoris, « Déjà vu », reprises, catégories
 * masquées et réglages changés sur l'une arrivent sur les autres à leur prochain passage, même si elles étaient
 * éteintes au moment du changement. Filebin garde une page 7 jours après son dernier dépôt ; chaque télé redépose le
 * sien au moins tous les [REUPLOAD_MILLIS], et une page perdue est refaite au dépôt suivant (chaque télé a tout).
 */
class TvSyncEngine(
    private val relay: SyncRelay,
    private val local: SyncLocal,
    private val store: SyncStateStore,
    /** Nom de la télé et version de l'appli, pour les autres télés. */
    private val deviceName: () -> String,
    private val appVersion: String,
    private val logger: Logger? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: SecureRandom = SecureRandom(),
    private val pollMillis: Long = POLL_MILLIS,
) {
    private val mutex = Mutex()
    private var loaded: SyncState? = null

    /** Empreinte des fichiers des autres télés déjà fusionnés (depuis le lancement). */
    private val merged = HashMap<String, String>()

    private val mutableStatus = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = mutableStatus.asStateFlow()

    private fun state(): SyncState {
        loaded?.let { return it }
        val state = runCatching { store.load() }.getOrNull() ?: SyncState(deviceId = randomText(random, 10))
        loaded = state
        publish(state)
        return state
    }

    private fun save(state: SyncState) {
        loaded = state
        store.save(state)
        publish(state)
    }

    private fun publish(state: SyncState, failedAt: Long = mutableStatus.value.failedAt, running: Boolean = mutableStatus.value.running) {
        mutableStatus.value = SyncStatus(state.group != null, state.peers, state.lastSyncAt, failedAt, running)
    }

    /** Lit l'état gardé (au lancement, hors du fil principal) pour que les réglages l'affichent. */
    suspend fun load() = mutex.withLock { state() }

    val isLinked: Boolean get() = loaded?.group != null

    /** Synchronise maintenant. @return ce qui a changé sur la télé, `null` si elle n'est reliée à aucune autre. */
    suspend fun sync(): SyncApplied? = mutex.withLock { syncLocked() }

    private suspend fun syncLocked(): SyncApplied? {
        val start = state()
        val group = start.group ?: return null
        publish(start, running = true)
        try {
            return runSync(start, group)
        } catch (e: CancellationException) {
            publish(state(), running = false)
            throw e
        } catch (e: IOException) {
            logger?.warn(TAG, "Synchronisation impossible : ${e.message}")
            publish(state(), failedAt = clock(), running = false)
            return SyncApplied()
        } catch (e: Exception) {
            // Base ou réglages illisibles : sans cela, les réglages affichaient « Synchronisation… » sans fin.
            publish(state(), failedAt = clock(), running = false)
            throw e
        }
    }

    private suspend fun runSync(start: SyncState, group: SyncGroup): SyncApplied {
        val now = clock()
        val current = local.snapshot()
        // Playlist retirée de cette télé depuis le passage précédent : les autres ne la lui rendront pas.
        val ignored = (start.ignoredScopes + (start.base.scopes - current.scopes)) - current.scopes
        var document = start.document.withLocalChanges(start.base, current, now, joining = start.joining)
        // Changements de la télé notés avant tout appel réseau : rien n'est perdu si la suite échoue.
        if (document != start.document || current != start.base || ignored != start.ignoredScopes) {
            save(start.copy(document = document, base = current, ignoredScopes = ignored))
        }

        val own = fileName(start.deviceId)
        var generation = start.generation
        val files = relay.list(pageOf(group, generation))
        val peers = start.peers.associateBy { it.id }.toMutableMap()
        val present = HashSet<String>()
        for ((name, digest) in files) {
            if (!name.startsWith(FILE_PREFIX) || !name.endsWith(FILE_SUFFIX) || name == own) continue
            val id = name.removePrefix(FILE_PREFIX).removeSuffix(FILE_SUFFIX)
            present += id
            if (merged[name] == digest && digest.isNotEmpty()) continue
            val bytes = relay.read(pageOf(group, generation), name) ?: continue
            val file = try {
                SyncCodec.decodeFile(bytes, group.key)
            } catch (e: SyncFormatException) {
                logger?.warn(TAG, "Document d'une autre télé illisible ($name)")
                continue
            }
            document = document.merge(file.document)
            peers[id] = file.device.copy(id = id)
            merged[name] = digest
        }
        peers.keys.retainAll(present)

        val applied = local.apply(document.values(), current, ignored)
        val after = if (applied.changes > 0 || applied.playlistsAdded > 0) local.snapshot() else current
        document = document.pruned(now)

        val digest = digest(document)
        var uploadedDigest = start.uploadedDigest
        var uploadedAt = start.uploadedAt
        if (digest != uploadedDigest || own !in files || now - uploadedAt >= REUPLOAD_MILLIS) {
            val device = SyncDevice(start.deviceId, deviceName(), appVersion, now)
            val bytes = SyncCodec.encodeFile(SyncFile(device, document), group.key)
            // Page fermée (restée 7 jours sans dépôt, ou supprimée) : page suivante, que les autres télés trouveront
            // de la même façon en voulant y déposer le leur.
            var attempts = 0
            while (true) {
                try {
                    relay.write(pageOf(group, generation), own, bytes)
                    break
                } catch (e: SyncBinClosedException) {
                    if (++attempts > MAX_PAGE_SKIPS) throw e
                    generation++
                    logger?.info(TAG, "Page du groupe fermée : passage à la page $generation")
                }
            }
            uploadedDigest = digest
            uploadedAt = now
        }
        // Ancienne invitation permanente (jusqu'à 3.0.54) : effacée de filebin, son code ne sert plus à rien.
        var legacyRemoved = start.legacyInviteRemoved
        if (!legacyRemoved) {
            val code = SyncPairing.legacyCode(group)
            for (page in 0..start.inviteGeneration + 1) {
                try {
                    relay.deleteBin(SyncPairing.legacyInviteBin(code, page))
                } catch (e: IOException) {
                    // Page déjà fermée par filebin : rien à effacer.
                }
            }
            legacyRemoved = true
            logger?.info(TAG, "Ancienne invitation permanente effacée")
        }
        val before = state()
        val finished = before.copy(
            document = document,
            base = after,
            ignoredScopes = ignored,
            joining = false,
            generation = generation,
            uploadedDigest = uploadedDigest,
            uploadedAt = uploadedAt,
            peers = peers.values.sortedBy { it.name },
            lastSyncAt = now,
            legacyInviteRemoved = legacyRemoved,
        )
        // Rien de neuf (le cas de presque tous les passages) : pas de réécriture du fichier, seulement l'heure en mémoire.
        if (finished.copy(lastSyncAt = before.lastSyncAt, peers = before.peers) == before && finished.peers.map { it.id } == before.peers.map { it.id }) {
            loaded = finished
        } else {
            save(finished)
        }
        publish(finished, failedAt = 0, running = false)
        if (applied.changes > 0 || applied.playlistsAdded > 0) {
            logger?.info(TAG, "Synchronisation : ${applied.changes} changement(s), ${applied.playlistsAdded} playlist(s) ajoutée(s)")
        }
        return applied
    }

    /** Code affiché en ce moment par cette télé (un seul à la fois) et ce qu'il faut pour répondre aux demandes. */
    private class Hosting(val invite: SyncInvite, val keyPair: KeyPair, val offerPublic: ByteArray) {
        val page = SyncPairing.pairBin(invite.code)
        val seen = HashSet<String>()
        val requests = HashMap<String, ByteArray>()
    }

    @Volatile
    private var hosting: Hosting? = null

    /**
     * Nouveau code pour relier une autre télé (crée le groupe si cette télé n'en a pas encore), valable
     * [SyncPairing.VALID_MILLIS] et pour une seule télé : l'offre est déposée, puis [awaitRequest] attend une demande.
     * Le code précédent, s'il y en avait un, est fermé.
     * @throws IOException sans réseau.
     */
    suspend fun createInvite(): SyncInvite {
        hosting?.let { closeInvite(it.invite) }
        mutex.withLock {
            var state = state()
            if (state.group == null) {
                // Première télé du groupe : tout ce qu'elle a part au premier dépôt.
                state = state.copy(
                    group = SyncGroup.create(random), document = SyncDocument(), base = SyncSnapshot(), joining = false,
                    uploadedDigest = null, peers = emptyList(), legacyInviteRemoved = true,
                )
                save(state)
            }
            // Document de cette télé déposé tout de suite : l'autre télé trouve tout dès que sa demande est acceptée.
            syncLocked()
            if (mutableStatus.value.failedAt != 0L) throw IOException("Synchronisation impossible")
        }
        val keyPair = SyncPairing.newKeyPair(random)
        val offerPublic = keyPair.public.encoded
        repeat(CODE_ATTEMPTS) { attempt ->
            val invite = SyncInvite(SyncPairing.newLinkCode(random), clock() + SyncPairing.VALID_MILLIS)
            val offer = SyncPairing.Offer(offerPublic, deviceName(), invite.expiresAt)
            try {
                relay.write(SyncPairing.pairBin(invite.code), SyncPairing.OFFER_FILE, SyncPairing.encodeOffer(offer, invite.code))
            } catch (e: SyncBinClosedException) {
                // Page d'un ancien code déjà supprimée (filebin n'y écrit plus) : un autre code.
                if (attempt == CODE_ATTEMPTS - 1) throw e
                return@repeat
            }
            hosting = Hosting(invite, keyPair, offerPublic)
            logger?.info(TAG, "Code de liaison affiché (valable ${SyncPairing.VALID_MILLIS / 60_000} min)")
            return invite
        }
        throw IOException("Aucun code disponible")
    }

    /**
     * Attend qu'une télé saisisse le code [invite] (sa demande arrive sur la page du code).
     * @return la demande, à accepter ou refuser par [answer] ; `null` quand le code a expiré ou a été fermé.
     */
    suspend fun awaitRequest(invite: SyncInvite): PairRequest? {
        while (true) {
            val hosted = hosting?.takeIf { it.invite == invite } ?: return null
            if (clock() >= invite.expiresAt) return null
            val files = try {
                relay.list(hosted.page)
            } catch (e: IOException) {
                delay(pollMillis)
                continue
            }
            for (name in files.keys.sorted()) {
                if (!name.startsWith(SyncPairing.REQUEST_PREFIX) || !name.endsWith(SyncPairing.FILE_SUFFIX) || !hosted.seen.add(name)) continue
                val bytes = try {
                    relay.read(hosted.page, name)
                } catch (e: IOException) {
                    hosted.seen -= name
                    continue
                } ?: continue
                // Demande illisible avec le code : pas une télé qui l'a saisi, ignorée.
                val request = SyncPairing.decodeRequest(bytes, invite.code) ?: continue
                val id = name.removePrefix(SyncPairing.REQUEST_PREFIX).removeSuffix(SyncPairing.FILE_SUFFIX)
                hosted.requests[id] = request.publicKey
                return PairRequest(id, request.name.ifBlank { "?" }, SyncPairing.checkNumber(hosted.offerPublic, request.publicKey))
            }
            delay(pollMillis)
        }
    }

    /**
     * Répond à la demande [request] : acceptée, l'autre télé reçoit le groupe (chiffré pour elle seule) ; refusée, elle
     * le lit. Le code est fermé dans les deux cas, une fois la réponse lue (ou au bout de [ANSWER_READ_MILLIS]).
     * @return faux si la réponse n'a pas pu partir (pas de réseau, code déjà fermé).
     */
    suspend fun answer(invite: SyncInvite, request: PairRequest, accept: Boolean): Boolean {
        val hosted = hosting?.takeIf { it.invite == invite } ?: return false
        val requestPublic = hosted.requests[request.id] ?: return false
        val answerFile = SyncPairing.answerFile(request.id)
        try {
            val key = SyncPairing.sharedKey(hosted.keyPair, requestPublic, hosted.offerPublic, requestPublic)
            val state = mutex.withLock { state() }
            val group = if (accept) state.group ?: return false else null
            val answer = SyncPairing.Answer(group, state.generation, deviceName())
            relay.write(hosted.page, answerFile, SyncPairing.encodeAnswer(answer, key))
        } catch (e: IOException) {
            return false
        }
        logger?.info(TAG, if (accept) "Demande de liaison acceptée" else "Demande de liaison refusée")
        // L'autre télé supprime la page du code en lisant la réponse ; sinon, elle est supprimée d'ici peu après.
        val until = clock() + ANSWER_READ_MILLIS
        while (clock() < until) {
            delay(pollMillis)
            val files = try {
                relay.list(hosted.page)
            } catch (e: IOException) {
                continue
            }
            // Réponse lue (l'autre télé supprime alors la page), ou demande retirée (l'autre télé a abandonné).
            if (answerFile !in files || SyncPairing.requestFile(request.id) !in files) break
        }
        closeInvite(invite)
        return true
    }

    /** Ferme le code [invite] (« Fermer le code », expiration, sortie de la page) : sa page est supprimée de filebin. */
    suspend fun closeInvite(invite: SyncInvite) {
        val hosted = hosting?.takeIf { it.invite == invite }
        if (hosted != null) hosting = null
        try {
            relay.deleteBin(SyncPairing.pairBin(invite.code))
        } catch (e: IOException) {
            // Sans réseau : la page reste, mais elle ne contient rien de secret et plus personne n'y répond.
        }
    }

    /**
     * Attend qu'une nouvelle télé rejoigne le groupe : son document apparaît sur la page commune. Synchronise alors
     * (par [syncNow]) et @return son nom.
     */
    suspend fun awaitNewTv(known: Set<String>? = null, syncNow: suspend () -> Unit = { this.sync() }): String {
        val before = known?.toHashSet() ?: mutex.withLock { state().peers.map { it.id }.toHashSet() }
        while (true) {
            delay(pollMillis)
            val state = loaded ?: continue
            val group = state.group ?: continue
            val files = try {
                relay.list(pageOf(group, state.generation))
            } catch (e: IOException) {
                continue
            }
            val arrived = files.keys
                .filter { it.startsWith(FILE_PREFIX) && it.endsWith(FILE_SUFFIX) }
                .map { it.removePrefix(FILE_PREFIX).removeSuffix(FILE_SUFFIX) }
                .filter { it != state.deviceId && it !in before }
            if (arrived.isEmpty()) continue
            syncNow()
            state().peers.firstOrNull { it.id !in before }?.let { return it.name.ifBlank { "?" } }
            // Document illisible (autre groupe, fichier abîmé) : plus attendu.
            if (mutableStatus.value.failedAt == 0L) before += arrived
        }
    }

    /** Autres télés du groupe connues en ce moment (identifiants), pour [awaitNewTv]. */
    suspend fun peerIds(): Set<String> = mutex.withLock { state().peers.map { it.id }.toSet() }

    /**
     * Demande à rejoindre le groupe de la télé qui affiche [code] : la demande y apparaît, avec le nombre de
     * vérification que reçoit aussi [onWaiting] ; on l'accepte là-bas, puis cette télé synchronise. Attend la réponse
     * au plus [SyncPairing.VALID_MILLIS].
     */
    suspend fun join(code: String, onWaiting: suspend (check: String) -> Unit = {}): JoinResult {
        val page = SyncPairing.pairBin(code)
        val offer = try {
            relay.read(page, SyncPairing.OFFER_FILE)
        } catch (e: IOException) {
            return JoinResult.Offline
        }?.let { SyncPairing.decodeOffer(it, code) } ?: return JoinResult.UnknownCode
        val start = clock()
        // Horloges des deux télés à quelques minutes près : seul un code nettement expiré est refusé d'ici.
        if (offer.expiresAt + CLOCK_TOLERANCE_MILLIS < start) return JoinResult.UnknownCode
        val keyPair = SyncPairing.newKeyPair(random)
        val requestPublic = keyPair.public.encoded
        val id = randomText(random, 12)
        try {
            relay.write(page, SyncPairing.requestFile(id), SyncPairing.encodeRequest(SyncPairing.Request(requestPublic, deviceName()), code))
        } catch (e: SyncBinClosedException) {
            return JoinResult.UnknownCode
        } catch (e: IOException) {
            return JoinResult.Offline
        }
        val key = try {
            SyncPairing.sharedKey(keyPair, offer.publicKey, offer.publicKey, requestPublic)
        } catch (e: SyncFormatException) {
            return JoinResult.UnknownCode
        }
        var answer: SyncPairing.Answer? = null
        try {
            onWaiting(SyncPairing.checkNumber(offer.publicKey, requestPublic))
            var missingOffer = 0
            while (answer == null) {
                delay(pollMillis)
                if (clock() - start > SyncPairing.VALID_MILLIS) {
                    withdraw(page, id)
                    return JoinResult.Expired
                }
                val files = try {
                    relay.list(page)
                } catch (e: IOException) {
                    continue
                }
                if (SyncPairing.OFFER_FILE !in files) {
                    // Code fermé sur l'autre télé (ou expiré) sans réponse : vérifié deux fois, filebin peut hésiter.
                    if (++missingOffer >= 2) return JoinResult.Expired
                    continue
                }
                missingOffer = 0
                if (SyncPairing.answerFile(id) !in files) continue
                val bytes = try {
                    relay.read(page, SyncPairing.answerFile(id))
                } catch (e: IOException) {
                    continue
                } ?: continue
                // Réponse illisible avec la clé de la liaison : pas celle de l'autre télé, ignorée.
                answer = SyncPairing.decodeAnswer(bytes, key)
            }
        } catch (e: CancellationException) {
            // « Annuler » : la demande est retirée, l'autre télé n'a plus rien à accepter.
            withContext(NonCancellable) { withdraw(page, id) }
            throw e
        }
        // Réponse lue : le code est fermé pour tout le monde.
        try {
            relay.deleteBin(page)
        } catch (e: IOException) {
            // L'autre télé le fermera elle-même.
        }
        val group = answer.group ?: return JoinResult.Refused
        return mutex.withLock {
            val previous = state()
            if (previous.group == group) return@withLock JoinResult.AlreadyLinked
            previous.group?.let { old -> runCatching { relay.deleteFile(pageOf(old, previous.generation), fileName(previous.deviceId)) } }
            save(SyncState(deviceId = previous.deviceId, group = group, generation = answer.generation, joining = true, legacyInviteRemoved = true))
            merged.clear()
            val applied = syncLocked()
            JoinResult.Joined(answer.from, applied ?: SyncApplied(), synced = mutableStatus.value.failedAt == 0L)
        }
    }

    /** Retire la demande [id] de la page du code (abandon, expiration). */
    private suspend fun withdraw(page: String, id: String) {
        try {
            relay.deleteFile(page, SyncPairing.requestFile(id))
        } catch (e: IOException) {
            // Sans réseau : la demande expire avec le code.
        }
    }

    /** Détache cette télé du groupe : elle garde tout ce qu'elle a, les autres ne la voient plus. */
    suspend fun leave() = mutex.withLock {
        val state = state()
        state.group?.let { group -> runCatching { relay.deleteFile(pageOf(group, state.generation), fileName(state.deviceId)) } }
        merged.clear()
        save(SyncState(deviceId = state.deviceId))
        publish(state(), failedAt = 0, running = false)
    }

    companion object {
        private const val TAG = "NixTV/Sync"
        const val FILE_PREFIX = "tv-"
        const val FILE_SUFFIX = ".bin"
        const val POLL_MILLIS = 3_000L

        /** Réponse à une demande de liaison : la page du code est supprimée une fois lue, ou au bout de ce temps. */
        const val ANSWER_READ_MILLIS = 2 * 60_000L

        /** Écart d'horloge toléré entre deux télés pour la fin d'un code. */
        const val CLOCK_TOLERANCE_MILLIS = 5 * 60_000L

        /** Codes essayés quand la page d'un code tiré au hasard est déjà fermée par filebin. */
        const val CODE_ATTEMPTS = 3

        /** Dépôt du document refait au moins tous les 3 jours : filebin garde la page 7 jours après le dernier. */
        const val REUPLOAD_MILLIS = 3L * 24 * 60 * 60_000L

        fun fileName(deviceId: String) = "$FILE_PREFIX$deviceId$FILE_SUFFIX"

        /** Pages essayées à la suite quand filebin les a fermées. */
        const val MAX_PAGE_SKIPS = 5

        /** Page filebin du groupe pour un numéro donné (la première porte le nom tiré au hasard). */
        fun pageOf(group: SyncGroup, generation: Int): String = if (generation == 0) group.bin else "${group.bin}-$generation"

        /** Empreinte stable d'un document (clés triées). */
        internal fun digest(document: SyncDocument): String {
            val text = buildString {
                for (key in document.entries.keys.sorted()) {
                    val entry = document.entries.getValue(key)
                    append(key).append('\u0000').append(entry.time).append('\u0000').append(entry.value ?: "\u0001").append('\u0000')
                }
            }
            return text.encodeUtf8().sha256().hex()
        }
    }
}

/** État de [TvSyncEngine] en JSON (gardé chiffré sur l'appareil : il contient les identifiants des playlists). */
object SyncStateCodec {
    fun encode(state: SyncState): String {
        val base = JSONObject()
        state.base.values.forEach { (key, value) -> base.put(key, value) }
        return JSONObject()
            .put("v", 1)
            .put("device", state.deviceId)
            .put("group", state.group?.encode() ?: JSONObject.NULL)
            .put("generation", state.generation)
            .put("doc", SyncCodec.documentJson(SyncFile(SyncDevice(state.deviceId, ""), state.document)).getJSONObject("e"))
            .put("base", base)
            .put("scopes", JSONArray(state.base.scopes.sorted()))
            .put("ignored", JSONArray(state.ignoredScopes.sorted()))
            .put("joining", state.joining)
            .put("uploadedDigest", state.uploadedDigest ?: JSONObject.NULL)
            .put("uploadedAt", state.uploadedAt)
            .put("lastSyncAt", state.lastSyncAt)
            .put("inviteAt", state.inviteAt)
            .put("inviteGeneration", state.inviteGeneration)
            .put("legacyInviteRemoved", state.legacyInviteRemoved)
            .put(
                "peers",
                JSONArray(state.peers.map { JSONObject().put("id", it.id).put("name", it.name).put("app", it.app).put("at", it.at) }),
            )
            .toString()
    }

    /** @return `null` si le texte est illisible. */
    fun decode(text: String): SyncState? = try {
        val root = JSONObject(text)
        val deviceId = root.getString("device")
        val doc = SyncCodec.parseFile(JSONObject().put("device", JSONObject().put("id", deviceId)).put("e", root.optJSONObject("doc") ?: JSONObject()).toString())
        val baseJson = root.optJSONObject("base") ?: JSONObject()
        val base = buildMap { for (key in baseJson.keys()) put(key, baseJson.getString(key)) }
        SyncState(
            deviceId = deviceId,
            group = if (root.isNull("group")) null else SyncGroup.decode(root.optString("group")),
            generation = root.optInt("generation"),
            document = doc.document,
            base = SyncSnapshot(base, root.optJSONArray("scopes").strings()),
            ignoredScopes = root.optJSONArray("ignored").strings(),
            joining = root.optBoolean("joining"),
            uploadedDigest = if (root.isNull("uploadedDigest")) null else root.optString("uploadedDigest"),
            uploadedAt = root.optLong("uploadedAt"),
            lastSyncAt = root.optLong("lastSyncAt"),
            inviteAt = root.optLong("inviteAt"),
            inviteGeneration = root.optInt("inviteGeneration"),
            legacyInviteRemoved = root.optBoolean("legacyInviteRemoved"),
            peers = root.optJSONArray("peers")?.let { array ->
                (0 until array.length()).mapNotNull { i ->
                    array.optJSONObject(i)?.let { SyncDevice(it.optString("id"), it.optString("name"), it.optString("app"), it.optLong("at")) }
                }
            }.orEmpty(),
        )
    } catch (e: JSONException) {
        null
    } catch (e: SyncFormatException) {
        null
    }

    private fun JSONArray?.strings(): Set<String> = this?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() }.orEmpty()
}
