package tv.nextv.app.launcher

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Response
import tv.nextv.app.AppContainer
import tv.nextv.app.data.db.ChannelEntity
import tv.nextv.app.data.db.providerId
import tv.nextv.app.player.PlaybackRequest
import tv.nextv.app.player.toStream
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.StreamFormat
import tv.nextv.core.model.StreamSupport
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Aperçu vidéo d'une chaîne favorite dans le lanceur NixTV Home (contrat version 2, colonne `preview`).
 *
 * Le lanceur ne connaît jamais l'adresse du flux : il lit `http://127.0.0.1:<port>/apercu/<jeton>/<chaîne>`, et NixTV
 * relaie le flux de la chaîne (sa moins bonne version : c'est un aperçu). Une liste HLS est réécrite : chaque adresse
 * (segments, sous-listes, clés) devient `/apercu/<jeton>/s/<numéro>`, retrouvée ici en mémoire. Serveur limité à la
 * machine elle-même, jeton tiré au hasard et renouvelé toutes les [TOKEN_MILLIS].
 *
 * Un seul aperçu à la fois (une connexion par abonnement) : un aperçu d'une autre chaîne coupe le précédent, et
 * aucun ne démarre, ou tous s'arrêtent, dès qu'un lecteur de NixTV est ouvert ou qu'une carte du lanceur l'ouvre.
 */
class LauncherPreview(private val container: AppContainer) {

    private val random = SecureRandom()
    private var server: ServerSocket? = null

    /** Jetons valables : le courant et le précédent (un aperçu en cours ne s'arrête pas au renouvellement). */
    private var token = newToken()
    private var previousToken: String? = null
    private var tokenAt = System.currentTimeMillis()

    /** Adresses relayées d'une liste HLS, par numéro (les plus anciennes oubliées). */
    private class Target(val url: HttpUrl, val request: PlaybackRequest, val channelId: Long)

    private val targets = object : LinkedHashMap<Long, Target>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Target>?) = size > MAX_TARGETS
    }
    private val nextTarget = AtomicLong(1)

    /** Requêtes en cours vers le fournisseur, et la chaîne de chacune. */
    private val calls = HashMap<Call, Long>()

    @Volatile private var started = false

    /** Adresse locale de l'aperçu de la chaîne [channelId], ou `null` (serveur impossible à ouvrir). */
    @Synchronized
    fun addressOf(channelId: Long): String? {
        val socket = server ?: open() ?: return null
        val now = System.currentTimeMillis()
        if (now - tokenAt > TOKEN_MILLIS) {
            previousToken = token
            token = newToken()
            tokenAt = now
        }
        return "http://127.0.0.1:${socket.localPort}/apercu/$token/$channelId"
    }

    /** Aperçu possible pour cette chaîne (flux lisible par le lanceur, pas du multicast). */
    fun canPreview(channel: ChannelEntity): Boolean {
        val stream = channel.toStream()
        return stream.support != StreamSupport.UNSUPPORTED && stream.format != StreamFormat.UDP
    }

    /** Lanceur lié au service d'aperçu ([LauncherPreviewService]) : NixTV n'est pas gelé par Android. */
    @Volatile var isBound = false
        private set

    /** Liaison du lanceur : à la fin, les aperçus en cours s'arrêtent (il ne les lit plus). */
    fun bound(bound: Boolean) {
        isBound = bound
        if (!bound) stopAll()
    }

    /** Coupe tous les aperçus (NixTV prend la connexion). */
    fun stopAll() {
        val running = synchronized(calls) { calls.keys.toList().also { calls.clear() } }
        running.forEach { runCatching { it.cancel() } }
    }

    private fun open(): ServerSocket? = runCatching {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { socket ->
            server = socket
            Thread({ accept(socket) }, "apercu-lanceur").apply { isDaemon = true }.start()
            watchPlayback()
        }
    }.getOrNull()

    /** Lecteur de NixTV qui lit, ou carte du lanceur choisie : les aperçus s'arrêtent tout de suite. */
    private fun watchPlayback() {
        if (started) return
        started = true
        container.applicationScope.launch { container.playbackActive.collect { if (it) stopAll() } }
        container.applicationScope.launch { container.launcherOpen.collect { if (it != null) stopAll() } }
    }

    private fun accept(socket: ServerSocket) {
        while (!socket.isClosed) {
            val client = runCatching { socket.accept() }.getOrNull()
            if (client == null) {
                // Refus répété (trop de fichiers ouverts…) : une pause, sinon la boucle prenait tout le processeur.
                if (!socket.isClosed) Thread.sleep(ACCEPT_RETRY_MILLIS)
                continue
            }
            // Lanceur déjà parti, base illisible… : seul cet aperçu échoue (une erreur dans un fil fermait NixTV).
            Thread({ runCatching { client.use { serve(it) } } }, "apercu-lanceur-client").apply { isDaemon = true }.start()
        }
    }

    private fun serve(client: Socket) {
        val out = client.getOutputStream()
        // Demande jamais envoyée : le fil ne l'attend pas indéfiniment (seule la demande est lue, pas le flux relayé).
        runCatching { client.soTimeout = REQUEST_TIMEOUT_MILLIS }
        val line = runCatching { requestLine(client.getInputStream()) }.getOrNull()
        val path = line?.split(' ')?.getOrNull(1) ?: return status(out, 400)
        val parts = path.trimStart('/').split('/')
        if (parts.size < 3 || parts[0] != "apercu") return status(out, 404)
        val valid = synchronized(this) { parts[1] == token || parts[1] == previousToken }
        if (!valid) return status(out, 403)
        // NixTV lit déjà (ou va lire) : une seule connexion par abonnement. Un direct laissé derrière NixTV passé en
        // arrière-plan (touche Accueil) a fermé son flux : il n'empêche pas l'aperçu.
        if (container.playbackActive.value || container.launcherOpen.value != null) return status(out, 409)
        val target = when {
            parts.size == 3 -> parts[2].toLongOrNull()?.let(::channelTarget)
            parts.size == 4 && parts[2] == "s" -> parts[3].toLongOrNull()?.let { synchronized(targets) { targets[it] } }
            else -> null
        } ?: return status(out, 404)
        relay(target, parts[1], out)
    }

    /** Première ligne de la demande (« GET /apercu/… HTTP/1.1 »), `null` au-delà de [MAX_REQUEST_LINE] octets. */
    private fun requestLine(input: InputStream): String? {
        val line = StringBuilder()
        while (line.length <= MAX_REQUEST_LINE) {
            val byte = input.read()
            if (byte < 0 || byte == '\n'.code) return line.toString().trimEnd('\r')
            line.append(byte.toChar())
        }
        return null
    }

    /** Moins bonne version de la chaîne (aperçu : petite image, peu de données). */
    private fun channelTarget(channelId: Long): Target? = runBlocking {
        val channel = container.channelDao.get(channelId) ?: return@runBlocking null
        if (channel.sourceId != container.settings.activePlaylistId.first()) return@runBlocking null
        val versions = if (channel.variantKey.isEmpty()) emptyList() else container.channelDao.variants(channel.sourceId, channel.variantKey)
        val chosen = versions.lastOrNull { it.streamSupport != StreamSupport.UNSUPPORTED.name }?.let { container.channelDao.get(it.id) } ?: channel
        if (!canPreview(chosen)) return@runBlocking null
        val source = container.sourceRepository.getSource(chosen.providerId)
        val request = PlaybackRequest(
            stream = chosen.toStream(),
            userAgent = source?.userAgent,
            credentials = container.sourceRepository.credentialsFor(chosen.providerId),
            credentialsOrigin = (source?.location as? SourceLocation.Remote)?.url,
        )
        val url = request.stream.url.toHttpUrlOrNull() ?: return@runBlocking null
        Target(url, request, channelId)
    }

    private fun relay(target: Target, token: String, out: OutputStream) {
        // Un aperçu d'une autre chaîne : le précédent s'arrête (une seule connexion).
        val others = synchronized(calls) { calls.filterValues { it != target.channelId }.keys.toList().onEach { calls.remove(it) } }
        others.forEach { runCatching { it.cancel() } }
        val call = container.playerFactory.liveCall(target.request.copy(stream = target.request.stream.copy(url = target.url.toString())))
        synchronized(calls) { calls[call] = target.channelId }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) return status(out, 502)
                val body = response.body ?: return status(out, 502)
                val type = response.header("Content-Type").orEmpty()
                val hls = type.contains("mpegurl", ignoreCase = true) || response.request.url.encodedPath.endsWith(".m3u8")
                if (hls) {
                    val text = rewrite(body.string(), response, target, token)
                    val bytes = text.toByteArray()
                    out.write(header(200, "application/vnd.apple.mpegurl", bytes.size.toLong()))
                    out.write(bytes)
                } else {
                    out.write(header(200, type.ifEmpty { "video/mp2t" }, null))
                    body.byteStream().copyTo(out)
                }
                out.flush()
            }
        } catch (_: Exception) {
            // Aperçu coupé (sélection partie, NixTV ouvert) ou fournisseur injoignable : la connexion se ferme.
        } finally {
            synchronized(calls) { calls.remove(call) }
        }
    }

    /** Liste HLS dont chaque adresse est remplacée par un numéro local (jamais l'adresse du fournisseur). */
    private fun rewrite(playlist: String, response: Response, target: Target, token: String): String {
        val base = response.request.url
        fun local(reference: String): String {
            val absolute = base.resolve(reference.trim()) ?: return reference
            val id = nextTarget.getAndIncrement()
            synchronized(targets) { targets[id] = Target(absolute, target.request, target.channelId) }
            return "/apercu/$token/s/$id"
        }
        return playlist.lineSequence().joinToString("\n") { line ->
            when {
                line.isBlank() -> line
                line.startsWith("#") -> URI_ATTRIBUTE.replace(line) { match -> "URI=\"${local(match.groupValues[1])}\"" }
                else -> local(line)
            }
        }
    }

    private fun status(out: OutputStream, code: Int) {
        runCatching {
            out.write(header(code, "text/plain", 0))
            out.flush()
        }
    }

    private fun header(code: Int, type: String, length: Long?): ByteArray {
        val reason = when (code) {
            200 -> "OK"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            502 -> "Bad Gateway"
            else -> "Bad Request"
        }
        val lengthLine = length?.let { "Content-Length: $it\r\n" }.orEmpty()
        return "HTTP/1.1 $code $reason\r\nContent-Type: $type\r\n${lengthLine}Cache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray()
    }

    private fun newToken(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    companion object {
        private const val TOKEN_MILLIS = 10 * 60_000L
        private const val ACCEPT_RETRY_MILLIS = 500L
        private const val REQUEST_TIMEOUT_MILLIS = 15_000
        private const val MAX_REQUEST_LINE = 2 * 1024
        private const val MAX_TARGETS = 400
        private val URI_ATTRIBUTE = Regex("URI=\"([^\"]+)\"")
    }
}
