package net.h2020.minestom.via;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Writes ViaProxy's config files into the module's data folder from the bundled 3.5.1 defaults, then applies the
 * {@code via:} values from Lattice's config.yml. The generated files are the files ViaProxy itself reads, so the
 * full ViaVersion / ViaBackwards / ViaRewind option surface stays available under {@code via.viaversion},
 * {@code via.viabackwards} and {@code via.rewind}.
 */
final class ViaConfigFiles {

    private static final String[] FILES = {
            "viaproxy.yml", "viaversion.yml", "viabackwards.yml", "viarewind.yml",
            "vialegacy.yml", "viabedrock.yml", "viaaprilfools.yml"
    };

    private ViaConfigFiles() { }

    static void write(Path dir, ViaSettings s) throws Exception {
        for (String name : FILES) {
            Map<String, Object> root = template(name);
            if (root == null) continue;
            switch (name) {
                case "viaproxy.yml" -> applyProxy(root, s);
                case "viarewind.yml" -> deepMerge(root, s.rewind);
                case "viaversion.yml" -> deepMerge(root, s.viaversion);
                case "viabackwards.yml" -> deepMerge(root, s.viabackwards);
                default -> { }
            }
            Files.writeString(dir.resolve(name), dump(root), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unchecked")
    private static void applyProxy(Map<String, Object> root, ViaSettings s) {
        Map<String, Object> frontend = mapOrNew(root.get("frontend"));
        frontend.put("bind-address", s.bind);
        frontend.put("online-mode", s.onlineMode);
        frontend.put("compression-threshold", s.compressionThreshold);
        root.put("frontend", frontend);
        Map<String, Object> backend = mapOrNew(root.get("backend"));
        backend.put("address", s.backend);
        backend.put("auth-method", s.authMethod);
        root.put("backend", backend);
    }

    private static Map<String, Object> template(String name) throws Exception {
        try (InputStream in = ViaConfigFiles.class.getResourceAsStream(
                "/net/h2020/minestom/via/defaults/" + name)) {
            if (in == null) return null;
            Object loaded = new Yaml().load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return asMap(loaded);
        }
    }

    private static String dump(Map<String, Object> root) {
        DumperOptions opt = new DumperOptions();
        opt.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        opt.setPrettyFlow(true);
        opt.setIndent(2);
        opt.setIndicatorIndent(0);
        opt.setWidth(120);
        return new Yaml(opt).dump(root);
    }

    @SuppressWarnings("unchecked")
    private static void deepMerge(Map<String, Object> target, Map<String, Object> overrides) {
        if (overrides == null) return;
        for (Map.Entry<String, Object> e : overrides.entrySet()) {
            Object ov = e.getValue();
            Object cur = target.get(e.getKey());
            Map<String, Object> ovm = asMap(ov);
            if (ovm != null && cur instanceof Map<?, ?>) {
                Map<String, Object> merged = mapOrNew(cur);
                deepMerge(merged, ovm);
                target.put(e.getKey(), merged);
            } else {
                target.put(e.getKey(), ov);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapOrNew(Object o) {
        Map<String, Object> m = asMap(o);
        return m == null ? new LinkedHashMap<>() : m;
    }

    private static Map<String, Object> asMap(Object o) {
        if (!(o instanceof Map<?, ?> m)) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
        return out;
    }
}
