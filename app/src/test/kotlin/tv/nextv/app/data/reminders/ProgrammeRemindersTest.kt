package tv.nextv.app.data.reminders

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Rappels des programmes : ajoutés, retirés, gardés, et donnés une seule fois à l'heure du programme. */
@RunWith(RobolectricTestRunner::class)
class ProgrammeRemindersTest {
    private val minute = 60_000L
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("reminders_test", Context.MODE_PRIVATE)
    private val film = ProgrammeReminder(7, "TF1", "Le Grand Voyage", startMillis = 100 * minute, stopMillis = 220 * minute)

    @Test
    fun aReminderComesOnceJustBeforeTheProgramme() {
        val reminders = ProgrammeReminders(prefs)
        reminders.toggle(film)
        assertTrue(reminders.isSet(7, 100 * minute))
        // Gardé sur l'appareil.
        assertTrue(ProgrammeReminders(prefs).isSet(7, 100 * minute))
        assertEquals(emptyList<ProgrammeReminder>(), reminders.takeDue(98 * minute))
        assertEquals(listOf(film), reminders.takeDue(99 * minute))
        assertEquals(emptyList<ProgrammeReminder>(), reminders.takeDue(100 * minute))
        assertFalse(reminders.isSet(7, 100 * minute))
    }

    @Test
    fun toggleTwiceRemovesIt() {
        val reminders = ProgrammeReminders(prefs)
        reminders.toggle(film)
        reminders.toggle(film)
        assertFalse(reminders.isSet(7, 100 * minute))
    }

    @Test
    fun aFinishedProgrammeIsForgottenWithoutReminder() {
        val reminders = ProgrammeReminders(prefs)
        reminders.toggle(film)
        assertEquals(emptyList<ProgrammeReminder>(), reminders.takeDue(230 * minute))
        assertFalse(reminders.isSet(7, 100 * minute))
    }
}
