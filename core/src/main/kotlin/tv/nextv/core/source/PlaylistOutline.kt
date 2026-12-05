package tv.nextv.core.source

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tv.nextv.core.error.SourceException
import tv.nextv.core.io.ContentOpener
import tv.nextv.core.io.OpenRequest
import tv.nextv.core.io.Streams
import tv.nextv.core.io.TextCharsets
import tv.nextv.core.m3u.AttributeParser
import tv.nextv.core.model.Credentials
import tv.nextv.core.model.PlaylistSource
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.net.RequestPurpose
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.Reader
import java.io.Writer
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom
import java.util.zip.GZIPOutputStream

/**
 * Liste d'une playlist envoyée pour analyse (Réglages › Playlist, « Envoyer la liste pour analyse ») : la playlist
 * telle que le fournisseur la donne, mais sans rien qui permette de s'en servir — ni adresse du serveur, ni
 * identifiant, ni mot de passe, ni jeton. Restent les noms, catégories (`group-title`), identifiants de guide
 * (`tvg-id`, `tvg-name`), le nom du fichier de chaque logo et la forme de chaque adresse (`live/…/123.ts`,
 * `movie/…/456.mkv`), qui disent le type de contenu. Sert à ranger la playlist d'un autre fournisseur comme les
 * autres quand le serveur refuse le cloud (Iron TV, derrière Cloudflare, décembre 2026).
 *
 * Le fichier part sur une page filebin dont le nom vient d'un code tiré au hasard, affiché sur la télé : c'est ce
 * code que l'utilisateur donne à Claude.
 */
object PlaylistOutline {

    /** Hôte mis à la place de celui du serveur (domaine réservé, qui n'existe pas). */
    const val HOST = "iptv.invalid"

    /** Hôte mis à la place de celui des logos. */
    const val LOGO_HOST = "logo.invalid"

    /** Nom du fichier déposé sur la page. */
    const val FILE_NAME = "liste.m3u.gz"

    private const val BIN_PREFIX = "nixtv-liste-"
    private const val CODE_LETTERS = "abcdefghijkmnpqrstuvwxyz23456789"
    const val CODE_LENGTH = 8

    /** Attributs gardés : rien qui puisse contenir une adresse ou une clé. */
    private val KEPT = listOf(
        "tvg-id", "tvg-name", "tvg-chno", "tvg-language", "tvg-country", "tvg-type", "group-title",
        "tvg-rec", "timeshift", "catchup", "catchup-days", "tv_archive", "tv_archive_duration",
    )

    /** Code à 8 lettres ou chiffres sans ambiguïté (ni « l », ni « o », ni « 0 », ni « 1 »). */
    fun newCode(random: SecureRandom = SecureRandom()): String =
        (1..CODE_LENGTH).map { CODE_LETTERS[random.nextInt(CODE_LETTERS.length)] }.joinToString("")

    /** Code affiché : « K7M2-P9XQ ». */
    fun display(code: String): String = code.uppercase().chunked(4).joinToString("-")

    /** Code tapé (tirets, espaces, majuscules acceptés), `null` s'il n'a pas la bonne forme. */
    fun normalize(input: String): String? =
        input.lowercase().filter { it.isLetterOrDigit() }.takeIf { it.length == CODE_LENGTH && it.all { c -> c in CODE_LETTERS } }

    /** Page filebin du code. */
    fun bin(code: String): String = BIN_PREFIX + code

