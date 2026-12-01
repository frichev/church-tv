package org.heartofthefather.churchtv;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Listens for RossTalk on TCP port 7788, the way ProPresenter talks to Companion and Ross gear.
 * RossTalk is plain text, e.g. "CC 1:5" or "GPI 3". Each message is passed to the Store, which
 * logs it (so you can see exactly what ProPresenter sends) and runs whatever it's linked to.
 * Messages may end with a newline/carriage return, or simply with a short pause; both work.
 */
public final class Rosstalk {

    public static final int PORT = 7788;
    private final Store store;
    private volatile boolean running;
    private ServerSocket server;

    public Rosstalk(Store store) { this.store = store; }

    public void start() {
        running = true;
        Thread t = new Thread(() -> {
            while (running) {
                try (ServerSocket s = new ServerSocket()) {
                    s.setReuseAddress(true);
                    s.bind(new InetSocketAddress(PORT));
                    server = s;
                    Diag.log("Rosstalk: listening on port " + PORT);
                    while (running) {
                        Socket c = s.accept();
                        Thread h = new Thread(() -> handle(c), "rosstalk-client");
                        h.setDaemon(true);
                        h.start();
                    }
                } catch (Exception e) {
                    if (!running) break;
                    Diag.log("Rosstalk: " + e + " (retrying in 5 s)");
                    try { Thread.sleep(5000); } catch (InterruptedException ie) { break; }
                }
            }
        }, "rosstalk");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (Exception ignored) { }
    }

    private void handle(Socket c) {
        String from = c.getInetAddress() == null ? "?" : c.getInetAddress().getHostAddress();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        try (Socket sock = c) {
            sock.setSoTimeout(300);              // a pause ends a message that has no line ending
            InputStream in = sock.getInputStream();
            long idleSince = System.currentTimeMillis();
            while (running) {
                int b;
                try {
                    b = in.read();
                } catch (SocketTimeoutException te) {
                    flush(buf, from);
                    // Drop connections that stay silent for a long time (ProPresenter reconnects as needed).
                    if (System.currentTimeMillis() - idleSince > 10 * 60 * 1000) break;
                    continue;
                }
                if (b < 0) break;
                idleSince = System.currentTimeMillis();
                if (b == '\n' || b == '\r' || b == 0) flush(buf, from);
                else if (buf.size() < 512) buf.write(b);
            }
        } catch (Exception ignored) {
        } finally {
            flush(buf, from);
        }
    }

    private void flush(ByteArrayOutputStream buf, String from) {
        if (buf.size() == 0) return;
        String msg = new String(buf.toByteArray(), StandardCharsets.UTF_8).trim();
        buf.reset();
        if (!msg.isEmpty()) store.rosstalk(msg, from);
    }
}
