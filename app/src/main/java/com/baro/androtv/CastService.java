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
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CastService extends Service {
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private MjpegServer localServer; // Yerel Mod için
    
    // WebRTC Değişkenleri
    private PeerConnectionFactory peerConnectionFactory;
    private AudioRecord audioRecord;
    private boolean isGlobalMode = false;

    private ExecutorService encoderExecutor = Executors.newSingleThreadExecutor();
    private HandlerThread imageThread;
    private Handler imageHandler;
    
    private int fps = 15;
    private int quality = 50;
    private int width, height, density;

    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            stopSelf();
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (intent == null) return START_NOT_STICKY;

            int resultCode = intent.getIntExtra("resultCode", -1);
            Intent data = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                data = intent.getParcelableExtra("data", Intent.class);
            } else {
                data = intent.getParcelableExtra("data");
            }
            
            if (data == null) return START_NOT_STICKY;

            fps = intent.getIntExtra("fps", 15);
            quality = intent.getIntExtra("quality", 50);
            isGlobalMode = intent.getBooleanExtra("isGlobalMode", false);
            boolean isAudioEnabled = intent.getBooleanExtra("audioEnabled", true);
            
            createNotificationChannel();
            Notification notification = buildNotification();
            
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(1, notification);
            }

            MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mediaProjection = manager.getMediaProjection(resultCode, data);
            mediaProjection.registerCallback(projectionCallback, null);

            // Ses yakalama başlat
            if (isAudioEnabled) {
                startAudioCapture();
            }

            if (isGlobalMode) {
                // WebRTC Başlatma Mantığı (Sinyal sunucusuna bağlanma iskeleti)
                initWebRTC();
            } else {
                // Yerel MJPEG Modu
                initLocalMode();
            }

            return START_STICKY;

        } catch (Exception e) {
            Toast.makeText(this, "SERVIS HATASI: " + e.getMessage(), Toast.LENGTH_LONG).show();
            e.printStackTrace();
            return START_NOT_STICKY;
        }
    }

    // --- YEREL MOD (MJPEG) ---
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
        
        setupVirtualDisplay();
    }

    // --- GLOBAL MOD (WebRTC) ---
    private void initWebRTC() {
        // WebRTC PeerConnectionFactory Başlatma
        PeerConnectionFactory.InitializationOptions options = 
            PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions();
        PeerConnectionFactory.initialize(options);

        peerConnectionFactory = PeerConnectionFactory.builder()
                .setOptions(new PeerConnectionFactory.Options())
                .createPeerConnectionFactory();

        // WebRTC ekran görüntüsü ve sesini gönderme mantığı
        // NOT: Gerçek bir bağlantı için Sinyal Sunucusu (WebSocket) kodu gerekir.
    }

    // --- SES YAKALAMA (AudioPlaybackCapture) ---
    private void startAudioCapture() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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

            audioRecord.startRecording();
            // Ses verisi buradan okunup (read) WebRTC veya başka bir yere gönderilir.
        }
    }

    private void setupVirtualDisplay() {
        try {
            imageThread = new HandlerThread("ImageThread");
            imageThread.start();
            imageHandler = new Handler(imageThread.getLooper());

            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
            virtualDisplay = mediaProjection.createVirtualDisplay("AndroTV",
                    width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(), null, null);

            imageReader.setOnImageAvailableListener(reader -> {
                Image image = reader.acquireLatestImage();
                if (image == null) return;

                if (!isGlobalMode) { // Sadece Yerel Modda JPEG'e çevirip sunucuya at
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
                            byte[] jpegBytes = baos.toByteArray();

                            if (localServer != null) localServer.setLatestFrame(jpegBytes);
                            
                            bitmap.recycle();
                            croppedBitmap.recycle();
                            baos.close();
                        } catch (Exception e) {
                            e.printStackTrace();
                        } finally {
                            image.close();
                        }
                    });
                } else {
                    // Global Modda resim WebRTC'ye gönderilir
                    image.close();
                }
            }, imageHandler);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel("cast", "Yayın Servisi", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, "cast");
        } else {
            builder = new Notification.Builder(this);
        }
        return builder.setContentTitle("Baro-BT Studios Pro")
                .setContentText("Ekranınız yayınlanıyor...")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        if (imageReader != null) imageReader.setOnImageAvailableListener(null, null);
        if (virtualDisplay != null) virtualDisplay.release();
        if (encoderExecutor != null) encoderExecutor.shutdownNow();
        if (imageThread != null) imageThread.quitSafely();
        if (imageReader != null) imageReader.close();
        
        if (audioRecord != null) {
            audioRecord.stop();
            audioRecord.release();
        }
        
        if (mediaProjection != null) {
            mediaProjection.unregisterCallback(projectionCallback);
            mediaProjection.stop();
        }
        
        if (localServer != null) localServer.stop();
        
        if (peerConnectionFactory != null) {
            peerConnectionFactory.dispose();
        }
        
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}