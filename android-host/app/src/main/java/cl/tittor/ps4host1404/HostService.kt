package cl.tittor.ps4host1404

import android.app.Notification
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopHost()
            else -> startHost()
        }
        return START_STICKY
    }

    private fun startHost() {
        if (starting) return
        starting = true
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Preparando servidor…"))
        acquireLocks()
        Thread {
            try {
                val repoDir = File(filesDir, "1404hen")
                if (!File(repoDir, "serve_1404.py").isFile) copyAssetTree("repo", repoDir)
                check(File(repoDir, "serve_1404.py").isFile) {
                    "No se encontró serve_1404.py en los recursos de la app"
                }
                if (!Python.isStarted()) Python.start(AndroidPlatform(this))
                Python.getInstance().getModule("host_runner")
                    .callAttr("start", repoDir.absolutePath)
                if (!waitForPort()) error("El servidor no abrió el puerto 1992. Revisa el registro de Python.")
                broadcast("Servidor activo", "PS4: http://${localIp()}:1992/index.html")
                updateNotification("Activo en ${localIp()}:1992")
            } catch (error: Exception) {
                broadcast("Error al iniciar", error.message ?: error.javaClass.simpleName)
                updateNotification("Error al iniciar. Abre la app para revisar.")
                releaseLocks()
                stopSelf()
            } finally {
                starting = false
            }
        }.start()
    }

    private fun stopHost() {
        Thread {
            try {
                if (Python.isStarted()) Python.getInstance().getModule("host_runner").callAttr("stop")
            } catch (_: Exception) {
                // Python may already have exited.
            } finally {
                releaseLocks()
                broadcast("Servidor detenido", "")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }.start()
    }

    private fun waitForPort(): Boolean {
        repeat(30) {
            try {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", 1992), 350) }
                return true
            } catch (_: Exception) {
                Thread.sleep(500)
            }
        }
        return false
    }

    private fun copyAssetTree(assetPath: String, destination: File) {
        destination.mkdirs()
        val children = assets.list(assetPath).orEmpty()
        if (children.isNotEmpty()) {
            children.forEach { child -> copyAssetTree("$assetPath/$child", File(destination, child)) }
        } else {
            assets.open(assetPath).use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        }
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
        return listOf(raw and 0xff, raw shr 8 and 0xff, raw shr 16 and 0xff, raw shr 24 and 0xff)
            .joinToString(".")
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
        return builder.setContentTitle("PS4 Host 1404")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    private fun broadcast(state: String, detail: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName)
            .putExtra(EXTRA_STATE, state).putExtra(EXTRA_DETAIL, detail))
    }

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
