package tv.nextv.app.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Réglages › Réseau › VPN : état donné par le système, applis VPN installées, ouverture de l'appli choisie. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class VpnTest {
    private val context = RuntimeEnvironment.getApplication()

    /** Installe une appli qui déclare un service VPN au système. */
    private fun installVpnApp(packageName: String, label: String) {
        val app = ApplicationInfo().apply {
            this.packageName = packageName
            nonLocalizedLabel = label
        }
        val packages = shadowOf(context.packageManager)
        packages.installPackage(PackageInfo().apply {
            this.packageName = packageName
            applicationInfo = app
        })
        val component = ComponentName(packageName, "$packageName.VpnService")
        packages.addOrUpdateService(ServiceInfo().apply {
            this.packageName = packageName
            name = component.className
            applicationInfo = app
        })
        packages.addIntentFilterForService(component, IntentFilter(Vpn.SERVICE_ACTION))
        packages.addActivityIfNotPresent(ComponentName(packageName, "$packageName.Main"))
        packages.addIntentFilterForActivity(
            ComponentName(packageName, "$packageName.Main"),
            IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER) },
        )
    }

    @Test
    fun `installed vpn apps are listed by name, and the chosen one opens`() {
        assertTrue(Vpn.apps(context).isEmpty())
        installVpnApp("com.example.zvpn", "Zeta VPN")
        installVpnApp("com.example.avpn", "Alpha VPN")
        assertEquals(listOf("Alpha VPN", "Zeta VPN"), Vpn.apps(context).map { it.label })

        assertTrue(Vpn.open(context, VpnApp("com.example.zvpn", "Zeta VPN")))
        val started = shadowOf(context).nextStartedActivity
        assertEquals("com.example.zvpn", started.component?.packageName ?: started.`package`)
        // Sans appli VPN choisie : les réglages VPN du système.
        assertTrue(Vpn.open(context, null))
        assertEquals(android.provider.Settings.ACTION_VPN_SETTINGS, shadowOf(context).nextStartedActivity.action)
    }

    @Test
    fun `iptv apps that only embed a vpn service are not listed`() {
        // Applis IPTV (IPTV Smarters et ses copies) : elles déclarent un service OpenVPN sans être des applis VPN.
        installVpnApp("com.atlaspro.ontv", "ATLASPRO ONTV")
        installVpnApp("com.king365.tvbox", "KING365TV BOX V4")
        installVpnApp("com.nordvpn.android", "NordVPN")
        installVpnApp("com.cloudflare.onedotonedotonedotone", "1.1.1.1")
        installVpnApp("de.mobileconcepts.cyberghost", "CyberGhost")
        assertEquals(listOf("1.1.1.1", "CyberGhost", "NordVPN"), Vpn.apps(context).map { it.label })
    }

    @Test
    fun `the settings button opens what the tv has`() {
        val packages = shadowOf(context.packageManager)
        // Rien (Robolectric sans écran de réglages) : pas de bouton.
        assertEquals(null, Vpn.systemSettings(context))
        // Fire TV : seulement l'écran des paramètres.
        val device = ComponentName("com.android.settings", "com.android.settings.Main")
        packages.addActivityIfNotPresent(device)
        packages.addIntentFilterForActivity(device, IntentFilter(android.provider.Settings.ACTION_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        assertEquals(VpnSettings.DEVICE, Vpn.systemSettings(context))
        val vpn = ComponentName("com.android.settings", "com.android.settings.Vpn")
        packages.addActivityIfNotPresent(vpn)
        packages.addIntentFilterForActivity(vpn, IntentFilter(android.provider.Settings.ACTION_VPN_SETTINGS).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        assertEquals(VpnSettings.VPN, Vpn.systemSettings(context))
    }

    @Test
    fun `the status follows the system`() = runBlocking {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork
        assertFalse(Vpn.active(context).first())
        val vpn = ShadowNetworkCapabilities.newInstance()
        shadowOf(vpn).addTransportType(NetworkCapabilities.TRANSPORT_VPN)
        shadowOf(connectivity).setNetworkCapabilities(network, vpn)
        assertTrue(Vpn.active(context).first())
    }
}
