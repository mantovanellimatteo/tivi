package com.iptvapp.tv.ui.sources

import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

/**
 * Mini server web attivo solo mentre è aperta la schermata "Aggiungi sorgente":
 * dal telefono si apre http://IP-TV:8765 e si incollano URL e credenziali,
 * invece di digitarli col telecomando.
 */
class PhoneInputServer(
    private val title: String = tr("Aggiungi sorgente alla TV"),
    /** Campi del modulo (HTML); null = modulo per le sorgenti. */
    private val fieldsHtml: String? = null,
    private val sentMessage: String = tr("Dati inviati. Controlla la TV e premi “Salva e carica”."),
    private val onSubmit: (Map<String, String>) -> Unit,
) {
    @Volatile private var socket: ServerSocket? = null

    val address: String? get() = socket?.let { s -> localIp()?.let { "http://$it:${s.localPort}" } }

    fun start(port: Int = 8765) {
        if (socket != null) return
        val s = runCatching { ServerSocket(port) }.getOrElse { ServerSocket(0) }
        socket = s
        thread(name = "phone-input", isDaemon = true) {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: break
                runCatching { handle(client) }
                runCatching { client.close() }
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun handle(c: Socket) {
        c.soTimeout = 10_000
        val input = c.getInputStream().bufferedReader(Charsets.UTF_8)
        val requestLine = input.readLine() ?: return
        var length = 0
        while (true) {
            val h = input.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length:", true)) length = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val isPost = requestLine.startsWith("POST")
        var sent = false
        if (isPost && length in 1..65_536) {
            val buf = CharArray(length)
            var read = 0
            while (read < length) { val n = input.read(buf, read, length - read); if (n < 0) break; read += n }
            val form = String(buf, 0, read).split('&').mapNotNull { kv ->
                val i = kv.indexOf('=')
                if (i <= 0) null else URLDecoder.decode(kv.substring(0, i), "UTF-8") to URLDecoder.decode(kv.substring(i + 1), "UTF-8")
            }.toMap()
            onSubmit(form)
            sent = true
        }
        val body = page(sent).encodeToByteArray()
        c.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".encodeToByteArray())
            write(body)
            flush()
        }
    }

    private fun page(sent: Boolean) = """
<!DOCTYPE html><html lang="${Lang.code}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>$title</title><style>
body{font-family:system-ui,sans-serif;background:#0E0F13;color:#F1EFF7;margin:0;padding:24px;max-width:520px}
h1{font-size:22px}label{display:block;margin:16px 0 6px;color:#B4B1C0;font-size:14px}
input,select{width:100%;box-sizing:border-box;padding:12px 14px;border-radius:12px;border:1px solid #33354A;background:#1A1B22;color:#F1EFF7;font-size:16px}
button{margin-top:24px;width:100%;padding:14px;border:0;border-radius:999px;background:#B9A3FF;color:#21005D;font-size:16px;font-weight:600}
.ok{background:#1E3B2C;padding:12px 14px;border-radius:12px;margin-bottom:12px}.x{display:none}
</style></head><body>
<h1>$title</h1>
${if (sent) "<div class='ok'>$sentMessage</div>" else ""}
<form method="post">
${fieldsHtml ?: sourceFields}
<button type="submit">${tr("Invia alla TV")}</button></form>
<script>function t(){var x=document.getElementById('k').value=='xtream';document.getElementById('x').className=x?'':'x';document.getElementById('m').className=x?'x':''}</script>
</body></html>""".trimIndent()

    private val sourceFields = """
<label>${tr("Tipo")}</label><select name="kind" id="k" onchange="t()"><option value="m3u">${tr("Link M3U")}</option><option value="xtream">${tr("Xtream Codes (server + utente + password)")}</option></select>
<div id="m"><label>${tr("URL playlist")}</label><input name="url" inputmode="url" autocapitalize="off" placeholder="http://…/get.php?username=…"></div>
<div id="x" class="x"><label>Server</label><input name="server" inputmode="url" autocapitalize="off" placeholder="${tr("http://host:porta")}">
<label>${tr("Utente")}</label><input name="username" autocapitalize="off"><label>Password</label><input name="password" type="password"></div>
<label>${tr("URL guida TV (facoltativo)")}</label><input name="epg" inputmode="url" autocapitalize="off">
<label>${tr("Nome (facoltativo)")}</label><input name="name">
"""

    companion object {
        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isPointToPoint } // non l'indirizzo della VPN
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
