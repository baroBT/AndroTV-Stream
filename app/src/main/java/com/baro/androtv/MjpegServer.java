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
    // Thread-safe liste
    private final List<Socket> activeClients = new CopyOnWriteArrayList<>();

    public MjpegServer(int port) {
        this.port = port;
    }

    public void setLatestFrame(byte[] frame) {
        this.latestFrame = frame;
    }

    public void setFps(int fps) {
        this.fps = fps;
    }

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
                    } catch (Exception e) {
                        if (running) e.printStackTrace();
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }

    private void handleClient(Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(5000);
            socket.setKeepAlive(true);
            
            OutputStream out = socket.getOutputStream();

            String header = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: multipart/x-mixed-replace; boundary=frame\r\n" +
                    "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                    "Pragma: no-cache\r\n" +
                    "Expires: 0\r\n" +
                    "Connection: close\r\n\r\n";
            out.write(header.getBytes());

            while (running && !socket.isClosed()) {
                byte[] frame = latestFrame;
                if (frame != null) {
                    String frameHeader = "--frame\r\n" +
                            "Content-Type: image/jpeg\r\n" +
                            "Content-Length: " + frame.length + "\r\n\r\n";
                    out.write(frameHeader.getBytes());
                    out.write(frame);
                    out.write("\r\n".getBytes());
                    out.flush();
                }
                int sleepTime = 1000 / Math.max(fps, 1);
                Thread.sleep(sleepTime); 
            }
        } catch (Exception e) {
            // out.write patlarsa buraya düşer ve socket kapanır
        } finally {
            try { 
                socket.close(); 
                activeClients.remove(socket);
            } catch (Exception ignored) {}
        }
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
            for (Socket client : activeClients) {
                try { client.close(); } catch (Exception ignored) {}
            }
            activeClients.clear();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}