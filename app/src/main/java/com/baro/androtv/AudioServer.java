package com.baro.androtv;

import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class AudioServer {
    private int port;
    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private final List<Socket> activeClients = new CopyOnWriteArrayList<>();

    public AudioServer(int port) { this.port = port; }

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
                        new Thread(() -> {
                            try {
                                OutputStream out = socket.getOutputStream();
                                out.write("HTTP/1.1 200 OK\r\nContent-Type: audio/aac\r\nConnection: keep-alive\r\n\r\n".getBytes());
                                while (running && !socket.isClosed()) { Thread.sleep(100); }
                            } catch (Exception ignored) {}
                        }).start();
                    } catch (Exception e) { if (running) e.printStackTrace(); }
                }
            } catch (Exception e) { e.printStackTrace(); }
        }).start();
    }

    public void broadcastAudio(byte[] audioData) {
        for (Socket client : activeClients) {
            try {
                if (!client.isClosed()) {
                    client.getOutputStream().write(audioData);
                    client.getOutputStream().flush();
                }
            } catch (Exception e) {
                try { client.close(); } catch (Exception ignored) {}
                activeClients.remove(client);
            }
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
