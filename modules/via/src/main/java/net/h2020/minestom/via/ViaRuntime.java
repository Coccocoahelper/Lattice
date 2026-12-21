package net.h2020.minestom.via;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Runs ViaProxy 3.5.1 in-process inside the Lattice JVM.
 *
 * <p>The ViaProxy fat jar is shipped as a resource of the via module, extracted into the plugin data folder and
 * loaded through an isolated {@link java.net.URLClassLoader} whose parent is the platform loader. That keeps
 * ViaProxy's Netty, Guava, slf4j/log4j and Adventure copies away from Minestom/Polyp classes while still sharing
 * the server's heap. Its config files live under {@code <plugin data>/via} and are rewritten from the bundled
 * defaults plus config.yml's {@code via:} section on every boot.
 */
public final class ViaRuntime {

    public static final String VERSION = "3.5.1";
    private static final Object LOCK = new Object();
    private static final String RES = "/net/h2020/minestom/via/ViaProxy-" + VERSION + ".jar";

    private static volatile boolean running;
    private static volatile ViaSettings settings;
    private static volatile Class<?> proxyClass;
    private static volatile java.net.URLClassLoader proxyLoader;
    private static volatile Thread proxyThread;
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
            Path dir = dataDir.toAbsolutePath().resolve("via");
            boolean ok = false;
            PrintStream oldOut = System.out;
            PrintStream oldErr = System.err;
            String oldUserDir = System.getProperty("user.dir");
            try {
                Files.createDirectories(dir);
                Path jar = dir.resolve("ViaProxy-" + VERSION + ".jar");
                extractTo(jar);
                ViaConfigFiles.write(dir, s);
                if (!portFree(s)) {
                    lastError = "bind address unavailable: " + s.bind;
                    System.out.println("[lattice] via: " + lastError);
                    return;
                }
                System.setProperty("user.dir", dir.toString());
                System.setProperty("viaproxy.enableViaBackwards", String.valueOf(s.viaBackwards));
                System.setProperty("viaproxy.enableViaRewind", String.valueOf(s.viaRewind));
                System.setProperty("viaproxy.enableViaLegacy", String.valueOf(s.viaLegacy));
                System.setProperty("viaproxy.enableViaAprilFools", String.valueOf(s.viaAprilFools));
                System.setProperty("viaproxy.enableViaBedrock", String.valueOf(s.viaBedrock));

                Instrumentation inst = instrumentation(dir);
                java.net.URLClassLoader cl = new java.net.URLClassLoader(
                        new java.net.URL[]{jar.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
                Class<?> vp = Class.forName("net.raphimc.viaproxy.ViaProxy", true, cl);
                Field field = vp.getDeclaredField("instrumentation");
                field.setAccessible(true);
                field.set(null, inst);
                final Class<?> vpClass = vp;
                Thread t = new Thread(() -> {
                    Thread.currentThread().setContextClassLoader(cl);
                    try {
                        Method main = vpClass.getMethod("main", String[].class);
                        main.invoke(null, (Object) new String[]{
                                "cli", "--bind-address", s.bind, "--backend-address", s.backend,
                                "--auth-method", s.authMethod});
                    } catch (InvocationTargetException e) {
                        Throwable cause = e.getCause() == null ? e : e.getCause();
                        lastError = String.valueOf(cause);
                        cause.printStackTrace();
                    } catch (Throwable e) {
                        lastError = String.valueOf(e);
                        e.printStackTrace();
                    }
                }, "lattice-via");
                t.setDaemon(true);
                t.start();
                ok = waitPort(s, 30000L, t);
                if (ok) {
                    proxyClass = vp;
                    proxyLoader = cl;
                    proxyThread = t;
                    settings = s;
                    running = true;
                    if (!hookInstalled) {
                        hookInstalled = true;
                        Runtime.getRuntime().addShutdownHook(
                                new Thread(ViaRuntime::stop, "lattice-via-shutdown"));
                    }
                } else {
                    if (lastError == null || lastError.isBlank()) lastError = "listener did not open " + s.bind;
                    try { cl.close(); } catch (Throwable ignored) { }
                }
            } catch (Throwable e) {
                lastError = String.valueOf(e);
                e.printStackTrace();
            } finally {
                System.setOut(oldOut);
                System.setErr(oldErr);
                if (oldUserDir != null) System.setProperty("user.dir", oldUserDir);
            }
            if (ok) {
                System.out.println("[lattice] via: ViaProxy " + VERSION + " in-process " + s.bind + " -> "
                        + s.backend + " (ViaVersion+ViaBackwards"
                        + (s.viaRewind ? "+ViaRewind" : "") + ", 1.8 rewinding"
                        + (s.viaRewind ? " on" : " off") + ", auth " + s.authMethod + ")");
            } else {
                System.out.println("[lattice] via: failed to start: " + lastError);
            }
        }
    }

