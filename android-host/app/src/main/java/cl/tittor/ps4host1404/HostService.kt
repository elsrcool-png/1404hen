package cl.tittor.ps4host1404

import android.app.Notification
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

class HostService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var starting = false
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopHost()
            else -> startHost()
        }
        return START_STICKY
    }

    @Synchronized
    private fun startHost() {
        if (starting || stopping) return
        starting = true
        createNotificationChannel()
        val initialNotification = notification("Preparando entorno Python…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, initialNotification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, initialNotification)
        }
        acquireLocks()
        Thread {
            try {
                val repoDir = File(filesDir, "1404hen")
                copyHostAssets(repoDir) // Always refresh bundled files; prevents stale/partial copies from previous APKs.
                check(File(repoDir, "serve_1404.py").isFile) {
                    "No se encontró serve_1404.py en los recursos de la app"
                }
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                val runner = Python.getInstance().getModule("host_runner")
                runner.callAttr("start", repoDir.absolutePath)

                var ready = false
                for (attempt in 0 until 40) {
                    if (stopping) error("Inicio cancelado por el usuario")
                    val pythonError = runner.callAttr("get_error").toString()
                    if (pythonError.isNotBlank()) error(pythonError)
                    try {
                        Socket().use { it.connect(InetSocketAddress("127.0.0.1", 1992), 400) }
                        ready = true
                        break
                    } catch (_: Exception) {
                        Thread.sleep(400)
                    }
                }
                check(ready) {
                    val pythonError = runner.callAttr("get_error").toString()
                    if (pythonError.isNotBlank()) pythonError
                    else "El servidor no abrió el puerto 1992. Consulta la consola interna."
                }
                if (!stopping) {
                    broadcast("Servidor activo", "PS4: http://${localIp()}:1992/index.html")
                    updateNotification("Activo en ${localIp()}:1992")
                }
            } catch (error: Exception) {
                val detail = error.stackTraceToString()
                File(filesDir, "1404hen").mkdirs()
                File(filesDir, "1404hen/android_host_console.log").appendText(
                    "[ANDROID START ERROR] $detail\n"
                )
                broadcast("Error al iniciar", error.message ?: error.javaClass.simpleName)
                updateNotification("Error al iniciar. Consulta el detalle en pantalla.")
                releaseLocks()
                stopSelf()
            } finally {
                starting = false
            }
        }.start()
    }

    private fun stopHost() {
        if (stopping) return
        stopping = true
        Thread {
            try {
                if (Python.isStarted()) Python.getInstance().getModule("host_runner").callAttr("stop")
            } catch (error: Exception) {
                broadcast("Aviso al detener", error.message ?: "No se pudo cerrar Python limpiamente")
            } finally {
                releaseLocks()
                broadcast("Servidor detenido", "")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopping = false
                stopSelf()
            }
        }.start()
    }

    private fun copyHostAssets(destination: File) {
        destination.deleteRecursively()
        destination.mkdirs()

        val copied = copyAssetDirectory("repo", destination)
        check(copied >= 19) {
            "La copia local del repositorio está incompleta: se encontraron $copied de 19 archivos esperados"
        }
        listOf("serve_1404.py", "index.html", "chain_afunix.js", "hen.bin").forEach { name ->
            check(File(destination, name).isFile) {
                "Falta un archivo esencial del host: $name"
            }
        }
    }

    private fun copyAssetDirectory(assetPath: String, destination: File): Int {
        destination.mkdirs()
        val children = assets.list(assetPath).orEmpty()
        var copiedFiles = 0

        for (name in children) {
            val childAsset = "$assetPath/$name"
            val childDestination = File(destination, name)
            val nested = assets.list(childAsset).orEmpty()

            if (nested.isNotEmpty()) {
                copiedFiles += copyAssetDirectory(childAsset, childDestination)
            } else {
                try {
                    assets.open(childAsset).use { input ->
                        childDestination.parentFile?.mkdirs()
                        childDestination.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    copiedFiles++
                } catch (error: java.io.FileNotFoundException) {
                    childDestination.mkdirs()
                }
            }
        }
        return copiedFiles
    }

    private fun acquireLocks() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:HostCpu")
            .apply { setReferenceCounted(false); acquire() }
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "$packageName:HostWifi")
            .apply { setReferenceCounted(false); acquire() }
    }

    private fun releaseLocks() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: Exception) {}
        wakeLock = null
        wifiLock = null
    }

    private fun localIp(): String {
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val raw = wifi.connectionInfo?.ipAddress ?: 0
        if (raw == 0) return "IP no disponible"
        return listOf(raw and 0xff, raw shr 8 and 0xff, raw shr 16 and 0xff, raw shr 24 and 0xff).joinToString(".")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "PS4 Host 1404", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
        else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val openApp = PendingIntent.getActivity(this, 1404, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopService = PendingIntent.getService(this, 1405, Intent(this, HostService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return builder.setContentTitle("PS4 Host 1404").setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentIntent(openApp)
            .addAction(android.R.drawable.ic_media_pause, "DETENER", stopService)
            .setOngoing(true).build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    private fun broadcast(state: String, detail: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra(EXTRA_STATE, state).putExtra(EXTRA_DETAIL, detail))
    }

    override fun onTaskRemoved(rootIntent: Intent?) { super.onTaskRemoved(rootIntent) }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "cl.tittor.ps4host1404.START"
        const val ACTION_STOP = "cl.tittor.ps4host1404.STOP"
        const val ACTION_STATUS = "cl.tittor.ps4host1404.STATUS"
        const val EXTRA_STATE = "state"
        const val EXTRA_DETAIL = "detail"
        private const val CHANNEL_ID = "ps4_host_1404"
        private const val NOTIFICATION_ID = 1404
    }
}
