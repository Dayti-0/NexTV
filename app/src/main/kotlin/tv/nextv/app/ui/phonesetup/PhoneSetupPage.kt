package tv.nextv.app.ui.phonesetup

/** Pages HTML affichées sur le téléphone (formulaire, messages), lisibles sur un petit écran. */
internal object PhoneSetupPage {

    /**
     * Onglet d'un fournisseur intégré (King, Iron, Atlas) : identifiant et mot de passe seulement, ses serveurs sont dans
     * l'application. [mode] : valeur envoyée par le formulaire ; [code] : Atlas, le code d'activation est accepté.
     */
    data class Provider(val mode: String, val label: String, val code: Boolean = false)

    /**
     * Ajout d'une playlist : onglets des fournisseurs intégrés ([providers], le premier choisi d'office), compte Xtream
     * (avec ses serveurs de secours) et lien M3U (avec identifiant et mot de passe si le lien en demande). [values] : ce
     * qui avait été saisi, remis après une erreur.
     */
    fun form(error: String?, providers: List<Provider> = emptyList(), values: Map<String, String> = emptyMap()): String {
        val mode = values["mode"]?.takeIf { m -> m == "xtream" || m == "m3u" || providers.any { it.mode == m } }
            ?: providers.firstOrNull()?.mode ?: "xtream"
        fun value(key: String) = escape(values[key].orEmpty())
        fun tab(value: String, label: String) =
            """<label><input type="radio" name="mode" value="$value" ${if (mode == value) "checked" else ""} onchange="show()"> ${escape(label)}</label>"""
        val tabs = providers.joinToString("\n") { tab(it.mode, it.label) } + "\n" + tab("xtream", "Xtream") + "\n" + tab("m3u", "Lien M3U")
        val codeModes = providers.filter { it.code }.joinToString(",") { "'${it.mode}'" }
        val byCode = values["way"] == "code" || (values["way"] == null && values["code"].isNullOrBlank().not())
        val helps = providers.joinToString("\n") {
            val what = if (it.code) "Identifiant et mot de passe, ou code d'activation," else "Identifiant et mot de passe"
            """<p class="hint" data-for="${it.mode}">$what de votre abonnement ${escape(it.label)} : les serveurs sont déjà dans NixTV.</p>"""
        }
        return page(
            """
            <h1>Ajouter une playlist</h1>
            <p class="hint">Elle sera envoyée à la télé, sur le même Wi-Fi.</p>
            ${error?.let { "<p class=\"error\">${escape(it)}</p>" }.orEmpty()}
            <form method="post">
              <div class="tabs">
                $tabs
              </div>
              <label>Nom (facultatif)<input name="name" autocomplete="off" placeholder="Ma playlist" value="${value("name")}"></label>
              $helps
              <p class="hint" data-for="xtream">Les trois informations données par votre fournisseur.</p>
              <p class="hint" data-for="m3u">Le lien complet de la playlist, donné par votre fournisseur.</p>
              <div id="way" class="tabs">
                <label><input type="radio" name="way" value="account" ${if (byCode) "" else "checked"} onchange="show()"> Identifiant</label>
                <label><input type="radio" name="way" value="code" ${if (byCode) "checked" else ""} onchange="show()"> Code d'activation</label>
              </div>
              <label id="code">Code d'activation<input name="code" autocapitalize="off" autocorrect="off" autocomplete="off" value="${value("code")}"></label>
              <div id="account">
                <label id="server">Serveur<input name="server" inputmode="url" autocapitalize="off" autocorrect="off" placeholder="http://serveur.com:8080" value="${value("server")}"></label>
                <label>Identifiant<input name="username" autocapitalize="off" autocorrect="off" autocomplete="off" value="${value("username")}"></label>
                <label>Mot de passe<input name="password" type="password" class="secret" autocomplete="off" value="${value("password")}"></label>
              </div>
              <label id="mirrors">Serveurs de secours (facultatif, un par ligne)<textarea name="mirrors" rows="2" inputmode="url" autocapitalize="off" autocorrect="off" placeholder="http://serveur2.com:8080">${value("mirrors")}</textarea></label>
              <div id="m3u">
                <label>Lien de la playlist<input name="url" inputmode="url" autocapitalize="off" autocorrect="off" placeholder="http://…/playlist.m3u" value="${value("url")}"></label>
                <details ${if (values["link_username"].isNullOrEmpty()) "" else "open"}><summary>Le lien demande un identifiant ?</summary>
                  <label>Identifiant<input name="link_username" autocapitalize="off" autocorrect="off" autocomplete="off" value="${value("link_username")}"></label>
                  <label>Mot de passe<input name="link_password" type="password" class="secret" autocomplete="off" value="${value("link_password")}"></label>
                </details>
              </div>
              <label class="check"><input type="checkbox" onchange="reveal(this.checked)"> Afficher les mots de passe</label>
              <button type="submit">Envoyer à la télé</button>
            </form>
            <script>
            function shown(id,on){document.getElementById(id).style.display=on?'':'none';}
            function show(){
              var mode=document.querySelector('input[name=mode]:checked').value;
              var coded=[$codeModes].indexOf(mode)>=0;
              var byCode=coded&&document.querySelector('input[name=way]:checked').value=='code';
              shown('way',coded);
              shown('code',byCode);
              shown('account',mode!='m3u'&&!byCode);
              shown('server',mode=='xtream');
              shown('mirrors',mode=='xtream');
              shown('m3u',mode=='m3u');
              document.querySelectorAll('[data-for]').forEach(function(e){e.style.display=e.getAttribute('data-for')==mode?'':'none';});
            }
            function reveal(on){document.querySelectorAll('.secret').forEach(function(e){e.type=on?'text':'password';});}
            show();
            </script>
            """,
        )
    }

