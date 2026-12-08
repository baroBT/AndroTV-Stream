package com.baro.androtv;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.widget.*;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQUEST_CODE = 100;
    private static final int PERMISSION_CODE = 101;
    private MediaProjectionManager projectionManager;
    private int fps = 15, quality = 50;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // 1. Baro-BT Studios Giriş Ekranı
        TextView splashText = new TextView(this);
        splashText.setText("Baro-BT Studios");
        splashText.setTextColor(0xFFBB86FC);
        splashText.setTextSize(32);
        splashText.setGravity(android.view.Gravity.CENTER);
        splashText.setBackgroundColor(0xFF121212);
        setContentView(splashText);

        // 2. Bildirim İzni İste (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_CODE);
            }
        }

        new Handler().postDelayed(() -> {
            setContentView(R.layout.activity_main);
            initUI();
        }, 3000);
    }

    private void initUI() {
        TextView tvIpAddress = findViewById(R.id.tvIpAddress);
        TextView tvStatus = findViewById(R.id.tvStatus);
        Button btnStart = findViewById(R.id.btnStart);
        Spinner spinnerResolution = findViewById(R.id.spinnerResolution);
        TextView tvFpsLabel = findViewById(R.id.tvFpsLabel);
        TextView tvQualityLabel = findViewById(R.id.tvQualityLabel);
        SeekBar seekBarFps = findViewById(R.id.seekBarFps);
        SeekBar seekBarQuality = findViewById(R.id.seekBarQuality);

        String[] resolutions = {"Orijinal (Ağır)", "1080p", "720p (Önerilen)", "480p (Hızlı)"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, resolutions);
        spinnerResolution.setAdapter(adapter);
        spinnerResolution.setSelection(2);

        // IP Adresini Bul (Hotspot Dahil)
        String ip = getLocalIpAddress();
        tvIpAddress.setText("TV Tarayıcısında Açın:\nhttp://" + ip + ":8080");

        projectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        seekBarFps.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                fps = Math.max(progress, 1);
                tvFpsLabel.setText("Kare Hızı: " + fps + " FPS");
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekBarQuality.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                quality = Math.max(progress, 10);
                tvQualityLabel.setText("Görüntü Kalitesi: %" + quality);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        btnStart.setOnClickListener(v -> {
            Intent intent = projectionManager.createScreenCaptureIntent();
            startActivityForResult(intent, REQUEST_CODE);
        });
    }

    // Hotspot veya Wi-Fi IP'sini bulma fonksiyonu
    private String getLocalIpAddress() {
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface intf : interfaces) {
                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (!addr.isLoopbackAddress() && addr instanceof java.net.Inet4Address) {
                        String sAddr = addr.getHostAddress();
                        if (sAddr != null && !sAddr.contains(":")) {
                            return sAddr;
                        }
                    }
                }
            }
        } catch (Exception ex) { }
        return "127.0.0.1"; 
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CODE && resultCode == RESULT_OK) {
            TextView tvStatus = findViewById(R.id.tvStatus);
            tvStatus.setText("Durum: Yayın Aktif!");
            tvStatus.setTextColor(0xFF00FF00);
            
            Button btnStart = findViewById(R.id.btnStart);
            btnStart.setEnabled(false);
            btnStart.setText("Yayın Devam Ediyor...");
            
            Intent serviceIntent = new Intent(this, CastService.class);
            serviceIntent.putExtra("resultCode", resultCode);
            serviceIntent.putExtra("data", data);
            serviceIntent.putExtra("fps", fps);
            serviceIntent.putExtra("quality", quality);
            
            Spinner spinnerResolution = findViewById(R.id.spinnerResolution);
            serviceIntent.putExtra("resIndex", spinnerResolution.getSelectedItemPosition());
            
try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        startForegroundService(serviceIntent);
    } else {
        startService(serviceIntent);
    }
} catch (Exception e) {
    tvStatus.setText("Hata: " + e.getMessage());
    tvStatus.setTextColor(0xFFFF0000);
}
        }
    }
}