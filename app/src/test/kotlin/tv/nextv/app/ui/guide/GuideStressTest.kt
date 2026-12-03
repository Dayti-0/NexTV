package tv.nextv.app.ui.guide

import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.theme.ThemeStyle
import java.util.Calendar

/**
 * Guide parcouru à la télécommande sur des dizaines de chaînes aux guides imparfaits (trous, chevauchements,
 * programmes vides ou à l'envers, doublons, programme plus long que la grille, chaîne sans programme) : la Fire TV a
 * fermé le guide un jour après la 25e chaîne (cause non retrouvée). Aucune erreur, et la sélection ne se perd jamais.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "fr-rFR-w960dp-h540dp-land-television-xhdpi")
class GuideStressTest {

    @get:Rule
    val compose = createComposeRule()

    private val minute = 60_000L
    private val hour = 60 * minute
    private val midnight = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    private val now = midnight + 20 * hour + 47 * minute
    private val windowStart = midnight - 24 * hour
    private val windowEnd = now - 47 * minute + 24 * hour

    private fun slots(name: String, step: Long, from: Long = windowStart, to: Long = windowEnd): List<GuideProgramme> =
        generateSequence(from) { it + step }.takeWhile { it < to }.mapIndexed { i, start ->
            GuideProgramme("$name $i", start, minOf(start + step, to))
        }.toList()

    /** Guide de la chaîne n° [index], d'un des cas imparfaits rencontrés dans les vrais guides. */
    private fun programmesOf(index: Int): List<GuideProgramme> {
        val name = "C$index"
        return when (index % 10) {
            0 -> slots(name, 30 * minute)
            // Aucun programme.
            1 -> emptyList()
            // Trou de plusieurs heures autour de l'heure affichée.
            2 -> slots(name, hour, windowStart, now - 5 * hour) + slots("$name soir", hour, now + 3 * hour)
            // Programmes qui se chevauchent, dont un doublon exact.
            3 -> listOf(
                GuideProgramme("$name A", now - 2 * hour, now + hour),
                GuideProgramme("$name B", now - hour, now + 2 * hour),
                GuideProgramme("$name B", now - hour, now + 2 * hour),
                GuideProgramme("$name C", now + 30 * minute, now + 3 * hour),
            )
            // Programme de durée nulle, programme à l'envers (fin avant le début), programme d'une minute.
            4 -> listOf(
                GuideProgramme("$name vide", now - hour, now - hour),
                GuideProgramme("$name envers", now, now - 30 * minute),
                GuideProgramme("$name minute", now + minute, now + 2 * minute),
                GuideProgramme("$name après", now + 2 * minute, now + 4 * hour),
            )
            // Un seul programme plus long que toute la grille.
            5 -> listOf(GuideProgramme("$name marathon", windowStart - 48 * hour, windowEnd + 48 * hour))
            // Programmes d'une minute toute la soirée, au titre très long.
            6 -> slots("$name ${"titre très long ".repeat(12)}", minute, now - hour, now + hour)
            // Guide terminé depuis longtemps (seulement la veille).
            7 -> slots(name, 2 * hour, windowStart, midnight)
            // Guide qui ne commence que demain.
            8 -> slots(name, 90 * minute, midnight + 30 * hour, windowEnd)
            else -> slots(name, 45 * minute)
        }
    }

    private val state = GuideUiState(
        loading = false,
        windowStart = windowStart,
        windowEnd = windowEnd,
        openAt = now - 17 * minute,
        now = now,
        channels = (1..80).map { i ->
            GuideChannel(i.toLong(), "Chaîne $i", "$i", null, programmesOf(i), catchupDays = if (i % 3 == 0) 7 else 0)
        },
    )

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
    }

    private fun focused(): String = compose.onNode(isFocused()).fetchSemanticsNode().config.toString()

    /** Ligne de la sélection : numéro de la chaîne, d'après son nom ou le titre de son programme (« C12 … »). */
    private fun focusedRow(): Int? {
        val text = focused()
        return Regex("Chaîne (\\d+)").find(text)?.groupValues?.get(1)?.toInt()
            ?: Regex("\\bC(\\d+)\\b").find(text)?.groupValues?.get(1)?.toInt()
    }

    private fun show(shown: GuideUiState = state) {
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                GuideContent(state = shown, groups = emptyList(), selectedGroup = null, onSelectGroup = {}, onPlay = {})
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun downThroughEightyImperfectChannelsAndBackUp() {
        show()
        // Première chaîne sans programme : son nom est sélectionné à l'ouverture.
        assertEquals(focused(), 1, focusedRow())
        repeat(79) { step ->
            press(Key.DirectionDown)
            assertEquals("↓ n° ${step + 1} : ${focused()}", step + 2, focusedRow())
            // De temps en temps → → ← sur la ligne atteinte : la sélection ne la quitte pas.
            if (step % 7 == 3) {
                press(Key.DirectionRight)
                press(Key.DirectionRight)
                press(Key.DirectionLeft)
                assertEquals("→ → ← sur la ligne ${step + 2} : ${focused()}", step + 2, focusedRow())
            }
        }
        repeat(79) { step ->
            press(Key.DirectionUp)
            assertEquals("↑ n° ${step + 1} : ${focused()}", 79 - step, focusedRow())
        }
    }

    /** Guide de la chaîne terminé (rien à l'écran ni après) : → laisse la sélection sur la chaîne. */
    @Test
    fun rightOnAChannelWhoseGuideHasEndedStaysOnIt() {
        show(state.copy(channels = state.channels.take(8)))
        repeat(6) { press(Key.DirectionDown) }
        assertEquals(focused(), 7, focusedRow())
        assertTrue(focused(), "Chaîne 7" in focused())
        press(Key.DirectionRight)
        assertTrue("→ a quitté la chaîne 7 : ${focused()}", "Chaîne 7" in focused())
    }

    /** Dernier programme connu d'une chaîne : → ne saute pas sur le programme d'une autre chaîne. */
    @Test
    fun rightOnTheLastProgrammeOfARowStaysOnIt() {
        val endsTonight = GuideChannel(
            2,
            "Chaîne 2",
            "2",
            null,
            listOf(GuideProgramme("C2 soir", now - hour, now + hour), GuideProgramme("C2 fin", now + hour, now + 2 * hour)),
        )
        val full = GuideChannel(3, "Chaîne 3", "3", null, slots("C3", 30 * minute))
        show(state.copy(channels = listOf(GuideChannel(1, "Chaîne 1", "1", null, slots("C1", 30 * minute)), endsTonight, full)))
        press(Key.DirectionDown)
        assertTrue(focused(), "C2 soir" in focused())
        press(Key.DirectionRight)
        assertTrue(focused(), "C2 fin" in focused())
        repeat(3) { press(Key.DirectionRight) }
        assertTrue("→ a quitté la chaîne 2 : ${focused()}", "C2 fin" in focused())
    }

    /** « Ce soir » : ligne sans deuxième partie de soirée, → ne saute pas sur celle d'une autre chaîne. */
    @Test
    fun tonightRightWithoutASecondPartStaysOnTheChannel() {
        val evening = midnight + 21 * hour
        fun row(id: Long, second: Boolean) = TonightRow(
            GuideChannel(id, "Chaîne $id", "$id", null, emptyList()),
            GuideProgramme("C$id soirée", evening, evening + 2 * hour),
            if (second) GuideProgramme("C$id suite", evening + 2 * hour, evening + 3 * hour) else null,
        )
        compose.setContent {
            NexTvTheme(ThemeStyle.NIGHT) {
                GuideContent(
                    state = state.copy(channels = emptyList()),
                    groups = emptyList(),
                    selectedGroup = GuideViewModel.TONIGHT,
                    onSelectGroup = {},
                    onPlay = {},
                    tonight = TonightUiState(loading = false, evenings = listOf(evening), rows = listOf(row(1, true), row(2, false), row(3, true)), now = now),
                )
            }
        }
        compose.waitForIdle()
        assertTrue(focused(), "C1 soirée" in focused())
        press(Key.DirectionDown)
        assertTrue(focused(), "C2 soirée" in focused())
        press(Key.DirectionRight)
        assertTrue("→ a quitté la chaîne 2 : ${focused()}", "C2 soirée" in focused())
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        assertTrue(focused(), "C3 suite" in focused())
    }
}
