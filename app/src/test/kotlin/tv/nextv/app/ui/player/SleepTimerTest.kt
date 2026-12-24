package tv.nextv.app.ui.player

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Arrêt programmé : durées proposées, fin du programme en cours, message de la dernière minute, heure déjà passée. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SleepTimerTest {

    @get:Rule
    val compose = createComposeRule()

    private val store = MutableStateFlow<Long?>(null)
    private var warning by mutableStateOf<Long?>(null)
    private var stops = 0

    private fun now() = compose.mainClock.currentTime

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val left = rememberSleepTimer(store, clock = ::now) { stops++ }
            warning = left
            Text(left?.toString() ?: "rien")
        }
        compose.mainClock.advanceTimeBy(100)
    }

    @Test
    fun `the last minute is announced, then the player stops once`() {
        store.value = now() + 90_000
        show()
        compose.mainClock.advanceTimeBy(20_000)
        assertNull(warning)
        assertEquals(0, stops)
        compose.mainClock.advanceTimeBy(30_000)
        assertNotNull(warning)
        assertTrue("$warning", warning!! in 30_000..60_000)
        assertEquals(0, stops)
        compose.mainClock.advanceTimeBy(60_000)
        assertEquals(1, stops)
        assertNull(store.value)
        assertNull(warning)
    }

    @Test
    fun `a key during the last minute keeps the player open`() {
        store.value = now() + 30_000
        show()
        compose.mainClock.advanceTimeBy(5_000)
        assertNotNull(warning)
        store.value = null
        compose.mainClock.advanceTimeBy(60_000)
        assertNull(warning)
        assertEquals(0, stops)
    }

    /** Heure passée pendant que le guide était ouvert : la chaîne ouverte ensuite ne se referme pas aussitôt. */
    @Test
    fun `a time already passed when the player opens is forgotten`() {
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(10_000)
        store.value = now() - 5_000
        show()
        compose.mainClock.advanceTimeBy(5_000)
        assertNull(store.value)
        assertEquals(0, stops)
    }

    @Test
    fun `each press goes to the next duration`() {
        assertEquals(30, nextSleepMinutes(null))
        assertEquals(60, nextSleepMinutes(30))
        // Choisi il y a une minute : on passe quand même à la suivante.
        assertEquals(60, nextSleepMinutes(29))
        assertEquals(120, nextSleepMinutes(90))
        assertNull(nextSleepMinutes(120))
    }

    @Test
    fun `the end of the programme is known on a live channel only`() {
        val programme = PlayerProgramme("Film", startMillis = 1_000, stopMillis = 10_000)
        val live = PlayerUiState(isLive = true, now = programme)
        assertEquals(10_000L, programmeEndOf(live, now = 5_000))
        // Direct mis en pause deux secondes : la fin arrive deux secondes plus tard.
        assertEquals(12_000L, programmeEndOf(live.copy(liveDelayMs = 2_000), now = 5_000))
        assertNull(programmeEndOf(live, now = 10_000))
        assertNull(programmeEndOf(live.copy(now = null), now = 5_000))
        assertNull(programmeEndOf(live.copy(isLive = false), now = 5_000))
        assertTrue(isSleepAt(100_000, 101_000))
        assertFalse(isSleepAt(100_000, 200_000))
        assertFalse(isSleepAt(null, null))
    }
}
