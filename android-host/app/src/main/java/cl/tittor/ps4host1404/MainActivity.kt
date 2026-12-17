package cl.tittor.ps4host1404

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var stateView: TextView
    private lateinit var addressView: TextView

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
            setPadding(28, 40, 28, 28)
        }
        val title = TextView(this).apply {
            text = "PS4 HOST 1404"
            textSize = 26f
            gravity = Gravity.CENTER
        }
        stateView = TextView(this).apply {
            text = "Servidor detenido"
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 20)
        }
        addressView = TextView(this).apply {
            text = hostUrl()
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 28)
        }
        val startButton = Button(this).apply {
            text = "INICIAR SERVIDOR"
            setOnClickListener {
                val intent = Intent(this@MainActivity, HostService::class.java)
                    .setAction(HostService.ACTION_START)
                if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent)
                else startService(intent)
                stateView.text = "Preparando servidor…"
            }
        }
        val stopButton = Button(this).apply {
            text = "DETENER SERVIDOR"
            setOnClickListener {
                startService(Intent(this@MainActivity, HostService::class.java)
                    .setAction(HostService.ACTION_STOP))
                stateView.text = "Deteniendo…"
            }
        }
        val hint = TextView(this).apply {
            text = "PS4 y Moto G51 deben estar conectados a la misma red Wi-Fi.\n\nEn el navegador de la PS4 abre la dirección indicada arriba.\n\nLa transferencia FTP desde el PC no cambia."
            textSize = 14f
            setPadding(0, 28, 0, 0)
        }
        root.addView(title)
        root.addView(stateView)
        root.addView(addressView)
        root.addView(startButton, buttonParams())
        root.addView(stopButton, buttonParams())
        root.addView(hint)
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        registerReceiver(statusReceiver, IntentFilter(HostService.ACTION_STATUS))
        addressView.text = hostUrl()
    }

    override fun onStop() {
        unregisterReceiver(statusReceiver)
        super.onStop()
    }

    private fun buttonParams() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { setMargins(0, 8, 0, 8) }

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
