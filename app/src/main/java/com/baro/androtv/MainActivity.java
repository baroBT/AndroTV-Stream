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
import android.view.View;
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
    private ActivityResultLauncher<Intent> projectionLauncher;
    private Button btnStart;
    private TextView tvStatus, tvIpAddress;
    private boolean isStreaming = false;
    
    // Ayarlar
    private int fps = 15, quality = 50;
    private boolean isGlobalMode = false;
    private boolean isSystemAudioOn = true;
    private boolean isMicOn = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // 1. Baro-BT Studios Giriş Ekranı
        TextView splashText = new TextView(this);
        splashText.setText("Baro-BT Studios Pro");
        splashText.setTextColor(0xFFBB86FC);
        splashText.setTextSize(32);
        splashText.setGravity(android.view.Gravity.CENTER);
        splashText.setBackgroundColor(0xFF121212);
        setContentView(splashText);

        // 2. İzinler
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(new String[]{
                Manifest.permission.POST_NOTIFICATIONS, 
                Manifest.permission.RECORD_AUDIO
            }, 101);
        } else {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 101);
        }

        // 3. Ekran Kaydı Başlatıcı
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

        // 4. 3 Saniye Sonra Ana Menüye Geç
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            setContentView(R.layout.activity_main);
            initUI();
        }, 3000);
    }

    private void initUI() {
        tvIpAddress = findViewById(R.id.tvIpAddress);
        tvStatus = findViewById(R.id.tvStatus);
        btnStart = findViewById(R.id.btnStart);
        Spinner spinnerResolution = findViewById(R.id.spinnerResolution);
        TextView tvFpsLabel = findViewById(R.id.tvFpsLabel);
        TextView tvQualityLabel = findViewById(R.id.tvQualityLabel);
        SeekBar seekBarFps = findViewById(R.id.seekBarFps);
        SeekBar seekBarQuality = findViewById(R.id.seekBarQuality);
        RadioGroup radioGroupMode = findViewById(R.id.radioGroupMode);
        LinearLayout layoutGlobalSettings = findViewById(R.id.layoutGlobalSettings);
        Switch switchSystemAudio = findViewById(R.id.switchSystemAudio);
        Switch switchMic = findViewById(R.id.switchMic);

        // Çözünürlük Seçenekleri
        String[] resolutions = {"Orijinal (Ağır)", "1080p", "720p (Önerilen)", "480p (Hızlı)"};
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, resolutions);
        spinnerResolution.setAdapter(adapter);
        spinnerResolution.setSelection(2);

        // IP Adresi
        String ip = getLocalIpAddress();
        tvIpAddress.setText("Yerel Modda TV'de Açın:\nhttp://" + ip + ":8080");

        projectionManager = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);

        // Mod Seçimi (Yerel / Global)
        radioGroupMode.setOnCheckedChangeListener((group, checkedId) -> {
            isGlobalMode = (checkedId == R.id.radioGlobal);
            if (isGlobalMode) {
                layoutGlobalSettings.setVisibility(View.VISIBLE);
                tvIpAddress.setText("Global Mod: Oda kurulacak");
            } else {
                layoutGlobalSettings.setVisibility(View.GONE);
                tvIpAddress.setText("Yerel Modda TV'de Açın:\nhttp://" + ip + ":8080");
            }
        });

        // Ses Seçimleri
        switchSystemAudio.setChecked(isSystemAudioOn);
        switchSystemAudio.setOnCheckedChangeListener((buttonView, isChecked) -> isSystemAudioOn = isChecked);

        switchMic.setChecked(isMicOn);
        switchMic.setOnCheckedChangeListener((buttonView, isChecked) -> isMicOn = isChecked);

        // FPS Ayarı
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

        // Kalite Ayarı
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

        // Başlat / Durdur Butonu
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
        serviceIntent.putExtra("isGlobalMode", isGlobalMode);
        serviceIntent.putExtra("systemAudio", isSystemAudioOn);
        serviceIntent.putExtra("micAudio", isMicOn);
        
        Spinner spinnerResolution = findViewById(R.id.spinnerResolution);
        serviceIntent.putExtra("resIndex", spinnerResolution.getSelectedItemPosition());

        // Eğer Global Mod seçiliyse Oda bilgilerini gönder
        if (isGlobalMode) {
            EditText editRoomName = findViewById(R.id.editRoomName);
            EditText editRoomPassword = findViewById(R.id.editRoomPassword);
            EditText editNickname = findViewById(R.id.editNickname);
            
            serviceIntent.putExtra("roomName", editRoomName.getText().toString());
            serviceIntent.putExtra("roomPassword", editRoomPassword.getText().toString());
            serviceIntent.putExtra("nickname", editNickname.getText().toString());
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void stopCastService() {
        isStreaming = false;
        tvStatus.setText("Durum: Bekleniyor");
        tvStatus.setTextColor(0xFFFF5252);
        btnStart.setText("ODAYI KUR VE YAYINI BAŞLAT");
        btnStart.setBackgroundColor(0xFFBB86FC);

        stopService(new Intent(this, CastService.class));
    }

    private String getLocalIpAddress() {
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface intf : interfaces) {
                if (!intf.isUp() || intf.isLoopback()) continue;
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