package tv.nextv.app.ui.editor

import android.app.Application
import android.os.Looper
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.core.repository.SourceInput
import tv.nextv.app.AppContainer
import tv.nextv.app.Atlas
import tv.nextv.app.Iron
import tv.nextv.app.King
import tv.nextv.app.PlaylistImport
import tv.nextv.app.ui.phonesetup.PhoneImportResult
import tv.nextv.app.ui.phonesetup.PhoneSetupPage
import tv.nextv.app.ui.phonesetup.phoneImport
import tv.nextv.app.ui.phonesetup.phoneProviders
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.model.SourceLocation

/** Onglet King : identifiant et mot de passe, serveurs (principal et secours) fournis par l'application. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KingAccountTest {

    @get:Rule
    val compose = createComposeRule()

    private val previous = King.servers
    private val previousIron = Iron.servers
    private val previousAtlas = Atlas.servers

    @Before
    fun servers() {
        King.servers = King.parse("http://king-a.test:80\nhttp://king-b.test:80, http://king-c.test")
        Iron.servers = Iron.parse("http://iron-a.test:8080 http://iron-b.test:8080")
        Atlas.servers = Atlas.parse("http://atlas-a.test:80 http://atlas-b.test:80")
    }

    @After
    fun restore() {
        King.servers = previous
        Iron.servers = previousIron
        Atlas.servers = previousAtlas
    }

    @Test
    fun `an Iron account is saved with its built-in servers and reopens in the Iron tab`() {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val editor = SourceEditorViewModel(container, SavedStateHandle())
        editor.edit { it.withMode(LocationMode.IRON).copy(xtreamUsername = "moi", xtreamPassword = "secret") }
        editor.save()
        idleUntil { editor.state.value.saved != null }

        val source = runBlocking { container.playlistStore.getSources() }.single()
        assertEquals("Iron TV", source.name)
        val url = (source.location as SourceLocation.Remote).url
        assertTrue(url, url.startsWith("http://iron-a.test:8080/get.php?username=moi&password=secret&"))
        assertEquals(listOf("http://iron-b.test:8080"), source.mirrors)

        val reopened = SourceEditorViewModel(container, SavedStateHandle(mapOf(SourceEditorViewModel.ARG_SOURCE_ID to source.id)))
        idleUntil { !reopened.state.value.loading && reopened.state.value.sourceId != null }
        assertEquals(LocationMode.IRON, reopened.state.value.mode)
        assertEquals("moi", reopened.state.value.xtreamUsername)
    }

    @Test
    fun `an Atlas account is saved with its built-in servers and reopens in the Atlas tab`() {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val editor = SourceEditorViewModel(container, SavedStateHandle())
        editor.edit { it.withMode(LocationMode.ATLAS).copy(xtreamUsername = "moi", xtreamPassword = "secret") }
        editor.save()
        idleUntil { editor.state.value.saved != null }

        val source = runBlocking { container.playlistStore.getSources() }.single()
        assertEquals("Atlas Pro", source.name)
        val url = (source.location as SourceLocation.Remote).url
        assertTrue(url, url.startsWith("http://atlas-a.test:80/get.php?username=moi&password=secret&"))
        assertEquals(listOf("http://atlas-b.test:80"), source.mirrors)

        val reopened = SourceEditorViewModel(container, SavedStateHandle(mapOf(SourceEditorViewModel.ARG_SOURCE_ID to source.id)))
        idleUntil { !reopened.state.value.loading && reopened.state.value.sourceId != null }
        assertEquals(LocationMode.ATLAS, reopened.state.value.mode)
        assertEquals("moi", reopened.state.value.xtreamUsername)
    }

    @Test
    fun `an Atlas code is converted into username and password`() {
        val panel = MockWebServer()
        panel.enqueue(
            MockResponse.Builder()
                .body("""{"result":"success","logindetails":{"username":"u123","password":"p456"}}""")
                .build(),
        )
        panel.start()
        val prevUrl = Atlas.activationUrl
        val prevUser = Atlas.apiUser
        val prevPass = Atlas.apiPass
        try {
            Atlas.activationUrl = panel.url("/").toString()
            Atlas.apiUser = "k1"
            Atlas.apiPass = "k2"
            val container = AppContainer(RuntimeEnvironment.getApplication())
            val editor = SourceEditorViewModel(container, SavedStateHandle())
            editor.edit { it.withMode(LocationMode.ATLAS).copy(atlasCode = "ABC123") }
            editor.activateAtlasCode()
            idleUntil { !editor.state.value.activating && (editor.state.value.xtreamUsername.isNotBlank() || editor.state.value.activationError != null) }
            assertEquals("u123", editor.state.value.xtreamUsername)
            assertEquals("p456", editor.state.value.xtreamPassword)
            assertEquals("", editor.state.value.atlasCode)
            assertEquals(null, editor.state.value.activationError)
        } finally {
            Atlas.activationUrl = prevUrl
            Atlas.apiUser = prevUser
            Atlas.apiPass = prevPass
            panel.close()
        }
    }

    @Test
    fun `a refused Atlas code shows the panel message`() {
        val panel = MockWebServer()
        panel.enqueue(MockResponse.Builder().body("""{"result":"error","message":"Code expired"}""").build())
        panel.start()
        val prevUrl = Atlas.activationUrl
        val prevUser = Atlas.apiUser
        val prevPass = Atlas.apiPass
        try {
            Atlas.activationUrl = panel.url("/").toString()
            Atlas.apiUser = "k1"
            Atlas.apiPass = "k2"
            val container = AppContainer(RuntimeEnvironment.getApplication())
            val editor = SourceEditorViewModel(container, SavedStateHandle())
            editor.edit { it.withMode(LocationMode.ATLAS).copy(atlasCode = "BAD") }
            editor.activateAtlasCode()
            idleUntil { !editor.state.value.activating && editor.state.value.activationError != null }
            assertEquals("Code expired", editor.state.value.activationError)
            assertEquals("", editor.state.value.xtreamUsername)
        } finally {
            Atlas.activationUrl = prevUrl
            Atlas.apiUser = prevUser
            Atlas.apiPass = prevPass
            panel.close()
        }
    }

    private fun idleUntil(condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        error("délai dépassé")
    }

    @Test
    fun `a King account is saved with the built-in servers and reopens in the King tab`() {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val editor = SourceEditorViewModel(container, SavedStateHandle())
        // Identifiant et mot de passe collés avec des espaces en trop : le compte tel quel.
        editor.edit { it.withMode(LocationMode.KING).copy(xtreamUsername = " moi ", xtreamPassword = "secret ") }
        editor.save()
        idleUntil { editor.state.value.saved != null }

        val source = runBlocking { container.playlistStore.getSources() }.single()
        assertEquals(King.DEFAULT_NAME, source.name)
        val url = (source.location as SourceLocation.Remote).url
        assertTrue(url, url.startsWith("http://king-a.test:80/get.php?username=moi&password=secret&"))
        assertEquals(listOf("http://king-b.test:80", "http://king-c.test"), source.mirrors)

        val reopened = SourceEditorViewModel(container, SavedStateHandle(mapOf(SourceEditorViewModel.ARG_SOURCE_ID to source.id)))
        idleUntil { !reopened.state.value.loading && reopened.state.value.sourceId != null }
        assertEquals(LocationMode.KING, reopened.state.value.mode)
        assertEquals("moi", reopened.state.value.xtreamUsername)
        assertEquals("secret", reopened.state.value.xtreamPassword)
    }

    @Test
    fun `a King account sent from the phone opens in the King tab`() {
        val result = phoneImport(mapOf("mode" to "king", "username" to "moi", "password" to "secret")) as PhoneImportResult.Ok
        assertTrue(result.import.url.startsWith("http://king-a.test:80/get.php?username=moi"))
        assertEquals(King.DEFAULT_NAME, result.import.name)
        assertTrue(phoneImport(mapOf("mode" to "king", "username" to "moi", "password" to "")) is PhoneImportResult.Error)
        assertTrue(PhoneSetupPage.form(error = null, providers = phoneProviders()).contains("value=\"king\" checked"))

        val container = AppContainer(RuntimeEnvironment.getApplication())
        container.playlistImport.value = result.import
        val editor = SourceEditorViewModel(container, SavedStateHandle())
        assertEquals(LocationMode.KING, editor.state.value.mode)
        assertEquals("moi", editor.state.value.xtreamUsername)
        // Lien quelconque : pas King.
        container.playlistImport.value = PlaylistImport("http://autre.test/get.php?username=a&password=b", null, null, null)
        assertEquals(LocationMode.URL, SourceEditorViewModel(container, SavedStateHandle()).state.value.mode)
        // Compte Iron : onglet Iron.
        container.playlistImport.value = (phoneImport(mapOf("mode" to "iron", "username" to "fer", "password" to "pw")) as PhoneImportResult.Ok).import
        val iron = SourceEditorViewModel(container, SavedStateHandle()).state.value
        assertEquals(LocationMode.IRON, iron.mode)
        assertEquals("fer", iron.xtreamUsername)
        assertEquals("Iron TV", iron.name)
        // Compte Xtream avec serveurs de secours : ils arrivent dans l'éditeur.
        container.playlistImport.value = (
            phoneImport(mapOf("mode" to "xtream", "server" to "http://x.test:8080", "username" to "u", "password" to "p", "mirrors" to "http://y.test:8080")) as PhoneImportResult.Ok
            ).import
        assertEquals(listOf("http://y.test:8080"), SourceEditorViewModel(container, SavedStateHandle()).state.value.mirrors)
    }

    @Test
    fun `the King tab asks only for the username and password`() {
        var state by mutableStateOf(EditorState(name = ""))
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                SourceEditorContent(
                    state = state,
                    snackbarHostState = remember { SnackbarHostState() },
                    onEdit = { edit -> state = edit(state) },
                    onPick = {},
                    onSave = {},
                    onBack = {},
                )
            }
        }
        compose.onNodeWithText("King").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(LocationMode.KING, state.mode)
        compose.onNodeWithText("Identifiant").assertExists()
        compose.onNodeWithText("Adresse du serveur").assertDoesNotExist()
        compose.onNodeWithText("Ajouter un serveur").assertDoesNotExist()
        // Onglet Iron à côté, même formulaire.
        compose.onNodeWithText("Iron").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(LocationMode.IRON, state.mode)
        compose.onNodeWithText("Identifiant").assertExists()
        compose.onNodeWithText("Adresse du serveur").assertDoesNotExist()
        // Onglet Atlas à côté, même formulaire.
        compose.onNodeWithText("Atlas").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(LocationMode.ATLAS, state.mode)
        compose.onNodeWithText("Identifiant").assertExists()
        compose.onNodeWithText("Adresse du serveur").assertDoesNotExist()
    }

    /**
     * Nouveaux serveurs King dans une version plus récente : une playlist King déjà enregistrée les reprend au
     * démarrage, une autre playlist n'est pas touchée.
     */
    @Test
    fun `saved King playlists follow the servers of the app`() = runBlocking {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val store = container.playlistStore
        val king = container.sourceRepository.add(
            SourceInput("King", SourceLocation.Remote("http://king-a.test:80/get.php?username=moi&password=secret&type=m3u_plus"), mirrors = listOf("http://king-b.test:80")),
        )
        val other = container.sourceRepository.add(
            SourceInput("Autre", SourceLocation.Remote("http://autre.test/get.php?username=a&password=b"), mirrors = listOf("http://autre-2.test")),
        )
        // Version suivante : un serveur ajouté (king-d), un retiré (king-b).
        King.servers = King.parse("http://king-a.test:80 http://king-c.test http://king-d.test")

        // Serveurs de secours mis à jour, adresse inchangée : rien à relire.
        assertEquals(emptySet<Long>(), King.syncMirrors(store))
        assertEquals(listOf("http://king-c.test", "http://king-d.test"), store.getSource(king)!!.mirrors)
        assertEquals(listOf("http://autre-2.test"), store.getSource(other)!!.mirrors)
        // Déjà à jour : rien à faire au démarrage suivant.
        assertEquals(emptySet<Long>(), King.syncMirrors(store))
    }

    /**
     * Iron change de serveur : NixTV lit les serveurs du moment à l'adresse de recherche (comme l'appli d'origine), la
     * playlist passe sur le nouveau serveur avec le même compte et se relit ; ils restent connus au lancement suivant.
     */
    @Test
    fun `an Iron playlist follows the servers announced by the provider`() = runBlocking {
        val lookup = MockWebServer()
        lookup.enqueue(
            MockResponse.Builder().body(
                """{"su":"http:\/\/iron-new.test:8080","ac":"http:\/\/activation.test\/protocol\/receiver.php","su2":"http:\/\/iron-spare.test:8080"}""",
            ).build(),
        )
        lookup.start()
        val previousLookup = Iron.hostLookup
        try {
            Iron.hostLookup = lookup.url("/api/host.php").toString()
            val container = AppContainer(RuntimeEnvironment.getApplication())
            val store = container.playlistStore
            val iron = container.sourceRepository.add(
                SourceInput("Iron TV", SourceLocation.Remote("http://iron-a.test:8080/get.php?username=moi&password=secret&type=m3u_plus"), mirrors = listOf("http://iron-b.test:8080")),
            )
            val directory = java.io.File(RuntimeEnvironment.getApplication().filesDir, "providers-test")
            val hosts = tv.nextv.app.ProviderHosts(directory, { okhttp3.OkHttpClient() }, { listOf(Iron) })

            assertTrue(hosts.refresh())
            assertEquals(listOf("http://iron-new.test:8080", "http://iron-spare.test:8080"), Iron.servers)
            assertEquals(setOf(iron), Iron.syncMirrors(store))
            val moved = store.getSource(iron)!!
            assertEquals("http://iron-new.test:8080/get.php?username=moi&password=secret&type=m3u_plus", (moved.location as SourceLocation.Remote).url)
            assertEquals(listOf("http://iron-spare.test:8080"), moved.mirrors)
            // Une playlist ajoutée ensuite prend le serveur du moment.
            assertTrue(Iron.playlistUrl("moi", "secret")!!.startsWith("http://iron-new.test:8080/"))

            // Lancement suivant, hors ligne : serveurs repris du fichier, ancienne adresse toujours reconnue.
            Iron.servers = Iron.parse("http://iron-a.test:8080 http://iron-b.test:8080")
            Iron.formerServers = emptyList()
            hosts.restore()
            assertEquals(listOf("http://iron-new.test:8080", "http://iron-spare.test:8080"), Iron.servers)
            assertTrue(Iron.owns("http://iron-a.test:8080/get.php?username=moi&password=secret"))
        } finally {
            Iron.hostLookup = previousLookup
            Iron.formerServers = emptyList()
            lookup.close()
        }
    }

    /** Application fabriquée sans serveurs Iron, seulement l'adresse de recherche : l'onglet apparaît avec la réponse. */
    @Test
    fun `without built-in servers the Iron tab comes with the lookup answer`() = runBlocking {
        val lookup = MockWebServer()
        lookup.enqueue(MockResponse.Builder().body("""{"su":"http:\/\/iron-new.test:8080"}""").build())
        lookup.start()
        val previousLookup = Iron.hostLookup
        try {
            Iron.servers = emptyList()
            Iron.hostLookup = lookup.url("/api/host.php").toString()
            assertTrue(!Iron.available)
            val directory = java.io.File(RuntimeEnvironment.getApplication().filesDir, "providers-empty")
            val hosts = tv.nextv.app.ProviderHosts(directory, { okhttp3.OkHttpClient() }, { listOf(Iron) })
            hosts.restore()
            assertTrue(hosts.refresh())
            assertTrue(Iron.available)
            assertTrue(Iron.owns("http://iron-new.test:8080/get.php?username=moi&password=secret"))
        } finally {
            Iron.hostLookup = previousLookup
            Iron.formerServers = emptyList()
            lookup.close()
        }
    }

    /**
     * Serveur connu : rien n'est redemandé au démarrage, sauf une vérification par jour ; la playlist ne charge plus →
     * le fournisseur est interrogé et elle passe sur le serveur annoncé. Une autre playlist n'est jamais touchée.
     */
    @Test
    fun `the provider is asked again only once a day or when its playlist stops loading`() = runBlocking {
        val lookup = MockWebServer()
        lookup.enqueue(MockResponse.Builder().body("""{"su":"http:\/\/iron-new.test:8080"}""").build())
        lookup.enqueue(MockResponse.Builder().body("""{"su":"http:\/\/iron-newer.test:8080"}""").build())
        lookup.start()
        val previousLookup = Iron.hostLookup
        try {
            var now = 1_000_000_000_000L
            Iron.servers = emptyList()
            Iron.hostLookup = lookup.url("/api/host.php").toString()
            val container = AppContainer(RuntimeEnvironment.getApplication())
            val store = container.playlistStore
            val directory = java.io.File(RuntimeEnvironment.getApplication().filesDir, "providers-daily")
            val hosts = tv.nextv.app.ProviderHosts(directory, { okhttp3.OkHttpClient() }, { listOf(Iron) }, { now })

            // Premier lancement : aucun serveur, il faut demander.
            assertTrue(hosts.mustAsk)
            assertTrue(hosts.refresh())
            assertTrue(!hosts.mustAsk)
            assertTrue(!hosts.checkDue())
            now += 25L * 60 * 60 * 1000
            assertTrue(hosts.checkDue())

            val iron = container.sourceRepository.add(
                SourceInput("Iron TV", SourceLocation.Remote("http://iron-new.test:8080/get.php?username=moi&password=secret&type=m3u_plus")),
            )
            val other = container.sourceRepository.add(SourceInput("Autre", SourceLocation.Remote("http://autre.test/get.php?username=a&password=b")))
            assertTrue(!hosts.followMoved(store, other))
            assertEquals(1, lookup.requestCount)

            // La playlist Iron ne charge plus : nouveau serveur demandé, playlist déplacée.
            assertTrue(hosts.followMoved(store, iron))
            assertEquals(
                "http://iron-newer.test:8080/get.php?username=moi&password=secret&type=m3u_plus",
                (store.getSource(iron)!!.location as SourceLocation.Remote).url,
            )
            assertTrue(!hosts.checkDue())
        } finally {
            Iron.hostLookup = previousLookup
            Iron.formerServers = emptyList()
            lookup.close()
        }
    }

    @Test
    fun `only bare server addresses are read from a lookup answer`() {
        assertEquals(
            listOf("http://iron-new.test:8080", "http://iron-spare.test:8080"),
            tv.nextv.app.announcedServers(
                """{"su":"http:\/\/iron-new.test:8080","ac":"http:\/\/activation.test\/protocol\/receiver.php","su2":"http:\/\/iron-spare.test:8080\/"}""",
            ),
        )
        assertEquals(emptyList<String>(), tv.nextv.app.announcedServers("<html>maintenance</html>"))
    }

    /** La demande « getappdns » de King est un POST JSON signé : `sc = md5(identifiant*sel*aléatoire*mois)`. */
    @Test
    fun `the getappdns request body is signed like the original app`() {
        val recipe = tv.nextv.app.IntegratedProvider.SignedLookup("user1", "pass1", "salt-xyz")
        val json = org.json.JSONObject(tv.nextv.app.ProviderHosts.signedDnsBody(recipe, "dev-42", "123456", "2026-12"))
        assertEquals("user1", json.getString("a"))
        assertEquals("pass1", json.getString("s"))
        assertEquals("123456", json.getString("r"))
        assertEquals("2026-12", json.getString("d"))
        assertEquals("getappdns", json.getString("action"))
        assertEquals("dev-42", json.getString("deviceid"))
        assertEquals(tv.nextv.app.ProviderHosts.md5("user1*salt-xyz*123456*2026-12"), json.getString("sc"))
    }

    /**
     * King change de serveur : NixTV demande ses serveurs du moment par le POST signé « getappdns » (comme l'application
     * d'origine), lit la liste « dns » renvoyée, et la playlist passe sur le nouveau serveur avec le même compte.
     */
    @Test
    fun `a King playlist follows the servers from the signed lookup`() = runBlocking {
        val lookup = MockWebServer()
        lookup.enqueue(
            MockResponse.Builder().body(
                """{"result":"success","totaldns":2,"dns":["http:\/\/king-new.test:8081\/","http:\/\/king-spare.test:8080\/"]}""",
            ).build(),
        )
        lookup.start()
        val previousLookup = King.hostLookup
        val previousSigned = King.signedLookup
        try {
            King.hostLookup = lookup.url("/api").toString()
            King.signedLookup = tv.nextv.app.IntegratedProvider.SignedLookup("user1", "pass1", "salt-xyz")
            val container = AppContainer(RuntimeEnvironment.getApplication())
            val store = container.playlistStore
            val king = container.sourceRepository.add(
                SourceInput(
                    "King 365",
                    SourceLocation.Remote("http://king-a.test:80/get.php?username=moi&password=secret&type=m3u_plus"),
                    mirrors = listOf("http://king-b.test:80"),
                ),
            )
            val directory = java.io.File(RuntimeEnvironment.getApplication().filesDir, "providers-king")
            val hosts = tv.nextv.app.ProviderHosts(directory, { okhttp3.OkHttpClient() }, { listOf(King) })

            assertTrue(hosts.refresh())
            assertEquals(listOf("http://king-new.test:8081", "http://king-spare.test:8080"), King.servers)
            assertEquals(setOf(king), King.syncMirrors(store))
            val moved = store.getSource(king)!!
            assertEquals(
                "http://king-new.test:8081/get.php?username=moi&password=secret&type=m3u_plus",
                (moved.location as SourceLocation.Remote).url,
            )
            assertEquals(listOf("http://king-spare.test:8080"), moved.mirrors)
        } finally {
            King.hostLookup = previousLookup
            King.signedLookup = previousSigned
            King.formerServers = emptyList()
            lookup.close()
        }
    }

    /**
     * La réponse d'enregistrement d'Atlas est du JSON : `status` « true », `su` = serveurs séparés par virgules (le 1er =
     * principal), `sc` = `md5(su*sel*aléatoire)` vérifié comme l'appli d'origine. Signature fausse ou statut faux : ignoré.
     */
    @Test
    fun `atlas registration servers are read and verified`() {
        val salt = "thesalt"
        val su = "http://atlas-new.test:80,http://atlas-spare.test:80"
        val sc = tv.nextv.app.ProviderHosts.md5("$su*$salt*123456")
        assertEquals(
            listOf("http://atlas-new.test:80", "http://atlas-spare.test:80"),
            tv.nextv.app.ProviderHosts.atlasServers("""{"status":"true","su":"$su","sc":"$sc"}""", salt, "123456"),
        )
        // Signature de la réponse fausse : rien (serveurs intégrés gardés).
        assertEquals(
            emptyList<String>(),
            tv.nextv.app.ProviderHosts.atlasServers("""{"status":"true","su":"$su","sc":"deadbeef"}""", salt, "123456"),
        )
        // Compte suspendu (statut faux) : rien.
        assertEquals(
            emptyList<String>(),
            tv.nextv.app.ProviderHosts.atlasServers("""{"status":"false","su":"$su"}""", salt, "123456"),
        )
    }

    /**
     * Atlas change de serveur : NixTV s'enregistre comme l'appli d'origine (POST Form « m=gu » signé, avec l'identifiant du
     * compte), lit les serveurs renvoyés, et la playlist passe sur le nouveau serveur. La demande est signée
     * `md5(clé*sel-identifiant-aléatoire-version-unknown-appareil-android)`.
     */
    @Test
    fun `an Atlas playlist follows the servers from its account registration`() = runBlocking {
        val salt = "thesalt"
        val key = "thekey"
        val lookup = MockWebServer()
        lookup.enqueue(MockResponse.Builder().body("""{"status":"true","su":"http:\/\/atlas-new.test:8080,http:\/\/atlas-spare.test:8080"}""").build())
        lookup.start()
        val previousLookup = Atlas.hostLookup
        val previousForm = Atlas.formLookup
        try {
            Atlas.hostLookup = lookup.url("/?/Android").toString()
            Atlas.formLookup = tv.nextv.app.IntegratedProvider.FormLookup(key, salt, "4.0.2")
            Atlas.servers = Atlas.parse("http://atlas-a.test:8080 http://atlas-b.test:8080")
            Atlas.formerServers = emptyList()
            val container = AppContainer(RuntimeEnvironment.getApplication())
            val store = container.playlistStore
            val atlas = container.sourceRepository.add(
                SourceInput(
                    "Atlas Pro",
                    SourceLocation.Remote("http://atlas-a.test:8080/get.php?username=moi&password=secret&type=m3u_plus"),
                    mirrors = listOf("http://atlas-b.test:8080"),
                ),
            )
            val directory = java.io.File(RuntimeEnvironment.getApplication().filesDir, "providers-atlas")
            val hosts = tv.nextv.app.ProviderHosts(
                directory,
                { okhttp3.OkHttpClient() },
                { listOf(Atlas) },
                accountUsername = { "moi" },
                deviceName = { "TestDev" },
                androidName = { "9" },
            )

            assertTrue(hosts.refresh())
            assertEquals(listOf("http://atlas-new.test:8080", "http://atlas-spare.test:8080"), Atlas.servers)
            // La carte « Recherche du serveur » retient ce qui a été trouvé.
            val found = hosts.lastResult(Atlas)!!
            assertEquals(tv.nextv.app.ProviderHosts.LookupResult.Outcome.OK, found.outcome)
            assertEquals(listOf("http://atlas-new.test:8080", "http://atlas-spare.test:8080"), found.servers)
            assertTrue(found.accountFound)
            assertEquals(200, found.httpStatus)
            assertEquals(setOf(atlas), Atlas.syncMirrors(store))
            val moved = store.getSource(atlas)!!
            assertEquals(
                "http://atlas-new.test:8080/get.php?username=moi&password=secret&type=m3u_plus",
                (moved.location as SourceLocation.Remote).url,
            )

            // La demande envoyée : POST Form « m=gu » signé pour le compte « moi ».
            val request = lookup.takeRequest()
            assertEquals("IPTV Smarters Pro", request.headers["User-Agent"])
            val form = request.body!!.toByteArray().decodeToString().split("&")
                .associate { it.substringBefore("=") to java.net.URLDecoder.decode(it.substringAfter("="), "UTF-8") }
            assertEquals("gu", form["m"])
            assertEquals("moi", form["u"])
            assertEquals(key, form["k"])
            assertEquals("4.0.2", form["av"])
            val expected = tv.nextv.app.ProviderHosts.md5("$key*$salt-moi-${form["r"]}-4.0.2-unknown-TestDev-9")
            assertEquals(expected, form["sc"])
        } finally {
            Atlas.hostLookup = previousLookup
            Atlas.formLookup = previousForm
            Atlas.formerServers = emptyList()
            lookup.close()
        }
    }

    /**
     * La carte « Recherche du serveur » retient pourquoi rien n'a été trouvé : aucune playlist du fournisseur (pas de
     * compte à chercher), ou le serveur a répondu en erreur. Dans ces cas les serveurs intégrés sont gardés.
     */
    @Test
    fun `the server lookup records why it found nothing`() = runBlocking {
        val salt = "thesalt"
        val key = "thekey"
        val lookup = MockWebServer()
        lookup.enqueue(MockResponse.Builder().code(404).build())
        lookup.start()
        val previousLookup = Atlas.hostLookup
        val previousForm = Atlas.formLookup
        val previousServers = Atlas.servers
        try {
            Atlas.hostLookup = lookup.url("/?/Android").toString()
            Atlas.formLookup = tv.nextv.app.IntegratedProvider.FormLookup(key, salt, "4.0.2")
            Atlas.servers = Atlas.parse("http://atlas-a.test:8080")
            Atlas.formerServers = emptyList()
            val directory = java.io.File(RuntimeEnvironment.getApplication().filesDir, "providers-atlas-nothing")

            // Aucune playlist Atlas : pas de compte à chercher, pas de requête.
            val noAccount = tv.nextv.app.ProviderHosts(directory, { okhttp3.OkHttpClient() }, { listOf(Atlas) }, accountUsername = { null })
            assertTrue(!noAccount.refresh())
            assertEquals(tv.nextv.app.ProviderHosts.LookupResult.Outcome.NO_ACCOUNT, noAccount.lastResult(Atlas)!!.outcome)
            assertEquals(0, lookup.requestCount)

            // Compte connu mais le serveur répond 404 : erreur HTTP, serveurs intégrés gardés.
            val httpError = tv.nextv.app.ProviderHosts(
                directory, { okhttp3.OkHttpClient() }, { listOf(Atlas) },
                accountUsername = { "moi" }, deviceName = { "D" }, androidName = { "9" },
            )
            assertTrue(!httpError.refresh())
            val result = httpError.lastResult(Atlas)!!
            assertEquals(tv.nextv.app.ProviderHosts.LookupResult.Outcome.HTTP_ERROR, result.outcome)
            assertEquals(404, result.httpStatus)
            assertEquals(listOf("http://atlas-a.test:8080"), Atlas.servers)
        } finally {
            Atlas.hostLookup = previousLookup
            Atlas.formLookup = previousForm
            Atlas.servers = previousServers
            Atlas.formerServers = emptyList()
            lookup.close()
        }
    }
}
