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
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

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
    private PeerConnectionFactory peerConnectionFactory;
    private OkHttpClient webSocketClient;
    private WebSocket webSocket;
    
    private boolean isGlobalMode = false;
    private boolean isSystemAudioOn = true;
    private boolean isMicOn = false;
    private boolean isRecordingAudio = false;
    
    private int fps = 15;
    private int quality = 50;
    private int width, height, density;
    private long lastFrameTime = 0;
    
    // RENDER SUNUCU ADRESİN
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
            isSystemAudioOn = intent.getBooleanExtra("systemAudio", true);
            isMicOn = intent.getBooleanExtra("micAudio", false);
            int resIndex = intent.getIntExtra("resIndex", 2);

            createNotificationChannel();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            } else {
                startForeground(1, buildNotification());
            }

            MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            mediaProjection = manager.getMediaProjection(resultCode, data);
            mediaProjection.registerCallback(projectionCallback, null);

            // Ekran Boyutlarını Al
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            DisplayMetrics metrics = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(metrics);
            width = metrics.widthPixels;
            height = metrics.heightPixels;
            density = metrics.densityDpi;

            // Çözünürlük Ayarı
            if (resIndex == 1) { width = 1920; height = 1080; }
            else if (resIndex == 2) { width = 1280; height = 720; }
            else if (resIndex == 3) { width = 854; height = 480; }

            // Ses Ayarları
            if (isSystemAudioOn) startAudioCapture(true);
            if (isMicOn) startAudioCapture(false);

            // Yayın Modu
            if (isGlobalMode) {
                initWebRTC();
            } else {
                initLocalMode();
            }

            return START_STICKY;

        } catch (Exception e) {
            Toast.makeText(this, "HATA: " + e.getMessage(), Toast.LENGTH_LONG).show();
            e.printStackTrace();
            return START_NOT_STICKY;
        }
    }

    private void initLocalMode() {
        localServer = new MjpegServer(8080);
        localServer.setFps(fps);
        localServer.start();
        audioServer = new AudioServer(8081);
        audioServer.start();
        setupVirtualDisplay();
    }

    private void initWebRTC() {
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions());
            peerConnectionFactory = PeerConnectionFactory.builder().createPeerConnectionFactory();
            webSocketClient = new OkHttpClient();
            Request request = new Request.Builder().url(SIGNAL_SERVER_URL).build();
            webSocket = webSocketClient.newWebSocket(request, new WebSocketListener() {
                @Override
                public void onOpen(WebSocket webSocket, okhttp3.Response response) {
                    webSocket.send("{\"type\": \"join\", \"room\": \"Baro-BT-Odasi\"}");
                }
                @Override
                public void onMessage(WebSocket webSocket, String text) {
                    // Gelen WebRTC sinyalleri burada işlenecek
                }
                @Override
                public void onFailure(WebSocket webSocket, Throwable t, okhttp3.Response response) {
                    t.printStackTrace();
                }
            });
            setupVirtualDisplay();
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void startAudioCapture(boolean isSystemAudio) {
        try {
            if (isSystemAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                AudioPlaybackCaptureConfiguration config = new AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .build();
                audioRecord = new AudioRecord.Builder()
                        .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                        .setBufferSizeInBytes(4096)
                        .setAudioPlaybackCaptureConfig(config)
                        .build();
            } else {
                int bufferSize = AudioRecord.getMinBufferSize(44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                audioRecord = new AudioRecord(android.media.MediaRecorder.AudioSource.MIC, 44100, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize);
            }

            MediaFormat mediaFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44100, 2);
            mediaFormat.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            mediaFormat.setInteger(MediaFormat.KEY_BIT_RATE, 128000);
            audioEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            audioEncoder.configure(mediaFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            audioEncoder.start();
            audioRecord.startRecording();
            isRecordingAudio = true;

            new Thread(() -> {
                byte[] buffer = new byte[4096];
                while (isRecordingAudio) {
                    int read = audioRecord.read(buffer, 0, buffer.length);
                    if (read > 0 && audioServer != null && !isGlobalMode) {
                        // Yerel modda sesi yayına gönder (Basitleştirilmiş)
                        audioServer.broadcastAudio(buffer);
                    }
                }
            }).start();

        } catch (Exception e) { e.printStackTrace(); }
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
        if (webSocket != null) webSocket.close(1000, "Service destroyed");
        if (peerConnectionFactory != null) peerConnectionFactory.dispose();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}