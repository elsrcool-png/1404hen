package com.tittor.ps4host1404;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.Collections;

public class MainActivity extends Activity {
    private TextView status, address, logView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String value = intent.getStringExtra(HostService.EXTRA_STATE);
            if (value != null) status.setText(value);
        }
    };

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            address.setText("URL PARA PS4\nhttp://" + getLanIp() + ":1992/index.html");
            HostService.readLogAsync(MainActivity.this, value -> logView.setText(value));
            handler.postDelayed(this, 1500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 41);
        }
        buildUi();
        IntentFilter filter = new IntentFilter(HostService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, filter);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(26, 28, 26, 22);
        root.setBackgroundColor(Color.rgb(12, 17, 24));

        TextView title = new TextView(this);
        title.setText("PS4 HOST 1404");
        title.setTextColor(Color.WHITE);
        title.setTextSize(25);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title, match(62));

        status = new TextView(this);
        status.setText("SERVIDOR DETENIDO");
        status.setTextColor(Color.rgb(255, 190, 90));
        status.setTextSize(15);
        status.setGravity(Gravity.CENTER);
        root.addView(status, match(44));

        address = new TextView(this);
        address.setText("URL PARA PS4\nConéctate a la misma red Wi-Fi");
        address.setTextColor(Color.rgb(101, 230, 179));
        address.setTextSize(17);
        address.setGravity(Gravity.CENTER);
        root.addView(address, match(88));

        Button start = new Button(this);
        start.setText("INICIAR HOST");
        start.setOnClickListener(v -> {
            Intent intent = new Intent(this, HostService.class).setAction(HostService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
            status.setText("INICIANDO SERVIDOR...");
        });
        root.addView(start, match(60));

        Button stop = new Button(this);
        stop.setText("DETENER HOST");
        stop.setOnClickListener(v -> {
            Intent intent = new Intent(this, HostService.class).setAction(HostService.ACTION_STOP);
            startService(intent);
            status.setText("DETENIENDO SERVIDOR...");
        });
        root.addView(stop, match(60));

        TextView hint = new TextView(this);
        hint.setText("Teléfono y PS4 deben estar en la misma red local.");
        hint.setTextColor(Color.LTGRAY);
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint, match(44));

        TextView logTitle = new TextView(this);
        logTitle.setText("CONSOLA DEL SERVIDOR");
        logTitle.setTextColor(Color.WHITE);
        logTitle.setTypeface(null, Typeface.BOLD);
        root.addView(logTitle, match(34));

        logView = new TextView(this);
        logView.setText("Preparado. Pulsa INICIAR HOST.");
        logView.setTextColor(Color.rgb(180, 195, 205));
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setMovementMethod(new ScrollingMovementMethod());
        logView.setBackgroundColor(Color.rgb(20, 28, 37));
        logView.setPadding(12, 12, 12, 12);
        LinearLayout.LayoutParams logParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        logParams.topMargin = 8;
        root.addView(logView, logParams);
        setContentView(root);
    }

    private LinearLayout.LayoutParams match(int height) {
        return new LinearLayout.LayoutParams(-1, height);
    }

    private String getLanIp() {
        try {
            ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = manager.getActiveNetwork();
            if (active == null) return "IP_NO_DISPONIBLE";
            LinkProperties props = manager.getLinkProperties(active);
            if (props == null) return "IP_NO_DISPONIBLE";
            for (android.net.LinkAddress link : props.getLinkAddresses()) {
                InetAddress address = link.getAddress();
                if (address instanceof Inet4Address && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
                    return address.getHostAddress();
                }
            }
        } catch (Exception ignored) {}
        return "IP_NO_DISPONIBLE";
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(stateReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
