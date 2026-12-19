package net.h2020.minestom.ai.compat.configuration;

import java.util.List;

/** The accessor surface of a YAML configuration section. */
public interface ConfigurationSection {
    String getString(String path, String def);
    String getString(String path);
    int getInt(String path, int def);
    int getInt(String path);
    long getLong(String path, long def);
    long getLong(String path);
    double getDouble(String path, double def);
    double getDouble(String path);
    boolean getBoolean(String path, boolean def);
    boolean getBoolean(String path);
    List<Double> getDoubleList(String path);
    List<String> getStringList(String path);
    ConfigurationSection getConfigurationSection(String path);
    java.util.Set<String> getKeys(boolean deep);
    boolean contains(String path);
    boolean isConfigurationSection(String path);
    Object get(String path);
    void set(String path, Object value);
}
