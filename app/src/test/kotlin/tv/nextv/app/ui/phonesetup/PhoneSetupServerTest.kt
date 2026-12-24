package tv.nextv.app.ui.phonesetup

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.nextv.app.Atlas
import tv.nextv.app.AtlasActivation
import tv.nextv.app.Iron
import tv.nextv.app.King
import tv.nextv.app.PlaylistImport
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Page du téléphone : seule l'adresse avec le code répond, une seule playlist est acceptée. */
class PhoneSetupServerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val received = mutableListOf<PlaylistImport>()
    private val server = PhoneSetupServer { received += it }
    private val port = server.start(scope)

    private val kingServers = King.servers
    private val ironServers = Iron.servers
    private val atlasServers = Atlas.servers
    private val ironLookup = Iron.hostLookup
    private val atlasActivation = Triple(Atlas.activationUrl, Atlas.apiUser, Atlas.apiPass)

    @After
    fun stop() {
        server.stop()
        scope.cancel()
        King.servers = kingServers
        Iron.servers = ironServers
        Atlas.servers = atlasServers
        Iron.hostLookup = ironLookup
        Atlas.activationUrl = atlasActivation.first
        Atlas.apiUser = atlasActivation.second
        Atlas.apiPass = atlasActivation.third
    }

    private fun request(path: String, form: Map<String, String>? = null): Pair<Int, String> {
        val connection = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        if (form != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            val body = form.entries.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }
            connection.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = connection.responseCode
        val text = (if (code < 400) connection.inputStream else connection.errorStream).bufferedReader().readText()
        return code to text
    }

    @Test
    fun wrongAddressIsRefused() {
        assertEquals(404, request("/nimporte").first)
        assertEquals(404, request("/").first)
    }

    @Test
    fun xtreamAccountArrivesOnce() {
        val (code, page) = request("/${server.token}")
        assertEquals(200, code)
        assertTrue(page.contains("Envoyer à la télé"))
        val (_, sent) = request("/${server.token}", mapOf("mode" to "xtream", "name" to "Salon", "server" to "http://serveur.example:8080", "username" to "moi", "password" to "secret"))
        assertTrue(sent, sent.contains("C'est envoyé"))
        assertEquals(1, received.size)
        val import = received.single()
        assertEquals("Salon", import.name)
        assertTrue(import.url, import.url.startsWith("http://serveur.example:8080/get.php") && import.url.contains("username=moi"))
        // Second envoi : refusé.
        val (_, again) = request("/${server.token}", mapOf("mode" to "m3u", "url" to "http://autre.example/p.m3u"))
        assertTrue(again.contains("Déjà envoyé"))
        assertEquals(1, received.size)
    }

    @Test
    fun aFormForSeveralSendsAcceptsEachOne() {
        val sent = mutableListOf<Map<String, String>>()
        val multi = PhoneSetupServer(
            object : PhoneForm {
                override val single = false
                override fun page(error: String?): String = page(error, emptyMap())
                override fun page(error: String?, form: Map<String, String>): String = PhoneSetupPage.remoteForm(error, server = "king365", values = form)
                override fun submit(form: Map<String, String>): PhoneFormReply =
                    if (form["code"].isNullOrEmpty()) PhoneFormReply.Retry("Code manquant") else PhoneFormReply.Done("C'est parti !", "").also { sent += form }
            },
        )
        val multiPort = multi.start(scope)
        try {
            fun post(form: Map<String, String>): String {
                val connection = URL("http://127.0.0.1:$multiPort/${multi.token}").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.doOutput = true
                val body = form.entries.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }
                connection.outputStream.use { it.write(body.toByteArray()) }
                return connection.inputStream.bufferedReader().readText()
            }
            // Erreur : la saisie revient dans les champs, écrite sans risque pour la page.
            val refused = post(mapOf("code" to "", "server" to "http://s.example", "username" to "moi", "password" to "a\"<b"))
            assertTrue(refused.contains("Code manquant"))
            assertTrue(refused, refused.contains("value=\"http://s.example\"") && refused.contains("value=\"moi\"") && refused.contains("value=\"a&quot;&lt;b\""))
            assertTrue(post(mapOf("code" to "123456", "server" to "king365")).contains("C'est parti"))
            assertTrue(post(mapOf("code" to "654321", "server" to "king365")).contains("C'est parti"))
            assertEquals(listOf("123456", "654321"), sent.map { it["code"] })
        } finally {
            multi.stop()
        }
    }

    @Test
    fun formErrorsAreShownOnThePhone() {
        val (_, page) = request("/${server.token}", mapOf("mode" to "m3u", "url" to "ftp://non"))
        assertTrue(page.contains("http:// ou https://"))
        assertTrue(received.isEmpty())
    }

    @Test
    fun formParsing() {
        assertEquals(mapOf("a" to "b c", "d" to "é&"), parseForm("a=b+c&d=%C3%A9%26"))
        assertTrue(phoneImport(mapOf("mode" to "xtream", "server" to "", "username" to "u", "password" to "p")) is PhoneImportResult.Error)
        // Identifiant et mot de passe collés avec des espaces en trop (SMS, e-mail) : le compte tel quel.
        val pasted = phoneImport(mapOf("mode" to "xtream", "server" to " http://s.example:8080 ", "username" to " u ", "password" to " p\n")) as PhoneImportResult.Ok
        assertEquals("http://s.example:8080/get.php?username=u&password=p&type=m3u_plus&output=ts", pasted.import.url)
        assertTrue(phoneImport(mapOf("mode" to "xtream", "server" to "http://s.example:8080", "username" to "u", "password" to " ")) is PhoneImportResult.Error)
        val m3u = phoneImport(mapOf("mode" to "m3u", "url" to " https://x.example/l.m3u ")) as PhoneImportResult.Ok
        assertEquals("https://x.example/l.m3u", m3u.import.url)
        assertNull(m3u.import.name)
    }

    @Test
    fun theTabsFollowTheProvidersThisTvKnows() {
        King.servers = listOf("http://king.example:80")
        Iron.servers = listOf("http://iron.example:8080", "http://iron2.example:8080")
        Atlas.servers = emptyList()
        Atlas.activationUrl = ""
        val (_, page) = request("/${server.token}")
        for (tab in listOf("value=\"king\"", "value=\"iron\"", "value=\"xtream\"", "value=\"m3u\"")) assertTrue(tab, page.contains(tab))
        // Atlas : aucun serveur connu et pas de recherche → pas d'onglet.
        assertEquals(Atlas.hostLookup.isNotBlank(), page.contains("value=\"atlas\""))
        // King, premier fournisseur, est choisi d'office.
        assertTrue(page.contains("value=\"king\" checked"))
    }

    @Test
    fun anIronAccountOpensInTheIronTab() {
        Iron.servers = listOf("http://iron.example:8080", "http://iron2.example:8080")
        val (_, sent) = request("/${server.token}", mapOf("mode" to "iron", "username" to " moi ", "password" to "secret"))
        assertTrue(sent, sent.contains("C'est envoyé"))
        val import = received.single()
        assertEquals("Iron TV", import.name)
        assertEquals("http://iron.example:8080/get.php?username=moi&password=secret&type=m3u_plus&output=ts", import.url)
    }

    @Test
    fun anIronAccountWithoutKnownServersIsExplained() {
        Iron.servers = emptyList()
        Iron.hostLookup = "http://recherche.example/api/host.php"
        val (_, page) = request("/${server.token}", mapOf("mode" to "iron", "username" to "moi", "password" to "secret"))
        assertTrue(page, page.contains("ne connaît pas encore les serveurs Iron"))
        assertTrue(received.isEmpty())
    }

    @Test
    fun anAtlasCodeIsConvertedByTheTv() {
        Atlas.servers = listOf("http://atlas.example:80")
        val codes = mutableListOf<String>()
        val activate = { code: String ->
            codes += code
            if (code == "1234") AtlasActivation.Result.Ok("a1", "p1") else AtlasActivation.Result.Failed("Code expiré")
        }
        val refused = phoneImport(mapOf("mode" to "atlas", "way" to "code", "code" to "9999"), activate) as PhoneImportResult.Error
        assertTrue(refused.message, refused.message.contains("Code expiré"))
        val ok = phoneImport(mapOf("mode" to "atlas", "way" to "code", "code" to " 1234 "), activate) as PhoneImportResult.Ok
        assertEquals("http://atlas.example:80/get.php?username=a1&password=p1&type=m3u_plus&output=ts", ok.import.url)
        assertEquals("Atlas Pro", ok.import.name)
        assertEquals(listOf("9999", "1234"), codes)
        // Identifiant et mot de passe : pas de conversion.
        val account = phoneImport(mapOf("mode" to "atlas", "way" to "account", "code" to "1234", "username" to "u", "password" to "p"), activate) as PhoneImportResult.Ok
        assertTrue(account.import.url.contains("username=u&password=p"))
        assertEquals(2, codes.size)
        assertTrue(phoneImport(mapOf("mode" to "atlas", "way" to "code", "code" to " "), activate) is PhoneImportResult.Error)
    }

    @Test
    fun theAtlasCodeChoiceIsOfferedOnlyWhenThisVersionCanConvert() {
        Atlas.servers = listOf("http://atlas.example:80")
        Atlas.activationUrl = ""
        assertFalse(phoneProviders().single { it.mode == "atlas" }.code)
        Atlas.activationUrl = "http://panneau.example"
        Atlas.apiUser = "u"
        Atlas.apiPass = "p"
        assertTrue(phoneProviders().single { it.mode == "atlas" }.code)
        assertTrue(PhoneSetupPage.form(null, phoneProviders()).contains("['atlas']"))
    }

    @Test
    fun xtreamBackupServersAndLinkCredentialsArriveToo() {
        val xtream = phoneImport(
            mapOf("mode" to "xtream", "server" to "http://s.example:8080", "username" to "u", "password" to "p", "mirrors" to "http://s2.example:8080\r\n http://s3.example:80 "),
        ) as PhoneImportResult.Ok
        assertEquals(listOf("http://s2.example:8080", "http://s3.example:80"), xtream.import.mirrors)
        val link = phoneImport(mapOf("mode" to "m3u", "url" to "http://x.example/l.m3u", "link_username" to " moi ", "link_password" to "secret")) as PhoneImportResult.Ok
        assertEquals("moi", link.import.username)
        assertEquals("secret", link.import.password)
        val plain = phoneImport(mapOf("mode" to "m3u", "url" to "http://x.example/l.m3u", "link_username" to "", "link_password" to "")) as PhoneImportResult.Ok
        assertNull(plain.import.username)
        assertNull(plain.import.password)
    }

    @Test
    fun whatWasTypedComesBackAfterAnError() {
        val (_, page) = request("/${server.token}", mapOf("mode" to "xtream", "name" to "Salon \"bas\"", "server" to "http://s.example:8080", "username" to "moi", "password" to ""))
        assertTrue(page.contains("Remplissez le serveur"))
        assertTrue(page.contains("value=\"xtream\" checked"))
        assertTrue(page.contains("value=\"http://s.example:8080\""))
        assertTrue(page.contains("value=\"moi\""))
        // Texte échappé : pas de HTML injecté.
        assertTrue(page.contains("Salon &quot;bas&quot;"))
        assertTrue(received.isEmpty())
    }
}
