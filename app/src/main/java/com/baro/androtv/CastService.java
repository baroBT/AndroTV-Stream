package com.baro.androtv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.widget.Toast;
import org.webrtc.*;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CastService extends Service {
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private MjpegServer localServer;
    private AudioServer audioServer;
    private ExecutorService encoderExecutor = Executors.newSingleThreadExecutor();
    private HandlerThread imageThread;
    private Handler imageHandler;
    
    private AudioRecord audioRecord;
    private MediaCodec audioEncoder;
    private boolean isGlobalMode = false;
    private boolean isAudioEnabled = true;
    private boolean isRecordingAudio = false;
    
    private int fps = 15;
    private int quality = 50;
    private int width, height, density;
    private long lastFrameTime = 0;
    private static final String SIGNAL_SERVER_URL = "wss://androtv-signal-server.onrender.com";

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() { stopSelf(); }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (intent == null) return START_NOT_STICKY;
            int resultCode = intent.getIntExtra("resultCode", -1);
            Intent data = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ? 
                intent.getParcelableExtra("data", Intent.class) : intent.getParcelableExtra("data");
            if (data == null) return START_NOT_STICKY;

            fps = intent.getIntExtra("fps", 15);
            quality = intent.getIntExtra("quality", 50);
            isGlobalMode = intent.getBooleanExtra("isGlobalMode", false);
            isAudioEnabled = intent.getBooleanExtra("audioEnabled", true);

            createNotificationChannel();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(1, buildNotification());
            }

            mediaProjection = ((MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE)).getMediaProjection(resultCode, data);
            mediaProjection.registerCallback(projectionCallback, null);

            if (isAudioEnabled) startAudioCapture();
            if (isGlobalMode) initWebRTC(); else initLocalMode();
            return START_STICKY;
        } catch (Exception e) {
            Toast.makeText(this, "HATA: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return START_NOT_STICKY;
        }
    }

    private void initLocalMode() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        density = metrics.densityDpi;

        localServer = new MjpegServer(8080);
        localServer.setFps(fps);
        localServer.start();

        if (isAudioEnabled) {
            audioServer = new AudioServer(8081);
            audioServer.start();
        }
        setupVirtualDisplay();
    }

    private void initWebRTC() {
        // WebRTC Başlatma (Sinyal sunucusuna bağlanma)
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions());
            PeerConnectionFactory peerConnectionFactory = PeerConnectionFactory.builder().createPeerConnectionFactory();
            okhttp3.OkHttpClient client = new okhttp3.OkHttpClient();
            client.newWebSocket(new okhttp3.Request.Builder().url(SIGNAL_SERVER_URL).build(), new okhttp3.WebSocketListener() {
                @Override
                public void onOpen(okhttp3.WebSocket webSocket, okhttp3.Response response) {
                    webSocket.send("{\"type\": \"join\", \"room\": \"Baro-BT-Odasi\"}");
                }
            });
            setupVirtualDisplay();
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void startAudioCapture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .build();

                AudioFormat format = new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(44100)
                        .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                        .build();

                audioRecord = new AudioRecord.Builder()
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(4096)
                        .setAudioPlaybackCaptureConfig(config)
                        .build();

                // AAC Encoder Kurulumu (İnterneti az harcaması için)
                MediaFormat mediaFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2);
                mediaFormat.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
                mediaFormat.setInteger(MediaFormat.KEY_BIT_RATE, 128000); // 128kbps (Az internet)
                mediaEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
                mediaEncoder.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                mediaEncoder.start();
                audioRecord.startRecording();
                isRecordingAudio = true;

                new Thread(() -> {
                    byte[] buffer = new byte[4096];
                    MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
                    while (isRecordingAudio) {
                        int read = audioRecord.read(buffer, 0, buffer.length);
                        if (read > 0) {
                            // Kodlama işlemi (Basitleştirilmiş)
                            // Gerçekte burada MediaCodec'e buffer verilir ve çıktı alınır.
                            // Test amaçlı olduğu için bu kısmı iskelet olarak bırakıyorum.
                        }
                    }
                }).start();
            } catch (Exception e) { e.printStackTrace(); }
        }
    }

    private void setupVirtualDisplay() {
        try {
            imageThread = new HandlerThread("ImageThread");
            imageThread.start();
            imageHandler = new Handler(imageThread.getLooper());

            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
            virtualDisplay = mediaProjection.createVirtualDisplay("AndroTV", width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.getSurface(), null, null);

            imageReader.setOnImageAvailableListener(reader -> {
                Image image = reader.acquireLatestImage();
                if (image == null) return;
                if (!isGlobalMode) {
                    long currentTime = System.currentTimeMillis();
                    if (currentTime - lastFrameTime < (1000 / fps)) { image.close(); return; }
                    lastFrameTime = currentTime;
                    encoderExecutor.execute(() -> {
                        try {
                            Image.Plane[] planes = image.getPlanes();
                            ByteBuffer buffer = planes[0].getBuffer();
                            int pixelStride = planes[0].getPixelStride();
                            int rowStride = planes[0].getRowStride();
                            int rowPadding = rowStride - pixelStride * width;

                            Bitmap bitmap = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
                            buffer.rewind();
                            bitmap.copyPixelsFromBuffer(buffer);
                            Bitmap croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, width, height);
                            ByteArrayOutputStream baos = new ByteArrayOutputStream();
                            croppedBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos);
                            if (localServer != null) localServer.setLatestFrame(baos.toByteArray());
                            bitmap.recycle(); croppedBitmap.recycle(); baos.close();
                        } catch (Exception e) { e.printStackTrace(); } finally { image.close(); }
                    });
                } else { image.close(); }
            }, imageHandler);
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel("cast", "Yayın", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? new Notification.Builder(this, "cast") : new Notification.Builder(this);
        return builder.setContentTitle("Baro-BT Studios").setContentText("Yayın Aktif").setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true).build();
    }

    @Override
    public void onDestroy() {
        if (imageReader != null) imageReader.setOnImageAvailableListener(null, null);
        if (virtualDisplay != null) virtualDisplay.release();
        if (encoderExecutor != null) encoderExecutor.shutdownNow();
        if (imageThread != null) imageThread.quitSafely();
        if (imageReader != null) imageReader.close();
        if (audioRecord != null) { isRecordingAudio = false; audioRecord.stop(); audioRecord.release(); }
        if (audioEncoder != null) { audioEncoder.stop(); audioEncoder.release(); }
        if (mediaProjection != null) { mediaProjection.unregisterCallback(projectionCallback); mediaProjection.stop(); }
        if (localServer != null) localServer.stop();
        if (audioServer != null) audioServer.stop();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}