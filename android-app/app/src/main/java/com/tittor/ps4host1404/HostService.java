package com.tittor.ps4host1404;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.content.pm.ServiceInfo;

import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import com.chaquo.python.PyObject;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HostService extends Service {
    public static final String ACTION_START = "com.tittor.ps4host1404.START";
    public static final String ACTION_STOP = "com.tittor.ps4host1404.STOP";
    public static final String ACTION_STATE = "com.tittor.ps4host1404.STATE";
    public static final String EXTRA_STATE = "state";

    private static final int NOTIFICATION_ID = 1404;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Object lifecycleLock = new Object();
    private volatile boolean running = false;
    private volatile boolean stopRequested = false;
    private WifiManager.WifiLock wifiLock;
    private File repoDir;
    private File logFile;

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        repoDir = new File(getFilesDir(), "hen1404");
        logFile = new File(getFilesDir(), "host.log");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopHost();
            return START_NOT_STICKY;
        }

        stopRequested = false;
        startForegroundCompat();
        if (!running) {
            sendState("PREPARANDO ARCHIVOS...");
            executor.execute(this::startHost);
        }
        return START_STICKY;
    }

    private void startForegroundCompat() {
        Notification notification = new Notification.Builder(this, "host1404")
                .setContentTitle("PS4 HOST 1404")
                .setContentText("Servidor local · puerto 1992")
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void startHost() {
        try {
            extractRepository();
            if (stopRequested) return;

            WifiManager manager = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (manager != null) {
                wifiLock = manager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "PS4Host1404:WifiLock");
                wifiLock.acquire();
            }

            synchronized (lifecycleLock) {
                if (stopRequested) return;
                if (!Python.isStarted()) Python.start(new AndroidPlatform(this));
                PyObject runner = Python.getInstance().getModule("host_runner");
                runner.callAttr("start", repoDir.getAbsolutePath(), logFile.getAbsolutePath(), 1992);
                running = true;
            }

            sendState("SERVIDOR ACTIVO · PUERTO 1992");
            appendLog("Aplicación Android: servidor escuchando en 0.0.0.0:1992");
        } catch (Throwable error) {
            appendLog("ERROR AL INICIAR: " + error);
            sendState("ERROR AL INICIAR");
            releaseWifiLock();
            stopForeground(true);
            stopSelf();
        }
    }

    private void stopHost() {
        stopRequested = true;
        new Thread(() -> {
            synchronized (lifecycleLock) {
                try {
                    if (Python.isStarted()) {
                        Python.getInstance().getModule("host_runner").callAttr("stop");
                    }
                } catch (Throwable error) {
                    appendLog("ERROR AL DETENER: " + error);
                }
                running = false;
            }
            releaseWifiLock();
            sendState("SERVIDOR DETENIDO");
            stopForeground(true);
            stopSelf();
        }, "PS4Host1404-Stop").start();
    }

    private void extractRepository() throws IOException {
        File marker = new File(repoDir, ".app-version");
        String expected = String.valueOf(BuildConfig.VERSION_CODE);
        if (marker.exists() && new File(repoDir, "serve_1404.py").exists() &&
                new File(repoDir, "index.html").exists()) {
            String installed = new String(java.nio.file.Files.readAllBytes(marker.toPath()), "UTF-8").trim();
            if (expected.equals(installed)) return;
        }

        deleteTree(repoDir);
        if (!repoDir.mkdirs() && !repoDir.isDirectory()) {
            throw new IOException("No se pudo crear el directorio interno del repositorio");
        }
        copyAssetTree("hen1404", repoDir);
        if (!new File(repoDir, "serve_1404.py").isFile() ||
                !new File(repoDir, "index.html").isFile() ||
                !new File(repoDir, "chain_afunix.js").isFile()) {
            throw new IOException("El repositorio integrado está incompleto");
        }
        try (FileWriter writer = new FileWriter(marker, false)) {
            writer.write(expected);
        }
    }

    private void copyAssetTree(String assetPath, File output) throws IOException {
        String[] children = getAssets().list(assetPath);
        if (children == null || children.length == 0) {
            try (InputStream input = getAssets().open(assetPath);
                 OutputStream stream = new FileOutputStream(output)) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) != -1) stream.write(buffer, 0, count);
            }
            return;
        }

        if (!output.exists() && !output.mkdirs()) {
            throw new IOException("No se pudo crear " + output.getAbsolutePath());
        }
        for (String child : children) {
            copyAssetTree(assetPath + "/" + child, new File(output, child));
        }
    }

    private void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        file.delete();
    }

    private void releaseWifiLock() {
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        wifiLock = null;
    }

    private void appendLog(String line) {
        try (FileWriter writer = new FileWriter(logFile, true)) {
            writer.write(line + "\n");
        } catch (Exception ignored) {}
    }

    private void sendState(String state) {
        Intent intent = new Intent(ACTION_STATE);
        intent.setPackage(getPackageName());
        intent.putExtra(EXTRA_STATE, state);
        sendBroadcast(intent);
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                    "host1404", "PS4 HOST 1404", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .createNotificationChannel(channel);
        }
    }

    public interface LogCallback { void onLog(String value); }

    private static final ExecutorService LOG_EXECUTOR = Executors.newSingleThreadExecutor();

    public static void readLogAsync(Context context, LogCallback callback) {
        LOG_EXECUTOR.execute(() -> {
            File file = new File(context.getFilesDir(), "host.log");
            String value = "";
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                long length = input.length();
                input.seek(Math.max(0, length - 9000));
                byte[] bytes = new byte[(int) Math.min(9000, length)];
                input.readFully(bytes);
                value = new String(bytes, "UTF-8");
            } catch (Exception ignored) {}
            String result = value;
            new Handler(Looper.getMainLooper()).post(() ->
                    callback.onLog(result.isEmpty() ? "Preparado. Pulsa INICIAR HOST." : result));
        });
    }

    @Override public void onDestroy() {
        stopRequested = true;
        synchronized (lifecycleLock) {
            try {
                if (Python.isStarted()) Python.getInstance().getModule("host_runner").callAttr("stop");
            } catch (Throwable ignored) {}
            running = false;
        }
        releaseWifiLock();
        executor.shutdownNow();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
