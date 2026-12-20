package cl.tittor.ps4host1404

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Build
import android.content.pm.PackageManager
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.chaquo.python.Python
import java.io.File

class MainActivity : Activity() {
    private lateinit var stateView: TextView
    private lateinit var addressView: TextView
    private lateinit var logView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val logRefresh = object : Runnable {
        override fun run() {
            refreshConsole()
            handler.postDelayed(this, 1200)
        }
    }

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val state = intent?.getStringExtra(HostService.EXTRA_STATE) ?: return
            val detail = intent.getStringExtra(HostService.EXTRA_DETAIL).orEmpty()
            stateView.text = if (detail.isBlank()) state else "$state\n$detail"
            addressView.text = hostUrl()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 28, 24, 20)
        }
        val title = TextView(this).apply {
            text = "PS4 HOST 1404"
            textSize = 25f
            gravity = Gravity.CENTER
        }
        stateView = TextView(this).apply {
            text = "Servidor detenido"
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(0, 22, 0, 12)
        }
        addressView = TextView(this).apply {
            text = hostUrl()
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, 6, 0, 18)
        }
        val startButton = Button(this).apply {
            text = "INICIAR HOST"
            setOnClickListener {
                val serviceIntent = Intent(this@MainActivity, HostService::class.java)
                    .setAction(HostService.ACTION_START)
                if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent)
                else startService(serviceIntent)
                stateView.text = "Preparando entorno y servidor…"
            }
        }
        val stopButton = Button(this).apply {
            text = "DETENER HOST"
            setOnClickListener {
                startService(Intent(this@MainActivity, HostService::class.java)
                    .setAction(HostService.ACTION_STOP))
                stateView.text = "Deteniendo…"
            }
        }
        val consoleTitle = TextView(this).apply {
            text = "CONSOLA INTERNA · PYTHON"
            textSize = 13f
            setPadding(0, 18, 0, 6)
        }
        logView = TextView(this).apply {
            text = "Consola preparada. Pulsa INICIAR HOST."
            textSize = 11.5f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(10, 10, 10, 10)
        }
        val consoleScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(logView)
        }
        val hint = TextView(this).apply {
            text = "PS4 y teléfono en la misma Wi-Fi. Usa el instalador PKG para enviar juegos directamente a RPI. El navegador de PS4 sigue disponible para activar HEN."
            textSize = 12f
            setPadding(0, 12, 0, 0)
        }
        root.addView(title)
        root.addView(stateView)
        root.addView(addressView)
        root.addView(startButton, buttonParams())
        root.addView(stopButton, buttonParams())
        val pkgButton = Button(this).apply {
            text = "INSTALADOR REMOTO DE PKG"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, PkgManagerActivity::class.java))
            }
        }
        root.addView(pkgButton, buttonParams())
        root.addView(consoleTitle)
        root.addView(consoleScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(hint)
        val batteryButton = Button(this).apply {
            text = "PERMITIR ACTIVIDAD EN SEGUNDO PLANO"
            setOnClickListener { openBackgroundSettings() }
        }
        root.addView(batteryButton, buttonParams())
        setContentView(root)
        requestNotificationPermission()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(HostService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(statusReceiver, filter)
        }
        addressView.text = hostUrl()
        handler.post(logRefresh)
    }

    override fun onStop() {
        handler.removeCallbacks(logRefresh)
        unregisterReceiver(statusReceiver)
        super.onStop()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1404)
        }
    }

    private fun openBackgroundSettings() {
        try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun refreshConsole() {
        Thread {
            val output = try {
                val file = File(filesDir, "1404hen/android_host_console.log")
                if (file.isFile) file.readText().takeLast(24000)
                else "Consola preparada. Pulsa INICIAR HOST."
            } catch (error: Exception) {
                "No se pudo leer la consola: ${error.message}"
            }
            runOnUiThread {
                if (::logView.isInitialized) {
                    logView.text = output.ifBlank { "Esperando salida del servidor…" }
                    val layout = logView.layout
                    if (layout != null) {
                        val line = layout.lineCount - 1
                        if (line >= 0) logView.scrollTo(0, layout.getLineTop(line))
                    }
                }
            }
        }.start()
    }

    private fun buttonParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { setMargins(0, 5, 0, 5) }

    private fun hostUrl(): String {
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
        val raw = wifi.connectionInfo?.ipAddress ?: 0
        val ip = if (raw != 0) {
            listOf(raw and 0xff, raw shr 8 and 0xff, raw shr 16 and 0xff, raw shr 24 and 0xff)
                .joinToString(".")
        } else "Conecta el teléfono al Wi-Fi"
        return "http://$ip:1992/index.html"
    }
}
