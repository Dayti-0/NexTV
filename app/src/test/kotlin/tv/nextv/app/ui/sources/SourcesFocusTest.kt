package tv.nextv.app.ui.sources

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.screenshots.SampleData
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.log.Redactor

/**
 * Écran des playlists à la télécommande : la playlist active est sélectionnée dès l'ouverture (il fallait d'abord une
 * flèche), « Ajouter une playlist » quand il n'y en a aucune ; la suppression demande confirmation avec « Annuler »
 * sélectionné, et la sélection ne se perd pas quand la playlist sélectionnée disparaît.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class SourcesFocusTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun televisionDevice() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
    }

    private fun focused(): String = compose.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }

    private fun settle() {
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun show(state: SourcesUiState) {
        var shown by mutableStateOf(state)
        update = { shown = it }
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                SourcesContent(
                    state = shown,
                    redactor = Redactor(),
                    snackbarHostState = remember { SnackbarHostState() },
                    onBack = {},
                    onAdd = {},
                    onActivate = {},
                    onRefresh = {},
                    onRefreshAll = {},
                    onEdit = {},
                    onDelete = {},
                    now = SampleData.NOW,
                )
            }
        }
        settle()
    }

    private var update: (SourcesUiState) -> Unit = {}

    @Test
    fun theActivePlaylistIsSelectedAtOpening() {
        show(SampleData.sources.copy(activeId = 2))
        assertTrue("sélection : ${focused()}", "Sport Live" in focused())
    }

    @Test
    fun withoutPlaylistAddIsSelected() {
        show(SampleData.sources.copy(items = emptyList(), activeId = null))
        assertTrue("sélection : ${focused()}", "Ajouter une playlist" in focused())
    }

    @Test
    fun aRemovedPlaylistLeavesTheSelectionOnTheActiveOne() {
        show(SampleData.sources.copy(activeId = 1))
        assertTrue("sélection : ${focused()}", "Bouquet Maison" in focused())
        // La playlist active est supprimée (elle avait la sélection) : la suivante devient active et sélectionnée.
        update(SampleData.sources.copy(items = SampleData.sources.items.drop(1), activeId = 2))
        settle()
        assertTrue("sélection après la suppression : ${focused()}", "Sport Live" in focused())
    }

    @Test
    fun deletingAPlaylistOpensOnCancel() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) { DeletePlaylistDialog("Sport Live", onConfirm = {}, onDismiss = {}) }
        }
        settle()
        assertTrue("sélection : ${focused()}", "Annuler" in focused())
    }

    @Test
    fun comingBackFromEditingAPlaylistSelectsIt() {
        // Écran des playlists quitté pour modifier « Serveur du salon », puis retrouvé (navigation : l'écran est recomposé
        // avec son état sauvegardé) : la sélection revient sur cette playlist, pas sur l'active.
        var editing by mutableStateOf(false)
        compose.setContent {
            val saved = rememberSaveableStateHolder()
            NexTvTheme(ThemeStyle.NIGHT) {
                if (editing) {
                    Text("Modification")
                } else {
                    saved.SaveableStateProvider("playlists") {
                        SourcesContent(
                            state = SampleData.sources.copy(activeId = 1),
                            redactor = Redactor(),
                            snackbarHostState = remember { SnackbarHostState() },
                            onBack = {},
                            onAdd = {},
                            onActivate = {},
                            onRefresh = {},
                            onRefreshAll = {},
                            onEdit = {},
                            onDelete = {},
                            now = SampleData.NOW,
                        )
                    }
                }
            }
        }
        settle()
        assertTrue("sélection : ${focused()}", "Bouquet Maison" in focused())
        compose.onNodeWithText("Serveur du salon").requestFocus()
        settle()
        assertTrue("sélection : ${focused()}", "Serveur du salon" in focused())
        editing = true
        settle()
        editing = false
        settle()
        assertTrue("sélection au retour : ${focused()}", "Serveur du salon" in focused())
    }
}
