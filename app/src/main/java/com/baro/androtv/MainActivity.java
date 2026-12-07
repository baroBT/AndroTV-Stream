package com.baro.androtv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.text.format.Formatter;
import android.widget.*;

public class MainActivity extends Activity {
    private static final int REQUEST_CODE = 100;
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
        setContentView(splashText);

        new Handler().postDelayed(() -> {
            // 2. Ana Menüyü Yükle
            setContentView(R.layout.activity_main);
            initUI();
        }, 3000); // 3 Saniye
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

        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        String ip = Formatter.formatIpAddress(wm.getConnectionInfo().getIpAddress());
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
            serviceIntent.putExtra("resIndex", findViewById(R.id.spinnerResolution) != null ? ((Spinner)findViewById(R.id.spinnerResolution)).getSelectedItemPosition() : 2);
            
            startForegroundService(serviceIntent);
        }
    }
}