    /**
     * « Configurer une autre télé » : le code affiché sur l'autre télé et le compte de son abonnement (serveur, ou
     * « king365 », ou lien M3U sans identifiant). [server] : prérempli comme sur la télé. [values] : ce qui avait été saisi,
     * remis après une erreur (identifiant et mot de passe longs à retaper sur un téléphone).
     */
    fun remoteForm(error: String?, server: String, values: Map<String, String> = emptyMap()): String {
        fun value(key: String, default: String = "") = escape(values[key] ?: default)
        return page(
            """
            <h1>Configurer une autre télé</h1>
            <p class="hint">Le code est affiché sur l'autre télé. Les réglages et catégories choisis sur cette télé partent avec.</p>
            ${error?.let { "<p class=\"error\">${escape(it)}</p>" }.orEmpty()}
            <form method="post">
              <label>Code de l'autre télé<input name="code" inputmode="numeric" maxlength="7" autocomplete="off" placeholder="123 456" value="${value("code")}"></label>
              <label>Serveur ou lien M3U<input name="server" inputmode="url" autocapitalize="off" autocorrect="off" value="${value("server", server)}" placeholder="http://serveur.com:8080"></label>
              <p class="hint">King 365 : écrivez king365. Lien M3U complet : laissez l'identifiant vide.</p>
              <label>Identifiant<input name="username" autocapitalize="off" autocorrect="off" autocomplete="off" value="${value("username")}"></label>
              <label>Mot de passe<input name="password" autocapitalize="off" autocorrect="off" autocomplete="off" value="${value("password")}"></label>
              <button type="submit">Envoyer à l'autre télé</button>
            </form>
            """,
        )
    }

    fun message(title: String, text: String): String = page("<h1>${escape(title)}</h1><p>${escape(text)}</p>")

    private fun page(body: String): String = """
        <!doctype html><html lang="fr"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <title>NixTV</title>
        <style>
        body{margin:0;padding:24px 18px;font-family:system-ui,-apple-system,sans-serif;background:#0b1020;color:#eef1f8}
        h1{font-size:24px;margin:0 0 6px}
        p{line-height:1.5}
        .hint{color:#9aa4bd;margin-top:0}
        .error{background:#5a1d24;color:#ffd7dc;padding:10px 12px;border-radius:10px}
        form{display:flex;flex-direction:column;gap:14px;margin-top:18px}
        label{display:flex;flex-direction:column;gap:6px;font-size:15px;color:#c9d0e3}
        input,textarea{font-size:17px;padding:12px;border-radius:10px;border:1px solid #2c3550;background:#141b31;color:#fff;font-family:inherit}
        .tabs{display:grid;grid-template-columns:repeat(3,1fr);gap:8px}
        #way{grid-template-columns:repeat(2,1fr)}
        .tabs label{flex-direction:row;align-items:center;gap:8px;background:#141b31;padding:10px;border-radius:10px;font-size:15px}
        form p{margin:0}
        #account,#m3u{display:flex;flex-direction:column;gap:14px}
        .tabs input,.check input{width:auto;padding:0}
        .check{flex-direction:row;align-items:center;gap:8px}
        details{display:flex;flex-direction:column;gap:12px}
        details label{margin-top:12px}
        summary{color:#9aa4bd;font-size:15px;padding:4px 0}
        button{font-size:18px;font-weight:600;padding:14px;border:0;border-radius:12px;background:#4f7cff;color:#fff;margin-top:6px}
        .brand{font-weight:800;letter-spacing:.5px;color:#7aa2ff;margin-bottom:18px}
        </style></head><body><div class="brand">NixTV</div>$body</body></html>
    """.trimIndent()

    private fun escape(text: String): String = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
