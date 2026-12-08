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
import android.os.Looper;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private MediaProjectionManager projectionManager;
    private int fps = 15, quality = 50;
    private ActivityResultLauncher<Intent> projectionLauncher;
    private Button btnStart;
    private TextView tvStatus;
    private boolean isStreaming = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        TextView splashText = new TextView(this);
        splashText.setText("Baro-BT Studios");
        splashText.setTextColor(0xFFBB86FC);
        splashText.setTextSize(32);
        splashText.setGravity(android.view.Gravity.CENTER);
        splashText.setBackgroundColor(0xFF121212);
        setContentView(splashText);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }

        projectionLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                        startCastService(result.getResultCode(), result.getData());
                    } else {
                        tvStatus.setText("Durum: İzin Verilmedi");
                        tvStatus.setTextColor(0xFFFF0000);
                    }
                }
        );

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            setContentView(R.layout.activity_main);
            initUI();
        }, 3000);
    }

    private void initUI() {
        TextView tvIpAddress = findViewById(R.id.tvIpAddress);
        tvStatus = findViewById(R.id.tvStatus);
        btnStart = findViewById(R.id.btnStart);
        Spinner spinnerResolution = findViewById(R.id.spinnerResolution);
        TextView tvFpsLabel = findViewById(R.id.tvFpsLabel);
        TextView tvQualityLabel = findViewById(R.id.tvQualityLabel);
        SeekBar seekBarFps = findViewById(R.id.seekBarFps);
        SeekBar seekBarQuality = findViewById(R.id.seekBarQuality);

        String[] resolutions = {"Orijinal (Ağır)", "1080p", "720p (Önerilen)", "480p (Hızlı)"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, resolutions);
        spinnerResolution.setAdapter(adapter);
        spinnerResolution.setSelection(2);

        String ip = getLocalIpAddress();
        tvIpAddress.setText("TV Tarayıcısında Açın:\nhttp://" + ip + ":8080");

        projectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        seekBarFps.setProgress(fps);
        tvFpsLabel.setText("Kare Hızı: " + fps + " FPS");
        seekBarFps.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                fps = Math.max(progress, 1);
                tvFpsLabel.setText("Kare Hızı: " + fps + " FPS");
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekBarQuality.setProgress(quality);
        tvQualityLabel.setText("Görüntü Kalitesi: %" + quality);
        seekBarQuality.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                quality = Math.max(progress, 10);
                tvQualityLabel.setText("Görüntü Kalitesi: %" + quality);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        btnStart.setOnClickListener(v -> {
            if (isStreaming) {
                stopCastService();
            } else {
                Intent intent = projectionManager.createScreenCaptureIntent();
                projectionLauncher.launch(intent);
            }
        });
    }

    private void startCastService(int resultCode, Intent data) {
        isStreaming = true;
        tvStatus.setText("Durum: Yayın Aktif!");
        tvStatus.setTextColor(0xFF00FF00);
        btnStart.setText("YAYINI DURDUR");
        btnStart.setBackgroundColor(0xFFFF5252);

        Intent serviceIntent = new Intent(this, CastService.class);
        serviceIntent.putExtra("resultCode", resultCode);
        serviceIntent.putExtra("data", data);
        serviceIntent.putExtra("fps", fps);
        serviceIntent.putExtra("quality", quality);
        
        Spinner spinnerResolution = findViewById(R.id.spinnerResolution);
        serviceIntent.putExtra("resIndex", spinnerResolution.getSelectedItemPosition());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void stopCastService() {
        isStreaming = false;
        tvStatus.setText("Durum: Yayın Durduruldu");
        tvStatus.setTextColor(0xFFFFFFFF);
        btnStart.setText("YAYINI BAŞLAT");
        btnStart.setBackgroundColor(0xFF6200EE);

        Intent serviceIntent = new Intent(this, CastService.class);
        stopService(serviceIntent);
    }

    private String getLocalIpAddress() {
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface intf : interfaces) {
                String name = intf.getName().toLowerCase();
                if (!intf.isUp() || intf.isLoopback() || intf.isVirtual()) continue;
                if (!name.contains("wlan") && !name.contains("ap") && !name.contains("p2p") && !name.contains("eth")) continue;

                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
            for (NetworkInterface intf : interfaces) {
                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ex) { ex.printStackTrace(); }
        return "127.0.0.1";
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (isStreaming) {
            stopService(new Intent(this, CastService.class));
        }
    }
}