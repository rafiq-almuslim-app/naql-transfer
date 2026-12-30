package com.rafiq.naql;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Second door into the same receiver. Some networks let one port through and block another,
 * so the sender can fall back to this relay, which forwards to the real server on localhost.
 */
public final class TcpRelay {

    private ServerSocket server;
    private Thread thread;
    private volatile boolean running;

    public void start(final int listenPort, final int targetPort) {
        try {
            server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(listenPort));
        } catch (Exception e) {
            server = null;
            return;
        }
        running = true;
        thread = new Thread(new Runnable() {
            @Override public void run() {
                while (running) {
                    try {
                        final Socket in = server.accept();
                        Thread t = new Thread(new Runnable() {
                            @Override public void run() {
                                pipe(in, targetPort);
                            }
                        }, "naql-relay");
                        t.setDaemon(true);
                        t.start();
                    } catch (Exception e) {
                        if (!running) return;
                    }
                }
            }
        }, "naql-relay-accept");
        thread.setDaemon(true);
        thread.start();
    }

    private void pipe(Socket in, int targetPort) {
        Socket out = null;
        try {
            out = new Socket();
            out.connect(new InetSocketAddress("127.0.0.1", targetPort), 5000);
            final Socket src = in;
            final Socket dst = out;
            Thread a = new Thread(new Runnable() {
                @Override public void run() { copy(src, dst); }
            });
            Thread b = new Thread(new Runnable() {
                @Override public void run() { copy(dst, src); }
            });
            a.setDaemon(true);
            b.setDaemon(true);
            a.start();
            b.start();
            a.join();
            b.join();
        } catch (Exception ignored) {
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            if (out != null) try { out.close(); } catch (Exception ignored) {}
        }
    }

    private static void copy(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Exception ignored) {
        }
    }

    public void stop() {
        running = false;
        if (server != null) try { server.close(); } catch (Exception ignored) {}
    }
}
