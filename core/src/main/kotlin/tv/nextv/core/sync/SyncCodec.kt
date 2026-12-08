package tv.nextv.core.sync

import okio.Buffer
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Télé qui a déposé un document : identifiant tiré au hasard, nom affiché, version de l'appli, date du dépôt. */
data class SyncDevice(val id: String, val name: String, val app: String = "", val at: Long = 0)

/** Document déposé par une télé, avec la télé qui l'a déposé. */
data class SyncFile(val device: SyncDevice, val document: SyncDocument)

/**
 * Groupe de télés reliées : page filebin commune ([bin], tirée au hasard) et clé de chiffrement des documents
 * ([key], 32 octets). Sans la clé, la page ne montre que des octets illisibles.
 */
class SyncGroup(val bin: String, val key: ByteArray) {
    fun encode(): String = "$bin~${key.toByteString().hex()}"

    override fun equals(other: Any?): Boolean = other is SyncGroup && other.bin == bin && other.key.contentEquals(key)

    override fun hashCode(): Int = bin.hashCode()

    companion object {
        fun decode(text: String): SyncGroup? {
            val bin = text.substringBefore('~', "").takeIf { it.startsWith(BIN_PREFIX) } ?: return null
            val key = runCatching { text.substringAfter('~').decodeHex().toByteArray() }.getOrNull() ?: return null
            return if (key.size == KEY_BYTES) SyncGroup(bin, key) else null
        }

        fun create(random: SecureRandom = SecureRandom()): SyncGroup =
            SyncGroup(BIN_PREFIX + randomText(random, 24), ByteArray(KEY_BYTES).also(random::nextBytes))

        const val BIN_PREFIX = "nixtv-sync-"
        const val KEY_BYTES = 32
    }
}

/** Texte de [length] lettres et chiffres sans ambiguïté (ni « l », ni « o », ni « 0 », ni « 1 »). */
internal fun randomText(random: SecureRandom, length: Int): String {
    val letters = "abcdefghijkmnpqrstuvwxyz23456789"
    return (1..length).map { letters[random.nextInt(letters.length)] }.joinToString("")
}

class SyncFormatException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Fichiers déposés sur la page commune : JSON compressé puis chiffré (AES-GCM, qui refuse aussi un fichier modifié).
 * Format : « NXS1 », 12 octets d'IV, puis le chiffré.
 */
object SyncCodec {
    private val MAGIC = "NXS1".toByteArray(Charsets.US_ASCII)
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun encodeFile(file: SyncFile, key: ByteArray): ByteArray = encrypt(documentJson(file).toString().toByteArray(Charsets.UTF_8), key)

    /** @throws SyncFormatException fichier illisible (autre clé, abîmé, pas un document de l'appli). */
    fun decodeFile(bytes: ByteArray, key: ByteArray): SyncFile = parseFile(String(decrypt(bytes, key), Charsets.UTF_8))

    /** Document seul, en clair (état gardé sur l'appareil, lui-même chiffré par l'appareil). */
    fun documentJson(file: SyncFile): JSONObject {
        val entries = JSONObject()
        for ((key, entry) in file.document.entries) {
            entries.put(key, JSONArray().put(entry.time).put(entry.value ?: JSONObject.NULL))
        }
        return JSONObject()
            .put("v", 1)
            .put("device", JSONObject().put("id", file.device.id).put("name", file.device.name).put("app", file.device.app).put("at", file.device.at))
            .put("e", entries)
    }

    /** @throws SyncFormatException */
    fun parseFile(text: String): SyncFile = try {
        val root = JSONObject(text)
        val device = root.getJSONObject("device")
        SyncFile(
            SyncDevice(device.getString("id"), device.optString("name"), device.optString("app"), device.optLong("at")),
            parseEntries(root.optJSONObject("e") ?: JSONObject()),
        )
    } catch (e: JSONException) {
        throw SyncFormatException("Document illisible", e)
    }

    private fun parseEntries(json: JSONObject): SyncDocument {
        val entries = HashMap<String, SyncEntry>(json.length() * 2)
        for (key in json.keys()) {
            val pair = json.optJSONArray(key) ?: continue
            val time = pair.optLong(0, -1)
            if (time < 0) continue
            val value = if (pair.isNull(1)) null else pair.optString(1)
            entries[key] = SyncEntry(value, time)
        }
        return SyncDocument(entries)
    }

    fun encrypt(plain: ByteArray, key: ByteArray): ByteArray {
        val packed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(plain) } }.toByteArray()
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        return MAGIC + iv + cipher.doFinal(packed)
    }

    /** @throws SyncFormatException */
    fun decrypt(bytes: ByteArray, key: ByteArray): ByteArray {
        if (bytes.size <= MAGIC.size + IV_BYTES || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw SyncFormatException("Pas un document de l'appli")
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, bytes, MAGIC.size, IV_BYTES))
            val packed = cipher.doFinal(bytes, MAGIC.size + IV_BYTES, bytes.size - MAGIC.size - IV_BYTES)
            GZIPInputStream(ByteArrayInputStream(packed)).use { it.readBytes() }
        } catch (e: GeneralSecurityException) {
            throw SyncFormatException("Autre clé ou fichier abîmé", e)
        } catch (e: IOException) {
            throw SyncFormatException("Fichier abîmé", e)
        }
    }
}