    /** Close ViaProxy's listener and client channels (shutdown hook; System.exit follows). */
    public static void stop() {
        synchronized (LOCK) {
            if (!running) return;
            running = false;
            try {
                if (proxyClass != null) {
                    Field serverField = proxyClass.getDeclaredField("currentProxyServer");
                    serverField.setAccessible(true);
                    Object server = serverField.get(null);
                    if (server != null) {
                        Object channel = server.getClass().getMethod("getChannel").invoke(server);
                        if (channel != null) channel.getClass().getMethod("close").invoke(channel);
                    }
                    try {
                        Field channelsField = proxyClass.getDeclaredField("CLIENT_CHANNELS");
                        channelsField.setAccessible(true);
                        Object channels = channelsField.get(null);
                        if (channels != null) channels.getClass().getMethod("close").invoke(channels);
                    } catch (Throwable ignored) { }
                }
            } catch (Throwable ignored) { }
            System.out.println("[lattice] via: stopped");
        }
    }

    private static void extractTo(Path jar) throws Exception {
        if (Files.isRegularFile(jar) && Files.size(jar) > 1_000_000L) return;
        try (InputStream in = ViaRuntime.class.getResourceAsStream(RES)) {
            if (in == null) throw new IllegalStateException("missing bundled resource " + RES);
            Path tmp = jar.resolveSibling(jar.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                in.transferTo(out);
            }
            Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static boolean portFree(ViaSettings s) {
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            String host = s.bindHost();
            InetSocketAddress addr = host.isEmpty() || "0.0.0.0".equals(host) || "::".equals(host)
                    || "*".equals(host) ? new InetSocketAddress(s.bindPort())
                    : new InetSocketAddress(host, s.bindPort());
            ss.bind(addr);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean waitPort(ViaSettings s, long timeoutMs, Thread t) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String host = s.loopbackHost();
        int port = s.bindPort();
        while (System.currentTimeMillis() < deadline) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 250);
                return true;
            } catch (Throwable ignored) { }
            if (!t.isAlive() && lastError != null && !lastError.isBlank()) return false;
            try { Thread.sleep(100L); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        }
        return false;
    }

    private static Instrumentation instrumentation(Path dir) {
        Instrumentation inst = ViaAgent.instrumentation();
        if (inst != null) return inst;
        try {
            Path agentJar = dir.resolve("via-agent.jar");
            writeAgentJar(agentJar);
            com.sun.tools.attach.VirtualMachine vm = com.sun.tools.attach.VirtualMachine.attach(
                    Long.toString(ProcessHandle.current().pid()));
            try {
                vm.loadAgent(agentJar.toString(), "");
            } finally {
                vm.detach();
            }
            for (int i = 0; i < 40 && ViaAgent.instrumentation() == null; i++) Thread.sleep(50L);
            inst = ViaAgent.instrumentation();
            if (inst != null) return inst;
        } catch (Throwable t) {
            System.out.println("[lattice] via: self-attach unavailable (" + t + ")");
        }
        System.out.println("[lattice] via: no instrumentation; ViaProxy mixins are skipped");
        return noopInstrumentation();
    }

    private static void writeAgentJar(Path agentJar) throws Exception {
        byte[] classBytes;
        try (InputStream in = ViaAgent.class.getResourceAsStream("ViaAgent.class")) {
            if (in == null) throw new IllegalStateException("ViaAgent.class not found");
            classBytes = in.readAllBytes();
        }
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Agent-Class", ViaAgent.class.getName());
        manifest.getMainAttributes().putValue("Premain-Class", ViaAgent.class.getName());
        manifest.getMainAttributes().putValue("Can-Redefine-Classes", "true");
        manifest.getMainAttributes().putValue("Can-Retransform-Classes", "true");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(agentJar))) {
            ZipEntry mf = new ZipEntry("META-INF/MANIFEST.MF");
            zip.putNextEntry(mf);
            manifest.write(zip);
            zip.closeEntry();
            ZipEntry ce = new ZipEntry(ViaAgent.class.getName().replace('.', '/') + ".class");
            zip.putNextEntry(ce);
            zip.write(classBytes);
            zip.closeEntry();
        }
    }

    private static Instrumentation noopInstrumentation() {
        InvocationHandler handler = (proxy, method, args) -> {
            Class<?> rt = method.getReturnType();
            if (rt == boolean.class) return false;
            if (rt == int.class) return 0;
            if (rt == long.class) return 0L;
            if (rt == Class[].class) return new Class<?>[0];
            return null;
        };
        return (Instrumentation) java.lang.reflect.Proxy.newProxyInstance(
                ViaRuntime.class.getClassLoader(), new Class<?>[]{Instrumentation.class}, handler);
    }
}
