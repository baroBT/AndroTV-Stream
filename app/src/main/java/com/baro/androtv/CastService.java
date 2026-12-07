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
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class CastService extends Service {
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private MjpegServer server;
    private ExecutorService encoderExecutor = Executors.newSingleThreadExecutor();
    
    private int fps = 15;
    private int quality = 50;
    private int width, height, density;
    private long lastFrameTime = 0;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;

        int resultCode = intent.getIntExtra("resultCode", -1);
        Intent data = intent.getParcelableExtra("data");
        fps = intent.getIntExtra("fps", 15);
        quality = intent.getIntExtra("quality", 50);
        int resIndex = intent.getIntExtra("resIndex", 2);

        createNotificationChannel();
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(1, notification);
        }

        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);
        density = metrics.densityDpi;
        width = metrics.widthPixels;
        height = metrics.heightPixels;

        if (resIndex == 1) { width = 1920; height = 1080; }
        else if (resIndex == 2) { width = 1280; height = 720; }
        else if (resIndex == 3) { width = 854; height = 480; }

        server = new MjpegServer(8080);
        server.start();

        MediaProjectionManager manager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        mediaProjection = manager.getMediaProjection(resultCode, data);

        setupVirtualDisplay();
        return START_STICKY;
    }

    private void setupVirtualDisplay() {
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        virtualDisplay = mediaProjection.createVirtualDisplay("AndroTV",
                width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, null);

        // DÜZELTİLDİ: Sondaki fazladan null silindi
        imageReader.setOnImageAvailableListener(reader -> {
            Image image = reader.acquireLatestImage();
            if (image == null) return;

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

                    // DÜZELTİLDİ: Bitmap boyutunu tam ayarlıyoruz (Görüntü kaymasını önler)
                    Bitmap bitmap = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
                    bitmap.copyPixelsFromBuffer(buffer);

                    // Sadece gerekli kısmı kesip JPEG yapıyoruz
                    Bitmap croppedBitmap = Bitmap.createBitmap(bitmap, 0, 0, width, height);

                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    croppedBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos);
                    byte[] jpegBytes = baos.toByteArray();

                    if (server != null) server.setLatestFrame(jpegBytes);
                    
                    bitmap.recycle();
                    croppedBitmap.recycle();
                    baos.close();
                } catch (Exception e) {
                    e.printStackTrace();
                } finally {
                    image.close();
                }
            });
        }, null); // BURASI DÜZELTİLDİ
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
        return builder.setContentTitle("AndroTV Stream")
                .setContentText("Ekranınız yayınlanıyor...")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        if (virtualDisplay != null) virtualDisplay.release();
        if (imageReader != null) imageReader.close();
        if (mediaProjection != null) mediaProjection.stop();
        if (server != null) server.stop();
        if (encoderExecutor != null) encoderExecutor.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}