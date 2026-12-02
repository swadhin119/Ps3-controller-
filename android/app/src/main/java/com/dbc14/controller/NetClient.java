package com.dbc14.controller;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Keeps a TCP connection to the PC app and streams controller events as text lines.
 * Reconnects automatically. Stick moves are coalesced so only the latest value is sent.
 */
public class NetClient {

    public interface Listener {
        void onStatus(boolean connected, String message);
    }

    private final LinkedBlockingQueue<String> queue = new LinkedBlockingQueue<>();
    private final Object stickLock = new Object();
    private final float[] stick = new float[4]; // lx, ly, rx, ry
    private final boolean[] stickDirty = new boolean[2];
    private boolean wakePending;

    private volatile boolean running;
    private volatile String host;
    private volatile int port;
    private volatile Socket socket;
    private Thread thread;
    private final Listener listener;

    public NetClient(Listener listener) {
        this.listener = listener;
    }

    public synchronized void start(String host, int port) {
        stop();
        this.host = host;
        this.port = port;
        running = true;
        queue.clear();
        thread = new Thread(this::loop, "dbc14-net");
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        closeSocket();
        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    public void send(String line) {
        if (running) queue.offer(line);
    }

    public void stick(int side, float x, float y) {
        synchronized (stickLock) {
            stick[side * 2] = x;
            stick[side * 2 + 1] = y;
            stickDirty[side] = true;
            if (wakePending) return; // sender already woken, it will pick up the latest value
            wakePending = true;
        }
        queue.offer(""); // wake the sender
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) { }
        }
    }

    private void loop() {
        while (running) {
            try {
                listener.onStatus(false, "Connecting to " + host + ":" + port + " ...");
                Socket s = new Socket();
                s.setTcpNoDelay(true);
                try { s.setTrafficClass(0x10); } catch (Exception ignored) { } // IPTOS_LOWDELAY
                s.setSendBufferSize(8192);
                s.connect(new InetSocketAddress(host, port), 3000);
                socket = s;
                OutputStream out = s.getOutputStream();
                listener.onStatus(true, "Connected to " + host + ":" + port);
                write(out, "HELLO DBC14 1");
                write(out, "RESET");
                long lastSend = System.currentTimeMillis();
                while (running) {
                    String line = queue.poll(250, TimeUnit.MILLISECONDS);
                    StringBuilder sb = new StringBuilder();
                    if (line != null && !line.isEmpty()) sb.append(line).append('\n');
                    String more;
                    while ((more = queue.poll()) != null) {
                        if (!more.isEmpty()) sb.append(more).append('\n');
                    }
                    synchronized (stickLock) {
                        wakePending = false;
                        for (int i = 0; i < 2; i++) {
                            if (stickDirty[i]) {
                                stickDirty[i] = false;
                                sb.append("S ").append(i == 0 ? 'L' : 'R').append(' ')
                                        .append(fmt(stick[i * 2])).append(' ')
                                        .append(fmt(stick[i * 2 + 1])).append('\n');
                            }
                        }
                    }
                    long now = System.currentTimeMillis();
                    if (sb.length() == 0 && now - lastSend > 1000) sb.append("P\n");
                    if (sb.length() > 0) {
                        out.write(sb.toString().getBytes("UTF-8"));
                        out.flush();
                        lastSend = now;
                    }
                }
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                if (!running) break;
                listener.onStatus(false, "Not connected (" + shortMsg(e) + ") - retrying...");
                closeSocket();
                try { Thread.sleep(1500); } catch (InterruptedException ie) { break; }
            }
        }
        closeSocket();
        listener.onStatus(false, "Disconnected");
    }

    private static void write(OutputStream out, String line) throws Exception {
        out.write((line + "\n").getBytes("UTF-8"));
        out.flush();
    }

    private static String fmt(float v) {
        return String.valueOf(Math.round(v * 1000f) / 1000f);
    }

    private static String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) m = e.getClass().getSimpleName();
        return m.length() > 40 ? m.substring(0, 40) : m;
    }
}
