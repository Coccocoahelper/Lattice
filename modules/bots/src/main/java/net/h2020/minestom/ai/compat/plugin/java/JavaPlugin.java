package net.h2020.minestom.ai.compat.plugin.java;

import net.h2020.minestom.ai.compat.configuration.ConfigurationSection;
import net.h2020.minestom.ai.compat.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.logging.Logger;

/** Minimal plugin handle: a data folder and a logger, enough for the AI's model/state files. */
public class JavaPlugin {
    private final File dataFolder;
    private final Logger logger;

    public JavaPlugin() { this(new File("build/bot-ai")); }
    public JavaPlugin(File dataFolder) {
        this.dataFolder = dataFolder;
        if (!dataFolder.isDirectory()) dataFolder.mkdirs();
        this.logger = Logger.getLogger("Lattice");
    }

    public File getDataFolder() { return dataFolder; }
    public Logger getLogger() { return logger; }

    /** The server config.yml as a compat ConfigurationSection (bot AI tuning keys live under bots-ai). */
    public ConfigurationSection getConfig() {
        File f = new File(System.getProperty("lattice.config", "run/plugins/Lattice/config.yml"));
        if (!f.isFile()) return null;
        return YamlConfiguration.loadConfiguration(f);
    }

    public java.io.InputStream getResource(String name) { return null; }
}
