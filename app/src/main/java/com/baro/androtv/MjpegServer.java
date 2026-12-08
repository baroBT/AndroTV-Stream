package com.baro.androtv;

import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class MjpegServer {
    private int port;
    private int fps = 15;
    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private volatile byte[] latestFrame = null;
    private final List<Socket> activeClients = new CopyOnWriteArrayList<>();

    public MjpegServer(int port) { this.port = port; }
    public void setLatestFrame(byte[] frame) { this.latestFrame = frame; }
    public void setFps(int fps) { this.fps = fps; }

    public void start() {
        running = true;
        new Thread(() -> {
            try {
                serverSocket = new ServerSocket();
                serverSocket.setReuseAddress(true);
                serverSocket.bind(new java.net.InetSocketAddress(port));
                while (running) {
                    try {
                        Socket socket = serverSocket.accept();
                        activeClients.add(socket);
                        new Thread(() -> handleClient(socket)).start();
                    } catch (Exception e) { if (running) e.printStackTrace(); }
                }
            } catch (Exception e) { e.printStackTrace(); }
        }).start();
    }

    private void handleClient(Socket socket) {
        try {
            java.io.InputStream in = socket.getInputStream();
            byte[] buffer = new byte[2048];
            int read = in.read(buffer);
            String request = new String(buffer, 0, read);
            OutputStream out = socket.getOutputStream();

            if (request.contains("GET /stream")) {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\n\r\n".getBytes());
                while (running && !socket.isClosed()) {
                    byte[] frame = latestFrame;
                    if (frame != null) {
                        out.write(("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: " + frame.length + "\r\n\r\n").getBytes());
                        out.write(frame);
                        out.write("\r\n".getBytes());
                        out.flush();
                    }
                    Thread.sleep(1000 / Math.max(fps, 1));
                }
            } else {
                // Tarayıcı için sesli ve görüntülü HTML sayfası
                String html = "<!DOCTYPE html><html><head><meta charset='utf-8'><title>Baro-BT Studios Pro</title>" +
                        "<style>body{background:#121212;color:#FFF;text-align:center;font-family:sans-serif;margin:0;padding:20px;} " +
                        "img{width:100%;max-width:800px;border-radius:8px;border:2px solid #03DAC6;} " +
                        "audio{width:100%;max-width:800px;margin-top:15px;}</style></head>" +
                        "<body><h1 style='color:#03DAC6;'>Baro-BT Studios</h1>" +
                        "<img src='/stream' />" +
                        "<audio autoplay controls src='http://" + socket.getLocalAddress().getHostAddress() + ":8081/audio'></audio>" +
                        "<p style='color:#888;font-size:12px;margin-top:20px;'>Canlı Yayın Aktif</p>" +
                        "</body></html>";
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html\r\nConnection: close\r\n\r\n").getBytes());
                out.write(html.getBytes());
                out.flush();
                socket.close();
            }
        } catch (Exception e) {
            // Bağlantı koptu
        } finally {
            try { socket.close(); activeClients.remove(socket); } catch (Exception ignored) {}
        }
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
            for (Socket c : activeClients) { try { c.close(); } catch (Exception ignored) {} }
            activeClients.clear();
        } catch (Exception e) { e.printStackTrace(); }
    }
}