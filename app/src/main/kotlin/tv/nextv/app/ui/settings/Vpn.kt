package tv.nextv.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import tv.nextv.app.R
import tv.nextv.app.ui.components.PillButton
import tv.nextv.app.ui.components.PillStyle
import tv.nextv.app.ui.editor.SectionCard

/** Appli VPN installée sur la télé (elle déclare un service VPN au système). */
data class VpnApp(val packageName: String, val label: String)

/**
 * VPN de la télé (Réglages › Réseau) : seulement ce que dit le système. Actif quand la connexion qu'utilise NixTV passe
 * par un VPN (une appli exclue du VPN par l'appli VPN ne le voit pas, et c'est juste : ses flux n'y passent pas).
 */
data class VpnState(
    val active: Boolean = false,
    val apps: List<VpnApp> = emptyList(),
    /** Écran du système que le bouton ouvre (`null` : la télé n'en a aucun, bouton masqué). */
    val settings: VpnSettings? = VpnSettings.VPN,
)

/** Réglages du système que la télé sait ouvrir : ceux du VPN, sinon ceux du réseau, sinon l'écran des paramètres. */
enum class VpnSettings(val action: String) {
    VPN(Settings.ACTION_VPN_SETTINGS),
    NETWORK(Settings.ACTION_WIRELESS_SETTINGS),
    DEVICE(Settings.ACTION_SETTINGS),
}

object Vpn {
    /** Action des services VPN (`VpnService.SERVICE_INTERFACE`) : c'est par elle que le système trouve les applis VPN. */
    const val SERVICE_ACTION = "android.net.VpnService"

    /** Connexion de NixTV passée par un VPN, suivie en direct (VPN allumé ou coupé dans son appli). */
    fun active(context: Context): Flow<Boolean> = callbackFlow {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        if (connectivity == null) {
            trySend(false)
            awaitClose { }
            return@callbackFlow
        }
        fun current() = connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            }

