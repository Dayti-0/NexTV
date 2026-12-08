package tv.nextv.app

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * Conversion d'un code d'activation Atlas en identifiant et mot de passe, comme l'application Atlas d'origine :
 * elle envoie le code et l'identifiant de l'appareil au panneau du fournisseur (addon WHMCS « ActivationCoder »), qui
 * renvoie les identifiants Xtream. L'adresse et les clés du panneau sont des secrets de la CI (objet [Atlas], jamais
 * dans le dépôt public). Le serveur de la playlist, lui, vient des serveurs intégrés d'[Atlas].
 */
object AtlasActivation {

    /** Résultat de la conversion d'un code. */
    sealed interface Result {
        /** Identifiants reçus du panneau. */
        data class Ok(val username: String, val password: String) : Result

        /** Refus du panneau (code faux, expiré, déjà utilisé sur un autre appareil…) : [message] si le panneau en donne un. */
        data class Failed(val message: String?) : Result
    }

    /**
     * Demande au panneau les identifiants du [code]. [deviceId] identifie l'appareil (ANDROID_ID), comme le fait
     * l'application d'origine : un code peut être lié au premier appareil qui l'active. Appel réseau : à lancer hors du
     * fil principal.
     */
    fun activate(
        client: OkHttpClient,
        code: String,
        deviceId: String,
        baseUrl: String = Atlas.activationUrl,
        apiUser: String = Atlas.apiUser,
        apiPass: String = Atlas.apiPass,
    ): Result {
        if (baseUrl.isBlank() || apiUser.isBlank() || apiPass.isBlank()) return Result.Failed(null)
        val payload = JSONObject()
            .put("api_username", apiUser)
            .put("api_password", apiPass)
            .put("activation_code", code.trim())
            .put("mac_address", deviceId)
            .toString()
        val url = baseUrl.trimEnd('/') + "/modules/addons/ActivationCoder/response.php"
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val json = JSONObject(response.body?.string().orEmpty())
                if (!json.optString("result").equals("success", ignoreCase = true)) {
                    return Result.Failed(json.optString("message").ifBlank { null })
                }
                val login = json.optJSONObject("logindetails")
                val username = login?.optString("username").orEmpty()
                val password = login?.optString("password").orEmpty()
                if (username.isBlank() || password.isBlank()) {
                    Result.Failed(json.optString("message").ifBlank { null })
                } else {
                    Result.Ok(username, password)
                }
            }
        }.getOrElse { Result.Failed(null) }
    }
}