    /**
     * Télécharge la playlist [source] (serveurs de secours compris, comme son chargement) et écrit sa liste, compressée
     * en gzip, dans [output]. @return le nombre d'entrées écrites.
     * @throws SourceException playlist injoignable ou illisible.
     */
    suspend fun download(opener: ContentOpener, source: PlaylistSource, credentials: Credentials?, output: OutputStream): Int {
        val secrets = secretsOf(source, credentials)
        var firstError: SourceException? = null
        for (location in Mirrors.locations(source.location, source.mirrors)) {
            try {
                return opener.open(location, OpenRequest(RequestPurpose.PLAYLIST, credentials, userAgent = source.userAgent)).use { content ->
                    ContentPipeline.mapReadErrors(viaProxy = false) {
                        val input = ContentPipeline.prepare(content, ContentLimits.PLAYLIST)
                        val head = Streams.peek(input, 4096)
                        val charset = TextCharsets.detect(head, content.contentType)
                        val decoder = charset.charset.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPLACE)
                            .onUnmappableCharacter(CodingErrorAction.REPLACE)
                        val gzip = GZIPOutputStream(output)
                        val writer = OutputStreamWriter(gzip, Charsets.UTF_8)
                        val context = currentCoroutineContext()
                        val count = write(InputStreamReader(input, decoder), writer, secrets) { context.ensureActive() }
                        writer.flush()
                        gzip.finish()
                        count
                    }
                }
            } catch (e: SourceException) {
                if (!Mirrors.isServerProblem(e.error)) throw e
                if (firstError == null) firstError = e
            }
        }
        throw checkNotNull(firstError)
    }

    /** Ce qui ne doit jamais apparaître : identifiants du compte Xtream (dans l'adresse) et de l'accès protégé. */
    fun secretsOf(source: PlaylistSource, credentials: Credentials?): List<String> {
        val url = (source.location as? SourceLocation.Remote)?.url
        val parsed = url?.toHttpUrlOrNull()
        return buildList {
            url?.let(XtreamAccount::parse)?.let {
                add(it.username)
                add(it.password)
            }
            parsed?.let {
                add(it.host)
                addAll(it.queryParameterNames.mapNotNull { name -> it.queryParameter(name) })
                if (it.username.isNotEmpty()) add(it.username)
                if (it.password.isNotEmpty()) add(it.password)
            }
            source.mirrors.mapNotNull { it.toHttpUrlOrNull()?.host }.forEach(::add)
            credentials?.let {
                add(it.username)
                add(it.password)
            }
        }.filter { it.length >= 3 }.distinct().sortedByDescending { it.length }
    }

    /**
     * Écrit la liste de la playlist lue dans [reader]. Chaque ligne passe en dernier par [scrub] : aucun des [secrets]
     * n'en sort, même glissé dans un nom. @return le nombre d'entrées (lignes d'adresse) écrites.
     */
    fun write(reader: Reader, writer: Writer, secrets: List<String>, checkCancelled: () -> Unit = {}): Int {
        var count = 0
        val lines = if (reader is BufferedReader) reader else BufferedReader(reader, 64 * 1024)
        while (true) {
            val raw = lines.readLine() ?: break
            if ((count and 1023) == 0) checkCancelled()
            val line = raw.trim().trimStart('﻿')
            val out = when {
                line.isEmpty() -> null
                line.startsWith("#EXTM3U", ignoreCase = true) -> "#EXTM3U"
                line.startsWith("#EXTINF:", ignoreCase = true) -> extInf(line.substring(8))
                line.startsWith("#EXTGRP:", ignoreCase = true) -> line
                line.startsWith("#") -> null
                else -> {
                    count++
                    address(line)
                }
            } ?: continue
            writer.write(scrub(out, secrets))
            writer.write("\n")
        }
        writer.flush()
        return count
    }

    /** Ligne `#EXTINF` avec ses seuls attributs sans risque, le nom du fichier du logo et le titre. */
    internal fun extInf(content: String): String {
        var i = 0
        while (i < content.length && content[i].isWhitespace()) i++
        val start = i
        while (i < content.length && !content[i].isWhitespace() && content[i] != ',') i++
        val duration = content.substring(start, i).ifEmpty { "-1" }
        val parsed = AttributeParser.parse(content, i)
        val attributes = buildList {
            for (key in KEPT) {
                val value = parsed.attributes[key] ?: continue
                if ("://" in value) continue
                add("$key=\"${value.replace('"', '\'')}\"")
            }
            parsed.attributes["tvg-logo"]?.let(::logoName)?.let { add("tvg-logo=\"http://$LOGO_HOST/$it\"") }
        }
        val title = parsed.title?.trim().orEmpty()
        return buildString {
            append("#EXTINF:").append(duration)
            attributes.forEach { append(' ').append(it) }
            append(',').append(title)
        }
    }

    /** Nom du fichier d'un logo (« tf1.png »), sans le serveur ni les paramètres. */
    private fun logoName(url: String): String? =
        url.substringBefore('?').substringBefore('#').trimEnd('/').substringAfterLast('/')
            .takeIf { it.isNotBlank() && "=" !in it && it.length <= 120 }

    /**
     * Adresse d'une entrée réduite à sa forme : serveur remplacé, identifiants Xtream remplacés par « u » et « p »,
     * paramètres retirés (`http://iptv.invalid/live/u/p/123.ts`).
     */
    internal fun address(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return "http://$HOST/stream"
        val segments = parsed.pathSegments.filter { it.isNotEmpty() }
        val kinds = setOf("live", "movie", "series", "timeshift")
        val shape = when {
            // http://serveur/live/<identifiant>/<mot de passe>/123.ts
            segments.size >= 4 && segments[0].lowercase() in kinds -> listOf(segments[0], "u", "p") + segments.drop(3)
            // http://serveur/<identifiant>/<mot de passe>/123 (direct sans « live »)
            segments.size == 3 -> listOf("u", "p", segments[2])
            else -> segments.mapIndexed { index, segment -> if (index == segments.lastIndex) segment else "x" }
        }
        return "http://$HOST/" + shape.joinToString("/")
    }

    private fun scrub(line: String, secrets: List<String>): String {
        var out = line
        for (secret in secrets) {
            if (secret in out) out = out.replace(secret, "•")
        }
        return out
    }
}