            override fun onLost(network: Network) {
                trySend(current())
            }
        }
        trySend(current())
        val registered = runCatching { connectivity.registerDefaultNetworkCallback(callback) }.isSuccess
        awaitClose { if (registered) runCatching { connectivity.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()

    /**
     * Mots qui désignent une vraie appli VPN dans son nom ou son paquet. Beaucoup d'applis IPTV (IPTV Smarters et ses
     * copies : ATLASPRO ONTV, KING365TV BOX…) embarquent un service VPN (OpenVPN) sans être des applis VPN : elles
     * déclarent le même service au système, et n'apparaissent plus (vu sur la télé le 9/12/2026).
     */
    private val VPN_WORDS = listOf("vpn", "wireguard", "warp", "1.1.1.1", "tailscale", "zerotier", "psiphon", "orbot", "tor browser")

    /** Paquets d'applis VPN connues dont ni le nom ni le paquet ne disent « VPN ». */
    private val KNOWN_PACKAGES = listOf(
        "com.cloudflare.onedotonedotonedotone",
        "de.blinkt.openvpn",
        "de.mobileconcepts.cyberghost",
        "com.privateinternetaccess.android",
        "com.ixolit.ipvanish",
        "net.mullvad.mullvadvpn",
        "com.tunnelbear.android",
        "hotspotshield.android.vpn",
        "com.gaditek.purevpnics",
        "com.goldenfrog.vyprvpn.app",
        "org.torproject.android",
        "com.tailscale.ipn",
        "com.zerotier.one",
        "com.psiphon3",
        "com.nordvpn.android",
        "com.surfshark.vpnclient.android",
        "com.expressvpn.vpn",
        "ch.protonvpn.android",
        "com.windscribe.vpn",
    )

    /** Vraie appli VPN (et non une appli qui embarque seulement un service VPN, comme les applis IPTV). */
    fun isVpnApp(packageName: String, label: String): Boolean {
        val name = label.lowercase()
        val pkg = packageName.lowercase()
        return VPN_WORDS.any { it in name || it in pkg } || KNOWN_PACKAGES.any { pkg == it || pkg.startsWith("$it.") }
    }

    /** Réglages du système que la télé sait ouvrir pour le VPN (`null` : aucun). Hors du fil principal. */
    fun systemSettings(context: Context): VpnSettings? = VpnSettings.entries.firstOrNull { settings ->
        runCatching { context.packageManager.resolveActivity(Intent(settings.action), 0) }.getOrNull() != null
    }

    /** Applis VPN installées (hors NixTV), par nom. Lecture du gestionnaire de paquets : hors du fil principal. */
    fun apps(context: Context): List<VpnApp> {
        val packages = context.packageManager
        val services = runCatching { packages.queryIntentServices(Intent(SERVICE_ACTION), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
        return services
            .mapNotNull { it.serviceInfo?.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map { info -> VpnApp(info.packageName, info.loadLabel(packages).toString().ifBlank { info.packageName }) }
            .filter { isVpnApp(it.packageName, it.label) }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * Ouvre l'appli [app] (écran d'accueil pour la télé, sinon celui du téléphone), ou à défaut les réglages VPN du
     * système, sinon ceux du réseau, sinon l'écran des paramètres (la Fire TV n'a ni les uns ni les autres).
     * @return faux si rien n'a pu s'ouvrir.
     */
    fun open(context: Context, app: VpnApp?): Boolean {
        val packages = context.packageManager
        val intents = buildList {
            if (app != null) {
                runCatching { packages.getLeanbackLaunchIntentForPackage(app.packageName) }.getOrNull()?.let(::add)
                runCatching { packages.getLaunchIntentForPackage(app.packageName) }.getOrNull()?.let(::add)
            }
            VpnSettings.entries.forEach { add(Intent(it.action)) }
        }
        return intents.any { intent ->
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: ActivityNotFoundException) {
                false
            } catch (e: SecurityException) {
                false
            }
        }
    }
}

/** Carte « VPN » de Réglages › Réseau : voyant « VPN ON / OFF » et boutons pour ouvrir l'appli VPN de la télé. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VpnCard(vpn: VpnState, onOpen: (VpnApp?) -> Unit) {
    SectionCard(stringResource(R.string.settings_group_vpn), subtitle = stringResource(R.string.settings_vpn_help)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            VpnLamp(vpn.active)
            Text(
                stringResource(if (vpn.active) R.string.settings_vpn_on else R.string.settings_vpn_off),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (vpn.apps.isEmpty()) {
            Text(
                stringResource(R.string.settings_vpn_no_app),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            vpn.apps.forEachIndexed { index, app ->
                PillButton(
                    stringResource(R.string.settings_vpn_open, app.label),
                    { onOpen(app) },
                    icon = Icons.Filled.Lock,
                    style = if (index == 0) PillStyle.Primary else PillStyle.Secondary,
                )
            }
            vpn.settings?.let { settings ->
                PillButton(
                    stringResource(
                        when (settings) {
                            VpnSettings.VPN -> R.string.settings_vpn_system
                            VpnSettings.NETWORK -> R.string.settings_vpn_system_network
                            VpnSettings.DEVICE -> R.string.settings_vpn_system_device
                        },
                    ),
                    { onOpen(null) },
                    icon = Icons.Filled.Settings,
                    style = if (vpn.apps.isEmpty()) PillStyle.Primary else PillStyle.Ghost,
                )
            }
        }
    }
}

/** Voyant « VPN ON » (vert, allumé) ou « VPN OFF » (rouge), lisible de loin. */
@Composable
internal fun VpnLamp(active: Boolean, modifier: Modifier = Modifier) {
    val color = if (active) VPN_ON_COLOR else VPN_OFF_COLOR
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(2.dp, color),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    // Halo autour du voyant allumé.
                    .background(color.copy(alpha = if (active) 0.35f else 0f), CircleShape)
                    .padding(3.dp)
                    .background(color, CircleShape),
            )
            Text(
                stringResource(if (active) R.string.settings_vpn_lamp_on else R.string.settings_vpn_lamp_off),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, letterSpacing = 1.sp),
                color = color,
            )
        }
    }
}

private val VPN_ON_COLOR = Color(0xFF2ECC71)
private val VPN_OFF_COLOR = Color(0xFFFF5A5F)
