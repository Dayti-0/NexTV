package tv.nextv.app.data.settings

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import tv.nextv.app.AppContainer

/**
 * Marges de l’écran (télé Tokai qui coupe le bord gauche, 9/12/2026) : réglage gardé, borné à 6 %.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ScreenMarginTest {

    @Test
    fun theMarginIsKeptPerTvAndBounded() = runBlocking {
        val container = AppContainer(RuntimeEnvironment.getApplication())
        val settings = container.settings
        assertEquals(0, settings.screenMargin.first())
        settings.setScreenMargin(4)
        assertEquals(4, settings.screenMargin.first())
        settings.setScreenMargin(40)
        assertEquals(6, settings.screenMargin.first())
    }
}