/**
 * Liaison des télés par un code ([LINK_DIGITS] chiffres), tiré au hasard à chaque fois, valable [VALID_MILLIS] et pour
 * une seule télé. Rien de secret ne passe par filebin sous ce code :
 * 1. la télé qui affiche le code dépose une offre ([OFFER_FILE]) sur la page tirée du code ([pairBin]) : sa clé
 *    publique éphémère (ECDH P-256), chiffrée avec une clé tirée du code ([pairKey]) ;
 * 2. la télé qui saisit le code y dépose sa demande ([REQUEST_PREFIX]) : son nom et sa propre clé publique éphémère ;
 * 3. la première télé montre la demande avec un nombre de vérification ([checkNumber], tiré des deux clés publiques,
 *    affiché aussi sur l'autre télé) ; acceptée, elle répond ([ANSWER_PREFIX]) avec le groupe chiffré par la clé que
 *    seules les deux télés peuvent calculer ([sharedKey]) ;
 * 4. la page est supprimée dès la réponse lue, ou à l'expiration du code.
 * Quelqu'un qui verrait le code (ou une photo de l'écran) ne peut donc rien sans qu'on accepte sa demande sur la télé,
 * et un nombre de vérification différent sur les deux télés trahit une demande échangée en route.
 *
 * Les codes à [CODE_DIGITS] chiffres servent à la configuration à distance ([RemoteSetupLink]).
 */
object SyncPairing {
    const val CODE_DIGITS = 6
    const val LINK_DIGITS = 8
    const val CHECK_DIGITS = 6
    const val OFFER_FILE = "offre.bin"
    const val REQUEST_PREFIX = "demande-"
    const val ANSWER_PREFIX = "reponse-"
    const val FILE_SUFFIX = ".bin"

    /** Durée de validité d'un code de liaison. */
    const val VALID_MILLIS = 10 * 60_000L

    fun newCode(random: SecureRandom = SecureRandom(), digits: Int = CODE_DIGITS): String =
        (1..digits).map { '0' + random.nextInt(10) }.joinToString("")

    /** Nouveau code de liaison, tiré au hasard (jamais le même d'une fois sur l'autre). */
    fun newLinkCode(random: SecureRandom = SecureRandom()): String = newCode(random, LINK_DIGITS)

    /**
     * Code saisi (espaces et tirets permis) ramené à ses chiffres ; `null` s'il n'a pas [digits] chiffres.
     */
    fun normalize(input: String, digits: Int = CODE_DIGITS): String? =
        input.filter { it.isDigit() }.takeIf { it.length == digits && input.all { c -> c.isDigit() || c == ' ' || c == '-' } }

    /** « 482 913 », « 4829 1306 » */
    fun display(code: String): String = when (code.length) {
        CODE_DIGITS -> code.substring(0, 3) + " " + code.substring(3)
        LINK_DIGITS -> code.substring(0, 4) + " " + code.substring(4)
        else -> code
    }

    /** Page filebin de la liaison sous [code]. */
    fun pairBin(code: String): String = "nixtv-pair-" + "nixtv-pair|$code".encodeUtf8().sha256().hex().take(24)

    /** Clé tirée du code : chiffre l'offre et les demandes (seul qui connaît le code peut demander). */
    fun pairKey(code: String): ByteArray = "nixtv-pair-key|$code".encodeUtf8().sha256().toByteArray()

    fun requestFile(id: String) = "$REQUEST_PREFIX$id$FILE_SUFFIX"

    fun answerFile(id: String) = "$ANSWER_PREFIX$id$FILE_SUFFIX"

    /** Paire de clés éphémère (ECDH P-256), gardée en mémoire le temps d'une liaison. */
    fun newKeyPair(random: SecureRandom = SecureRandom()): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    /** @throws SyncFormatException clé publique illisible. */
    private fun publicKeyOf(bytes: ByteArray): PublicKey = try {
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    } catch (e: GeneralSecurityException) {
        throw SyncFormatException("Clé publique illisible", e)
    }

