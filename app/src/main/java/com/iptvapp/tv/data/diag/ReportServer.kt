package com.iptvapp.tv.data.diag

import com.iptvapp.tv.ui.sources.PhoneInputServer
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread
import com.iptvapp.tv.i18n.tr
import com.iptvapp.tv.i18n.Lang

/**
 * Mostra il rapporto al telefono sulla rete di casa, solo finché il codice QR è a schermo. L'indirizzo contiene un codice
 * casuale: nel rapporto ci sono i titoli visti, e chi è sulla stessa rete non deve trovarlo provando.
 */
class ReportServer(private val report: String, tvName: String) {
    private val token = ByteArray(8).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val fileName = "TiVi-diagnostica-${tvName.replace(Regex("[^A-Za-z0-9]+"), "-").trim('-').ifEmpty { "TV" }}.txt"
    @Volatile private var socket: ServerSocket? = null

    val address: String? get() = socket?.let { s -> PhoneInputServer.localIp()?.let { "http://$it:${s.localPort}/$token" } }
    internal val port get() = socket?.localPort ?: 0
    internal val path get() = "/$token"

    fun start(): ReportServer {
        val s = ServerSocket(0).also { socket = it }
        thread(name = "diagnostica", isDaemon = true) {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                runCatching { c.use(::handle) }
            }
        }
        return this
    }

    fun stop() { runCatching { socket?.close() }; socket = null }

    private fun handle(c: Socket) {
        c.soTimeout = 5_000
        val input = c.getInputStream().bufferedReader()
        val target = input.readLine()?.split(' ')?.getOrNull(1) ?: return
        while (!input.readLine().isNullOrEmpty()) Unit
        when (target) {
            path -> send(c, "200 OK", "text/html", page())
            "$path/file" -> send(c, "200 OK", "text/plain", report, "Content-Disposition: attachment; filename=\"$fileName\"\r\n")
            else -> send(c, "404 Not Found", "text/plain", "Non trovato")
        }
    }

    private fun send(c: Socket, status: String, type: String, text: String, extra: String = "") {
        val body = text.encodeToByteArray()
        c.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\n${extra}Connection: close\r\n\r\n".encodeToByteArray())
            write(body); flush()
        }
    }

    private fun page(): String {
        val safe = report.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """<!DOCTYPE html><html lang="${Lang.code}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${tr("Diagnostica di TiVì")}</title><style>
body{font-family:system-ui,sans-serif;background:#0E0F13;color:#F1EFF7;margin:0;padding:20px}h1{font-size:22px;margin:0 0 8px}p{color:#B4B1C0;font-size:15px;line-height:1.45}
.b{display:flex;gap:10px;flex-wrap:wrap;margin:16px 0}a,button{flex:1;text-align:center;padding:14px;border:0;border-radius:999px;background:#B9A3FF;color:#21005D;font:600 16px system-ui;text-decoration:none;white-space:nowrap}
button{background:#2A2C38;color:#F1EFF7}textarea{width:100%;box-sizing:border-box;height:60vh;border-radius:12px;border:1px solid #33354A;background:#1A1B22;color:#F1EFF7;padding:12px;font:12px/1.5 ui-monospace,monospace}
</style></head><body><h1>${tr("Diagnostica di TiVì")}</h1>
<p>${tr("Scarica il file o copia il testo, poi mandalo a chi ti sta aiutando. Password e indirizzi non ci sono; i titoli visti di recente sì. Dai un'occhiata prima di inviarlo.")}</p>
<div class="b"><a href="$path/file">${tr("Scarica il file")}</a><button onclick="var t=document.getElementById('t');t.focus();t.select();t.setSelectionRange(0,t.value.length);this.textContent=document.execCommand('copy')?'${tr("Copiato")}':'${tr("Copia a mano")}'">${tr("Copia il testo")}</button></div>
<textarea id="t" readonly>$safe</textarea></body></html>"""
    }
}
