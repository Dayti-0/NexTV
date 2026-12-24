package tv.nextv.app.ui.player

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.nextv.app.data.settings.AspectMode
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import tv.nextv.core.catalog.QualityParser
import tv.nextv.core.stream.QualityTarget

/** Options du lecteur (touche Menu) : la qualité visée se change à la télécommande, comme dans les réglages. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class PlayerOptionsTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun televisionDevice() {
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun texts(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)

    private fun focusedText(): String = texts(compose.onNode(isFocused(), useUnmergedTree = true).fetchSemanticsNode()).joinToString("\n")

    @Test
    fun `quality target is chosen from the options`() {
        var target by mutableStateOf(QualityTarget.BEST)
        var locked by mutableStateOf<String?>(null)
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                PlayerOptionsPanel(
                    visible = true,
                    tracks = PlayerTracks(),
                    aspect = AspectMode.FIT,
                    isLive = true,
                    infoVisible = false,
                    onAudio = {},
                    onSubtitles = {},
                    onAspect = {},
                    onPreviousChannel = {},
                    onToggleInfo = {},
                    onDismiss = {},
                    qualityTarget = target,
                    playingQuality = "FHD",
                    onQuality = { t, key -> target = t; locked = key },
                    qualityVersions = listOf("FHD", "HD"),
                    lockedQuality = locked,
                )
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithText("Qualité · FHD en cours").assertExists()
        // Format de l'image a le focus ; on descend jusqu'à la ligne de la qualité.
        repeat(10) { if (!focusedText().startsWith("Meilleure qualité")) press(Key.DirectionDown) }
        assertEquals("Meilleure qualité", focusedText())
        // Deux appuis de suite : rien n'est appliqué avant 2 s sans appui.
        press(Key.DirectionCenter)
        assertEquals("HD maximum", focusedText())
        press(Key.DirectionCenter)
        assertEquals("Économie", focusedText())
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(QualityTarget.BEST, target)
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(QualityTarget.ECO, target)
        // Puis les versions de la chaîne, et retour au début.
        press(Key.DirectionCenter)
        assertEquals("FHD", focusedText())
        compose.mainClock.advanceTimeBy(2_500)
        compose.waitForIdle()
        assertEquals("FHD", locked)
        press(Key.DirectionCenter)
        press(Key.DirectionCenter)
        assertEquals("Meilleure qualité", focusedText())
        compose.mainClock.advanceTimeBy(2_500)
        compose.waitForIdle()
        assertEquals(null to QualityTarget.BEST, locked to target)
    }

    /** Chaîne rassemblée : ses versions du son se choisissent dans les options, la première prend le focus. */
    @Test
    fun `sound version is chosen from the options`() {
        var chosen: Int? = null
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                PlayerOptionsPanel(
                    visible = true,
                    tracks = PlayerTracks(),
                    aspect = AspectMode.FIT,
                    isLive = true,
                    infoVisible = false,
                    onAudio = {},
                    onSubtitles = {},
                    onAspect = {},
                    onPreviousChannel = {},
                    onToggleInfo = {},
                    onDismiss = {},
                    soundVersions = listOf(0, QualityParser.AUDIO_DOLBY, QualityParser.AUDIO_MULTI),
                    soundVersion = QualityParser.AUDIO_MULTI,
                    onSoundVersion = { chosen = it },
                )
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithText("Version du son").assertExists()
        assertEquals("Son normal", focusedText())
        press(Key.DirectionDown)
        assertEquals("Dolby Digital", focusedText())
        press(Key.DirectionCenter)
        assertEquals(QualityParser.AUDIO_DOLBY, chosen)
        compose.onNodeWithText("Double audio").assertExists()
    }

    /** Radio (son sans image) : l'animation se choisit en tête des options, la sélection sur celle en cours. */
    @Test
    fun `radio animation is chosen from the options`() {
        var chosen: tv.nextv.app.data.settings.RadioVisual? = null
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                PlayerOptionsPanel(
                    visible = true,
                    tracks = PlayerTracks(),
                    aspect = AspectMode.FIT,
                    isLive = true,
                    infoVisible = false,
                    onAudio = {},
                    onSubtitles = {},
                    onAspect = {},
                    onPreviousChannel = {},
                    onToggleInfo = {},
                    onDismiss = {},
                    radioVisual = tv.nextv.app.data.settings.RadioVisual.SPECTRUM,
                    onRadioVisual = { chosen = it },
                )
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithText("Animation des radios").assertExists()
        assertEquals("Spectre", focusedText())
        press(Key.DirectionDown)
        assertEquals("Ondes", focusedText())
        press(Key.DirectionCenter)
        assertEquals(tv.nextv.app.data.settings.RadioVisual.WAVES, chosen)
    }

    /** Une seule version du son (chaînes non rassemblées) : pas de choix proposé. */
    @Test
    fun `no sound version choice for a single version`() {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                PlayerOptionsPanel(
                    visible = true,
                    tracks = PlayerTracks(),
                    aspect = AspectMode.FIT,
                    isLive = true,
                    infoVisible = false,
                    onAudio = {},
                    onSubtitles = {},
                    onAspect = {},
                    onPreviousChannel = {},
                    onToggleInfo = {},
                    onDismiss = {},
                    soundVersions = emptyList(),
                    onSoundVersion = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        compose.onNodeWithText("Version du son").assertDoesNotExist()
        // Le focus va toujours au format de l'image.
        assertEquals("Adapté à l’écran", focusedText())
    }

    /** Programme en cours connu : l'arrêt après lui se choisit et se retire d'un appui. */
    @Test
    fun `the player can stop after the current programme`() {
        var chosen by mutableStateOf(false)
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                PlayerOptionsPanel(
                    visible = true,
                    tracks = PlayerTracks(),
                    aspect = AspectMode.FIT,
                    isLive = true,
                    infoVisible = false,
                    onAudio = {},
                    onSubtitles = {},
                    onAspect = {},
                    onPreviousChannel = {},
                    onToggleInfo = {},
                    onDismiss = {},
                    onSleep = {},
                    programmeEnd = "22:45",
                    sleepAtProgrammeEnd = chosen,
                    onSleepAtProgrammeEnd = { chosen = it },
                )
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        val row = "Arrêt après ce programme (fin à 22:45)"
        repeat(15) { if (focusedText() != row) press(Key.DirectionDown) }
        assertEquals(row, focusedText())
        press(Key.DirectionCenter)
        assertEquals(true, chosen)
        press(Key.DirectionCenter)
        assertEquals(false, chosen)
    }
}
