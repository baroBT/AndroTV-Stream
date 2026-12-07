package com.androtv.stream;
import android.app.Activity;
import android.content.*;
import android.media.projection.*;
import android.os.Bundle;
import android.widget.*;
import android.graphics.*;
import android.media.*;
import android.hardware.display.*;
import android.util.DisplayMetrics;
import java.io.*;
import java.net.*;
import com.sun.net.httpserver.*;

public class MainActivity extends Activity {
    MediaProjectionManager mpm;
    MediaProjection proj;
    ImageReader reader;
    static Bitmap lastFrame;
    static final int CODE = 100;
    TextView tv;

    protected void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(1); l.setPadding(40,40,40,40);
        tv = new TextView(this); tv.setTextSize(20);
        Button btn = new Button(this); btn.setText("YAYINI BAŞLAT");
        btn.setOnClickListener(v -> {
            mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            startActivityForResult(mpm.createScreenCaptureIntent(), CODE);
        });
        l.addView(tv); l.addView(btn); setContentView(l);
        startServer();
    }
    void startServer(){
        new Thread(() -> {
            try{
                HttpServer s = HttpServer.create(new InetSocketAddress(8080),0);
                s.createContext("/", ex -> {
                    String html = "<h1>AndroTV-Stream</h1><img src='/stream' style='width:100%'>";
                    ex.sendResponseHeaders(200, html.length());
                    ex.getResponseBody().write(html.getBytes()); ex.close();
                });
                s.createContext("/stream", ex -> {
                    ex.getResponseHeaders().set("Content-Type","multipart/x-mixed-replace; boundary=frame");
                    ex.sendResponseHeaders(200,0);
                    OutputStream os = ex.getResponseBody();
                    while(true){
                        if(lastFrame!=null){
                            ByteArrayOutputStream ba = new ByteArrayOutputStream();
                            lastFrame.compress(Bitmap.CompressFormat.JPEG, 50, ba);
                            byte[] d = ba.toByteArray();
                            os.write(("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: "+d.length+"\r\n\r\n").getBytes());
                            os.write(d); os.write("\r\n".getBytes()); os.flush();
                        }
                        Thread.sleep(50);
                    }
                });
                s.setExecutor(null); s.start();
            }catch(Exception e){}
        }).start();
    }
    protected void onActivityResult(int c,int r,Intent d){
        super.onActivityResult(c,r,d);
        if(c==CODE && r==RESULT_OK){
            proj = mpm.getMediaProjection(r,d);
            DisplayMetrics m = getResources().getDisplayMetrics();
            reader = ImageReader.newInstance(m.widthPixels/2, m.heightPixels/2, PixelFormat.RGBA_8888, 2);
            proj.createVirtualDisplay("cast", m.widthPixels/2, m.heightPixels/2, m.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
            reader.setOnImageAvailableListener(rd -> {
                Image img = rd.acquireLatestImage();
                if(img!=null){
                    Image.Plane[] p = img.getPlanes(); ByteBuffer buf = p[0].getBuffer();
                    int w = img.getWidth(), h = img.getHeight(), stride = p[0].getRowStride();
                    Bitmap bmp = Bitmap.createBitmap(stride/4, h, Bitmap.Config.ARGB_8888);
                    bmp.copyPixelsFromBuffer(buf); img.close();
                    lastFrame = Bitmap.createBitmap(bmp,0,0,w,h);
                }
            }, null);
            tv.setText("YAYINDA!\nTV tarayıcısına yaz:\nhttp://"+getIP()+":8080");
        }
    }
    String getIP(){
        try{ for(java.util.Enumeration<NetworkInterface> e=NetworkInterface.getNetworkInterfaces(); e.hasMoreElements();){ for(java.util.Enumeration<InetAddress> a=e.nextElement().getInetAddresses(); a.hasMoreElements();){ InetAddress ip=a.nextElement(); if(!ip.isLoopbackAddress() && ip instanceof Inet4Address) return ip.getHostAddress(); } } }catch(Exception e){}
        return "192.168.43.1";
    }
            }
