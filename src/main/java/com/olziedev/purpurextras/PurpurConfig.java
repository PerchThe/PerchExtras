package com.olziedev.purpurextras;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

public class PurpurConfig {

    private final PurpurExtras host;
    private FileConfiguration config;
    private final File configPath;

    protected PurpurConfig(PurpurExtras host) {
        this.host = host;
        File folder = host.getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        this.configPath = new File(folder, "config.yml");
        if (!this.configPath.exists()) {
            File legacy = new File(host.plugin.getDataFolder().getParentFile(), "PurpurExtras/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), this.configPath.toPath());
                } catch (IOException e) {
                    host.getLogger().warn("Failed to migrate PurpurExtras config.yml: " + e.getMessage());
                }
            }
        }
        this.config = YamlConfiguration.loadConfiguration(this.configPath);
    }

    protected void saveConfig() {
        try {
            this.config.save(this.configPath);
            this.config = YamlConfiguration.loadConfiguration(this.configPath);
        } catch (IOException e) {
            host.getLogger().error("Failed to save PurpurExtras configuration file! - " + e.getLocalizedMessage());
        }
    }

    public boolean getBooleanIfExists(String path, boolean def) {
        if (this.config.isSet(path)) {
            boolean setting = this.config.getBoolean(path, def);
            this.config.set(path, null);
            return setting;
        }
        return def;
    }

    public boolean getBoolean(String path, boolean def) {
        if (this.config.isSet(path)) {
            return this.config.getBoolean(path, def);
        }
        this.config.set(path, def);
        return def;
    }

    public String getString(String path, String def) {
        if (this.config.isSet(path)) {
            return this.config.getString(path, def);
        }
        this.config.set(path, def);
        return def;
    }

    public double getDouble(String path, double def) {
        if (this.config.isSet(path)) {
            return this.config.getDouble(path, def);
        }
        this.config.set(path, def);
        return def;
    }

    public int getInt(String path, int def) {
        if (this.config.isSet(path)) {
            return this.config.getInt(path, def);
        }
        this.config.set(path, def);
        return def;
    }

    public ConfigurationSection getConfigSection(String path, Map<String, Object> defKV) {
        if (this.config.isConfigurationSection(path)) {
            return this.config.getConfigurationSection(path);
        }
        return this.config.createSection(path, defKV);
    }

    public List<String> getList(String path, List<String> def) {
        if (this.config.isSet(path)) {
            return this.config.getStringList(path);
        }
        this.config.set(path, def);
        return def;
    }
}
