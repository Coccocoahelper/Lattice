package net.h2020.minestom.ai.compat.plugin.java;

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
    public net.h2020.minestom.ai.compat.configuration.ConfigurationSection getConfig() { return null; }
    public java.io.InputStream getResource(String name) { return null; }
}
