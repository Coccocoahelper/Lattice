package net.h2020.minestom.via;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;

/**
 * Built-in 1.8 (protocol 47) compatibility endpoint.
 *
 * <p>Accepts 1.8 clients on the configured bind address (default 25566) and bridges them to the
 * Lattice Minestom listener (protocol 779) on the backend address. The translation layer is our
 * own, adapted from ViaVersion/ViaRewind's 1.8 code and metadata tables (GPL-3.0); no ViaProxy
 * jar or Via* runtime library is shipped or loaded.
 */
public final class ViaRuntime {

    public static final String VERSION = "1.8";
    private static final Object LOCK = new Object();

    private static volatile boolean running;
    private static volatile ViaSettings settings;
    private static volatile ServerSocket serverSocket;
    private static volatile Thread acceptThread;
    private static volatile boolean hookInstalled;
    private static volatile String lastError = "";

    private ViaRuntime() { }

    public static boolean isRunning() { return running; }
    public static ViaSettings activeSettings() { return settings; }
    public static String lastError() { return lastError; }

    public static void start(ViaSettings s, Path dataDir) {
        synchronized (LOCK) {
            if (running) return;
            if (!s.enabled) {
                System.out.println("[lattice] via: disabled by config.yml");
                return;
            }
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                InetSocketAddress addr = bindAddress(s);
                ss.bind(addr);
                serverSocket = ss;
                settings = s;
                running = true;
                lastError = "";
                String backendHost = ViaSettings.host(s.backend, "127.0.0.1");
                int backendPort = ViaSettings.port(s.backend, 25577);
                Thread t = new Thread(() -> acceptLoop(ss, s, backendHost, backendPort), "lattice-via-accept");
                t.setDaemon(true);
                t.start();
                acceptThread = t;
                if (!hookInstalled) {
                    hookInstalled = true;
                    Runtime.getRuntime().addShutdownHook(new Thread(ViaRuntime::stop, "lattice-via-shutdown"));
                }
                System.out.println("[lattice] via: 1.8 protocol-47 layer listening on " + s.bind + " -> "
                        + s.backend + " (compressionThreshold=" + s.compressionThreshold
                        + ", auth " + s.authModeName() + (s.requiresOnlineAuth()
                        ? ": Mojang session handshake" : ": offline") + ")");
            } catch (Throwable e) {
                lastError = String.valueOf(e);
                System.out.println("[lattice] via: failed to start: " + lastError);
            }
        }
    }

    private static InetSocketAddress bindAddress(ViaSettings s) {
        String host = s.bindHost();
        if (host == null || host.isEmpty() || "0.0.0.0".equals(host) || "::".equals(host) || "*".equals(host)) {
            return new InetSocketAddress(s.bindPort());
        }
        return new InetSocketAddress(host, s.bindPort());
    }

    /** A client that says nothing for this long is gone; one that plays answers far more often. */
    static final int SILENT_MS = Integer.getInteger("lattice.via.silent", 30_000);

    private static void acceptLoop(ServerSocket ss, ViaSettings s, String backendHost, int backendPort) {
        while (!ss.isClosed()) {
            try {
                Socket client = ss.accept();
                client.setTcpNoDelay(true);
                client.setSoTimeout(SILENT_MS);
                try {
                    LegacySession session = new LegacySession(client, s, backendHost, backendPort);
                    session.start();
                } catch (IOException e) {
                    try {
                        client.close();
                    } catch (IOException ignored) {
                    }
                }
            } catch (IOException e) {
                if (!ss.isClosed()) {
                    lastError = String.valueOf(e);
                    if (Boolean.getBoolean("lattice.via.debug")) {
                        System.out.println("[lattice] via: accept failed: " + e);
                    }
                }
            }
        }
    }

    public static void stop() {
        synchronized (LOCK) {
            if (!running && serverSocket == null) return;
            running = false;
            ServerSocket ss = serverSocket;
            serverSocket = null;
            if (ss != null) {
                try {
                    ss.close();
                } catch (IOException ignored) {
                }
            }
            System.out.println("[lattice] via: stopped");
        }
    }
}
