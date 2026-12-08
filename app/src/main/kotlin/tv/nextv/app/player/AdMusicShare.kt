package tv.nextv.app.player

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URLDecoder
import kotlin.random.Random

/**
 * Page du réseau de la maison pour envoyer de la musique du téléphone vers l'appareil (musique jouée pendant les pubs,
 * Réglages › Son › Ma musique), ouverte tant que la fenêtre l'est ([close]) : un petit serveur web, à une adresse
 * ([address]) qui contient un code tiré au hasard (les autres appareils du réseau ne la devinent pas). Rien ne sort du
 * réseau de la maison.
 */
class AdMusicShare private constructor(
    private val socket: ServerSocket,
    private val code: String,
    val address: String,
    private val music: AdMusicLibrary,
) : AutoCloseable {

    /** Morceaux reçus depuis l'ouverture de la page. */
    @Volatile
    var received: Int = 0
        private set

    init {
        Thread({ serve() }, "ad-music-share").apply { isDaemon = true }.start()
    }

    private fun serve() {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                return
            }
            Thread({ answer(client) }, "ad-music-client").apply { isDaemon = true }.start()
        }
    }

    private fun answer(client: Socket) {
        client.use {
            try {
                client.soTimeout = 15_000
                val input = client.getInputStream()
                // Requête lue à la main (une ligne par en-tête) : le corps d'un envoi suit, octet pour octet.
                val request = line(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val header = line(input) ?: return
                    if (header.isEmpty()) break
                    headers[header.substringBefore(':').trim().lowercase()] = header.substringAfter(':', "").trim()
                }
                val method = request.substringBefore(' ')
                val path = request.split(' ').getOrNull(1).orEmpty()
                val out = client.getOutputStream()
                val prefix = "/$code/"
                when {
                    method == "PUT" && path.startsWith(prefix + MUSIC_PATH) -> {
                        val name = URLDecoder.decode(path.removePrefix(prefix + MUSIC_PATH), "UTF-8")
                        val length = headers["content-length"]?.toLongOrNull() ?: -1L
                        val target = music.target(name)
                        if (target == null || !music.hasRoom(length)) {
                            out.write(EMPTY_400)
                        } else {
                            // Reçu dans un fichier à part, renommé une fois complet (envoi coupé : rien de gardé).
                            val partial = File(target.parentFile, ".${target.name}.part")
                            var left = length
                            partial.outputStream().use { file ->
                                val buffer = ByteArray(64 * 1024)
                                while (left > 0) {
                                    val read = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                                    if (read < 0) break
                                    file.write(buffer, 0, read)
                                    left -= read
                                }
                            }
                            if (left == 0L && partial.renameTo(target)) {
                                received++
                                music.refresh()
                                out.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            } else {
                                partial.delete()
                                out.write(EMPTY_400)
                            }
                        }
                    }
                    path == prefix || path == prefix.dropLast(1) -> {
                        val body = page().toByteArray()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(body)
                    }
                    else -> out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                }
                out.flush()
            } catch (e: IOException) {
                // Téléphone parti en cours de route.
            }
        }
    }

    /** Ligne d'en-tête HTTP (jusqu'au retour à la ligne), lue octet par octet ; `null` en fin de flux. */
    private fun line(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (bytes.size() == 0) null else bytes.toString("UTF-8")
            if (b == '\n'.code) return bytes.toString("UTF-8").trimEnd('\r')
            bytes.write(b)
            if (bytes.size() > MAX_HEADER) return null
        }
    }

    private fun page(): String {
        val tracks = music.tracks()
        return "<!doctype html><html lang=\"fr\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">" +
            "<title>NixTV</title><style>body{font-family:sans-serif;margin:24px;font-size:18px}button,input{font-size:18px}</style></head>" +
            "<body><h1>Musique pendant les pubs</h1><p>${tracks.size} morceau(x) sur l’appareil.</p>" +
            "<p><input type=\"file\" id=\"files\" multiple accept=\"audio/*\"> <button onclick=\"send()\">Envoyer vers la télé</button></p>" +
            "<p id=\"state\"></p>" +
            "<script>async function send(){const f=document.getElementById('files').files;const s=document.getElementById('state');" +
            "let ok=0;for(let i=0;i<f.length;i++){s.textContent='Envoi '+(i+1)+' sur '+f.length+' : '+f[i].name;" +
            "try{const r=await fetch('$MUSIC_PATH'+encodeURIComponent(f[i].name),{method:'PUT',body:f[i]});if(r.ok)ok++;}catch(e){}}" +
            "s.textContent=ok+' morceau(x) envoyé(s) sur '+f.length+'.';}</script>" +
            "</body></html>"
    }

    override fun close() {
        try {
            socket.close()
        } catch (e: IOException) {
            // Déjà fermé.
        }
    }

    companion object {
        const val PORT = 8090
        const val MUSIC_PATH = "musique/"
        private const val MAX_HEADER = 8 * 1024
        private const val CODE_LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"
        private val EMPTY_400 = "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()

        /** Ouvre la page pour [music] ; `null` sans réseau local. */
        fun open(music: AdMusicLibrary, host: String? = localAddress()): AdMusicShare? {
            if (host == null) return null
            val socket = try {
                ServerSocket().apply {
                    reuseAddress = true
                    try {
                        bind(InetSocketAddress(PORT))
                    } catch (e: IOException) {
                        bind(InetSocketAddress(0))
                    }
                }
            } catch (e: IOException) {
                return null
            }
            val code = (1..6).map { CODE_LETTERS[Random.nextInt(CODE_LETTERS.length)] }.joinToString("")
            return AdMusicShare(socket, code, "http://$host:${socket.localPort}/$code/", music)
        }

        /** Adresse de l'appareil sur le réseau de la maison (Wi-Fi ou câble). */
        fun localAddress(): String? = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }
                ?.hostAddress
        } catch (e: SocketException) {
            null
        }
    }
}
