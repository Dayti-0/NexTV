package tv.nextv.app

import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.ui.home.HomeLayout
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.epg.EpgImporter
import tv.nextv.core.model.Channel
import tv.nextv.core.model.SourceLocation
import tv.nextv.core.model.SourceStatus
import tv.nextv.core.model.StreamDescriptor
import tv.nextv.core.repository.SourceInput

/**
 * Accueil de la vraie appli, à la télécommande : un élément est sélectionné à l'ouverture, et encore quand Android recrée
 * l'écran (état et modèles gardés). Sans sélection, le premier appui la donne au premier élément en haut à gauche (en
 * Streaming, le menu de gauche, qui s'ouvre).
 *
 * L'appli fermée par Android puis rouverte (modèles neufs) est essayée dans `HomeFocusTest` (`…WhenAndroidReopensTheApp`) :
 * une activité construite à la main (`Robolectric.buildActivity`) laisse vides les listes de Streaming des essais
 * suivants, même dans d'autres classes (nouvelle application à chaque essai, propre aux essais).
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NexTvApplication::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class HomeRestoreFocusTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val application = RuntimeEnvironment.getApplication() as NexTvApplication
    private val names = listOf("TF1", "France 2", "France 3", "France 4", "France 5", "M6", "Arte", "W9")

    @Before
    fun television() {
        shadowOf(application.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    private fun idle(times: Int = 10) {
        repeat(times) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            Thread.sleep(30)
        }
    }

    private fun advance(millis: Long = 100) {
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis))
        compose.waitForIdle()
        Thread.sleep(20)
    }

    private fun focused(): List<String> = runCatching {
        compose.onAllNodes(isFocused()).fetchSemanticsNodes().map {
            Regex("Text : \\[[^]]*]").find(it.config.toString())?.value ?: it.config.toString().take(100)
        }
    }.getOrDefault(emptyList())

    private fun playlist(layout: HomeLayout) = runBlocking {
        val container = application.container
        val id = container.sourceRepository.add(SourceInput("Test", SourceLocation.Remote("http://127.0.0.1:9/list.m3u")))
        container.playlistStore.replaceChannels(
            id,
            names.mapIndexed { index, name ->
                Channel(position = index, name = name, stream = StreamDescriptor("http://127.0.0.1:9/live/$index.ts"), groupTitle = "TNT", title = name)
            },
        ) {}
        val now = System.currentTimeMillis()
        container.playlistStore.updateStatus(id, SourceStatus(lastAttemptAtMillis = now, lastSuccessAtMillis = now, channelCount = names.size))
        container.settings.setActivePlaylist(id)
        container.settings.setQuickSetupDone()
        container.settings.setCatalogImportVersion(QualityParser.VERSION)
        container.settings.setEpgImportVersion(EpgImporter.VERSION)
        container.settings.setHomeLayout(layout)
    }

    private fun awaitFocus(): List<String> {
        val deadline = System.nanoTime() + 8_000_000_000L
        while (focused().isEmpty() && System.nanoTime() < deadline) advance()
        return focused()
    }

    private fun assertFocusKept(layout: HomeLayout, expected: String) {
        playlist(layout)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            repeat(60) { if (compose.onAllNodesWithText("France 2", substring = true).fetchSemanticsNodes().isEmpty()) idle(2) }
            val opening = awaitFocus()
            println("$layout, à l'ouverture : $opening")
            assertTrue("$layout, sélection à l'ouverture : $opening", opening.any { expected in it })
            // Activité recréée avec son état enregistré (changement de configuration : les modèles restent).
            scenario.recreate()
            idle(20)
            val recreated = awaitFocus()
            println("$layout, recréé : $recreated")
            assertTrue("$layout, sélection après la recréation : $recreated", recreated.any { expected in it })
        } finally {
            scenario.close()
        }
    }

    /** Streaming : la sélection est sur la liste des chaînes (TF1, la première). */
    @Test
    fun streaming() = assertFocusKept(HomeLayout.STREAMING, "TF1")

    /** Live Center : sur l'onglet de la section ouverte. */
    @Test
    fun liveCenter() = assertFocusKept(HomeLayout.LIVE_CENTER, "TV")

    /** Classique : sur la section ouverte du menu de gauche. */
    @Test
    fun premium() = assertFocusKept(HomeLayout.PREMIUM, "TV")
}
