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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public class CastService extends Service {
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private MjpegServer localServer;
    private ExecutorService encoderExecutor = Executors.newSingleThreadExecutor();
    private HandlerThread imageThread;
    private Handler imageHandler;
    
    private PeerConnectionFactory peerConnectionFactory;
    private AudioRecord audioRecord;
    private OkHttpClient webSocketClient;
    private WebSocket webSocket;
    private boolean isGlobalMode = false;
    private boolean isAudioEnabled = true;
    
    private int fps = 15;
    private int quality = 50;
    private int width, height, density;
    private long lastFrameTime = 0;

    // SENİN RENDER SUNUCU ADRESİN BURADA
    private static final String SIGNAL_SERVER_URL = "wss://androtv-signal-server.onrender.com";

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
            isAudioEnabled = intent.getBooleanExtra("audioEnabled", true);
            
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
                initWebRTC();
            } else {
                initLocalMode();
            }

            return START_STICKY;

        } catch (Exception e) {
            Toast.makeText(this, "SERVIS HATASI: " + e.getMessage(), Toast.LENGTH_LONG).show();
            e.printStackTrace();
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
        
        setupVirtualDisplay();
    }

    private void initWebRTC() {
        try {
            PeerConnectionFactory.InitializationOptions options = 
                PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions();
            PeerConnectionFactory.initialize(options);

            peerConnectionFactory = PeerConnectionFactory.builder()
                    .setOptions(new PeerConnectionFactory.Options())
                    .createPeerConnectionFactory();

            // WebSocket Bağlantısını Başlat
            webSocketClient = new OkHttpClient();
            Request request = new Request.Builder().url(SIGNAL_SERVER_URL).build();

            webSocket = webSocketClient.newWebSocket(request, new WebSocketListener() {
                @Override
                public void onOpen(WebSocket webSocket, okhttp3.Response response) {
                    // Odaya katıl
                    String joinMessage = "{\"type\": \"join\", \"room\": \"Baro-BT-Odasi\"}";
                    webSocket.send(joinMessage);
                }

                @Override
                public void onMessage(WebSocket webSocket, String text) {
                    // Gelen sinyalleri işle (Offer, Answer, ICE)
                }

                @Override
                public void onFailure(WebSocket webSocket, Throwable t, okhttp3.Response response) {
                    t.printStackTrace();
                }
            });

            setupVirtualDisplay(); // Görüntüyü yakalamaya başla (WebRTC için)

        } catch (Exception e) {
            e.printStackTrace();
        }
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

                audioRecord.startRecording();
            } catch (Exception e) {
                e.printStackTrace();
            }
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

                if (!isGlobalMode) { // Yerel Mod
                    long currentTime = System.currentTimeMillis();
                    if (currentTime - lastFrameTime < (1000 / fps)) {
                        image.close();
                        return;
                    }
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
        
        if (webSocket != null) {
            webSocket.close(1000, "Service destroyed");
        }
        
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}