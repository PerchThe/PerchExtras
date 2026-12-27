package com.olziedev.evergreenlinks;

import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.ServerLinks;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Map;

/**
 * 1:1 consolidation of EvergreenLinks: populates Minecraft's Server Links pause menu from config.
 */
public class EvergreenLinks extends SpotPlugin implements CommandExecutor {

    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private File configFile;
    private YamlConfiguration config;

    @Override
    public String getName() {
        return "EvergreenLinks";
    }

    @Override
    public void onEnable() {
        loadConfig();
        loadServerLinks();

        PluginCommand cmd = this.plugin.getCommand("evergreenlinks");
        if (cmd != null) {
            cmd.setExecutor(this);
        } else {
            getLogger().warn("Could not find 'evergreenlinks' command in plugin.yml!");
        }
    }

    @Override
    public void onDisable() {
    }

    private void loadConfig() {
        File folder = getDataFolder();
        if (!folder.exists()) folder.mkdirs();
        configFile = new File(folder, "config.yml");
        if (!configFile.exists()) {
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "EvergreenLinks/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate EvergreenLinks config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("links", new ArrayList<>());
            try {
                def.save(configFile);
            } catch (IOException e) {
                getLogger().warn("Failed to write default EvergreenLinks config.yml: " + e.getMessage());
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);
    }

    public void loadServerLinks() {
        ServerLinks serverLinks = Bukkit.getServer().getServerLinks();
        for (ServerLinks.ServerLink link : new ArrayList<>(serverLinks.getLinks())) {
            serverLinks.removeLink(link);
        }
        int added = 0;
        for (Map<?, ?> entry : config.getMapList("links")) {
            String name = String.valueOf(entry.get("name"));
            String url = String.valueOf(entry.get("url"));
            try {
                Component component = miniMessage.deserialize(name);
                serverLinks.addLink(component, URI.create(url));
                added++;
            } catch (Exception ex) {
                getLogger().warn("Failed to load link '" + name + "' -> '" + url + "'");
            }
        }
        getLogger().info("Loaded " + added + " server links.");
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission("evergreen.links.reload")) {
            sender.sendMessage("§cNo permission.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            loadConfig();
            loadServerLinks();
            sender.sendMessage("§aServer links reloaded.");
            return true;
        }
        sender.sendMessage("§eUsage: /evergreenlinks reload");
        return true;
    }
}
