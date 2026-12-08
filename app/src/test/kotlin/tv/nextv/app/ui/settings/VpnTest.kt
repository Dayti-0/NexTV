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
