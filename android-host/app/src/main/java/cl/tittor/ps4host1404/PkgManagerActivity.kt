package cl.tittor.ps4host1404

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.channels.FileChannel
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class PkgManagerActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var selected: TextView
    private lateinit var ipInput: EditText
    private lateinit var urlInput: EditText
    private var fileUri: Uri? = null
    private var fileSize = -1L
    private var server: ServerSocket? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val stopped = AtomicBoolean(false)
    private val bytesSent = AtomicLong(0)
    private val requestCount = AtomicLong(0)
    private val activeConnections = AtomicLong(0)
    @Volatile private var lastRequest = "Esperando la primera petición de la PS4"
    @Volatile private var lastTransferError = ""
    private val monitor = android.os.Handler(android.os.Looper.getMainLooper())
    private val monitorTask = object : Runnable {
        override fun run() {
            if (server != null && !stopped.get()) {
                val error = if (lastTransferError.isBlank()) "" else "\nError HTTP: $lastTransferError"
                status.text = "Servidor PKG activo\n\nDiagnóstico de transferencia" +
                    "\nSolicitudes recibidas: ${requestCount.get()}" +
                    "\nConexiones activas: ${activeConnections.get()}" +
                    "\nDatos enviados: ${formatSize(bytesSent.get())}" +
                    "\nÚltima petición: $lastRequest" + error
                monitor.postDelayed(this, 1000)
            }
        }
    }
    private val boundary = "PS4_RPI_MULTIPART_BOUNDARY"
    private val port = 8080

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 22, 24, 24)
        }
        val scroll = ScrollView(this).apply { addView(root) }
        root.addView(TextView(this).apply {
            text = "INSTALADOR REMOTO DE PKG"
            textSize = 21f
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 20)
        })
        root.addView(TextView(this).apply {
            text = "IP de PS4 (Remote Package Installer)"
            textSize = 14f
        })
        ipInput = EditText(this).apply {
            setSingleLine(true)
            setText("192.168.1.46")
            hint = "192.168.1.46"
        }
        root.addView(ipInput)
        val choose = Button(this).apply {
            text = "SELECCIONAR ARCHIVO PKG"
            setOnClickListener { choosePkg() }
        }
        root.addView(choose, params())
        selected = TextView(this).apply {
            text = "Ningún PKG seleccionado"
            textSize = 14f
            setPadding(4, 14, 4, 14)
        }
        root.addView(selected)
        root.addView(Button(this).apply {
            text = "ENVIAR E INSTALAR EN PS4"
            setOnClickListener { beginInstall() }
        }, params())

        root.addView(TextView(this).apply {
            text = "O INSTALAR DESDE INTERNET"
            textSize = 16f
            setPadding(4, 22, 4, 4)
        })
        urlInput = EditText(this).apply {
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            hint = "https://servidor.com/juego.pkg"
        }
        root.addView(urlInput, params())
        root.addView(Button(this).apply {
            text = "INSTALAR DESDE ENLACE DIRECTO"
            setOnClickListener { installFromUrl() }
        }, params())
        root.addView(Button(this).apply {
            text = "DETENER SERVIDOR PKG"
            setOnClickListener { stopServer(); status.text = "Servidor PKG detenido." }
        }, params())
        status = TextView(this).apply {
            text = "Elige un PKG local o pega un enlace directo. HEN debe estar activo y RPI abierto en la PS4."
            textSize = 13f
            setPadding(4, 18, 4, 8)
        }
        root.addView(status)
        root.addView(TextView(this).apply {
            text = "Archivo local: la PS4 lo descarga desde el teléfono. Enlace directo: la PS4 lo descarga desde el servidor de Internet, sin ocupar espacio en el teléfono."
            textSize = 12f
            setPadding(4, 12, 4, 8)
        })
        setContentView(scroll)
    }

    private fun params() = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = 6
        bottomMargin = 6
    }

    private fun choosePkg() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, 1405)
    }

    @Deprecated("Legacy document picker callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1405 || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val name = displayName(uri)
        if (!name.lowercase().endsWith(".pkg")) {
            status.text = "El archivo seleccionado no tiene extensión .pkg."
            return
        }
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
        fileUri = uri
        fileSize = querySize(uri)
        selected.text = "$name\n${formatSize(fileSize)}"
        status.text = "PKG seleccionado. Listo para enviar."
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: "package.pkg"
        }
        return "package.pkg"
    }

    private fun querySize(uri: Uri): Long {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
        }
        return -1L
    }

    private fun beginInstall() {
        val uri = fileUri
        if (uri == null || fileSize <= 0) {
            status.text = "Selecciona un PKG válido cuyo tamaño pueda leerse."
            return
        }
        val ps4 = ipInput.text.toString().trim()
        if (!ps4.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) {
            status.text = "La IP de la PS4 no es válida."
            return
        }
        stopServer()
        stopped.set(false)
        bytesSent.set(0)
        requestCount.set(0)
        activeConnections.set(0)
        lastRequest = "Esperando la primera petición de la PS4"
        lastTransferError = ""
        try {
            val wm = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PS4PkgManager:Wifi")
                .apply { setReferenceCounted(false); acquire() }
            server = ServerSocket(port, 16, InetAddress.getByName("0.0.0.0"))
        } catch (e: Exception) {
            stopServer()
            status.text = "No se pudo abrir el servidor en puerto $port: ${e.message}"
            return
        }
        Thread({ acceptClients(uri) }, "PS4-PKG-HTTP").start()
        monitor.removeCallbacks(monitorTask)
        monitor.post(monitorTask)
        Thread({
            try {
                val phoneIp = localWifiIp()
                require(phoneIp != "0.0.0.0") { "No se pudo obtener la IP Wi-Fi del teléfono." }
                val pkgUrl = "http://$phoneIp:$port/pkg"
                runOnUiThread { status.text = "Servidor activo: $pkgUrl\nEnviando orden a RPI..." }
                val connection = URL("http://$ps4:12800/api/install").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 10000
                connection.readTimeout = 20000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val body = JSONObject().put("type", "direct").put("packages", JSONArray().put(pkgUrl))
                    .toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                val code = connection.responseCode
                val stream = if (code >= 400) connection.errorStream else connection.inputStream
                val response = stream?.bufferedReader()?.use { it.readText() } ?: "(sin respuesta)"
                connection.disconnect()
                if (code !in 200..299 || runCatching { JSONObject(response).optString("status") == "fail" }.getOrDefault(false)) {
                    throw IOException("RPI respondió HTTP $code: $response")
                }
                runOnUiThread { status.text = "RPI aceptó la orden. Descarga en curso.\n$response\nMantén la app abierta." }
            } catch (e: Exception) {
                runOnUiThread { status.text = "No se pudo iniciar: ${e.message}" }
                stopServer()
            }
        }, "PS4-RPI-Request").start()
    }

    private fun installFromUrl() {
        val ps4 = ipInput.text.toString().trim()
        val pkgUrl = urlInput.text.toString().trim()
        if (!ps4.matches(Regex("\\d{1,3}(\\.\\d{1,3}){3}"))) {
            status.text = "La IP de la PS4 no es válida."
            return
        }
        val parsed = try { URL(pkgUrl) } catch (_: Exception) {
            status.text = "El enlace no es válido."
            return
        }
        if (parsed.protocol !in listOf("http", "https") || parsed.host.isBlank()) {
            status.text = "Usa un enlace HTTP o HTTPS directo al archivo PKG. No sirven páginas web de descarga ni enlaces que pidan iniciar sesión."
            return
        }
        Thread({
            try {
                runOnUiThread { status.text = "Enviando enlace a Remote Package Installer..." }
                val connection = URL("http://$ps4:12800/api/install").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 10000
                connection.readTimeout = 20000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val body = JSONObject().put("type", "direct").put("packages", JSONArray().put(pkgUrl))
                    .toString().toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
                val code = connection.responseCode
                val stream = if (code >= 400) connection.errorStream else connection.inputStream
                val response = stream?.bufferedReader()?.use { it.readText() } ?: "(sin respuesta)"
                connection.disconnect()
                if (code !in 200..299 || runCatching { JSONObject(response).optString("status") == "fail" }.getOrDefault(false)) {
                    throw IOException("RPI respondió HTTP $code: $response")
                }
                runOnUiThread { status.text = "Enlace aceptado por RPI. La PS4 descarga directamente desde Internet.\n$response" }
            } catch (e: Exception) {
                runOnUiThread { status.text = "No se pudo iniciar la instalación: ${e.message}" }
            }
        }, "PS4-RPI-URL-Request").start()
    }

    private fun acceptClients(uri: Uri) {
        while (!stopped.get()) {
            try {
                val client = server?.accept() ?: break
                Thread({ serveClient(client, uri) }, "PS4-PKG-Client").start()
            } catch (e: Exception) {
                if (!stopped.get()) runOnUiThread { status.text = "Servidor HTTP: ${e.message}" }
                break
            }
        }
    }

    private fun serveClient(socket: Socket, uri: Uri) {
        activeConnections.incrementAndGet()
        requestCount.incrementAndGet()
        socket.use { s ->
            try {
                s.soTimeout = 120000
                s.tcpNoDelay = true
                val requestStartedBytes = bytesSent.get()
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()
                val request = readLine(input) ?: return
                val parts = request.split(" ")
                if (parts.size < 2 || parts[1] != "/pkg") {
                    writeSimple(output, 404, "Not Found")
                    return
                }
                val method = parts[0]
                lastRequest = "$method ${parts[1]}"
                if (method != "GET" && method != "HEAD") {
                    writeSimple(output, 405, "Method Not Allowed")
                    return
                }
                var rangeHeader: String? = null
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    if (line.substringBefore(":").equals("Range", true)) rangeHeader = line.substringAfter(":").trim()
                }
                lastRequest = "$method ${parts[1]} | Range: ${rangeHeader ?: "completo"}"
                serveFile(output, uri, method == "HEAD", rangeHeader)
                val delivered = bytesSent.get() - requestStartedBytes
                lastRequest = "$method ${parts[1]} | Range: ${rangeHeader ?: "completo"} | $delivered bytes de cuerpo | respuesta completada"
            } catch (e: Exception) {
                val detail = "${e.javaClass.simpleName}: ${e.message}"
                if (e is java.net.SocketException && (e.message ?: "").contains("broken pipe", true)) {
                    lastRequest = "$lastRequest | cliente cerró socket (${bytesSent.get() - requestStartedBytes} bytes enviados)"
                } else {
                    lastTransferError = detail
                    lastRequest = "$lastRequest | ERROR: $detail"
                    runOnUiThread { status.text = "Error sirviendo PKG: $detail" }
                }
            } finally {
                activeConnections.decrementAndGet()
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val value = input.read()
            if (value < 0) return if (bytes.size() == 0) null else bytes.toString("UTF-8")
            if (value == 10) return bytes.toString("UTF-8")
            if (value != 13) bytes.write(value)
            if (bytes.size() > 16384) throw IOException("Cabecera HTTP demasiado larga")
        }
    }

    private data class ByteRange(val start: Long, val end: Long) {
        val length get() = end - start + 1
    }

    private fun parseRanges(header: String?, size: Long): List<ByteRange>? {
        if (header == null || !header.substringBefore("=").equals("bytes", true)) return null
        return header.substringAfter("=").split(",").map { raw ->
            val p = raw.trim().split("-", limit = 2)
            require(p.size == 2)
            val start: Long
            val end: Long
            if (p[0].isEmpty()) {
                val suffix = p[1].toLong()
                require(suffix > 0)
                start = (size - suffix).coerceAtLeast(0)
                end = size - 1
            } else {
                start = p[0].toLong()
                end = if (p[1].isEmpty()) size - 1 else p[1].toLong().coerceAtMost(size - 1)
            }
            require(start in 0 until size && end >= start)
            ByteRange(start, end)
        }
    }

    private fun serveFile(out: OutputStream, uri: Uri, head: Boolean, header: String?) {
        val ranges = try { parseRanges(header, fileSize) } catch (_: Exception) {
            writeHeaders(out, 416, "Range Not Satisfiable", "text/plain", 0, "bytes */$fileSize"); return
        }
        if (ranges == null) {
            writeHeaders(out, 200, "OK", "application/octet-stream", fileSize, null)
            if (!head) copyRange(out, uri, 0, fileSize - 1)
        } else if (ranges.size == 1) {
            val r = ranges[0]
            writeHeaders(out, 206, "Partial Content", "application/octet-stream", r.length, "bytes ${r.start}-${r.end}/$fileSize")
            if (!head) copyRange(out, uri, r.start, r.end)
        } else {
            val headers = ranges.map { r ->
                ("--$boundary\r\nContent-Type: application/octet-stream\r\nContent-Range: bytes ${r.start}-${r.end}/$fileSize\r\n\r\n").toByteArray()
            }
            val closing = "--$boundary--\r\n".toByteArray()
            val length = headers.indices.sumOf { headers[it].size.toLong() + ranges[it].length + 2L } + closing.size
            writeHeaders(out, 206, "Partial Content", "multipart/byteranges; boundary=$boundary", length, null)
            if (!head) {
                ranges.forEachIndexed { i, r ->
                    out.write(headers[i])
                    copyRange(out, uri, r.start, r.end)
                    out.write("\r\n".toByteArray())
                }
                out.write(closing)
            }
        }
        out.flush()
    }

    private fun copyRange(out: OutputStream, uri: Uri, start: Long, end: Long) {
        contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            FileInputStream(pfd.fileDescriptor).use { input ->
                val channel: FileChannel = input.channel
                val actualSize = channel.size()
                if (actualSize > 0 && actualSize < end + 1) {
                    throw IOException("El proveedor expone un archivo incompleto: $actualSize bytes; se esperaban al menos ${end + 1}")
                }
                channel.position(start)
                val buffer = ByteArray(256 * 1024)
                var remaining = end - start + 1
                while (remaining > 0 && !stopped.get()) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (count < 0) throw IOException("Fin inesperado del archivo")
                    out.write(buffer, 0, count)
                    bytesSent.addAndGet(count.toLong())
                    remaining -= count
                }
            }
        }
    }

    private fun writeHeaders(out: OutputStream, code: Int, reason: String, type: String, length: Long, contentRange: String?) {
        val text = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Server: PS4-Package-Manager/1.0\r\n")
            append("Content-Type: $type\r\n")
            append("Content-Length: $length\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Accept-Encoding: identity\r\n")
            append("Cache-Control: no-store, no-transform\r\n")
            append("Connection: close\r\n")
            if (contentRange != null) append("Content-Range: $contentRange\r\n")
            append("\r\n")
        }
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
    }

    private fun writeSimple(out: OutputStream, code: Int, reason: String) {
        writeHeaders(out, code, reason, "text/plain", 0, null)
    }

    private fun localWifiIp(): String {
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        val raw = wifi.connectionInfo?.ipAddress ?: 0
        if (raw == 0) return "0.0.0.0"
        return listOf(raw and 255, raw shr 8 and 255, raw shr 16 and 255, raw shr 24 and 255).joinToString(".")
    }

    private fun stopServer() {
        monitor.removeCallbacks(monitorTask)
        stopped.set(true)
        try { server?.close() } catch (_: Exception) {}
        server = null
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: Exception) {}
        wifiLock = null
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 0 -> "Tamaño desconocido"
        bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
        else -> "$bytes bytes"
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }
}
