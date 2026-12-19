package net.h2020.minestom.ai.ml;

import net.h2020.minestom.ai.compat.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Which sources the behaviour/intent models may learn from.
 * <p>
 * Our own bots are cheap labels, but they are not people: a hundred bots on guard duty make "defend" and "idle" the
 * overwhelming majority of the samples, and the model then reads every human walk as "idle, wants to defend". Bot
 * labels are therefore opt-in and off by default; players (answers, shop trips, fights) are always learned from.
 */
public final class MlSettings {
    private static boolean trainFromBots;          // default off: bot data poisons the human priors
    /**
     * Answer every question with a rule instead of asking a human.
     *
     * <p>Off by default. On, the bots never type a question: everything they believe about a player comes out of
     * {@link ClassicalChecks} - what is visible of him - and nothing comes from a teammate telling them. That is the
     * honest test of how much the checks are worth, and it is what a server with no humans in it has to run on anyway.
     */
    private static boolean classicalOnly;
    private static File file;

    private MlSettings() {}

    public static void install(JavaPlugin p) {
        if (p == null) return;
        file = new File(p.getDataFolder(), "ml-settings.yml");
        if (file.exists()) {
            try {
                net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration y =
                        net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration.loadConfiguration(file);
                trainFromBots = y.getBoolean("train-from-bots", false);
                classicalOnly = y.getBoolean("classical-only", false);
            } catch (Throwable ignored) { }
        }
    }

    public static boolean trainFromBots() { return trainFromBots; }

    /** True when the bots must decide everything from what is visible and never ask. */
    public static boolean classicalOnly() { return classicalOnly; }

    public static void setClassicalOnly(boolean v) {
        classicalOnly = v;
        save();
    }

    public static void setTrainFromBots(boolean v) {
        trainFromBots = v;
        save();
    }

    public static List<String> report() {
        List<String> out = new ArrayList<String>();
        out.add("§6[ml] §esources: §fplayers always, bots " + (trainFromBots ? "§aon§7 (bot labels enabled)"
                : "§coff§7 (/bot ml bots on to enable)"));
        out.add("§6[ml] §eanswers: " + (classicalOnly
                ? "§aclassical only§7 - the bots never ask, every fact comes from ClassicalChecks"
                : "§fask when unsure§7 (/bot ml classical on to run without asking)"));
        return out;
    }

    private static void save() {
        if (file == null) return;
        try {
            net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration y = new net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration();
            y.set("train-from-bots", trainFromBots);
            y.set("classical-only", classicalOnly);
            if (!file.getParentFile().exists()) file.getParentFile().mkdirs();
            net.h2020.minestom.ai.ml.ModelFile.save(y, file);
        } catch (Throwable ignored) { }
    }
}