    /**
     * Clé de la réponse, la même sur les deux télés : secret ECDH de [own] et de la clé publique [other], lié aux deux
     * clés publiques de la liaison ([offerPublic] : celle de l'offre, [requestPublic] : celle de la demande).
     * @throws SyncFormatException clé publique illisible.
     */
    fun sharedKey(own: KeyPair, other: ByteArray, offerPublic: ByteArray, requestPublic: ByteArray): ByteArray {
        val secret = try {
            KeyAgreement.getInstance("ECDH").run {
                init(own.private)
                doPhase(publicKeyOf(other), true)
                generateSecret()
            }
        } catch (e: GeneralSecurityException) {
            throw SyncFormatException("Liaison impossible", e)
        }
        return Buffer().write("nixtv-pair-answer|".encodeUtf8()).write(secret).write(offerPublic).write(requestPublic)
            .sha256().toByteArray()
    }

    /** Nombre de vérification ([CHECK_DIGITS] chiffres) affiché sur les deux télés : le même si personne ne s'est glissé entre elles. */
    fun checkNumber(offerPublic: ByteArray, requestPublic: ByteArray): String {
        val bytes = Buffer().write("nixtv-pair-check|".encodeUtf8()).write(offerPublic).write(requestPublic).sha256().toByteArray()
        val number = bytes.take(8).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) } and Long.MAX_VALUE
        return (number % 1_000_000L).toString().padStart(CHECK_DIGITS, '0')
    }

    /** Offre de la télé qui affiche le code : sa clé publique, son nom, la fin de validité du code. */
    class Offer(val publicKey: ByteArray, val from: String, val expiresAt: Long)

    fun encodeOffer(offer: Offer, code: String): ByteArray = SyncCodec.encrypt(
        JSONObject().put("v", 2).put("pub", offer.publicKey.toByteString().base64()).put("from", offer.from).put("expires", offer.expiresAt)
            .toString().toByteArray(Charsets.UTF_8),
        pairKey(code),
    )

    /** `null` si l'offre est illisible avec ce code. */
    fun decodeOffer(bytes: ByteArray, code: String): Offer? = readJson(bytes, pairKey(code))?.let { json ->
        val key = json.optString("pub").decodeBase64()?.toByteArray() ?: return null
        Offer(key, json.optString("from"), json.optLong("expires"))
    }

    /** Demande de la télé qui a saisi le code : son nom et sa clé publique. */
    class Request(val publicKey: ByteArray, val name: String)

    fun encodeRequest(request: Request, code: String): ByteArray = SyncCodec.encrypt(
        JSONObject().put("v", 2).put("pub", request.publicKey.toByteString().base64()).put("name", request.name)
            .toString().toByteArray(Charsets.UTF_8),
        pairKey(code),
    )

    /** `null` si la demande est illisible avec ce code. */
    fun decodeRequest(bytes: ByteArray, code: String): Request? = readJson(bytes, pairKey(code))?.let { json ->
        val key = json.optString("pub").decodeBase64()?.toByteArray() ?: return null
        Request(key, json.optString("name"))
    }

    /** Réponse : le groupe et sa page en usage si la demande est acceptée, `null` si elle est refusée. */
    class Answer(val group: SyncGroup?, val generation: Int, val from: String)

    fun encodeAnswer(answer: Answer, key: ByteArray): ByteArray = SyncCodec.encrypt(
        JSONObject().put("v", 2).put("group", answer.group?.encode() ?: JSONObject.NULL).put("generation", answer.generation)
            .put("from", answer.from).toString().toByteArray(Charsets.UTF_8),
        key,
    )

    /** `null` si la réponse est illisible avec cette clé (fausse réponse déposée par un autre). */
    fun decodeAnswer(bytes: ByteArray, key: ByteArray): Answer? = readJson(bytes, key)?.let { json ->
        val group = if (json.isNull("group")) null else SyncGroup.decode(json.optString("group")) ?: return null
        Answer(group, json.optInt("generation"), json.optString("from"))
    }

    private fun readJson(bytes: ByteArray, key: ByteArray): JSONObject? = try {
        JSONObject(String(SyncCodec.decrypt(bytes, key), Charsets.UTF_8))
    } catch (e: SyncFormatException) {
        null
    } catch (e: JSONException) {
        null
    }

    /**
     * Anciennes invitations (jusqu'à 3.0.54) : code permanent tiré de la clé du groupe, invitation qui contenait le
     * groupe lui-même, redéposée tous les 3 jours. Servent seulement à les effacer de filebin.
     */
    fun legacyCode(group: SyncGroup): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(group.key, "HmacSHA256"))
        val bytes = mac.doFinal("nixtv-link-code".toByteArray(Charsets.UTF_8))
        val number = bytes.take(8).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) } and Long.MAX_VALUE
        return (number % 100_000_000L).toString().padStart(LINK_DIGITS, '0')
    }

    /** Page d'une ancienne invitation ([legacyCode]) ; [generation] > 0 quand filebin avait fermé les précédentes. */
    fun legacyInviteBin(code: String, generation: Int = 0): String {
        val base = "nixtv-link-" + "nixtv-link|$code".encodeUtf8().sha256().hex().take(20)
        return if (generation == 0) base else "$base-$generation"
    }
}
