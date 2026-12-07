package com.baro.androtv;

import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;

public class MjpegServer {
    private int port;
    private ServerSocket serverSocket;
    private boolean running = false;
    private volatile byte[] latestFrame = null; // Her zaman en güncel görüntüyü tutar

    public MjpegServer(int port) {
        this.port = port;
    }

    public void setLatestFrame(byte[] frame) {
        this.latestFrame = frame;
    }

    public void start() {
        running = true;
        new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                while (running) {
                    Socket socket = serverSocket.accept();
                    new Thread(() -> handleClient(socket)).start();
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    private void handleClient(Socket socket) {
        try {
            socket.setTcpNoDelay(true); // Gecikmeyi önlemek için
            OutputStream out = socket.getOutputStream();

            // HTTP Başlıkları
            String header = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
                    "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                    "Pragma: no-cache\r\n" +
                    "Expires: 0\r\n" +
                    "Connection: close\r\n\r\n";
            out.write(header.getBytes());

            while (running && !socket.isClosed()) {
                byte[] frame = latestFrame; // En son kareyi al
                if (frame != null) {
                    // Sınır (boundary) ve içerik bilgisi
                    String frameHeader = "--frame\r\n" +
                            "Content-Type: image/jpeg\r\n" +
                            "Content-Length: " + frame.length + "\r\n\r\n";
                    out.write(frameHeader.getBytes());
                    out.write(frame);
                    out.write("\r\n".getBytes());
                    out.flush();
                }
                // ~15 FPS için küçük bir bekleme (ayarlardan gelen FPS'e göre CastService ayarlayacak)
                Thread.sleep(66); 
            }
        } catch (Exception e) {
            // Bağlantı koptuğunda sessizce çık
        } finally {
            try { socket.close(); } catch (Exception ignored) {}
        }
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}
