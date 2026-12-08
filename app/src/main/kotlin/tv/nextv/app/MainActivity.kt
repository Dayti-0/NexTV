package tv.nextv.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import tv.nextv.app.ui.NexTvNavHost
import tv.nextv.app.ui.common.LocalRadioTitles
import tv.nextv.app.ui.common.LocalTranslator
import tv.nextv.app.ui.player.RadioTitleService
import tv.nextv.app.ui.theme.NexTvTheme
import tv.nextv.app.ui.update.LaunchUpdatePrompt
import tv.nextv.app.ui.theme.ThemeStyle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember

class MainActivity : ComponentActivity() {

    /** Retour à l'accueil (appui long sur « Retour »), fourni par la navigation. */
    var onLongBack: (() -> Unit)? = null

    private var longBack = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            readPlaylistImport(intent)
            readLauncherOpen(intent)
        }
        val container = (application as NexTvApplication).container
        val settings = container.settings
        val translate: suspend (String) -> String? = container.translator::toFrench
        // Morceau en cours des radios sélectionnées à l'accueil (à la place du programme, qu'elles n'ont pas).
        val radioTitles = RadioTitleService({ container.httpClients.client(tv.nextv.core.net.RequestPurpose.METADATA) }, container.logger)
        setContent {
            val theme by settings.themeStyle.collectAsState(initial = ThemeStyle.NIGHT)
            val football by settings.footballSection.collectAsState(initial = true)
            val mma by settings.mmaSection.collectAsState(initial = true)
            val hiddenSections = remember(football, mma) {
                setOfNotNull(tv.nextv.app.ui.home.HomeSection.FOOTBALL.takeIf { !football }, tv.nextv.app.ui.home.HomeSection.MMA.takeIf { !mma })
            }
            NexTvTheme(theme) {
                // Descriptions du guide dans une autre langue : traduites en français.
                CompositionLocalProvider(LocalTranslator provides translate, LocalRadioTitles provides radioTitles, tv.nextv.app.ui.home.LocalHiddenSections provides hiddenSections) {
                    Surface {
                        NexTvNavHost()
                        // Nouvelle version publiée : proposée au lancement.
                        LaunchUpdatePrompt()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        (application as NexTvApplication).container.activityResumed.value = true
        // Retour dans l'appli : ce que les télés reliées ont changé entre-temps arrive tout de suite.
        (application as NexTvApplication).container.tvSync.request(tv.nextv.app.data.sync.TvSync.RESUME_DELAY_MILLIS)
    }

    override fun onPause() {
        super.onPause()
        (application as NexTvApplication).container.activityResumed.value = false
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readPlaylistImport(intent)
        readLauncherOpen(intent)
    }

    /** Carte choisie dans le lanceur NixTV Home : voir [AppContainer.launcherOpen]. */
    private fun readLauncherOpen(intent: Intent?) {
        val open = tv.nextv.app.launcher.LauncherOpen.from(intent) ?: return
        (application as NexTvApplication).container.launcherOpen.value = open
    }

    private fun readPlaylistImport(intent: Intent?) {
        val import = PlaylistImport.from(intent) ?: return
        (application as NexTvApplication).container.playlistImport.value = import
    }

    /**
     * « Retour » va directement à la navigation (menus, écran précédent) : sans cela, Compose s'en
     * sert d'abord pour faire remonter le focus vers un élément parent, et un appui semble ignoré.
     *
     * Appui court : écran ou menu précédent, au relâchement. Appui long : retour direct à l'accueil,
     * sans « Retour » au relâchement.
     *
     * `Activity.dispatchKeyEvent` est public ; seule sa redéfinition dans androidx est marquée interne.
     * Le retour prédictif est désactivé (manifeste) et la touche aboutit aux mêmes callbacks
     * (OnBackPressedDispatcher) que le geste.
     */
    @SuppressLint("RestrictedApi", "GestureBackNavigation")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        RemoteInput.noteInput()
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) longBack = false
                val toHome = onLongBack
                // Touche maintenue : répétitions de la touche (ou appui long signalé par le système).
                if (toHome != null && event.repeatCount > 0 && !longBack &&
                    (event.isLongPress || event.eventTime - event.downTime >= LONG_BACK_MILLIS)
                ) {
                    longBack = true
                    toHome()
                }
            }
            KeyEvent.ACTION_UP -> when {
                // Relâchement de l'appui long : pas de « Retour » de plus.
                longBack -> longBack = false
                !event.isCanceled -> onBackPressedDispatcher.onBackPressed()
            }
        }
        return true
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        RemoteInput.noteInput()
        return super.dispatchTouchEvent(ev)
    }

    companion object {
        private const val LONG_BACK_MILLIS = 700L
    }
}
