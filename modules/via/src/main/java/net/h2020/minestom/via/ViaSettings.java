package net.h2020.minestom.via;

import net.h2020.minestom.LatticeConfig;

import java.util.LinkedHashMap;
import java.util.Map;

/** Effective 1.8 compatibility settings, from config.yml's {@code via:} section plus test-time system properties. */
public final class ViaSettings {

    public boolean enabled = true;
    public String bind = "0.0.0.0:25566";
    public String backend = "";
    public String authMethod = "NONE";
    public boolean onlineMode = false;
    public int compressionThreshold = 256;
    public boolean viaBackwards = true;
    public boolean viaRewind = true;
    public boolean viaLegacy = false;
    public boolean viaAprilFools = false;
    public boolean viaBedrock = false;
    public Map<String, Object> rewind = new LinkedHashMap<>();
    public Map<String, Object> viaversion = new LinkedHashMap<>();
    public Map<String, Object> viabackwards = new LinkedHashMap<>();

    public static ViaSettings load() {
        LatticeConfig.Config c = LatticeConfig.get();
        ViaSettings s = new ViaSettings();
        s.enabled = c.viaEnabled;
        if (c.viaBind != null && !c.viaBind.isBlank()) s.bind = c.viaBind;
        if (c.viaBackend != null) s.backend = c.viaBackend;
        if (c.viaAuthMethod != null && !c.viaAuthMethod.isBlank()) s.authMethod = c.viaAuthMethod;
        s.onlineMode = c.viaOnlineMode;
        s.compressionThreshold = c.viaCompressionThreshold;
        Map<String, Object> raw = c.viaRaw;
        if (raw != null) {
            s.viaBackwards = bool(raw.get("enable-via-backwards"), true);
            s.viaRewind = bool(raw.get("enable-via-rewind"), true);
            s.viaLegacy = bool(raw.get("enable-via-legacy"), false);
            s.viaAprilFools = bool(raw.get("enable-via-april-fools"), false);
            s.viaBedrock = bool(raw.get("enable-via-bedrock"), false);
            Map<String, Object> rw = map(raw.get("rewind"));
            if (rw != null) s.rewind = new LinkedHashMap<>(rw);
            Map<String, Object> vv = map(raw.get("viaversion"));
            if (vv != null) s.viaversion = new LinkedHashMap<>(vv);
            Map<String, Object> vb = map(raw.get("viabackwards"));
            if (vb != null) s.viabackwards = new LinkedHashMap<>(vb);
        }
        String prop = System.getProperty("lattice.via.enabled");
        if (prop != null && !prop.isBlank()) s.enabled = Boolean.parseBoolean(prop);
        prop = System.getProperty("lattice.via.bind");
        if (prop != null && !prop.isBlank()) s.bind = prop;
        prop = System.getProperty("lattice.via.backend");
        if (prop != null && !prop.isBlank()) s.backend = prop;
        if (s.backend == null || s.backend.isBlank())
            s.backend = "127.0.0.1:" + System.getProperty("lattice.port", "25565");
        if (s.bind == null || s.bind.isBlank()) s.bind = "0.0.0.0:25566";
        if (s.authMethod == null || s.authMethod.isBlank()) s.authMethod = "NONE";
        return s;
    }

    public String bindHost() {
        return host(bind, "0.0.0.0");
    }

    public int bindPort() {
        return port(bind, 25566);
    }

    public String loopbackHost() {
        String h = bindHost();
        return h.isEmpty() || "0.0.0.0".equals(h) || "::".equals(h) || "*".equals(h) ? "127.0.0.1" : h;
    }

    static String host(String address, String fallback) {
        if (address == null) return fallback;
        int i = address.lastIndexOf(':');
        if (i < 0) return fallback;
        String h = address.substring(0, i);
        return h.isEmpty() ? fallback : h;
    }

    static int port(String address, int fallback) {
        if (address == null) return fallback;
        int i = address.lastIndexOf(':');
        if (i < 0) return fallback;
        try {
            return Integer.parseInt(address.substring(i + 1).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object o) {
        if (!(o instanceof Map<?, ?> m)) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }

    boolean rewindBool(String key, boolean fallback) {
        Object o = rewind.get(key);
        return bool(o, fallback);
    }

    int rewindInt(String key, int fallback) {
        Object o = rewind.get(key);
        if (o instanceof Number n) return n.intValue();
        if (o instanceof String s) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    String rewindString(String key, String fallback) {
        Object o = rewind.get(key);
        return o == null ? fallback : String.valueOf(o);
    }

    boolean isOffhandCommand(String message) {
        if (!rewindBool("enable-offhand", true)) return false;
        String cmd = rewindString("offhand-command", "/offhand").trim();
        if (cmd.isEmpty()) return false;
        return message.trim().equalsIgnoreCase(cmd);
    }

    /** Effective auth mode: NONE/ONLINE/MOJANG (online-mode: true is equivalent to ONLINE). */
    public String authModeName() {
        return LegacyAuth.mode(this).name();
    }

    /** True when legacy clients must complete the 1.8 encryption + Mojang session handshake. */
    public boolean requiresOnlineAuth() {
        return LegacyAuth.requiresOnline(this);
    }

    /** Copy of the settings for an isolated listener (the auth selftest). */
    ViaSettings copy() {
        ViaSettings s = new ViaSettings();
        s.enabled = enabled;
        s.bind = bind;
        s.backend = backend;
        s.authMethod = authMethod;
        s.onlineMode = onlineMode;
        s.compressionThreshold = compressionThreshold;
        s.viaBackwards = viaBackwards;
        s.viaRewind = viaRewind;
        s.viaLegacy = viaLegacy;
        s.viaAprilFools = viaAprilFools;
        s.viaBedrock = viaBedrock;
        s.rewind = new LinkedHashMap<>(rewind);
        s.viaversion = new LinkedHashMap<>(viaversion);
        s.viabackwards = new LinkedHashMap<>(viabackwards);
        return s;
    }

    static boolean bool(Object o, boolean fallback) {
        if (o instanceof Boolean b) return b;
        if (o instanceof String s) {
            if ("true".equalsIgnoreCase(s.trim())) return true;
            if ("false".equalsIgnoreCase(s.trim())) return false;
        }
        return fallback;
    }
}
