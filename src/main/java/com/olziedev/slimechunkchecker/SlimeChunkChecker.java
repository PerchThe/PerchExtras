package com.olziedev.slimechunkchecker;

import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.ChatColor;
import org.bukkit.Chunk;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * 1:1 replacement for SlimeChunkChecker (/slime, /slm, /slimereload).
 */
public class SlimeChunkChecker extends SpotPlugin implements CommandExecutor {

    private File configFile;
    private YamlConfiguration config;

    @Override
    public String getName() {
        return "SlimeChunkChecker";
    }

    @Override
    public void onEnable() {
        loadConfig();
        PluginCommand slimeCmd = this.plugin.getCommand("slime");
        if (slimeCmd != null) {
            slimeCmd.setExecutor(this);
        } else {
            getLogger().warn("Could not find 'slime' command in plugin.yml!");
        }
        PluginCommand reloadCmd = this.plugin.getCommand("slimereload");
        if (reloadCmd != null) {
            reloadCmd.setExecutor(this);
        } else {
            getLogger().warn("Could not find 'slimereload' command in plugin.yml!");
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
            File legacy = new File(this.plugin.getDataFolder().getParentFile(), "SlimeChunkChecker/config.yml");
            if (legacy.exists()) {
                try {
                    Files.copy(legacy.toPath(), configFile.toPath());
                } catch (IOException e) {
                    getLogger().warn("Failed to migrate SlimeChunkChecker config.yml: " + e.getMessage());
                }
            }
        }
        if (!configFile.exists()) {
            YamlConfiguration def = new YamlConfiguration();
            def.set("isSlimeChunk", "&a✓ &7This chunk is a slime chunk!");
            def.set("notSlimeChunk", "&c❌ &cThis chunk is not a slime chunk!");
            def.set("reloadSuccess", "&6SlimeChunkChecker Plugin reloaded.");
            def.set("noPermission", "&4You don't have the permission to do this, sorry.");
            def.set("notPlayer", "&cYou must be a player to execute this command!");
            try {
                def.save(configFile);
            } catch (IOException e) {
                getLogger().warn("Failed to write default SlimeChunkChecker config.yml: " + e.getMessage());
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);
    }

    private void send(CommandSender sender, String key) {
        String content = config.getString(key, "");
        if (content == null || content.isEmpty()) return;
        sender.sendMessage(ChatColor.translateAlternateColorCodes('&', content));
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (command.getName().equalsIgnoreCase("slimereload")) {
            if (!(sender instanceof Player) || (args.length == 0 && (sender.hasPermission("SlimeChunkChecker.reload") || sender.isOp()))) {
                loadConfig();
                send(sender, "reloadSuccess");
            } else {
                send(sender, "noPermission");
            }
            return true;
        }

        if (!(sender instanceof Player player)) {
            send(sender, "notPlayer");
            return true;
        }
        Chunk chunk = player.getWorld().getChunkAt(player.getLocation());
        if (chunk.isSlimeChunk()) {
            send(player, "isSlimeChunk");
        } else {
            send(player, "notSlimeChunk");
        }
        return true;
    }
}
