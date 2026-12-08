package tv.nextv.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
data class VpnState(val active: Boolean = false, val apps: List<VpnApp> = emptyList())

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

    /** Applis VPN installées (hors NixTV), par nom. Lecture du gestionnaire de paquets : hors du fil principal. */
    fun apps(context: Context): List<VpnApp> {
        val packages = context.packageManager
        val services = runCatching { packages.queryIntentServices(Intent(SERVICE_ACTION), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
        return services
            .mapNotNull { it.serviceInfo?.applicationInfo }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
            .map { info -> VpnApp(info.packageName, info.loadLabel(packages).toString().ifBlank { info.packageName }) }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * Ouvre l'appli [app] (écran d'accueil pour la télé, sinon celui du téléphone), ou à défaut les réglages VPN du
     * système. @return faux si rien n'a pu s'ouvrir.
     */
    fun open(context: Context, app: VpnApp?): Boolean {
        val packages = context.packageManager
        val intents = buildList {
            if (app != null) {
                runCatching { packages.getLeanbackLaunchIntentForPackage(app.packageName) }.getOrNull()?.let(::add)
                runCatching { packages.getLaunchIntentForPackage(app.packageName) }.getOrNull()?.let(::add)
            }
            add(Intent(Settings.ACTION_VPN_SETTINGS))
            add(Intent(Settings.ACTION_WIRELESS_SETTINGS))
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

/** Carte « VPN » de Réglages › Réseau : état réel du VPN et bouton pour ouvrir l'appli VPN de la télé. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VpnCard(vpn: VpnState, onOpen: (VpnApp?) -> Unit) {
    SectionCard(stringResource(R.string.settings_group_vpn), subtitle = stringResource(R.string.settings_vpn_help)) {
        Text(
            stringResource(if (vpn.active) R.string.settings_vpn_on else R.string.settings_vpn_off),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = if (vpn.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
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
            PillButton(stringResource(R.string.settings_vpn_system), { onOpen(null) }, icon = Icons.Filled.Settings, style = PillStyle.Ghost)
        }
    }
}
